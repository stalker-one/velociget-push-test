package io.encodal.idm;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a link: direct files, web pages with video, TikTok and YouTube. Returns title, thumbnail and every downloadable quality. */
final class Extractor {
    static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
    static final String GRAB_HINT = "Found by reading the page. If this is only a trailer or a preview, tap \"Browse & grab\", open the episode you want and press play: the app captures its real file.";
    private static final String YT_UA = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip";

    static final class Fmt {
        String label = "", detail = "", url = "", ext = "", mime = "", headers = "", name = "", audioUrl = "", audioHeaders = "";
        long size = -1;
        int rank;
        boolean video, audio, hls, dflt;
        int lp;
        String lang = "";
    }

    static final class Info {
        String url = "", site = "", title = "", desc = "", thumb = "", uploader = "", note = "", thumbReferer = "";
        long duration;
        boolean direct;
        boolean resumable;
        final List<Fmt> fmts = new ArrayList<>();
    }

    private static final class Resp {
        int code;
        String url = "", type = "", disp, cookie = "";
        long length = -1, total = -1;
        byte[] body;
    }

    // ------------------------------------------------------------------ http

    private static String join(Map<String, String> jar) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : jar.entrySet()) {
            if (b.length() > 0) b.append("; ");
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        return b.toString();
    }

    private static void applyHeaders(HttpURLConnection c, String extra) {
        if (extra == null) return;
        for (String line : extra.split("\n")) {
            int i = line.indexOf(':');
            if (i > 0) c.setRequestProperty(line.substring(0, i).trim(), line.substring(i + 1).trim());
        }
    }

    private static Resp fetch(String url, String extra, boolean readBody, boolean range, String postJson) throws Exception {
        return fetch(url, extra, readBody, range, postJson, 4_000_000);
    }

    private static Resp fetch(String url, String extra, boolean readBody, boolean range, String postJson, int max) throws Exception {
        Map<String, String> jar = new LinkedHashMap<>();
        String cur = url;
        for (int hop = 0; hop < 9; hop++) {
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(15000);
            c.setReadTimeout(20000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            c.setRequestProperty("Accept-Encoding", "identity");
            if (!jar.isEmpty()) c.setRequestProperty("Cookie", join(jar));
            applyHeaders(c, extra);
            if (range) c.setRequestProperty("Range", "bytes=0-0");
            if (postJson != null) {
                c.setRequestMethod("POST");
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream o = c.getOutputStream()) { o.write(postJson.getBytes("UTF-8")); }
            }
            int code = c.getResponseCode();
            for (Map.Entry<String, List<String>> h : c.getHeaderFields().entrySet()) {
                if (h.getKey() != null && h.getKey().equalsIgnoreCase("Set-Cookie")) {
                    for (String sc : h.getValue()) {
                        String kv = sc.split(";", 2)[0];
                        int eq = kv.indexOf('=');
                        if (eq > 0) jar.put(kv.substring(0, eq).trim(), kv.substring(eq + 1).trim());
                    }
                }
            }
            String loc = c.getHeaderField("Location");
            if (code >= 300 && code < 400 && loc != null && postJson == null) {
                cur = new URL(new URL(cur), loc).toString();
                c.disconnect();
                continue;
            }
            Resp r = new Resp();
            r.code = code;
            r.url = cur;
            r.type = c.getContentType() == null ? "" : c.getContentType().toLowerCase(Locale.US);
            r.disp = c.getHeaderField("Content-Disposition");
            r.length = c.getContentLengthLong();
            String cr = c.getHeaderField("Content-Range");
            if (cr != null && cr.contains("/")) {
                try { r.total = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); } catch (Exception ignored) { }
            }
            boolean texty = r.type.isEmpty() || r.type.startsWith("text/") || r.type.contains("json") || r.type.contains("xml");
            if (readBody && (postJson != null || texty)) {
                InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                if (in != null) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[32768];
                    int n;
                    while ((n = in.read(buf)) > 0 && bo.size() < max) bo.write(buf, 0, n);
                    in.close();
                    r.body = bo.toByteArray();
                }
            }
            r.cookie = join(jar);
            c.disconnect();
            return r;
        }
        throw new Exception("Too many redirects");
    }

    static Bitmap bitmap(String url, String referer) throws Exception {
        Resp r = fetch(url, referer == null || referer.isEmpty() ? "" : "Referer: " + referer, false, false, null);
        HttpURLConnection c = (HttpURLConnection) new URL(r.url).openConnection();
        c.setRequestProperty("User-Agent", UA);
        if (referer != null && !referer.isEmpty()) c.setRequestProperty("Referer", referer);
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0 && bo.size() < 6_000_000) bo.write(buf, 0, n);
            byte[] data = bo.toByteArray();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            o.inSampleSize = Math.max(1, o.outWidth / 900);
            o.inJustDecodeBounds = false;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } finally {
            c.disconnect();
        }
    }

    // ------------------------------------------------------------------ entry

    static String getText(String url, String headers) throws Exception {
        Resp r = fetch(url, headers, true, false, null, 3_000_000);
        return r.body == null ? "" : new String(r.body, "UTF-8");
    }

    /** Title, description and thumbnail only, in well under a second, so the dialog can show something while formats are still loading. */
    static Info quick(String url) throws Exception {
        Info in = new Info();
        in.url = url;
        String host = new URL(url).getHost().toLowerCase(Locale.US);
        in.site = host.startsWith("www.") ? host.substring(4) : host;
        String api = null;
        if (host.endsWith("youtube.com") || host.equals("youtu.be")) {
            api = "https://www.youtube.com/oembed?format=json&url=" + java.net.URLEncoder.encode(url, "UTF-8");
            Matcher m = Pattern.compile("(?:v=|youtu\\.be/|shorts/|embed/|live/)([A-Za-z0-9_-]{11})").matcher(url);
            if (m.find()) in.thumb = "https://i.ytimg.com/vi/" + m.group(1) + "/hqdefault.jpg";
        } else if (host.endsWith("tiktok.com")) {
            api = "https://www.tiktok.com/oembed?url=" + java.net.URLEncoder.encode(url, "UTF-8");
        }
        if (api != null) {
            try {
                Resp r = fetch(api, "", true, false, null, 200_000);
                if (r.body != null && r.code == 200) {
                    JSONObject j = new JSONObject(new String(r.body, "UTF-8"));
                    in.title = j.optString("title");
                    in.uploader = j.optString("author_name");
                    if (!j.optString("thumbnail_url").isEmpty()) in.thumb = j.optString("thumbnail_url");
                    if (!in.title.isEmpty()) return in;
                }
            } catch (Exception ignored) { }
        }
        Resp r = fetch(url, "", true, false, null, 350_000);
        in.thumbReferer = r.url;
        if (r.body == null) {
            in.title = nameFrom(r.disp, r.url);
            return in;
        }
        String html = new String(r.body, "UTF-8");
        in.title = first(meta(html, "og:title"), meta(html, "twitter:title"), tagTitle(html));
        in.desc = first(meta(html, "og:description"), meta(html, "twitter:description"), meta(html, "description"));
        in.thumb = first(absolute(r.url, first(meta(html, "og:image"), meta(html, "twitter:image"))), in.thumb);
        in.uploader = first(meta(html, "og:site_name"), in.uploader);
        return in;
    }

    /** Returns details for a plain file link, or null when the link is a web page. Does not download the file. */
    static Info directOnly(String url) throws Exception {
        Resp r = fetch(url, "", false, false, null);
        if (r.code >= 400) return null;
        boolean texty = r.type.isEmpty() || r.type.startsWith("text/") || r.type.contains("json") || r.type.contains("xml");
        if (texty) return null;
        Info in = new Info();
        in.url = url;
        in.site = new URL(url).getHost().replaceFirst("^www\\.", "");
        return directInfo(r, in);
    }

    private static Info directInfo(Resp r, Info in) throws Exception {
        Resp p = fetch(r.url, "", false, true, null);
        Fmt f = new Fmt();
        f.url = r.url;
        f.mime = r.type.split(";")[0].trim();
        f.size = p.total > 0 ? p.total : r.length;
        in.resumable = p.code == 206 && p.total > 0;
        f.name = nameFrom(r.disp, r.url);
        f.ext = extOf(f.name);
        f.label = "Original file";
        f.detail = (f.size > 0 ? MainActivity.sizeText(f.size) : "Unknown size") + (in.resumable ? " · resumable" : "");
        f.video = f.mime.startsWith("video/");
        in.fmts.add(f);
        in.title = f.name;
        in.direct = true;
        return in;
    }

    /** Share links that only redirect (ARY Plus) are turned into the real page address. */
    static String normalize(String url) {
        try {
            java.util.regex.Matcher m = Pattern.compile("^https?://social\\.aryplus\\.tv/sharer/([a-z]+)/([A-Za-z0-9]+)").matcher(url);
            if (m.find()) return "https://aryplus.tv/" + m.group(1) + "/" + m.group(2);
        } catch (Exception ignored) { }
        return url;
    }

    static Info resolve(String url) throws Exception {
        url = normalize(url);
        Info in = new Info();
        in.url = url;
        String host = new URL(url).getHost().toLowerCase(Locale.US);
        in.site = host.startsWith("www.") ? host.substring(4) : host;

        if (host.endsWith("youtube.com") || host.equals("youtu.be")) {
            try {
                youtube(url, in);
            } catch (Exception e) {
                in.note = "YouTube did not answer: " + e.getMessage();
            }
            if (!in.fmts.isEmpty()) return in;
        }

        if (host.contains("moviebox") || host.contains("aoneroom")) {
            try {
                if (movieBox(url, in) && !in.fmts.isEmpty()) return in;
            } catch (Exception e) {
                in.note = "MovieBox did not answer: " + e.getMessage();
            }
        }

        Resp r = fetch(url, "", true, false, null);
        if (r.code >= 400 && host.contains("tiktok.com")) {
            try { if (tikwm(url, in) && !in.fmts.isEmpty()) return in; } catch (Exception ignored) { }
        }
        if (r.code >= 400) throw new Exception(r.code == 403 ? "The site refused the request (403)" : r.code == 404 ? "Not found (404)" : "Server answered " + r.code);
        boolean texty = r.type.isEmpty() || r.type.startsWith("text/") || r.type.contains("json") || r.type.contains("xml");

        if (!texty) return directInfo(r, in);

        String html = r.body == null ? "" : new String(r.body, "UTF-8");
        in.title = first(meta(html, "og:title"), meta(html, "twitter:title"), tagTitle(html));
        in.desc = first(meta(html, "og:description"), meta(html, "twitter:description"), meta(html, "description"));
        in.thumb = absolute(r.url, first(meta(html, "og:image"), meta(html, "twitter:image")));
        in.thumbReferer = r.url;
        in.uploader = first(meta(html, "og:site_name"), "");

        if (host.contains("tiktok.com")) {
            if (tiktok(html, r, in)) return in;
            // the page gave no post data (bot check): ask a TikTok reader service for photos, slideshow video, sound
            try {
                if (tikwm(url, in) && !in.fmts.isEmpty()) return in;
            } catch (Exception ignored) { }
        }

        // generic page: collect media links
        String h = html.replace("\\/", "/").replace("\\u0026", "&").replace("&amp;", "&");
        Set<String> found = new LinkedHashSet<>();
        for (String key : new String[]{"og:video", "og:video:url", "og:video:secure_url", "twitter:player:stream", "og:audio"}) {
            String v = meta(h, key);
            if (!v.isEmpty()) found.add(absolute(r.url, v));
        }
        Matcher m = Pattern.compile("<(?:video|source)[^>]+src\\s*=\\s*[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE).matcher(h);
        while (m.find()) found.add(absolute(r.url, m.group(1)));
        m = Pattern.compile("https?://[^\"'\\s<>\\\\]+?\\.(?:mp4|webm|m4a|mp3|mov)(?:\\?[^\"'\\s<>\\\\]*)?", Pattern.CASE_INSENSITIVE).matcher(h);
        while (m.find() && found.size() < 16) found.add(m.group());

        String hdr = "Referer: " + r.url + (r.cookie.isEmpty() ? "" : "\nCookie: " + r.cookie);
        boolean playlist = false;
        for (String u : found) {
            if (u.isEmpty() || u.startsWith("blob:") || u.startsWith("data:")) continue;
            if (u.toLowerCase(Locale.US).contains(".m3u8")) { playlist = true; continue; }
            Fmt f = new Fmt();
            f.url = u;
            f.headers = hdr;
            in.fmts.add(f);
        }
        probeAll(in.fmts);
        int i = 1;
        for (Fmt f : in.fmts) {
            String ext = extOf(f.url.split("\\?")[0]);
            f.ext = ext.isEmpty() ? "mp4" : ext;
            f.audio = f.mime.startsWith("audio/") || f.ext.matches("mp3|m4a");
            f.video = !f.audio;
            f.label = (f.audio ? "Audio" : "Video") + " " + i++ + " · " + f.ext.toUpperCase(Locale.US);
            f.detail = f.size > 0 ? MainActivity.sizeText(f.size) : "Unknown size";
            f.name = fileName(in.title, f.ext);
        }
        if (!in.fmts.isEmpty()) in.note = GRAB_HINT;
        if (in.fmts.isEmpty()) {
            in.note = playlist
                    ? "This page streams its video as a playlist (HLS), which the Android app cannot download yet."
                    : "No downloadable file was found on this page. Open the real video or file link and try again.";
        }
        return in;
    }

    static void probeAll(final List<Fmt> list) {
        if (list.isEmpty()) return;
        ExecutorService ex = Executors.newFixedThreadPool(6);
        List<Future<?>> fs = new ArrayList<>();
        for (final Fmt f : list) {
            fs.add(ex.submit(() -> {
                try {
                    Resp r = fetch(f.url, f.headers, false, true, null);
                    if (r.code != 200 && r.code != 206) { f.size = -2; return; }
                    f.mime = r.type.split(";")[0].trim();
                    if (f.mime.startsWith("text/") || f.mime.contains("json")) { f.size = -2; return; }
                    f.size = r.total > 0 ? r.total : r.length;
                } catch (Exception e) {
                    f.size = -2;
                }
            }));
        }
        for (Future<?> fu : fs) {
            try { fu.get(14, TimeUnit.SECONDS); } catch (Exception ignored) { }
        }
        ex.shutdownNow();
        List<Fmt> keep = new ArrayList<>();
        for (Fmt f : list) if (f.size != -2) keep.add(f);
        list.clear();
        list.addAll(keep);
    }

    // ------------------------------------------------------------------ TikTok

    // ------------------------------------------------------------------ TikTok reader fallback

    private static String abs(String base, String u) {
        return u.startsWith("http") ? u : u.startsWith("//") ? "https:" + u : base + (u.startsWith("/") ? "" : "/") + u;
    }

    /** Photos, slideshow video and sound of a TikTok post, through tikwm's public reader (same idea as snaptik). */
    static boolean tikwm(String url, Info in) throws Exception {
        String api = "https://www.tikwm.com/api/?hd=1&url=" + java.net.URLEncoder.encode(url, "UTF-8");
        JSONObject j = new JSONObject(getText(api, "Referer: https://www.tikwm.com/\nUser-Agent: " + UA + "\nAccept: application/json"));
        JSONObject d = j.optJSONObject("data");
        if (d == null || j.optInt("code", -1) != 0) return false;
        String base = "https://www.tikwm.com";
        String title = d.optString("title", "");
        in.title = title.isEmpty() ? "TikTok" : title;
        in.desc = "";
        in.site = "tiktok.com";
        JSONObject au = d.optJSONObject("author");
        if (au != null) in.uploader = au.optString("nickname") + (au.optString("unique_id").isEmpty() ? "" : " (@" + au.optString("unique_id") + ")");
        in.thumb = abs(base, d.optString("cover", ""));
        in.thumbReferer = "https://www.tiktok.com/";
        in.duration = d.optLong("duration", 0);
        String hdr = "Referer: https://www.tikwm.com/\nUser-Agent: " + UA;
        final List<Fmt> list = new ArrayList<>();
        JSONArray imgs = d.optJSONArray("images");
        boolean photos = imgs != null && imgs.length() > 0;
        if (photos) {
            for (int i = 0; i < imgs.length(); i++) {
                String u = abs(base, imgs.optString(i));
                Fmt f = new Fmt();
                f.url = u; f.headers = hdr; f.ext = "jpeg"; f.mime = "image/jpeg";
                f.label = "Image " + (i + 1);
                f.name = fileName(in.title + " " + (i + 1), "jpg");
                f.rank = 1000 - i;
                list.add(f);
            }
        }
        String hd = d.optString("hdplay", ""), sd = d.optString("play", "");
        String[] vids = {hd, sd};
        String[] vl = {photos ? "Slideshow video · HD" : "HD video", photos ? "Slideshow video (with sound)" : "Video"};
        java.util.HashSet<String> seenU = new java.util.HashSet<>();
        for (int i = 0; i < 2 && !photos; i++) { // a photo post's own "video" is only the sound: the slideshow is made on the phone
            if (vids[i].isEmpty() || !seenU.add(vids[i])) continue;
            Fmt f = new Fmt();
            f.url = abs(base, vids[i]); f.headers = hdr; f.video = true; f.audio = true; f.ext = "mp4"; f.mime = "video/mp4";
            f.label = vl[i];
            f.name = fileName(in.title, "mp4");
            f.size = i == 0 ? d.optLong("hd_size", -1) : d.optLong("size", -1);
            f.rank = 500 - i;
            list.add(f);
        }
        String mu = d.optString("music", "");
        if (mu.isEmpty()) { JSONObject mi = d.optJSONObject("music_info"); if (mi != null) mu = mi.optString("play", ""); }
        if (!mu.isEmpty()) {
            JSONObject mi = d.optJSONObject("music_info");
            String mt = mi == null ? "sound" : mi.optString("title", "sound");
            Fmt f = new Fmt();
            f.url = abs(base, mu); f.headers = hdr; f.audio = true; f.ext = "mp3"; f.mime = "audio/mpeg";
            f.label = "Sound · " + mt;
            f.name = fileName(mt, "mp3");
            f.rank = -2;
            list.add(f);
        }
        if (list.isEmpty()) return false;
        probeAll(list);
        for (Fmt f : list) {
            boolean img = f.mime.startsWith("image/"), snd = f.rank == -2;
            f.detail = (f.size > 0 ? MainActivity.sizeText(f.size) : "Unknown size") + " · " + (img ? "image" : snd ? "audio only" : "video + sound");
        }
        in.fmts.addAll(list);
        return !in.fmts.isEmpty();
    }

    // ------------------------------------------------------------------ MovieBox

    private static JSONObject mbApi(String origin, String path, String hdr) {
        try {
            JSONObject j = new JSONObject(getText(origin + path, hdr));
            return j.optInt("code", -1) == 0 ? j.optJSONObject("data") : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * MovieBox: the page itself only plays a trailer / preview. The site's own download service lists the real files
     * (every quality of every episode with sizes), so ask it directly.
     */
    static boolean movieBox(String url, final Info in) throws Exception {
        String fin = url;
        try {
            Resp r0 = fetch(url, "", false, false, null);
            if (r0.url != null && r0.url.startsWith("http")) fin = r0.url;
            in.url = url;
        } catch (Exception ignored) { }
        URL u = new URL(fin);
        String q = u.getQuery() == null ? "" : u.getQuery();
        String id = "";
        for (String kv : q.split("&")) if (kv.startsWith("id=")) id = kv.substring(3);
        String path = u.getPath();
        String slug = path.substring(path.lastIndexOf('/') + 1);
        in.site = "moviebox";
        String pageOrigin = u.getProtocol() + "://" + u.getHost();
        List<String> origins = new ArrayList<>();
        origins.add(pageOrigin);
        for (String o : new String[]{"https://h5-api.aoneroom.com", "https://h5.aoneroom.com", "https://moviebox.ph", "https://themoviebox.xyz", "https://moviebox01.com", "https://api3.aoneroom.com", "https://fmoviesunblocked.net"}) if (!origins.contains(o)) origins.add(o);

        String useOrigin = null, hdr = null;
        JSONObject detail = null;
        for (String o : origins) {
            String ck = "";
            try { ck = fetch(o + "/", "", false, false, null).cookie; } catch (Exception ignored) { }
            String h = "Referer: " + fin + "\nOrigin: " + o + "\nAccept: application/json\nX-Client-Info: {\"timezone\":\"Asia/Karachi\"}\nUser-Agent: " + UA
                    + (ck == null || ck.isEmpty() ? "" : "\nCookie: " + ck);
            JSONObject d = mbApi(o, "/wefeed-h5-bff/web/subject/detail?detailPath=" + java.net.URLEncoder.encode(slug, "UTF-8"), h);
            if (d != null && d.optJSONObject("subject") != null) { useOrigin = o; hdr = h; detail = d; break; }
            if (!id.isEmpty() && useOrigin == null) {
                JSONObject t = mbApi(o, "/wefeed-h5-bff/web/subject/download?subjectId=" + id + "&se=0&ep=0&detailPath=" + slug, h);
                if (t != null) { useOrigin = o; hdr = h; break; }
            }
        }
        if (useOrigin == null) return false;

        int type = 1;
        final List<int[]> eps = new ArrayList<>();
        if (detail != null) {
            JSONObject sub = detail.optJSONObject("subject");
            if (sub != null) {
                if (id.isEmpty()) id = sub.optString("subjectId", "");
                in.title = sub.optString("title", slug);
                in.desc = sub.optString("description", "");
                JSONObject cv = sub.optJSONObject("cover");
                in.thumb = cv == null ? sub.optString("cover", "") : cv.optString("url", "");
                in.thumbReferer = useOrigin + "/";
                type = sub.optInt("subjectType", 1);
                in.uploader = sub.optString("genre", "");
            }
            JSONObject res = detail.optJSONObject("resource");
            JSONArray seasons = res == null ? null : res.optJSONArray("seasons");
            if (type == 2 && seasons != null) {
                for (int i = 0; i < seasons.length() && eps.size() < 150; i++) {
                    JSONObject se = seasons.optJSONObject(i);
                    if (se == null) continue;
                    int sn = se.optInt("se"), mx = Math.max(1, se.optInt("maxEp", se.optInt("allEp", 1)));
                    for (int e = 1; e <= mx && eps.size() < 150; e++) eps.add(new int[]{sn, e});
                }
            }
        }
        if (id.isEmpty()) return false;
        if (in.title.isEmpty()) in.title = slug;
        if (eps.isEmpty()) eps.add(new int[]{0, 0});

        final String fo = useOrigin, fh = hdr, fid = id, fslug = slug;
        final boolean series = type == 2 && !(eps.size() == 1 && eps.get(0)[0] == 0);
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(6);
        List<java.util.concurrent.Future<List<Fmt>>> jobs = new ArrayList<>();
        final String fileHdr = "Referer: " + (useOrigin.contains("aoneroom") || useOrigin.contains("fmovies") ? "https://fmoviesunblocked.net" : useOrigin) + "/\nUser-Agent: " + UA;
        for (final int[] ep : eps) {
            jobs.add(pool.submit(() -> {
                List<Fmt> out = new ArrayList<>();
                String qs = "subjectId=" + fid + "&se=" + ep[0] + "&ep=" + ep[1] + "&detailPath=" + fslug;
                JSONObject d = mbApi(fo, "/wefeed-h5-bff/web/subject/download?" + qs, fh);
                JSONArray dl = d == null ? null : d.optJSONArray("downloads");
                String pre = series ? "S" + ep[0] + " · E" + ep[1] + " · " : "";
                if (dl != null) {
                    for (int i = 0; i < dl.length(); i++) {
                        JSONObject o = dl.optJSONObject(i);
                        if (o == null || o.optString("url").isEmpty()) continue;
                        Fmt f = new Fmt();
                        f.url = o.optString("url");
                        f.headers = fileHdr;
                        f.video = true; f.audio = true; f.ext = "mp4"; f.mime = "video/mp4";
                        int res = o.optInt("resolution", 0);
                        f.rank = res;
                        f.size = o.optLong("size", -1);
                        f.label = pre + (res > 0 ? res + "p" : "Video");
                        f.detail = (f.size > 0 ? MainActivity.sizeText(f.size) : "Unknown size") + " · full " + (series ? "episode" : "movie");
                        f.name = fileName(in.title + (series ? String.format(java.util.Locale.US, " S%02dE%02d", ep[0], ep[1]) : "") + " " + (res > 0 ? res + "p" : ""), "mp4");
                        out.add(f);
                    }
                }
                if (out.isEmpty()) {
                    JSONObject p = mbApi(fo, "/wefeed-h5-bff/web/subject/play?" + qs, fh);
                    JSONArray st = p == null ? null : p.optJSONArray("streams");
                    if (st != null) for (int i = 0; i < st.length(); i++) {
                        JSONObject o = st.optJSONObject(i);
                        if (o == null || o.optString("url").isEmpty()) continue;
                        Fmt f = new Fmt();
                        f.url = o.optString("url");
                        f.headers = fileHdr;
                        f.video = true; f.audio = true; f.ext = "mp4"; f.mime = "video/mp4";
                        f.hls = f.url.toLowerCase(java.util.Locale.US).contains(".m3u8");
                        String rs = o.optString("resolutions", o.optString("resolution", ""));
                        f.label = pre + (rs.isEmpty() ? "Stream" : rs.matches("\\d+") ? rs + "p" : rs);
                        f.size = o.optLong("size", -1);
                        f.detail = (f.size > 0 ? MainActivity.sizeText(f.size) + " · " : "") + (f.hls ? "stream, saved as MP4" : "video");
                        f.name = fileName(in.title + (series ? String.format(java.util.Locale.US, " S%02dE%02d", ep[0], ep[1]) : ""), "mp4");
                        out.add(f);
                    }
                }
                Collections.sort(out, (a, b) -> Integer.compare(b.rank, a.rank));
                return out;
            }));
        }
        try {
            for (java.util.concurrent.Future<List<Fmt>> jb : jobs) {
                try { in.fmts.addAll(jb.get(25, java.util.concurrent.TimeUnit.SECONDS)); } catch (Exception ignored) { }
            }
        } finally {
            pool.shutdownNow();
        }
        if (in.fmts.isEmpty()) in.note = "MovieBox did not list a download for this title. Use Browse & grab, press play and tap Grab.";
        return !in.fmts.isEmpty();
    }

    private static boolean tiktok(String html, Resp page, Info in) {
        try {
            int k = html.indexOf("__UNIVERSAL_DATA_FOR_REHYDRATION__");
            if (k < 0) return false;
            int s = html.indexOf('>', k) + 1;
            int e = html.indexOf("</script>", s);
            return tiktokJson(html.substring(s, e), in.url, page.cookie, in);
        } catch (Exception e) {
            return false;
        }
    }

    /** Reads TikTok's page data: videos, photo posts / slideshows (every image) and the sound. */
    static boolean tiktokJson(String json, String pageUrl, String cookie, Info in) {
        try {
            JSONObject root = new JSONObject(json);
            JSONObject scope = root.optJSONObject("__DEFAULT_SCOPE__");
            if (scope == null) return false;
            JSONObject det = scope.optJSONObject("webapp.video-detail");
            if (det == null) return false;
            JSONObject info = det.optJSONObject("itemInfo");
            JSONObject item = info == null ? null : info.optJSONObject("itemStruct");
            if (item == null) return false;
            JSONObject video = item.optJSONObject("video");
            JSONObject post = item.optJSONObject("imagePost");
            JSONArray imgs = post == null ? null : post.optJSONArray("images");
            boolean photos = imgs != null && imgs.length() > 0;
            if (video == null && !photos) return false;

            String desc = item.optString("desc", "");
            in.title = desc.isEmpty() ? (photos ? "TikTok photos" : "TikTok video") : desc;
            in.desc = "";
            JSONObject au = item.optJSONObject("author");
            if (au != null) in.uploader = au.optString("nickname") + (au.optString("uniqueId").isEmpty() ? "" : " (@" + au.optString("uniqueId") + ")");
            in.thumbReferer = "https://www.tiktok.com/";
            if (video != null) {
                in.thumb = first(video.optString("cover"), video.optString("originCover"), in.thumb);
                in.duration = video.optLong("duration", 0);
            }

            String hdr = "Referer: https://www.tiktok.com/\nUser-Agent: " + UA + (cookie == null || cookie.isEmpty() ? "" : "\nCookie: " + cookie);
            Set<String> seen = new LinkedHashSet<>();
            final List<Fmt> list = new ArrayList<>();
            if (photos) {
                for (int i = 0; i < imgs.length(); i++) {
                    JSONObject im = imgs.optJSONObject(i);
                    JSONObject iu = im == null ? null : im.optJSONObject("imageURL");
                    JSONArray ul = iu == null ? null : iu.optJSONArray("urlList");
                    if (ul == null || ul.length() == 0) continue;
                    String u = ul.optString(0);
                    if (u.isEmpty() || !seen.add(u)) continue;
                    Fmt f = new Fmt();
                    f.url = u;
                    f.headers = hdr;
                    f.ext = u.toLowerCase(Locale.US).contains(".png") ? "png" : u.toLowerCase(Locale.US).contains(".webp") ? "webp" : "jpeg";
                    f.mime = "image/" + (f.ext.equals("jpeg") ? "jpeg" : f.ext);
                    f.label = "Image " + (list.size() + 1);
                    f.name = fileName(in.title + " " + (list.size() + 1), f.ext.equals("jpeg") ? "jpg" : f.ext);
                    f.rank = 1000 - list.size();
                    list.add(f);
                }
                if (!list.isEmpty() && in.thumb.isEmpty()) in.thumb = list.get(0).url;
            }
            if (video != null && !photos) {
                JSONArray br = video.optJSONArray("bitrateInfo");
                if (br != null) {
                    for (int i = 0; i < br.length(); i++) {
                        JSONObject b = br.optJSONObject(i);
                        if (b == null) continue;
                        JSONObject pa = b.optJSONObject("PlayAddr");
                        if (pa == null) continue;
                        JSONArray ul = pa.optJSONArray("UrlList");
                        if (ul == null || ul.length() == 0) continue;
                        String u = ul.optString(0);
                        if (u.isEmpty() || !seen.add(u)) continue;
                        Fmt f = new Fmt();
                        f.url = u;
                        f.headers = hdr;
                        f.video = true;
                        f.audio = true;
                        f.ext = "mp4";
                        f.size = pa.optLong("DataSize", -1);
                        int w = pa.optInt("Width"), hh = pa.optInt("Height");
                        String codec = b.optString("CodecType", "").toLowerCase(Locale.US);
                        String cn = codec.contains("264") ? "H.264" : (codec.contains("265") || codec.contains("bytevc1")) ? "H.265" : codec.toUpperCase(Locale.US);
                        f.label = (w > 0 ? w + "×" + hh : b.optString("GearName", "Video")) + (cn.isEmpty() ? "" : " · " + cn);
                        f.rank = Math.max(w, hh);
                        list.add(f);
                    }
                }
                String pu = video.optString("playAddr", "");
                if (!pu.isEmpty() && seen.add(pu)) {
                    Fmt f = new Fmt();
                    f.url = pu; f.headers = hdr; f.video = true; f.audio = true; f.ext = "mp4";
                    f.label = video.optInt("width") > 0 ? video.optInt("width") + "×" + video.optInt("height") : "Original";
                    list.add(f);
                }
                String du = video.optString("downloadAddr", "");
                if (!du.isEmpty() && seen.add(du)) {
                    Fmt f = new Fmt();
                    f.url = du; f.headers = hdr; f.video = true; f.audio = true; f.ext = "mp4";
                    f.label = "With TikTok watermark";
                    f.rank = -1;
                    list.add(f);
                }
            }
            JSONObject music = item.optJSONObject("music");
            String mu = music == null ? "" : music.optString("playUrl", "");
            if (!mu.isEmpty() && seen.add(mu)) {
                Fmt f = new Fmt();
                f.url = mu; f.headers = hdr; f.audio = true; f.ext = "mp3"; f.mime = "audio/mpeg";
                String mt = music.optString("title", "sound");
                f.label = "Sound · " + mt;
                f.name = fileName(mt, "mp3");
                f.rank = -2;
                list.add(f);
            }
            if (list.isEmpty()) return false;

            probeAll(list);
            if (list.isEmpty()) {
                in.note = "TikTok did not allow the download right now. Try again in a moment.";
                return true;
            }
            Collections.sort(list, (a, b) -> Integer.compare(b.rank, a.rank));
            for (Fmt f : list) {
                boolean img = f.mime.startsWith("image/");
                boolean snd = f.rank == -2;
                String kind = img ? "image" : snd ? "audio only" : "video + audio";
                f.detail = (f.size > 0 ? MainActivity.sizeText(f.size) : "Unknown size") + " · " + kind;
                if (!img && !snd) {
                    f.name = fileName(in.title, "mp4");
                    f.mime = "video/mp4";
                }
            }
            in.fmts.addAll(list);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static int parse(String s) {
        try { return Integer.parseInt(s); } catch (Exception e) { return 0; }
    }

    // ------------------------------------------------------------------ YouTube

    private static void youtube(String url, Info in) throws Exception {
        String id = null;
        Matcher m = Pattern.compile("(?:v=|youtu\\.be/|shorts/|embed/|live/)([A-Za-z0-9_-]{11})").matcher(url);
        if (m.find()) id = m.group(1);
        if (id == null) throw new Exception("not a video link");

        // YouTube sometimes asks one app-client to "sign in to confirm you're not a bot": ask in turn as several different apps
        // (ANDROID_VR, IOS, TV, embedded, Android) and keep the first answer that really has streams
        String[][] clients = {
            {"ANDROID_VR", "1.60.19", "28", YT_UA, "Oculus", "Quest 3", "12L", "32"},
            {"ANDROID_VR", "1.65.10", "28", "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip", "Oculus", "Quest 3", "12L", "32"},
            {"IOS", "19.45.4", "5", "com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)", "Apple", "iPhone16,2", "18.1.0.22B83", "0"},
            {"TVHTML5_SIMPLY_EMBEDDED_PLAYER", "2.0", "85", "Mozilla/5.0 (PlayStation; PlayStation 4/12.00) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.4 Safari/605.1.15", "", "", "", "0"},
            {"WEB_EMBEDDED_PLAYER", "1.20241201.00.00", "56", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36", "", "", "", "0"},
            {"ANDROID", "19.44.38", "3", "com.google.android.youtube/19.44.38 (Linux; U; Android 14) gzip", "", "", "14", "34"},
        };
        // ask all of them at the same time and keep the answer with the most picture qualities; if YouTube refuses every one of
        // them (it flags some networks), start over once with a brand-new visitor identity
        Object[] best = askAll(clients, id, VISITOR);
        if (best == null || (Integer) best[2] <= 0) {
            Object[] again = askAll(clients, id, visitor(true));
            if (again != null && (best == null || (Integer) again[2] > (Integer) best[2])) best = again;
        }
        if ((best == null || (Integer) best[2] <= 0) && pageAsk != null) {
            // last resort: the same question from inside the signed-in YouTube page
            for (int k = 0; k < 2 && (best == null || (Integer) best[2] <= 0); k++) {
                try {
                    String[] c = clients[k];
                    JSONObject client = new JSONObject().put("clientName", c[0]).put("clientVersion", c[1]).put("hl", "en");
                    if (!c[4].isEmpty()) client.put("deviceMake", c[4]).put("deviceModel", c[5]);
                    client.put("osName", c[0].equals("IOS") ? "iOS" : "Android").put("osVersion", c[6]);
                    if (!c[7].equals("0")) client.put("androidSdkVersion", Integer.parseInt(c[7]));
                    JSONObject body = new JSONObject().put("context", new JSONObject().put("client", client)).put("videoId", id).put("contentCheckOk", true).put("racyCheckOk", true);
                    String raw = pageAsk.ask("https://m.youtube.com/youtubei/v1/player?prettyPrint=false", c[2], c[1], body.toString());
                    if (raw == null || raw.isEmpty()) continue;
                    JSONObject cand = new JSONObject(raw);
                    JSONObject sd0 = cand.optJSONObject("streamingData");
                    int n = 0;
                    if (sd0 != null) for (String kk : new String[]{"formats", "adaptiveFormats"}) {
                        JSONArray fa = sd0.optJSONArray(kk);
                        for (int i = 0; fa != null && i < fa.length(); i++) if (!fa.getJSONObject(i).optString("url").isEmpty() && !fa.getJSONObject(i).optString("mimeType").startsWith("audio/")) n++;
                    }
                    if (n > 0) best = new Object[]{cand, "User-Agent: " + c[3] + "\nOrigin: https://www.youtube.com", n};
                } catch (Exception ignored) { }
            }
        }
        JSONObject j = best == null ? null : (JSONObject) best[0];
        String hdr = best == null ? "" : (String) best[1];
        if (j == null) throw new Exception("empty answer");

        JSONObject vd = j.optJSONObject("videoDetails");
        if (vd != null) {
            in.title = vd.optString("title");
            in.desc = vd.optString("shortDescription");
            in.uploader = vd.optString("author");
            in.duration = vd.optLong("lengthSeconds", 0) * 1000;
            JSONObject th = vd.optJSONObject("thumbnail");
            JSONArray ta = th == null ? null : th.optJSONArray("thumbnails");
            if (ta != null && ta.length() > 0) in.thumb = ta.getJSONObject(ta.length() - 1).optString("url");
        }
        if (in.thumb.isEmpty()) in.thumb = "https://i.ytimg.com/vi/" + id + "/hqdefault.jpg";
        JSONObject ps = j.optJSONObject("playabilityStatus");
        JSONObject sd = j.optJSONObject("streamingData");
        if (sd == null) {
            in.note = ps != null && !ps.optString("reason").isEmpty() ? ps.optString("reason") : "YouTube did not return downloadable streams for this video.";
            return;
        }

        List<Fmt> muxed = new ArrayList<>(), vids = new ArrayList<>(), auds = new ArrayList<>();
        // the look-up above is sent without "Origin" (that is what gets past YouTube's network check), but the stream links themselves
        // are asked for the way they always were: with it. Links read without it stop with HTTP 403 in the preview and the download.
        String fileHdr = hdr.contains("Origin:") ? hdr : hdr + "\nOrigin: https://www.youtube.com";
        collect(sd.optJSONArray("formats"), in, fileHdr, muxed, vids, auds, true);
        collect(sd.optJSONArray("adaptiveFormats"), in, fileHdr, muxed, vids, auds, false);
        // like the YouTube app: one row per quality (best sound merged in on the phone), biggest picture first, then the sound-only rows
        Fmt bestM4a = null, bestWebm = null;
        for (Fmt a : auds) {
            if (a.ext.equals("m4a") && (bestM4a == null || a.size > bestM4a.size)) bestM4a = a;
            if (a.ext.equals("webm") && (bestWebm == null || a.size > bestWebm.size)) bestWebm = a;
        }
        java.util.Map<String, Fmt> byLabel = new java.util.LinkedHashMap<>();
        for (Fmt f : muxed) byLabel.put(f.label, f);          // picture + sound in one file: nothing to merge, fastest
        for (Fmt f : vids) {
            Fmt old = byLabel.get(f.label);
            if (old != null && old.audio && old.audioUrl.isEmpty()) continue;
            if (old != null && codecRank(old) <= codecRank(f)) continue;   // H.264 first: plays everywhere
            Fmt au = f.ext.equals("mp4") ? (bestM4a != null ? bestM4a : bestWebm) : (bestWebm != null ? bestWebm : bestM4a);
            if (au != null) {
                f.audioUrl = au.url;
                f.audioHeaders = au.headers;
                f.audio = true;
                if (f.size > 0 && au.size > 0) f.size += au.size;
                String codec = f.detail.contains("H.264") ? "H.264" : f.detail.contains("VP9") ? "VP9" : f.detail.contains("AV1") ? "AV1" : "";
                f.detail = f.ext.toUpperCase(Locale.US) + " · " + codec + " · " + (f.size > 0 ? MainActivity.sizeText(f.size) : "Unknown size") + " · video + sound";
            }
            byLabel.put(f.label, f);
        }
        List<Fmt> rows = new ArrayList<>(byLabel.values());
        Collections.sort(rows, (a, b) -> {
            int c = Integer.compare(qHeight(b.label), qHeight(a.label));
            return c != 0 ? c : Integer.compare(qFps(b.label), qFps(a.label));
        });
        // sound-only: one row per type and bitrate
        Collections.sort(auds, (a, b) -> Long.compare(b.size, a.size));
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<Fmt> audRows = new ArrayList<>();
        for (Fmt a : auds) if (seen.add(a.label + a.ext)) audRows.add(a);
        in.fmts.addAll(rows);
        in.fmts.addAll(audRows);
        // Validate actual media byte ranges only after formats have been assembled.
        // Metadata/duration alone can load even when the stream is rejected without a PO token.
        applyPot(in, j, id);
        if (in.fmts.isEmpty()) in.note = "YouTube did not return downloadable streams for this video.";
    }

    // ---- proof-of-origin token: YouTube refuses (403) app-style stream links that do not carry one ----

    private static String withPot(String url, String pot) {
        if (url == null || url.isEmpty() || pot.isEmpty() || !Segmented.googlevideo(url) || url.contains("&pot=") || url.contains("?pot=")) return url;
        try { return url + "&pot=" + java.net.URLEncoder.encode(pot, "UTF-8"); } catch (Exception e) { return url; }
    }

    /** Does this link still answer a request that lies past the first megabyte (where links without a token get cut off)? */
    private static boolean pastFirstMb(String url, String headers, long clen) {
        try {
            long from = Math.min(1_600_000L, Math.max(0, clen - 4096));
            java.net.HttpURLConnection c = Segmented.open(url, from, from + 1023, 4, headers);
            int code = c.getResponseCode();
            if (code == 206 || code == 200) { try (java.io.InputStream is = c.getInputStream()) { is.read(new byte[256]); } }
            c.disconnect();
            return code == 206 || code == 200;
        } catch (Throwable e) { return false; }
    }

    private static String noOrigin(String h) {
        if (h == null) return "";
        StringBuilder b = new StringBuilder();
        for (String ln : h.split("\n")) if (!ln.toLowerCase(java.util.Locale.US).startsWith("origin:")) b.append(b.length() > 0 ? "\n" : "").append(ln);
        return b.toString();
    }

    private static int probeCode(String url, String headers, long from) {
        try {
            java.net.HttpURLConnection c = Segmented.open(url, from, from + 1023, 4, headers);
            int code = c.getResponseCode();
            if (code == 206 || code == 200) { try (java.io.InputStream is = c.getInputStream()) { is.read(new byte[256]); } }
            c.disconnect();
            return code;
        } catch (Throwable e) { return 0; }
    }

    /**
     * YouTube answers 403 to some stream links part-way through a file. Instead of guessing which way of asking works, test the real link
     * in the initial byte window using a token with/without Origin and a plain request with/without Origin.
     * Far-ahead ranges can be throttled even with a valid token, so they must not invalidate the whole format.
     */
    private static void applyPot(final Info in, JSONObject answer, final String id) {
        try {
            Fmt test = null;
            for (Fmt f : in.fmts) if (f.url != null && Segmented.googlevideo(f.url) && f.url.contains("clen=") && f.video) { test = f; break; }
            if (test == null) for (Fmt f : in.fmts) if (f.url != null && Segmented.googlevideo(f.url) && f.url.contains("clen=")) { test = f; break; }
            if (test == null) return;
            Matcher m = Pattern.compile("[?&]clen=(\\d+)").matcher(test.url);
            long clen = m.find() ? Long.parseLong(m.group(1)) : 0;
            if (clen <= 0L) return;
            String vd = "";
            JSONObject rc = answer == null ? null : answer.optJSONObject("responseContext");
            if (rc != null) vd = rc.optString("visitorData");
            if (vd.isEmpty()) vd = VISITOR;
            final String vdf = vd;
            final Fmt t = test;
            // YouTube can throttle ranges far ahead of the playback window even when a URL is valid.
            // Only validate the initial window here; the player/downloader handles later range retries.
            java.util.List<Long> offs = new ArrayList<>();
            for (long off : new long[]{0L, Math.min(64_000L, Math.max(0L, clen - 1024L))}) {
                if (off >= 0 && off < clen && !offs.contains(off)) offs.add(off);
            }
            java.util.concurrent.ExecutorService px = java.util.concurrent.Executors.newFixedThreadPool(8);
            java.util.concurrent.Future<String> fv = px.submit(() -> PoToken.get(id, 6000));
            String tokV;
            try { tokV = fv.get(10, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { tokV = ""; }
            // Prefer a valid PO token when it works. A plain URL may pass the first probe but
            // then be denied by YouTube on later chunks, leaving preview/download stuck at 0%.
            final String[] names = {"token+O", "token", "plain+O", "plain"};
            final String[] pots = {tokV, tokV, "", ""};
            final boolean[] origin = {true, false, true, false};
            final String hO = t.headers.contains("Origin:") ? t.headers : t.headers + "\nOrigin: https://www.youtube.com", hN = noOrigin(t.headers);
            java.util.List<java.util.concurrent.Future<Integer>> fut = new ArrayList<>();
            for (int v = 0; v < names.length; v++) {
                for (final long off : offs) {
                    final int vv = v;
                    fut.add(px.submit(() -> (vv >= 2 && pots[vv].isEmpty()) ? -1 : probeCode(withPot(t.url, pots[vv]), origin[vv] ? hO : hN, off)));
                }
            }
            int best = 0, bestOk = -1;
            StringBuilder sum = new StringBuilder();
            sum.append(clen / 1_048_576L).append("MB (start-window probes) ");
            try {
                for (int v = 0; v < names.length; v++) {
                    int ok = 0;
                    StringBuilder row = new StringBuilder();
                    for (int k = 0; k < offs.size(); k++) {
                        int code = fut.get(v * offs.size() + k).get(12, java.util.concurrent.TimeUnit.SECONDS);
                        long mb = offs.get(k) / 1_048_576L;
                        row.append(k > 0 ? " " : "").append(k == 0 ? "start" : "near-start").append(code == 206 || code == 200 ? "+" : code < 0 ? "-" : "=" + code);
                        if (code == 206 || code == 200) ok++;
                    }
                    sum.append('\n').append(names[v]).append(": ").append(row);
                    if (ok > bestOk) { bestOk = ok; best = v; }
                }
            } finally { px.shutdownNow(); }
            potNote = sum.toString();
            if (bestOk <= 0) {
                // Do not hand the UI a list of streams that failed every real byte-range check.
                // Resolver can then fall back to yt-dlp instead of producing a blank preview or a stuck download.
                in.note = "YouTube rejected every tested stream range; trying the alternate extractor.";
                in.fmts.clear();
                return;
            }
            final String pick = pots[best];
            final String hdrPick = origin[best] ? hO : hN;
            for (Fmt f : in.fmts) {
                f.url = withPot(f.url, pick);
                f.audioUrl = withPot(f.audioUrl, pick);
                if (f.headers != null && !f.headers.isEmpty()) f.headers = hdrPick;
                if (f.audioHeaders != null && !f.audioHeaders.isEmpty()) f.audioHeaders = hdrPick;
            }
        } catch (Throwable ignored) { }
    }

    /** What the last token attempt did, for error messages. */
    static volatile String potNote = "";

    /** Set by the YouTube screen: asks YouTube's player service from inside the signed-in page. Returns the raw answer or null. */
    interface PageAsk { String ask(String url, String clientName, String clientVersion, String body); }
    static volatile PageAsk pageAsk;

    private static volatile String VISITOR = "";
    private static volatile long VISITOR_AT = 0;

    /** A visitor identity as the YouTube app has one; sessions that carry it are flagged far less often. */
    private static String visitor(boolean fresh) {
        long now = System.currentTimeMillis();
        if (!fresh && !VISITOR.isEmpty() && now - VISITOR_AT < 20 * 60_000L) return VISITOR;
        try {
            Resp r = fetch("https://www.youtube.com/sw.js_data", "", true, false, null, 400_000);
            if (r.body != null) {
                Matcher m = Pattern.compile("\"(Cg[A-Za-z0-9_%=\\-]{10,})\"").matcher(new String(r.body, "UTF-8"));
                if (m.find()) { VISITOR = m.group(1); VISITOR_AT = now; return VISITOR; }
            }
        } catch (Exception ignored) { }
        return fresh ? "" : VISITOR;
    }

    private static Object[] askAll(String[][] clients, String id, String visitorData) {
        final java.util.concurrent.ExecutorService px = java.util.concurrent.Executors.newFixedThreadPool(clients.length);
        java.util.concurrent.ExecutorCompletionService<Object[]> cs = new java.util.concurrent.ExecutorCompletionService<>(px);
        final String vid = id, vd = visitorData == null ? "" : visitorData;
        for (final String[] c : clients) cs.submit(() -> askClient(c, vid, vd));
        JSONObject j = null;
        String hdr = "";
        int bestScore = -1;
        long firstAt = 0;
        long t0 = System.currentTimeMillis();
        try {
            for (int done = 0; done < clients.length; done++) {
                java.util.concurrent.Future<Object[]> fu = cs.poll(Math.max(50, 7000 - (System.currentTimeMillis() - t0)), java.util.concurrent.TimeUnit.MILLISECONDS);
                if (fu == null) break;
                Object[] res;
                try { res = fu.get(); } catch (Exception e) { continue; }
                if (res == null) continue;
                int sc = (Integer) res[2];
                if (j == null || sc > bestScore) { j = (JSONObject) res[0]; hdr = (String) res[1]; bestScore = sc; }
                if (sc > 0 && firstAt == 0) firstAt = System.currentTimeMillis();
                if (bestScore >= 3) break;
                if (bestScore > 0 && System.currentTimeMillis() - firstAt > 400) break;
            }
        } catch (InterruptedException ignored) { }
        px.shutdownNow();
        return j == null ? null : new Object[]{j, hdr, Math.max(0, bestScore)};
    }

    /** One question to the YouTube player service as one particular app. Returns {json, headers, score}; score = number of picture qualities with a direct link. */
    private static Object[] askClient(String[] c, String id, String visitorData) {
        try {
            JSONObject client = new JSONObject().put("clientName", c[0]).put("clientVersion", c[1]).put("hl", "en").put("gl", "US");
            if (!visitorData.isEmpty()) client.put("visitorData", visitorData);
            if (!c[4].isEmpty()) client.put("deviceMake", c[4]).put("deviceModel", c[5]);
            if (!c[0].startsWith("TV") && !c[0].startsWith("WEB")) client.put("osName", c[0].equals("IOS") ? "iOS" : "Android").put("osVersion", c[6]);
            if (!c[7].equals("0")) client.put("androidSdkVersion", Integer.parseInt(c[7]));
            JSONObject ctx = new JSONObject().put("client", client);
            if (c[0].contains("EMBEDDED")) ctx.put("thirdParty", new JSONObject().put("embedUrl", "https://www.youtube.com/watch?v=" + id));
            JSONObject body = new JSONObject().put("context", ctx).put("videoId", id).put("contentCheckOk", true).put("racyCheckOk", true);
            String h = "User-Agent: " + c[3] + "\nX-YouTube-Client-Name: " + c[2] + "\nX-YouTube-Client-Version: " + c[1] + (c[0].contains("WEB") || c[0].startsWith("TV") ? "\nOrigin: https://www.youtube.com" : "") + (visitorData.isEmpty() ? "" : "\nX-Goog-Visitor-Id: " + visitorData);
            Resp r = fetch("https://www.youtube.com/youtubei/v1/player?prettyPrint=false", h, true, false, body.toString());
            if (r.body == null) return null;
            JSONObject cand = new JSONObject(new String(r.body, "UTF-8"));
            JSONObject sd0 = cand.optJSONObject("streamingData");
            java.util.Set<Integer> hs = new java.util.HashSet<>();
            if (sd0 != null) {
                for (String k : new String[]{"formats", "adaptiveFormats"}) {
                    JSONArray fa = sd0.optJSONArray(k);
                    for (int i = 0; fa != null && i < fa.length(); i++) {
                        JSONObject o = fa.getJSONObject(i);
                        if (!o.optString("url").isEmpty() && !o.optString("mimeType").startsWith("audio/")) hs.add(o.optInt("height"));
                    }
                }
            }
            return new Object[]{cand, h, hs.size()};
        } catch (Exception e) {
            return null;
        }
    }

    private static int codecRank(Fmt f) {
        return f.detail.contains("H.264") ? 0 : f.detail.contains("VP9") ? 1 : f.detail.contains("AV1") ? 2 : 3;
    }

    private static int qHeight(String label) {
        Matcher m = Pattern.compile("^(\\d+)p").matcher(label);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static int qFps(String label) {
        Matcher m = Pattern.compile("^\\d+p(\\d+)").matcher(label);
        return m.find() ? Integer.parseInt(m.group(1)) : 30;
    }

    private static void collect(JSONArray a, Info in, String hdr, List<Fmt> muxed, List<Fmt> vids, List<Fmt> auds, boolean isMuxed) {
        if (a == null) return;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o == null || o.optString("url").isEmpty()) continue;
            String mt = o.optString("mimeType");
            String mime = mt.split(";")[0].trim();
            Fmt f = new Fmt();
            f.url = o.optString("url");
            f.headers = hdr;
            f.mime = mime;
            f.size = o.optLong("contentLength", -1);
            boolean audio = mime.startsWith("audio/");
            f.audio = audio || isMuxed;
            f.video = !audio;
            String sub = mime.contains("/") ? mime.substring(mime.indexOf('/') + 1) : "mp4";
            f.ext = audio ? (sub.equals("mp4") ? "m4a" : sub) : sub;
            String codec = mt.contains("avc1") ? "H.264" : mt.contains("vp9") || mt.contains("vp09") ? "VP9" : mt.contains("av01") ? "AV1" : mt.contains("opus") ? "Opus" : mt.contains("mp4a") ? "AAC" : "";
            String size = f.size > 0 ? MainActivity.sizeText(f.size) : "Unknown size";
            if (audio) {
                f.label = "Audio · " + (o.optInt("averageBitrate", o.optInt("bitrate")) / 1000) + " kbps";
                f.detail = f.ext.toUpperCase(Locale.US) + " · " + codec + " · " + size;
                auds.add(f);
            } else {
                String q = o.optString("qualityLabel", o.optInt("height") + "p");
                f.label = q + (o.optInt("fps") > 30 ? "" : "");
                f.detail = f.ext.toUpperCase(Locale.US) + " · " + codec + " · " + size + (isMuxed ? " · video + audio" : " · video only");
                (isMuxed ? muxed : vids).add(f);
            }
            f.name = fileName(in.title + (audio ? " (audio)" : " (" + f.label + ")"), f.ext);
        }
    }

    // ------------------------------------------------------------------ helpers

    static String fileName(String title, String ext) {
        String t = title == null ? "" : title.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").trim();
        if (t.isEmpty()) t = "download";
        if (t.length() > 110) t = t.substring(0, 110).trim();
        return t + "." + ext;
    }

    private static String nameFrom(String cd, String url) {
        try {
            if (cd != null) {
                Matcher m = Pattern.compile("filename\\*=UTF-8''([^;]+)", Pattern.CASE_INSENSITIVE).matcher(cd);
                if (m.find()) return URLDecoder.decode(m.group(1), "UTF-8");
                m = Pattern.compile("filename=\"?([^\";]+)\"?", Pattern.CASE_INSENSITIVE).matcher(cd);
                if (m.find()) return m.group(1);
            }
            String p = new URL(url).getPath();
            String last = p.substring(p.lastIndexOf('/') + 1);
            if (!last.isEmpty()) return URLDecoder.decode(last, "UTF-8");
        } catch (Exception ignored) { }
        return "download";
    }

    private static String extOf(String name) {
        int d = name.lastIndexOf('.');
        return d >= 0 && d < name.length() - 1 && name.length() - d <= 6 ? name.substring(d + 1).toLowerCase(Locale.US) : "";
    }

    private static String first(String... s) {
        for (String x : s) if (x != null && !x.trim().isEmpty()) return x.trim();
        return "";
    }

    private static String absolute(String base, String u) {
        if (u == null || u.isEmpty()) return "";
        try { return new URL(new URL(base), u).toString(); } catch (Exception e) { return u; }
    }

    private static String tagTitle(String html) {
        Matcher m = Pattern.compile("<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(html);
        return m.find() ? unesc(m.group(1)).trim() : "";
    }

    private static String meta(String html, String key) {
        String q = Pattern.quote(key);
        Matcher m = Pattern.compile("<meta[^>]+(?:property|name)\\s*=\\s*[\"']" + q + "[\"'][^>]*?content\\s*=\\s*[\"']([^\"']*)[\"']", Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(html);
        if (m.find()) return unesc(m.group(1));
        m = Pattern.compile("<meta[^>]+content\\s*=\\s*[\"']([^\"']*)[\"'][^>]*?(?:property|name)\\s*=\\s*[\"']" + q + "[\"']", Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(html);
        return m.find() ? unesc(m.group(1)) : "";
    }

    private static String unesc(String s) {
        return s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">");
    }
}
