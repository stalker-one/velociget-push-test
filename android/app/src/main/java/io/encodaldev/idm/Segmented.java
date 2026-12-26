package io.encodaldev.idm;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;

import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Segmented HTTP download: Range requests on several connections, written into the Downloads folder, with pause and resume. */
final class Segmented {
    private static final String UA = "Mozilla/5.0 (Linux; Android 14) IDMByEncodal/0.1";

    /** Identity of a download: the video and quality for YouTube streams (their addresses change every time), the address otherwise. */
    static String dupKey(String url, String audio) {
        try {
            Uri u = Uri.parse(url == null ? "" : url);
            String h = u.getHost() == null ? "" : u.getHost();
            String id = u.getQueryParameter("id"), itag = u.getQueryParameter("itag");
            if (h.endsWith("googlevideo.com") && id != null && itag != null) {
                String a = "";
                if (audio != null && !audio.isEmpty()) { Uri au = Uri.parse(audio); a = "+" + au.getQueryParameter("itag"); }
                return "yt:" + id + ":" + itag + a;
            }
        } catch (Throwable ignored) { }
        return "u:" + (url == null ? "" : url);
    }

    static boolean googlevideo(String url) {
        try { String h = Uri.parse(url).getHost(); return h != null && h.endsWith("googlevideo.com"); } catch (Throwable e) { return false; }
    }

    private static String itag(String url) {
        Matcher m = Pattern.compile("[?&]itag=(\\d+)").matcher(url == null ? "" : url);
        return m.find() ? m.group(1) : "";
    }

    private static volatile Context APP;
    private static final java.util.Map<Integer, java.util.Set<String>> BAD_CLIENTS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Integer, String> CUR_CLIENT = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Integer, Boolean> USE_QUERY_RANGE = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Integer, java.util.concurrent.atomic.AtomicBoolean> REFRESHING = new java.util.concurrent.ConcurrentHashMap<>();

    static final class Fresh {
        final String url, headers, audioUrl, audioHeaders, client;
        final boolean hls;
        Fresh(String url, String headers, String audioUrl, String audioHeaders) {
            this(url, headers, audioUrl, audioHeaders, "", false);
        }
        Fresh(String url, String headers, String audioUrl, String audioHeaders, String client, boolean hls) {
            this.url = url;
            this.headers = headers;
            this.audioUrl = audioUrl;
            this.audioHeaders = audioHeaders;
            this.client = client == null ? "" : client;
            this.hls = hls;
        }
    }

    private static boolean checkOffset(String url, String headers, long verifyAt) {
        if (verifyAt < 0 || !googlevideo(url)) return true;
        if (!probeOne(url, headers, verifyAt)) return false;
        // On preview (verifyAt == 0), also verify past the ~1 MiB PO-token cliff so playback won't die right after opening.
        if (verifyAt == 0) {
            Matcher m = Pattern.compile("[?&]clen=(\\d+)").matcher(url == null ? "" : url);
            long clen = m.find() ? Long.parseLong(m.group(1)) : 0;
            if (clen > 2_500_000L && !probeOne(url, headers, Math.min(clen - 4096L, 2_000_000L))) return false;
        }
        return true;
    }

    private static boolean probeOne(String url, String headers, long at) {
        HttpURLConnection c = null;
        try {
            c = open(url, at, at + 1023, 4, headers);
            int code = c.getResponseCode();
            if (code == 206 || code == 200) {
                try (InputStream is = c.getInputStream()) { is.read(new byte[256]); }
                return true;
            }
            return false;
        } catch (Throwable ignored) {
            return false;
        } finally {
            if (c != null) try { c.disconnect(); } catch (Throwable ignored) { }
        }
    }

    private static Fresh pickMatch(Extractor.Info in, String vi, String ai, boolean allowHls) {
        if (in == null || in.fmts.isEmpty()) return null;
        Extractor.Fmt vf = null, af = null;
        for (Extractor.Fmt f : in.fmts) {
            if (f.url == null || f.url.isEmpty()) continue;
            if (f.hls && !allowHls) continue;
            if (googlevideo(f.url) && !vi.isEmpty() && itag(f.url).equals(vi) && vf == null) vf = f;
            if (!ai.isEmpty() && af == null) {
                if (f.audioUrl != null && !f.audioUrl.isEmpty() && itag(f.audioUrl).equals(ai)) {
                    af = new Extractor.Fmt();
                    af.url = f.audioUrl;
                    af.headers = f.audioHeaders;
                } else if (itag(f.url).equals(ai)) af = f;
            }
        }
        if (vf == null && allowHls) {
            // Prefer muxed single-file MP4 or HLS fallback when adaptive streams fail in preview
            for (Extractor.Fmt f : in.fmts) {
                if (f.url != null && f.video && f.audio && f.audioUrl.isEmpty() && !f.hls) { vf = f; break; }
            }
            if (vf == null) {
                for (Extractor.Fmt f : in.fmts) {
                    if (f.url != null && f.hls) { vf = f; break; }
                }
            }
        }
        if (vf == null) {
            for (Extractor.Fmt f : in.fmts) {
                if (f.url != null && googlevideo(f.url) && f.video && !f.hls) {
                    vf = f;
                    if (af == null && !ai.isEmpty() && f.audioUrl != null && !f.audioUrl.isEmpty()) {
                        af = new Extractor.Fmt();
                        af.url = f.audioUrl;
                        af.headers = f.audioHeaders;
                    }
                    break;
                }
            }
        }
        if (vf == null) {
            for (Extractor.Fmt f : in.fmts) {
                if (f.url != null && googlevideo(f.url) && !f.hls) { vf = f; break; }
            }
        }
        if (vf == null) return null;
        String na = vf.hls ? null : (af != null ? af.url : (vf.audioUrl != null && !vf.audioUrl.isEmpty() ? vf.audioUrl : null));
        String nah = af != null ? (af.headers == null ? "" : af.headers) : (vf.audioHeaders == null ? "" : vf.audioHeaders);
        String cl = vf.client != null && !vf.client.isEmpty() ? vf.client : (in.client == null ? "" : in.client);
        return new Fresh(vf.url, vf.headers == null ? "" : vf.headers, na, nah, cl, vf.hls);
    }

