package io.encodaldev.idm;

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
        String client = "";
        long size = -1;
        int rank;
        boolean video, audio, hls, dflt;
        int lp;
        String lang = "";
    }

    static final class Info {
        String url = "", site = "", title = "", desc = "", thumb = "", uploader = "", note = "", thumbReferer = "";
        String client = "";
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

    /** Resolve a YouTube page while optionally skipping failed clients and verifying a specific byte offset. */
    static Info resolveYouTube(String url, Set<String> skipClients, long verifyAt) throws Exception {
        return resolveYouTube(url, skipClients, verifyAt, null);
    }

    /** Resolve a YouTube page while optionally skipping failed clients and verifying the exact requested itag/offset. */
    static Info resolveYouTube(String url, Set<String> skipClients, long verifyAt, String wantItag) throws Exception {
        url = normalize(url);
        Info in = new Info();
        in.url = url;
        in.site = "youtube.com";
        youtube(url, in, skipClients, verifyAt, wantItag);
        return in;
    }

    private static final String[][] YT_CLIENTS = {
        {"TVHTML5_SIMPLY_EMBEDDED_PLAYER", "2.0", "85", "Mozilla/5.0 (PlayStation; PlayStation 4/12.00) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/15.4 Safari/605.1.15", "", "", "", "0"},
        {"WEB_EMBEDDED_PLAYER", "1.20241201.00.00", "56", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36", "", "", "", "0"},
        {"ANDROID_VR", "1.60.19", "28", YT_UA, "Oculus", "Quest 3", "12L", "32"},
        {"ANDROID_VR", "1.65.10", "28", "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip", "Oculus", "Quest 3", "12L", "32"},
        {"IOS", "20.10.4", "5", "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)", "Apple", "iPhone16,2", "18.3.2.22D82", "0"},
        {"ANDROID", "19.44.38", "3", "com.google.android.youtube/19.44.38 (Linux; U; Android 14) gzip", "", "", "14", "34"},
    };

    private static String clientKey(String[] c) { return c[0] + ":" + c[1]; }

    private static void youtube(String url, Info in) throws Exception {
        youtube(url, in, null, -1, null);
    }

    private static void youtube(String url, Info in, Set<String> skipClients, long verifyAt, String wantItag) throws Exception {
        String id = null;
        Matcher m = Pattern.compile("(?:v=|youtu\\.be/|shorts/|embed/|live/)([A-Za-z0-9_-]{11})").matcher(url);
        if (m.find()) id = m.group(1);
        if (id == null) throw new Exception("not a video link");

        // Fast path: fetch visitor data lazily (only when missing and fast) so quality listing never blocks.
        String vd = VISITOR;
        if (vd.isEmpty()) vd = visitor(false, 2500);
        // Build ordered candidate list, excluding any client that just returned 403.
        List<String[]> cands = new ArrayList<>();
        for (String[] c : YT_CLIENTS) {
            if (skipClients != null && (skipClients.contains(clientKey(c)) || skipClients.contains(c[0]))) continue;
            cands.add(c);
        }
        if (cands.isEmpty()) Collections.addAll(cands, YT_CLIENTS);

        // Try each candidate client; verify a real byte range past the ~1 MiB cliff and apply a PO token if needed.
        Info bestInfo = null;
        int bestOkScore = -1;
        StringBuilder tried = new StringBuilder();
        final boolean fastList = verifyAt < 0;

        // Query all candidate clients in parallel and keep ALL valid responses sorted by quality + priority.
        String[][] arr = cands.toArray(new String[0][]);
        List<Object[]> ordered = askAllList(arr, id, vd, fastList ? 3800 : 6000);
        Set<String> seenNames = new LinkedHashSet<>();
        for (Object[] o : ordered) if (o.length > 3 && o[3] != null) seenNames.add(String.valueOf(o[3]));

        // Check already-received parallel answers first (usually finishes in <1.5s total).
        for (Object[] cur : ordered) {
            JSONObject cj = (JSONObject) cur[0];
            String chdr = (String) cur[1];
            String cname = cur.length > 3 && cur[3] != null ? String.valueOf(cur[3]) : "unknown";
            Info ci = buildYoutubeInfo(id, cj, chdr, cname, in.url, in.site);
            if (ci == null || ci.fmts.isEmpty()) continue;
            int score = applyPot(ci, cj, id, verifyAt, wantItag);
            if (tried.length() > 0) tried.append(", ");
            tried.append(cname.replace("TVHTML5_SIMPLY_EMBEDDED_PLAYER", "TV").replace("WEB_EMBEDDED_PLAYER", "WEB")).append("=").append(score >= 2 ? "ok" : score == 1 ? "partial" : "403");
            if (score > bestOkScore || (score == bestOkScore && bestInfo == null)) {
                bestOkScore = score;
                bestInfo = ci;
            }
            if (score >= 2) break;
        }

        // Only query remaining slow/missing clients sequentially if none of the parallel answers passed.
        if (bestOkScore < 2) {
            for (String[] c : cands) {
                if (seenNames.contains(clientKey(c))) continue;
                Object[] res = askClient(c, id, vd.isEmpty() ? visitor(true, 2500) : vd, 0, fastList ? 5000 : 8000);
                seenNames.add(clientKey(c));
                if (res == null || (Integer) res[2] <= 0) continue;
                JSONObject cj = (JSONObject) res[0];
                String chdr = (String) res[1];
                String cname = res.length > 4 && res[4] != null ? String.valueOf(res[4]) : "unknown";
                Info ci = buildYoutubeInfo(id, cj, chdr, cname, in.url, in.site);
                if (ci == null || ci.fmts.isEmpty()) continue;
                int score = applyPot(ci, cj, id, verifyAt, wantItag);
                if (tried.length() > 0) tried.append(", ");
                tried.append(cname.replace("TVHTML5_SIMPLY_EMBEDDED_PLAYER", "TV").replace("WEB_EMBEDDED_PLAYER", "WEB")).append("=").append(score >= 2 ? "ok" : score == 1 ? "partial" : "403");
                if (score > bestOkScore || (score == bestOkScore && bestInfo == null)) {
                    bestOkScore = score;
                    bestInfo = ci;
                }
                if (score >= 2) break;
            }
        }

        // Last resort: ask from inside the signed-in YouTube WebView (with its cookies & visitor identity).
        if ((bestInfo == null || bestOkScore < 2) && pageAsk != null) {
            String[] webCands = {"WEB_EMBEDDED_PLAYER", "TVHTML5_SIMPLY_EMBEDDED_PLAYER", "ANDROID_VR"};
            for (String wn : webCands) {
                if (bestOkScore >= 2) break;
                String[] c = null;
                for (String[] x : YT_CLIENTS) if (x[0].equals(wn)) { c = x; break; }
                if (c == null) continue;
                try {
                    JSONObject client = new JSONObject().put("clientName", c[0]).put("clientVersion", c[1]).put("hl", "en");
                    if (!c[4].isEmpty()) client.put("deviceMake", c[4]).put("deviceModel", c[5]);
                    if (!c[0].startsWith("TV") && !c[0].startsWith("WEB")) client.put("osName", c[0].equals("IOS") ? "iOS" : "Android").put("osVersion", c[6]);
                    if (!c[7].equals("0")) client.put("androidSdkVersion", Integer.parseInt(c[7]));
                    JSONObject ctx = new JSONObject().put("client", client);
                    if (c[0].contains("EMBEDDED")) ctx.put("thirdParty", new JSONObject().put("embedUrl", "https://www.youtube.com/watch?v=" + id));
                    JSONObject body = new JSONObject().put("context", ctx).put("videoId", id).put("contentCheckOk", true).put("racyCheckOk", true);
                    String raw = pageAsk.ask("https://m.youtube.com/youtubei/v1/player?prettyPrint=false", c[2], c[1], body.toString());
                    if (raw == null || raw.isEmpty()) continue;
                    JSONObject cand = new JSONObject(raw);
                    boolean webOrTv = c[0].contains("WEB") || c[0].startsWith("TV");
                    String sh = "User-Agent: " + c[3] + (webOrTv ? "\nOrigin: https://www.youtube.com" : "");
                    Info ci = buildYoutubeInfo(id, cand, sh, "page:" + c[0], in.url, in.site);
                    if (ci == null || ci.fmts.isEmpty()) continue;
                    int score = applyPot(ci, cand, id, verifyAt, wantItag);
                    if (tried.length() > 0) tried.append(", ");
                    tried.append("page:").append(c[0].replace("TVHTML5_SIMPLY_EMBEDDED_PLAYER", "TV").replace("WEB_EMBEDDED_PLAYER", "WEB")).append("=").append(score >= 2 ? "ok" : score == 1 ? "partial" : "403");
                    if (score > bestOkScore) {
                        bestOkScore = score;
                        bestInfo = ci;
                    }
                } catch (Exception ignored) { }
            }
        }

        if (bestInfo == null) {
            throw new Exception("empty answer" + (tried.length() > 0 ? " (" + tried + ")" : ""));
        }
        in.title = bestInfo.title;
        in.desc = bestInfo.desc;
        in.uploader = bestInfo.uploader;
        in.duration = bestInfo.duration;
        in.thumb = bestInfo.thumb;
        in.note = bestInfo.note;
        in.client = bestInfo.client;
        in.fmts.addAll(bestInfo.fmts);
        if (bestOkScore <= 0 && !tried.toString().isEmpty()) {
            potNote = (potNote.isEmpty() ? "" : potNote + " | ") + "tried: " + tried + " | po=" + PoToken.status();
        }
    }

    private static Info buildYoutubeInfo(String id, JSONObject j, String hdr, String clientName, String pageUrl, String site) throws Exception {
        if (j == null) return null;
        Info in = new Info();
        in.url = pageUrl;
        in.site = site;
        in.client = clientName;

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
            return in;
        }

        List<Fmt> muxed = new ArrayList<>(), vids = new ArrayList<>(), auds = new ArrayList<>();
        // Keep headers matching the winning client (web/TV clients include Origin; app/VR clients do not).
        String fileHdr = hdr == null ? "" : hdr;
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
        String hlsUrl = sd.optString("hlsManifestUrl");
        if (hlsUrl != null && !hlsUrl.isEmpty() && in.fmts.isEmpty()) {
            Fmt hf = new Fmt();
            hf.url = hlsUrl;
            hf.headers = fileHdr;
            hf.hls = true;
            hf.video = true;
            hf.audio = true;
            hf.ext = "mp4";
            hf.mime = "video/mp4";
            hf.label = "Stream · HLS";
            hf.detail = "HLS stream, saved as MP4";
            hf.name = fileName(in.title, "mp4");
            hf.client = clientName;
            in.fmts.add(hf);
        }
        for (Fmt f : in.fmts) f.client = clientName;
        if (in.fmts.isEmpty()) in.note = "YouTube did not return downloadable streams for this video.";
        return in;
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
     * Probe the stream at key byte offsets (start, ~15% / 55s mark, middle, end, and optional verifyAt).
     * If plain headers fail with 403, try toggled Origin and BotGuard PO tokens (videoId and visitorData) and pick
     * the first variant that succeeds everywhere. Returns 2 = all offsets OK, 1 = partial, 0 = blocked/403.
     */
    private static int applyPot(final Info in, JSONObject answer, final String id, final long verifyAt, final String wantItag) {
        try {
            Fmt test = null;
            if (wantItag != null && !wantItag.isEmpty()) {
                for (Fmt f : in.fmts) {
                    if (f.url != null && Segmented.googlevideo(f.url) && f.url.contains("itag=" + wantItag) && f.url.contains("clen=")) { test = f; break; }
                    if (f.audioUrl != null && Segmented.googlevideo(f.audioUrl) && f.audioUrl.contains("itag=" + wantItag) && f.audioUrl.contains("clen=")) {
                        Fmt af = new Fmt(); af.url = f.audioUrl; af.headers = f.audioHeaders; af.video = false; test = af; break;
                    }
                }
            }
            if (test == null) for (Fmt f : in.fmts) if (f.url != null && Segmented.googlevideo(f.url) && f.url.contains("clen=") && f.video) { test = f; break; }
            if (test == null) for (Fmt f : in.fmts) if (f.url != null && Segmented.googlevideo(f.url) && f.url.contains("clen=")) { test = f; break; }
            if (test == null) return 1;
            Matcher m = Pattern.compile("[?&]clen=(\\d+)").matcher(test.url);
            long clen = m.find() ? Long.parseLong(m.group(1)) : 0;
            if (clen < 256_000L) return 2;

            final boolean fastList = verifyAt < 0;
            List<Long> offs = new ArrayList<>();
            if (verifyAt > 0 && verifyAt < clen - 2048L) offs.add(verifyAt);
            offs.add(0L);
            if (clen > 2_500_000L) offs.add(Math.min(clen - 4096L, 2_000_000L)); // past the ~1 MiB cliff
            if (!fastList) {
                if (clen > 4_000_000L) offs.add(Math.min(clen - 4096L, clen / 6));   // ~16% (past ~55s mark)
                if (clen > 8_000_000L) offs.add(Math.min(clen - 4096L, clen / 2));   // 50%
                offs.add(Math.max(0L, clen - 16_384L));                              // end
            }
            // Deduplicate nearby offsets
            List<Long> uniq = new ArrayList<>();
            for (long o : offs) {
                boolean dup = false;
                for (long x : uniq) if (Math.abs(x - o) < 32_768L) { dup = true; break; }
                if (!dup) uniq.add(o);
            }
            offs = uniq;

            final String hOrig = test.headers == null ? "" : test.headers;
            final String hAlt = hOrig.contains("Origin:") ? noOrigin(hOrig) : (hOrig + (hOrig.isEmpty() ? "" : "\n") + "Origin: https://www.youtube.com");
            final int probeMs = fastList ? 2600 : 5000;

            // Step 1: fast check with the client's native headers first (no PO token overhead when unnecessary).
            int plainOk = testOffsets(test.url, hOrig, offs, probeMs);
            if (plainOk == offs.size()) return 2;

            // Step 2: try toggling Origin without a token.
            int altOk = testOffsets(test.url, hAlt, offs, probeMs);
            if (altOk == offs.size()) {
                applyPotChoice(in, "", hAlt);
                return 2;
            }

            // Step 3: mint BotGuard PO tokens (videoId first, then visitorData) with tighter budgets on initial listing.
            String vd = "";
            JSONObject rc = answer == null ? null : answer.optJSONObject("responseContext");
            if (rc != null) vd = rc.optString("visitorData");
            if (vd.isEmpty()) vd = VISITOR;

            String bestPot = "";
            String bestHdr = plainOk >= altOk ? hOrig : hAlt;
            int bestOk = Math.max(plainOk, altOk);

            String tokV = PoToken.get(id, fastList ? 2200 : 5000);
            if (!tokV.isEmpty()) {
                String uV = withPot(test.url, tokV);
                int vOrig = testOffsets(uV, hOrig, offs, probeMs);
                if (vOrig > bestOk) { bestOk = vOrig; bestPot = tokV; bestHdr = hOrig; }
                if (bestOk == offs.size()) { applyPotChoice(in, bestPot, bestHdr); return 2; }
                int vAlt = testOffsets(uV, hAlt, offs, probeMs);
                if (vAlt > bestOk) { bestOk = vAlt; bestPot = tokV; bestHdr = hAlt; }
                if (bestOk == offs.size()) { applyPotChoice(in, bestPot, bestHdr); return 2; }
            }

            if (!fastList && !vd.isEmpty()) {
                String tokD = PoToken.get(vd, 3500);
                if (!tokD.isEmpty() && !tokD.equals(tokV)) {
                    String uD = withPot(test.url, tokD);
                    int dOrig = testOffsets(uD, hOrig, offs, probeMs);
                    if (dOrig > bestOk) { bestOk = dOrig; bestPot = tokD; bestHdr = hOrig; }
                    if (bestOk == offs.size()) { applyPotChoice(in, bestPot, bestHdr); return 2; }
                    int dAlt = testOffsets(uD, hAlt, offs, probeMs);
                    if (dAlt > bestOk) { bestOk = dAlt; bestPot = tokD; bestHdr = hAlt; }
                    if (bestOk == offs.size()) { applyPotChoice(in, bestPot, bestHdr); return 2; }
                }
            }

            potNote = in.client + " " + bestOk + "/" + offs.size() + " ok (po=" + PoToken.status() + ")";
            if (bestOk > 0) {
                applyPotChoice(in, bestPot, bestHdr);
                return bestOk == offs.size() ? 2 : 1;
            }
            return 0;
        } catch (Throwable ignored) {
            return 1;
        }
    }

    private static void applyPotChoice(Info in, String pot, String hdr) {
        for (Fmt f : in.fmts) {
            f.url = withPot(f.url, pot);
            f.audioUrl = withPot(f.audioUrl, pot);
            if (f.headers != null && !f.headers.isEmpty()) f.headers = hdr;
            if (f.audioHeaders != null && !f.audioHeaders.isEmpty()) f.audioHeaders = hdr;
        }
    }

    private static int testOffsets(String url, String headers, List<Long> offs, int timeoutMs) {
        if (offs.isEmpty()) return 0;
        ExecutorService px = Executors.newFixedThreadPool(Math.min(6, offs.size()));
        List<Future<Integer>> fut = new ArrayList<>();
        for (final long off : offs) fut.add(px.submit(() -> probeCode(url, headers, off)));
        int ok = 0;
        try {
            for (Future<Integer> f : fut) {
                try {
                    int code = f.get(timeoutMs, TimeUnit.MILLISECONDS);
                    if (code == 206 || code == 200) ok++;
                } catch (Exception ignored) { }
            }
        } finally {
            px.shutdownNow();
        }
        return ok;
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
        return visitor(fresh, 5000);
    }

    private static String visitor(boolean fresh, int timeoutMs) {
        long now = System.currentTimeMillis();
        if (!fresh && !VISITOR.isEmpty() && now - VISITOR_AT < 20 * 60_000L) return VISITOR;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("https://www.youtube.com/sw.js_data").openConnection();
            c.setConnectTimeout(timeoutMs);
            c.setReadTimeout(timeoutMs);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept-Encoding", "identity");
            if (c.getResponseCode() == 200) {
                try (InputStream in = c.getInputStream()) {
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    byte[] buf = new byte[16384];
                    int n;
                    while ((n = in.read(buf)) > 0 && bo.size() < 250_000) bo.write(buf, 0, n);
                    Matcher m = Pattern.compile("\"(Cg[A-Za-z0-9_%=\\-]{10,})\"").matcher(new String(bo.toByteArray(), "UTF-8"));
                    if (m.find()) { VISITOR = m.group(1); VISITOR_AT = now; c.disconnect(); return VISITOR; }
                }
            }
            c.disconnect();
        } catch (Exception ignored) { }
        return fresh ? "" : VISITOR;
    }

    private static List<Object[]> askAllList(String[][] clients, String id, String visitorData, int maxWaitMs) {
        final java.util.concurrent.ExecutorService px = java.util.concurrent.Executors.newFixedThreadPool(clients.length);
        java.util.concurrent.ExecutorCompletionService<Object[]> cs = new java.util.concurrent.ExecutorCompletionService<>(px);
        final String vid = id, vd = visitorData == null ? "" : visitorData;
        for (int i = 0; i < clients.length; i++) {
            final int prio = i;
            final String[] c = clients[i];
            cs.submit(() -> askClient(c, vid, vd, prio, maxWaitMs + 1200));
        }
        List<Object[]> results = new ArrayList<>();
        long firstRichAt = 0;
        long t0 = System.currentTimeMillis();
        try {
            for (int done = 0; done < clients.length; done++) {
                long left = maxWaitMs - (System.currentTimeMillis() - t0);
                if (left <= 0) break;
                java.util.concurrent.Future<Object[]> fu = cs.poll(Math.max(50, left), java.util.concurrent.TimeUnit.MILLISECONDS);
                if (fu == null) break;
                Object[] res;
                try { res = fu.get(); } catch (Exception e) { continue; }
                if (res == null || (Integer) res[2] <= 0) continue;
                int sc = (Integer) res[2];
                int pr = (Integer) res[3];
                String key = res.length > 4 && res[4] != null ? String.valueOf(res[4]) : "";
                results.add(new Object[]{res[0], res[1], sc, key, pr});
                if (sc >= 3 && firstRichAt == 0) firstRichAt = System.currentTimeMillis();
                if (sc >= 3 && pr <= 2) break;
                if (firstRichAt > 0 && System.currentTimeMillis() - firstRichAt > 350) break;
            }
        } catch (InterruptedException ignored) { }
        px.shutdownNow();
        Collections.sort(results, (a, b) -> {
            int pa = (Integer) a[4], pb = (Integer) b[4];
            int sa = (Integer) a[2], sb = (Integer) b[2];
            boolean aGood = sa >= 3, bGood = sb >= 3;
            if (aGood != bGood) return aGood ? -1 : 1;
            int pc = Integer.compare(pa, pb);
            return pc != 0 ? pc : Integer.compare(sb, sa);
        });
        return results;
    }

    /** One question to the YouTube player service as one particular app. Returns {json, streamHeaders, score, priority, clientKey}. */
    private static Object[] askClient(String[] c, String id, String visitorData, int prio, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            JSONObject client = new JSONObject().put("clientName", c[0]).put("clientVersion", c[1]).put("hl", "en").put("gl", "US");
            if (!visitorData.isEmpty()) client.put("visitorData", visitorData);
            if (!c[4].isEmpty()) client.put("deviceMake", c[4]).put("deviceModel", c[5]);
            if (!c[0].startsWith("TV") && !c[0].startsWith("WEB")) client.put("osName", c[0].equals("IOS") ? "iOS" : "Android").put("osVersion", c[6]);
            if (!c[7].equals("0")) client.put("androidSdkVersion", Integer.parseInt(c[7]));
            JSONObject ctx = new JSONObject().put("client", client);
            if (c[0].contains("EMBEDDED")) ctx.put("thirdParty", new JSONObject().put("embedUrl", "https://www.youtube.com/watch?v=" + id));
            JSONObject body = new JSONObject().put("context", ctx).put("videoId", id).put("contentCheckOk", true).put("racyCheckOk", true);
            boolean webOrTv = c[0].contains("WEB") || c[0].startsWith("TV");
            String streamHdr = "User-Agent: " + c[3] + (webOrTv ? "\nOrigin: https://www.youtube.com" : "");
            conn = (HttpURLConnection) new URL("https://www.youtube.com/youtubei/v1/player?prettyPrint=false").openConnection();
            conn.setConnectTimeout(Math.max(4000, timeoutMs));
            conn.setReadTimeout(Math.max(5000, timeoutMs));
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("User-Agent", c[3]);
            conn.setRequestProperty("X-YouTube-Client-Name", c[2]);
            conn.setRequestProperty("X-YouTube-Client-Version", c[1]);
            if (webOrTv) conn.setRequestProperty("Origin", "https://www.youtube.com");
            if (!visitorData.isEmpty()) conn.setRequestProperty("X-Goog-Visitor-Id", visitorData);
            byte[] payload = body.toString().getBytes("UTF-8");
            try (OutputStream o = conn.getOutputStream()) { o.write(payload); }
            int code = conn.getResponseCode();
            if (code >= 400) return null;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            try (InputStream in = conn.getInputStream()) {
                byte[] buf = new byte[32768];
                int n;
                while ((n = in.read(buf)) > 0 && bo.size() < 4_000_000) bo.write(buf, 0, n);
            }
            JSONObject cand = new JSONObject(new String(bo.toByteArray(), "UTF-8"));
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
            return new Object[]{cand, streamHdr, hs.size(), prio, clientKey(c)};
        } catch (Exception e) {
            return null;
        } finally {
            if (conn != null) try { conn.disconnect(); } catch (Throwable ignored) { }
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