    private static String skipCsv(java.util.Set<String> skipClients) {
        if (skipClients == null || skipClients.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (String s : skipClients) {
            String n = s == null ? "" : s.replace("yt-dlp:", "").replace("page:", "");
            if (n.contains(":")) n = n.substring(0, n.indexOf(':'));
            if (n.equalsIgnoreCase("TVHTML5_SIMPLY_EMBEDDED_PLAYER")) n = "tv_simply";
            else if (n.equalsIgnoreCase("WEB_EMBEDDED_PLAYER")) n = "web_embedded";
            else n = n.toLowerCase(java.util.Locale.US);
            if (!n.isEmpty()) {
                if (sb.length() > 0) sb.append(',');
                sb.append(n);
            }
        }
        return sb.length() > 0 ? sb.toString() : null;
    }

    /** Resolve fresh links while rotating away from failed clients, verifying the failed byte offset, and falling back to yt-dlp. */
    static Fresh freshFor(Context ctx, String page, String vUrl, String aUrl, long verifyAt, java.util.Set<String> skipClients, boolean allowHls) {
        return freshFor(ctx, page, vUrl, aUrl, verifyAt, skipClients, allowHls, false);
    }

    static Fresh freshFor(Context ctx, String page, String vUrl, String aUrl, long verifyAt, java.util.Set<String> skipClients, boolean allowHls, boolean forAudio) {
        if (page == null || page.isEmpty()) return null;
        if (ctx != null) { APP = ctx.getApplicationContext(); PoToken.warm(APP); }
        String vi = itag(vUrl), ai = aUrl == null || aUrl.isEmpty() ? "" : itag(aUrl);
        String wantItag = forAudio && !ai.isEmpty() ? ai : vi;
        Fresh fallback = null;

        // 1. Built-in Extractor with PO-token minting, client rotation, and exact-itag byte-range verification.
        try {
            Extractor.Info in = Extractor.resolveYouTube(page, skipClients, verifyAt, wantItag);
            Fresh fr = pickMatch(in, vi, ai, allowHls);
            if (fr != null) {
                boolean vOk = forAudio || fr.hls || checkOffset(fr.url, fr.headers, verifyAt);
                boolean aOk = fr.hls || fr.audioUrl == null || fr.audioUrl.isEmpty() || checkOffset(fr.audioUrl, fr.audioHeaders, forAudio ? verifyAt : 0);
                if (vOk && aOk) return fr;
                fallback = fr;
            }
        } catch (Throwable ignored) { }

        // 2. Fallback to yt-dlp (Chaquopy) with client rotation (and optional HLS manifest on final retry).
        Context c = ctx != null ? ctx.getApplicationContext() : APP;
        if (c != null) {
            try {
                Extractor.Info pyIn = PyEngine.probe(c, page, skipCsv(skipClients), allowHls);
                Fresh fr = pickMatch(pyIn, vi, ai, allowHls);
                if (fr != null) {
                    boolean vOk = forAudio || fr.hls || checkOffset(fr.url, fr.headers, verifyAt);
                    boolean aOk = fr.hls || fr.audioUrl == null || fr.audioUrl.isEmpty() || checkOffset(fr.audioUrl, fr.audioHeaders, forAudio ? verifyAt : 0);
                    if (vOk && aOk) return fr;
                    if (fallback == null) fallback = fr;
                }
            } catch (Throwable ignored) { }
        }
        return fallback;
    }

    /**
     * Resolve fresh links (matching itag first, then closest matching video/audio stream) together with the winning client's headers.
     */
    static Fresh fresh(String page, String vUrl, String aUrl) {
        return freshFor(APP, page, vUrl, aUrl, -1, null, false, false);
    }

    static boolean refresh(Item it) {
        return refresh(it, -1, false, false, null);
    }

    static boolean refresh(Item it, long failedAt, boolean markBad) {
        return refresh(it, failedAt, markBad, false, null);
    }

    static boolean refresh(Item it, long failedAt, boolean markBad, boolean forAudio, String failedUrl) {
        Item.LinkSnap snap = it.linkSnap();
        if (it.page == null || it.page.isEmpty() || !googlevideo(snap.url)) return false;
        // Another worker already swapped in a different URL for this track: retry immediately with zero extra network call.
        if (failedUrl != null && !failedUrl.isEmpty()) {
            String curTrackUrl = forAudio ? snap.audioUrl : snap.url;
            if (!curTrackUrl.isEmpty() && !curTrackUrl.equals(failedUrl)) return true;
        }
        long now = System.currentTimeMillis();
        if (!markBad && now - it.refreshedAt < 10_000L) return true;
        if (markBad && now - it.refreshedAt < 2_000L) return false;
        java.util.concurrent.atomic.AtomicBoolean gate = REFRESHING.computeIfAbsent(it.id, k -> new java.util.concurrent.atomic.AtomicBoolean(false));
        if (!gate.compareAndSet(false, true)) return false; // another worker is already refreshing; don't freeze all workers
        try {
            snap = it.linkSnap();
            if (failedUrl != null && !failedUrl.isEmpty()) {
                String curTrackUrl = forAudio ? snap.audioUrl : snap.url;
                if (!curTrackUrl.isEmpty() && !curTrackUrl.equals(failedUrl)) return true;
            }
            java.util.Set<String> bad = BAD_CLIENTS.computeIfAbsent(it.id, k -> new java.util.LinkedHashSet<>());
            String curClient = CUR_CLIENT.get(it.id);
            if ((curClient == null || curClient.isEmpty()) && !snap.client.isEmpty()) {
                curClient = snap.client;
                CUR_CLIENT.put(it.id, curClient);
            }
            if (markBad && curClient != null && !curClient.isEmpty()) {
                bad.add(curClient);
                if (bad.size() >= 6) bad.clear(); // allow cycling once every client has been tried
            }
            Fresh fr = freshFor(APP, it.page, snap.url, snap.audioUrl, failedAt, bad, false, forAudio);
            if (fr == null) return false;
            synchronized (it.linkLock) {
                // Only overwrite the track that actually failed (or both on initial/global refresh), keeping URL and headers paired atomically.
                if (!forAudio) {
                    it.url = fr.url;
                    if (fr.headers != null && !fr.headers.isEmpty()) it.headers = fr.headers;
                    if (failedAt < 0 && fr.audioUrl != null && !it.audioUrl.isEmpty()) {
                        it.audioUrl = fr.audioUrl;
                        if (fr.audioHeaders != null && !fr.audioHeaders.isEmpty()) it.audioHeaders = fr.audioHeaders;
                    }
                } else {
                    if (fr.audioUrl != null && !fr.audioUrl.isEmpty()) {
                        it.audioUrl = fr.audioUrl;
                        if (fr.audioHeaders != null && !fr.audioHeaders.isEmpty()) it.audioHeaders = fr.audioHeaders;
                    }
                }
                if (fr.client != null && !fr.client.isEmpty()) {
                    it.client = fr.client;
                    CUR_CLIENT.put(it.id, fr.client);
                }
            }
            if (!forAudio) USE_QUERY_RANGE.remove(it.id);
            it.refreshedAt = System.currentTimeMillis();
            return true;
        } finally {
            gate.set(false);
        }
    }

    /** Fresh links (same itags) for a page's stream pair, for the preview player. Returns {video, audio} (either may be null) or null. */
    static String[] freshLinks(String page, String vUrl, String aUrl) {
        Fresh fr = fresh(page, vUrl, aUrl);
        return fr == null ? null : new String[]{fr.url, fr.audioUrl};
    }

    static String withRangeQuery(String url, long from, long to) {
        String p = "range=" + from + "-" + to;
        if (url.contains("range=")) return url.replaceAll("([?&])range=[^&]*", "$1" + p);
        return url + (url.contains("?") ? "&" : "?") + p;
    }

    static HttpURLConnection open(String url, long from, long to, int redirects, String headers) throws Exception {
        return open(url, from, to, redirects, headers, false);
    }

    static HttpURLConnection open(String url, long from, long to, int redirects, String headers, boolean queryRange) throws Exception {
        String reqUrl = (queryRange && from >= 0 && to >= from) ? withRangeQuery(url, from, to) : url;
        for (int i = 0; i <= redirects; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(reqUrl).openConnection();
            c.setInstanceFollowRedirects(false);
            boolean isYtHost = googlevideo(reqUrl);
            c.setConnectTimeout(isYtHost ? 10000 : 20000);
            c.setReadTimeout(isYtHost ? 12000 : 30000);
            c.setRequestProperty("User-Agent", Prefs.ua.isEmpty() ? UA : Prefs.ua);
            c.setRequestProperty("Accept-Encoding", "identity");
            if (headers != null) {
                for (String line : headers.split("\n")) {
                    int colon = line.indexOf(':');
                    if (colon > 0) c.setRequestProperty(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
                }
            }
            if (from >= 0 && !queryRange) c.setRequestProperty("Range", "bytes=" + from + "-" + (to >= 0 ? to : ""));
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                reqUrl = new URL(new URL(reqUrl), c.getHeaderField("Location")).toString();
                c.disconnect();
                continue;
            }
            return c;
        }
        throw new Exception("Too many redirects");
    }

    private static String nameFrom(HttpURLConnection c, String url) {
        String cd = c.getHeaderField("Content-Disposition");
        if (cd != null) {
            Matcher m = Pattern.compile("filename\\*=UTF-8''([^;]+)", Pattern.CASE_INSENSITIVE).matcher(cd);
            try {
                if (m.find()) return URLDecoder.decode(m.group(1), "UTF-8");
            } catch (Exception ignored) { }
            m = Pattern.compile("filename=\"?([^\";]+)\"?", Pattern.CASE_INSENSITIVE).matcher(cd);
            if (m.find()) return m.group(1);
        }
        try {
            String p = new URL(url).getPath();
            String last = p.substring(p.lastIndexOf('/') + 1);
            if (!last.isEmpty()) return URLDecoder.decode(last, "UTF-8");
        } catch (Exception ignored) { }
        return "download-" + System.currentTimeMillis();
    }

    static void drop(Context c, String uri) {
        if (uri == null || uri.isEmpty()) return;
        try {
            Uri u = Uri.parse(uri);
            if ("file".equals(u.getScheme())) new java.io.File(u.getPath()).delete();
            else c.getContentResolver().delete(u, null, null);
        } catch (Throwable ignored) { }
    }

    private static boolean isYt403(Throwable e) {
        String m = e == null ? "" : String.valueOf(e.getMessage());
        return m.contains("(403)") || m.contains(" 403") || m.contains("HTTP 403");
    }

    private static void ensureOutput(Context ctx, Item it, String name, String mime) throws Exception {
        if (it.uri != null && !it.uri.isEmpty()) return;
        String safeName = (name == null || name.isEmpty() ? "download-" + System.currentTimeMillis() + ".mp4" : name).replaceAll("[\\\\/:*?\"<>|]+", "_");
        String safeMime = (mime == null || mime.isEmpty()) ? "application/octet-stream" : mime;
        // YouTube Downloader with "save in Gallery" on saves into the phone's media folders instead of keeping the file private to the app
        if (it.priv && !(it.gallery && ctx.getResources().getBoolean(R.bool.is_youtube))) {
            java.io.File dir = ctx.getExternalFilesDir("YouTube");
            if (dir == null) dir = new java.io.File(ctx.getFilesDir(), "YouTube");
            dir.mkdirs();
            String base = safeName.replaceAll("\\.[A-Za-z0-9]{1,5}$", ""), ext = safeName.substring(base.length());
            java.io.File f = new java.io.File(dir, safeName);
            for (int k = 1; f.exists(); k++) f = new java.io.File(dir, base + " (" + k + ")" + ext);
            f.createNewFile();
            it.name = f.getName();
            it.mime = safeMime;
            it.uri = Uri.fromFile(f).toString();
        } else {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, safeName);
            v.put(MediaStore.Downloads.MIME_TYPE, safeMime);
            Object[] tg = Gallery.target(ctx, safeMime, it.gallery);
            v.put(MediaStore.Downloads.RELATIVE_PATH, (String) tg[1]);
            v.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri out = ctx.getContentResolver().insert((Uri) tg[0], v);
            if (out == null) throw new Exception("Cannot create the file in Downloads");
            it.name = safeName;
            it.mime = safeMime;
            it.uri = out.toString();
        }
    }

    /** Ask the server for size and Range support, create the file in Downloads and split it into segments. */
    private static void prepare(Context ctx, Item it) throws Exception {
        APP = ctx.getApplicationContext();
        PoToken.warm(APP);
        Item.LinkSnap s0 = it.linkSnap();
        if (!s0.client.isEmpty()) CUR_CLIENT.putIfAbsent(it.id, s0.client);
        boolean yt = googlevideo(s0.url);
        boolean qRange = false;
        HttpURLConnection probe = open(s0.url, 0, 0, 8, s0.headers, false);
        int code = probe.getResponseCode();
        if (code == 403 && yt) {
            probe.disconnect();
            probe = open(s0.url, 0, 0, 8, s0.headers, true);
            code = probe.getResponseCode();
            if (code == 206 || code == 200) {
                qRange = true;
                USE_QUERY_RANGE.put(it.id, true);
            }
        }
        if (code == 403 && yt && it.page != null && !it.page.isEmpty()) {
            for (int r = 0; r < 2 && code == 403; r++) {
                probe.disconnect();
                if (!refresh(it, 0, true, false, s0.url)) break;
                s0 = it.linkSnap();
                probe = open(s0.url, 0, 0, 8, s0.headers, false);
                code = probe.getResponseCode();
                if (code == 403) {
                    probe.disconnect();
                    probe = open(s0.url, 0, 0, 8, s0.headers, true);
                    code = probe.getResponseCode();
                    if (code == 206 || code == 200) {
                        qRange = true;
                        USE_QUERY_RANGE.put(it.id, true);
                    }
                }
            }
        }
        long total = -1;
        boolean ranges = false;
        if (code == 206) {
            String cr0 = probe.getHeaderField("Content-Range");
            if (cr0 != null && cr0.contains("/")) {
                try { total = Long.parseLong(cr0.substring(cr0.indexOf('/') + 1).trim()); ranges = total > 0; } catch (Exception ignored) { }
            }
        } else if (code == 200) {
            if (qRange && yt) {
                try {
                    String clParam = Uri.parse(it.url).getQueryParameter("clen");
                    if (clParam != null) { total = Long.parseLong(clParam.trim()); ranges = total > 0; }
                } catch (Exception ignored) { }
            }
            if (total <= 0) total = probe.getContentLengthLong();
        } else {
            probe.disconnect();
            if (code == 403 && yt) {
                java.util.Set<String> tried = BAD_CLIENTS.get(it.id);
                throw new Exception("YouTube refused the download (403) [tried=" + (tried == null ? "none" : tried) + ", po=" + PoToken.status() + "]");
            }
            throw new Exception(code == 403 ? "The site refused the download (403)" : code == 404 ? "File not found (404)" : "Server answered " + code);
        }
        String name = (it.name.isEmpty() ? nameFrom(probe, it.url) : it.name).replaceAll("[\\\\/:*?\"<>|]+", "_");
        String ct = probe.getContentType();
        String mime = ct == null ? "application/octet-stream" : ct.split(";")[0].trim();
        probe.disconnect();
        if (mime.startsWith("text/html")) throw new Exception("This link is a web page, not a file");

        int workers = (ranges && total > 1_000_000) ? Math.max(1, Math.min(64, it.connections)) : 1;
        if (yt) workers = Math.min(workers, 8);
        // many small pieces shared by the connections: when one connection is slow the others take over, so the end of the file does not wait for a straggler
        int n = workers > 1 ? (int) Math.max(workers, Math.min(256, total / (3L << 20))) : 1;
        it.resumable = ranges;
        it.name = name;
        it.mime = mime;
        it.total = total;
        it.connections = workers;
        it.auxDone = 0;
        it.auxTotal = 0;
        if (!it.audioUrl.isEmpty()) {
            try {
                HttpURLConnection ap = open(it.audioUrl, 0, 0, 8, it.audioHeaders, qRange);
                String ar = ap.getHeaderField("Content-Range");
                if (ar != null && ar.contains("/")) it.auxTotal = Long.parseLong(ar.substring(ar.indexOf('/') + 1).trim());
                ap.disconnect();
            } catch (Exception ignored) { }
            if (it.auxTotal > 0 && total > 0) it.total = total + it.auxTotal;
        }

        ensureOutput(ctx, it, name, mime);

        long[] s = new long[n], e = new long[n];
        long seg = ranges ? (total + n - 1) / n : 0;
        for (int i = 0; i < n; i++) {
            s[i] = ranges ? i * seg : 0;
            e[i] = ranges ? Math.min(total - 1, (i + 1) * seg - 1) : Long.MAX_VALUE;
        }
        AtomicLongArray pos = new AtomicLongArray(n);
        for (int i = 0; i < n; i++) pos.set(i, s[i]);
        it.segStart = s;
        it.segEnd = e;
        it.segPos = pos;
        it.singleDone = 0;
    }

    /** Fallback to yt-dlp's own chunked downloader when direct HTTP stays 403 across player clients (matching Windows behavior). */
    private static void runYtdlpFallback(Context ctx, Item it) throws Exception {
        if (it.page == null || it.page.isEmpty()) throw new Exception("YouTube refused the download (403)");
        it.phase = "Using backup downloader…";
        it.stop = false;
        ensureOutput(ctx, it, it.name, it.mime.isEmpty() ? "video/mp4" : it.mime);
        final java.io.File vf = new java.io.File(ctx.getCacheDir(), "yv" + it.id + ".bin");
        final java.io.File af = Merger.audioFile(ctx, it);
        final long startAux = Math.max(0, it.auxDone);
        final long startVideoFloor = Math.max(0, it.done() - startAux);
        // Switch Item.done() to singleDone + auxDone so progress never jumps backward while yt-dlp fetches
        it.resumable = false;
        it.segStart = new long[]{0};
        it.segEnd = new long[]{Long.MAX_VALUE};
        it.segPos = new AtomicLongArray(new long[]{0});
        it.singleDone = startVideoFloor;
        try {
            final long knownAuxTotal = Math.max(0, it.auxTotal);
            final String skip = skipCsv(BAD_CLIENTS.get(it.id));
            PyEngine.ProgressCb vcb = (dl, tot) -> {
                if (it.stop || it.cancel) return false;
                if (dl > it.singleDone) {
                    it.singleDone = dl;
                    it.phase = "Using backup downloader…";
                } else if (dl > 0 && dl < startVideoFloor) {
                    it.phase = "Backup downloader catching up (" + MainActivity.sizeText(dl) + " / " + MainActivity.sizeText(startVideoFloor) + ")…";
                }
                if (tot > 0 && it.total < tot + knownAuxTotal) it.total = tot + knownAuxTotal;
                return true;
            };
            Item.LinkSnap sNow = it.linkSnap();
            String vPath = PyEngine.downloadStream(ctx, it.page, vf.getAbsolutePath(), itag(sNow.url), false, skip, vcb);
            if (vPath == null || !vf.exists() || vf.length() == 0) throw new Exception("Backup downloader returned an empty video file");
            if (it.stop || it.cancel) throw new Exception("stopped");

            if (!sNow.audioUrl.isEmpty() && !(it.audioReady && af.exists() && af.length() > 0)) {
                it.phase = "Downloading audio…";
                PyEngine.ProgressCb acb = (dl, tot) -> {
                    if (it.stop || it.cancel) return false;
                    if (dl > it.auxDone) it.auxDone = dl;
                    if (tot > 0) it.auxTotal = tot;
                    return true;
                };
                String aPath = PyEngine.downloadStream(ctx, it.page, af.getAbsolutePath(), itag(sNow.audioUrl), true, skip, acb);
                if (aPath != null && af.exists() && af.length() > 0) it.audioReady = true;
            }
            if (it.stop || it.cancel) throw new Exception("stopped");

            ContentResolver cr = ctx.getContentResolver();
            Uri uri = Uri.parse(it.uri);
            try (InputStream in = new java.io.FileInputStream(vf); java.io.OutputStream os = cr.openOutputStream(uri, "wt")) {
                if (os == null) throw new Exception("Cannot open the file for writing");
                byte[] b = new byte[1 << 20];
                int r;
                while ((r = in.read(b)) > 0) os.write(b, 0, r);
            }
            if (!it.audioUrl.isEmpty() && it.audioReady && af.exists() && af.length() > 0) {
                it.phase = "Finishing…";
                try {
                    Merger.merge(ctx, it);
                    it.audioUrl = "";
                    it.error = "";
                } catch (Throwable e) {
                    it.error = "Saved without sound (could not merge the audio track)";
                } finally {
                    it.phase = "";
                }
            }
            if (!"file".equals(uri.getScheme())) {
                ContentValues done = new ContentValues();
                done.put(MediaStore.Downloads.IS_PENDING, 0);
                cr.update(uri, done, null, null);
                if (!Gallery.on(ctx)) Gallery.apply(ctx);
            }
            try (ParcelFileDescriptor sp = cr.openFileDescriptor(uri, "r")) { if (sp != null && sp.getStatSize() > 0) it.total = sp.getStatSize(); } catch (Throwable ignored) { }
            it.auxDone = 0;
            it.error = "";
            it.state = Item.DONE;
            it.finishedAt = System.currentTimeMillis();
        } finally {
            vf.delete();
        }
    }

    static void run(Context ctx, Item it) {
        APP = ctx.getApplicationContext();
        PoToken.warm(APP);
        ContentResolver cr = ctx.getContentResolver();
        it.stop = false;
        it.cancel = false;
        it.error = "";
        it.state = Item.DOWNLOADING;
        try {
            if (it.segStart == null || it.uri.isEmpty()) {
                try {
                    prepare(ctx, it);
                } catch (Throwable pe) {
                    if (!it.cancel && !it.stop && googlevideo(it.url) && isYt403(pe) && it.page != null && !it.page.isEmpty()) {
                        runYtdlpFallback(ctx, it);
                        return;
                    }
                    throw pe;
                }
            } else if (googlevideo(it.url)) {
                refresh(it);   // a download that was paused or interrupted: start with fresh links, then go on from the same place
            }
            if (!it.resumable) {
                // a server without ranges can only start over
                for (int i = 0; i < it.segPos.length(); i++) it.segPos.set(i, it.segStart[i]);
                it.singleDone = 0;
            }
            final Uri uri = Uri.parse(it.uri);
            final ParcelFileDescriptor pfd = cr.openFileDescriptor(uri, "rw");
            if (pfd == null) throw new Exception("Cannot open the file for writing");
            final FileChannel ch = new FileOutputStream(pfd.getFileDescriptor()).getChannel();
            if (!it.resumable) ch.truncate(0);

            final int n = it.segStart.length;
            final Throwable[] failure = new Throwable[1];
            final java.io.File audioFile = Merger.audioFile(ctx, it);
            final Throwable[] audioFail = new Throwable[1];
            Thread audioT = null;
            it.auxDone = Merger.savedAudioBytes(it, audioFile);
            it.audioReady = false;
            if (!it.audioUrl.isEmpty()) {
                audioT = new Thread(() -> {
                    try { Merger.fetchAudio(it, audioFile); it.audioReady = true; } catch (Throwable e) { audioFail[0] = e; }
                });
                audioT.start();
            }
            final int workers = Math.max(1, Math.min(n, it.connections));
            final java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger(0);
            final java.util.concurrent.atomic.AtomicBoolean globalStall = new java.util.concurrent.atomic.AtomicBoolean(false);
            final java.util.concurrent.atomic.AtomicBoolean watchDone = new java.util.concurrent.atomic.AtomicBoolean(false);
            final boolean isYtDl = googlevideo(it.url) && it.page != null && !it.page.isEmpty();
            Thread stallWatch = null;
            if (isYtDl) {
                if (!it.client.isEmpty()) CUR_CLIENT.putIfAbsent(it.id, it.client);
                stallWatch = new Thread(() -> {
                    long lastBytes = it.done();
                    long lastMove = System.currentTimeMillis();
                    int refreshStep = 0;
                    while (!watchDone.get() && !it.stop && !it.cancel) {
                        try { Thread.sleep(2000); } catch (InterruptedException ie) { return; }
                        if (watchDone.get() || it.stop || it.cancel) return;
                        long curBytes = it.done();
                        long nowMs = System.currentTimeMillis();
                        if (curBytes > lastBytes) {
                            lastBytes = curBytes;
                            lastMove = nowMs;
                            refreshStep = 0;
                            if ("Reconnecting…".equals(it.phase) || "Refreshing link…".equals(it.phase)) it.phase = "";
                            continue;
                        }
                        java.util.concurrent.atomic.AtomicBoolean gate = REFRESHING.get(it.id);
                        boolean refreshing = gate != null && gate.get();
                        long idle = nowMs - lastMove;
                        if (idle >= 10_000L && refreshStep == 0 && !refreshing) {
                            refreshStep = 1;
                            it.phase = "Refreshing link…";
                            final String failUrl = it.linkSnap().url;
                            new Thread(() -> refresh(it, -1, true, false, failUrl)).start();
                        } else if (idle >= 22_000L && refreshStep == 1 && !refreshing) {
                            refreshStep = 2;
                            it.phase = "Switching client…";
                            final String failUrl = it.linkSnap().url;
                            new Thread(() -> refresh(it, -1, true, false, failUrl)).start();
                        } else if (idle >= 38_000L && !refreshing) {
                            globalStall.set(true);
                            it.phase = "Switching to backup downloader…";
                            it.stop = true;
                            return;
                        }
                    }
                });
                stallWatch.setDaemon(true);
                stallWatch.start();
            }
            Thread[] ts = new Thread[workers];
            for (int i = 0; i < workers; i++) {
                ts[i] = new Thread(() -> {
                    try {
                        int idx;
                        while (!it.stop && (idx = next.getAndIncrement()) < n) pull(it, ch, idx, workers);
                    } catch (Throwable e) {
                        if (failure[0] == null) failure[0] = e;
                        it.stop = true;
                    }
                });
                ts[i].start();
            }
            for (Thread t : ts) t.join();
            watchDone.set(true);
            if (stallWatch != null) stallWatch.interrupt();
            if (audioT != null) audioT.join(12_000);
            ch.close();
            pfd.close();

            if (it.cancel) {
                drop(ctx, it.uri);
                it.state = Item.CANCELED;
            } else if ((globalStall.get() || (failure[0] != null && isYt403(failure[0]))) && !it.cancel && isYtDl) {
                runYtdlpFallback(ctx, it);
            } else if (failure[0] != null) {
                it.error = String.valueOf(failure[0].getMessage());
                it.state = Item.ERROR;
            } else if (it.stop) {
                it.state = Item.PAUSED;
            } else {
                if (!it.audioUrl.isEmpty()) {
                    it.phase = "Finishing…";
                    try {
                        Merger.merge(ctx, it);
                        it.audioUrl = "";
                        it.error = "";
                    } catch (Throwable e) {
                        it.error = "Saved without sound (could not merge the audio track)";
                    } finally {
                        it.phase = "";
                    }
                }
                if (!"file".equals(uri.getScheme())) {
                    ContentValues done = new ContentValues();
                    done.put(MediaStore.Downloads.IS_PENDING, 0);
                    cr.update(uri, done, null, null);
                    if (!Gallery.on(ctx)) Gallery.apply(ctx);
                }
                try (ParcelFileDescriptor sp = cr.openFileDescriptor(uri, "r")) { if (sp != null && sp.getStatSize() > 0) it.total = sp.getStatSize(); } catch (Throwable ignored) { }
                it.auxDone = 0;
                it.state = Item.DONE;
                it.finishedAt = System.currentTimeMillis();
            }
        } catch (Throwable e) {
            if (it.cancel) {
                drop(ctx, it.uri);
                it.state = Item.CANCELED;
            } else if (it.stop && "stopped".equals(e.getMessage())) {
                it.state = Item.PAUSED;
            } else {
                it.error = String.valueOf(e.getMessage());
                it.state = Item.ERROR;
            }
        } finally {
            it.phase = "";
            BAD_CLIENTS.remove(it.id);
            CUR_CLIENT.remove(it.id);
            USE_QUERY_RANGE.remove(it.id);
            REFRESHING.remove(it.id);
        }
    }

    private static void pull(Item it, FileChannel ch, int idx, int workers) throws Exception {
        final boolean ranged = it.resumable;
        long pos = it.segPos.get(idx);
        final long end = it.segEnd[idx];
        int attempts = 0;
        final byte[] buf = new byte[64 * 1024];
        final int segs = Math.max(1, workers);
        long chunk = 2L * 1024 * 1024; // small bounded requests avoid GVS 403 thresholds on large streams
        boolean triedSmall = false, triedQuery = false;
        long stallSince = 0, lastRef = 0;
        while (!it.stop && (!ranged || pos <= end)) {
            final long startPos = pos;
            final Item.LinkSnap ls = it.linkSnap();
            final boolean yt = googlevideo(ls.url);
            final long reqEnd = ranged ? (yt ? Math.min(end, pos + chunk - 1) : end) : -1;
            final boolean useQuery = yt && Boolean.TRUE.equals(USE_QUERY_RANGE.get(it.id));
            try {
                HttpURLConnection c = open(ls.url, ranged ? pos : -1, reqEnd, 8, ls.headers, useQuery);
                int code = c.getResponseCode();
                // YouTube returns HTTP 200 OK (not 206) when byte ranges are passed via the &range= query parameter.
                boolean rangeOk = (code == 206) || (useQuery && code == 200);
                if (ranged && !rangeOk) {
                    c.disconnect();
                    if (code == 403 && yt) {
                        if (!triedSmall && chunk > 512L * 1024) {
                            triedSmall = true;
                            chunk = 512L * 1024;
                            continue;
                        }
                        if (!triedQuery && !Boolean.TRUE.equals(USE_QUERY_RANGE.get(it.id))) {
                            triedQuery = true;
                            USE_QUERY_RANGE.put(it.id, true);
                            continue;
                        }
                        // Rotate client / mint PO token promptly (a link from a gated client won't recover by waiting).
                        long nowMs = System.currentTimeMillis();
                        if (stallSince == 0) stallSince = nowMs;
                        if (nowMs - stallSince < 120_000L) {
                            it.phase = "Refreshing link…";
                            if (nowMs - lastRef > 5_000L) {
                                lastRef = nowMs;
                                if (refresh(it, pos, true, false, ls.url)) {
                                    triedQuery = false;
                                }
                            }
                            for (int w = 0; w < 6 && !it.stop; w++) Thread.sleep(250);
                            continue;
                        }
                        java.util.Set<String> tried = BAD_CLIENTS.get(it.id);
                        throw new Exception("YouTube refused the download (403) at " + (pos >> 20) + " of " + (it.total > 0 ? (it.total >> 20) + " MB" : "?") + " [tried=" + (tried == null ? "none" : tried) + ", po=" + PoToken.status() + "]");
                    }
                    throw new Exception("YouTube refused the download (" + code + ") at " + (pos >> 20) + " of " + (it.total > 0 ? (it.total >> 20) + " MB" : "?"));
                }
                if (code != 200 && code != 206) { c.disconnect(); throw new Exception("Server answered " + code); }
                long wantBytes = (ranged && reqEnd >= pos) ? (reqEnd - pos + 1) : Long.MAX_VALUE;
                if (ranged && useQuery && code == 200 && pos > 0) {
                    long cl = c.getContentLengthLong();
                    if (cl > wantBytes * 2) {
                        c.disconnect();
                        USE_QUERY_RANGE.remove(it.id);
                        throw new Exception("Server ignored range request");
                    }
                }
                long before = pos;
                final long t0 = System.nanoTime();
                long sent = 0;
                long winT = System.nanoTime(), winB = 0;
                try (InputStream in = c.getInputStream()) {
                    int r;
                    while (!it.stop && sent < wantBytes) {
                        int ask = (int) Math.min(buf.length, wantBytes - sent);
                        r = in.read(buf, 0, ask);
                        if (r <= 0) break;
                        ch.write(ByteBuffer.wrap(buf, 0, r), pos);
                        pos += r;
                        it.segPos.set(idx, pos);
                        if (!ranged) it.singleDone = pos;
                        sent += r;
                        if (yt) { // YouTube sometimes slows one connection to a crawl: drop it quickly and reopen a fresh socket
                            winB += r;
                            long el = System.nanoTime() - winT;
                            if (el >= 4_000_000_000L) {
                                if (winB * 1_000_000_000L / el < 60_000) throw new java.io.IOException("slow connection");
                                winT = System.nanoTime(); winB = 0;
                            }
                        }
                        long cap = Prefs.limitBps / segs;
                        if (cap > 0) {
                            long aheadMs = (sent * 1000L / cap) - (System.nanoTime() - t0) / 1000000L;
                            if (aheadMs > 2) Thread.sleep(aheadMs);
                        }
                    }
                }
                c.disconnect();
                if (pos > before) {
                    attempts = 0;
                    stallSince = 0;
                    if ("Waiting for YouTube…".equals(it.phase) || "Refreshing link…".equals(it.phase) || "Reconnecting…".equals(it.phase)) it.phase = "";
                }
                if (it.stop) return;
                if (!ranged) return;        // the whole file arrived
                if (pos > end) return;
                if (reqEnd < end && pos > reqEnd) continue; // sub-chunk finished cleanly, fetch next chunk
                throw new Exception("Connection ended early");
            } catch (Exception e) {
                if (it.stop) return;
                if (pos > startPos) attempts = 0;
                if (++attempts > 6) throw e;
                if (googlevideo(ls.url) && attempts >= 2) {
                    it.phase = "Reconnecting…";
                    if (attempts == 3) refresh(it, pos, true, false, ls.url);
                }
                if (!ranged) { pos = 0; it.segPos.set(idx, 0); it.singleDone = 0; ch.truncate(0); }
                Thread.sleep(700L * attempts);
            }
        }
    }
}
