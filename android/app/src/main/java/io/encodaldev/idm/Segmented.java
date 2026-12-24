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

    static final class Fresh {
        final String url, headers, audioUrl, audioHeaders;
        Fresh(String url, String headers, String audioUrl, String audioHeaders) {
            this.url = url;
            this.headers = headers;
            this.audioUrl = audioUrl;
            this.audioHeaders = audioHeaders;
        }
    }

    /**
     * Resolve fresh links (matching itag first, then closest matching video/audio stream) together with the winning client's headers.
     */
    static Fresh fresh(String page, String vUrl, String aUrl) {
        if (page == null || page.isEmpty()) return null;
        try {
            Extractor.Info in = Extractor.resolve(page);
            if (in == null || in.fmts.isEmpty()) return null;
            String vi = itag(vUrl), ai = aUrl == null || aUrl.isEmpty() ? "" : itag(aUrl);
            Extractor.Fmt vf = null, af = null;
            for (Extractor.Fmt f : in.fmts) {
                if (f.url != null && googlevideo(f.url) && !vi.isEmpty() && itag(f.url).equals(vi) && vf == null) vf = f;
                if (!ai.isEmpty() && af == null) {
                    if (f.audioUrl != null && !f.audioUrl.isEmpty() && itag(f.audioUrl).equals(ai)) {
                        af = new Extractor.Fmt();
                        af.url = f.audioUrl;
                        af.headers = f.audioHeaders;
                    } else if (f.url != null && itag(f.url).equals(ai)) af = f;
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
            String na = af != null ? af.url : (vf.audioUrl != null && !vf.audioUrl.isEmpty() ? vf.audioUrl : null);
            String nah = af != null ? (af.headers == null ? "" : af.headers) : (vf.audioHeaders == null ? "" : vf.audioHeaders);
            return new Fresh(vf.url, vf.headers == null ? "" : vf.headers, na, nah);
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * YouTube's file links stop working after a while (and after a pause or when the client requires a PO token).
     * Ask for fresh links and headers and swap them in so the download continues from where it stopped.
     */
    static boolean refresh(Item it) {
        if (it.page == null || it.page.isEmpty() || !googlevideo(it.url)) return false;
        synchronized (it) {
            if (System.currentTimeMillis() - it.refreshedAt < 15_000L) return true;   // another connection has just done it
            Fresh fr = fresh(it.page, it.url, it.audioUrl);
            if (fr == null) return false;
            it.url = fr.url;
            if (fr.headers != null && !fr.headers.isEmpty()) it.headers = fr.headers;
            if (fr.audioUrl != null && !it.audioUrl.isEmpty()) {
                it.audioUrl = fr.audioUrl;
                if (fr.audioHeaders != null && !fr.audioHeaders.isEmpty()) it.audioHeaders = fr.audioHeaders;
            }
            it.refreshedAt = System.currentTimeMillis();
            return true;
        }
    }

    /** Fresh links (same itags) for a page's stream pair, for the preview player. Returns {video, audio} (either may be null) or null. */
    static String[] freshLinks(String page, String vUrl, String aUrl) {
        Fresh fr = fresh(page, vUrl, aUrl);
        return fr == null ? null : new String[]{fr.url, fr.audioUrl};
    }

    static HttpURLConnection open(String url, long from, long to, int redirects, String headers) throws Exception {
        for (int i = 0; i <= redirects; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(20000);
            c.setReadTimeout(30000);
            c.setRequestProperty("User-Agent", Prefs.ua.isEmpty() ? UA : Prefs.ua);
            c.setRequestProperty("Accept-Encoding", "identity");
            if (headers != null) {
                for (String line : headers.split("\n")) {
                    int colon = line.indexOf(':');
                    if (colon > 0) c.setRequestProperty(line.substring(0, colon).trim(), line.substring(colon + 1).trim());
                }
            }
            if (from >= 0) c.setRequestProperty("Range", "bytes=" + from + "-" + (to >= 0 ? to : ""));
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                url = new URL(new URL(url), c.getHeaderField("Location")).toString();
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

    /** Ask the server for size and Range support, create the file in Downloads and split it into segments. */
    private static void prepare(Context ctx, Item it) throws Exception {
        HttpURLConnection probe = open(it.url, 0, 0, 8, it.headers);
        int code = probe.getResponseCode();
        if (code == 403 && googlevideo(it.url) && it.page != null && !it.page.isEmpty()) {
            probe.disconnect();
            if (refresh(it)) {
                probe = open(it.url, 0, 0, 8, it.headers);
                code = probe.getResponseCode();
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
            total = probe.getContentLengthLong();
        } else {
            probe.disconnect();
            throw new Exception(code == 403 ? "The site refused the download (403)" : code == 404 ? "File not found (404)" : "Server answered " + code);
        }
        String name = (it.name.isEmpty() ? nameFrom(probe, it.url) : it.name).replaceAll("[\\\\/:*?\"<>|]+", "_");
        String ct = probe.getContentType();
        String mime = ct == null ? "application/octet-stream" : ct.split(";")[0].trim();
        probe.disconnect();
        if (mime.startsWith("text/html")) throw new Exception("This link is a web page, not a file");

        int workers = (ranges && total > 1_000_000) ? Math.max(1, Math.min(32, it.connections)) : 1;
        if (googlevideo(it.url)) workers = Math.min(workers, 3); // YouTube answers 403 when many connections pull one stream
        // many small pieces shared by the connections: when one connection is slow the others take over, so the end of the file does not wait for a straggler
        int n = workers > 1 ? (int) Math.max(workers, Math.min(64, total / (3L << 20))) : 1;
        it.resumable = ranges;
        it.name = name;
        it.mime = mime;
        it.total = total;
        it.connections = workers;
        it.auxDone = 0;
        it.auxTotal = 0;
        if (!it.audioUrl.isEmpty()) {
            try {
                HttpURLConnection ap = open(it.audioUrl, 0, 0, 8, it.audioHeaders);
                String ar = ap.getHeaderField("Content-Range");
                if (ar != null && ar.contains("/")) it.auxTotal = Long.parseLong(ar.substring(ar.indexOf('/') + 1).trim());
                ap.disconnect();
            } catch (Exception ignored) { }
            if (it.auxTotal > 0 && total > 0) it.total = total + it.auxTotal;
        }

        // YouTube Downloader with "save in Gallery" on saves into the phone's media folders instead of keeping the file private to the app
        if (it.priv && !(it.gallery && ctx.getResources().getBoolean(R.bool.is_youtube))) {
            java.io.File dir = ctx.getExternalFilesDir("YouTube");
            if (dir == null) dir = new java.io.File(ctx.getFilesDir(), "YouTube");
            dir.mkdirs();
            String base = name.replaceAll("\\.[A-Za-z0-9]{1,5}$", ""), ext = name.substring(base.length());
            java.io.File f = new java.io.File(dir, name);
            for (int k = 1; f.exists(); k++) f = new java.io.File(dir, base + " (" + k + ")" + ext);
            f.createNewFile();
            it.name = f.getName();
            it.uri = Uri.fromFile(f).toString();
        } else {
            ContentValues v = new ContentValues();
            v.put(MediaStore.Downloads.DISPLAY_NAME, name);
            v.put(MediaStore.Downloads.MIME_TYPE, mime);
            Object[] tg = Gallery.target(ctx, mime, it.gallery);
            v.put(MediaStore.Downloads.RELATIVE_PATH, (String) tg[1]);
            v.put(MediaStore.Downloads.IS_PENDING, 1);
            Uri out = ctx.getContentResolver().insert((Uri) tg[0], v);
            if (out == null) throw new Exception("Cannot create the file in Downloads");
            it.uri = out.toString();
        }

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

    static void run(Context ctx, Item it) {
        ContentResolver cr = ctx.getContentResolver();
        it.stop = false;
        it.cancel = false;
        it.error = "";
        it.state = Item.DOWNLOADING;
        try {
            if (it.segStart == null || it.uri.isEmpty()) prepare(ctx, it);
            else if (googlevideo(it.url)) refresh(it);   // a download that was paused or interrupted: start with fresh links, then go on from the same place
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
            if (audioT != null) audioT.join();
            ch.close();
            pfd.close();

            if (it.cancel) {
                drop(ctx, it.uri);
                it.state = Item.CANCELED;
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
            } else {
                it.error = String.valueOf(e.getMessage());
                it.state = Item.ERROR;
            }
        } finally {
            it.phase = "";
        }
    }

    private static void pull(Item it, FileChannel ch, int idx, int workers) throws Exception {
        final boolean ranged = it.resumable;
        long pos = it.segPos.get(idx);
        final long end = it.segEnd[idx];
        int attempts = 0;
        final byte[] buf = new byte[64 * 1024];
        final int segs = Math.max(1, workers);
        long stallSince = 0, lastRef = 0;
        while (!it.stop && (!ranged || pos <= end)) {
            final long startPos = pos;
            try {
                HttpURLConnection c = open(it.url, ranged ? pos : -1, ranged ? end : -1, 8, it.headers);
                int code = c.getResponseCode();
                if (ranged && code != 206) {
                    c.disconnect();
                    if (code == 403 && googlevideo(it.url)) {
                        // Refresh promptly on 403 (a link from a PO-token-gated client won't recover by waiting).
                        long nowMs = System.currentTimeMillis();
                        if (stallSince == 0) stallSince = nowMs;
                        if (nowMs - stallSince < 90_000L) {
                            it.phase = "Refreshing link…";
                            if (nowMs - lastRef > 15_000L) {
                                lastRef = nowMs;
                                refresh(it);
                            }
                            for (int w = 0; w < 8 && !it.stop; w++) Thread.sleep(250);
                            continue;
                        }
                    }
                    throw new Exception("YouTube refused the download (" + code + ") at " + (pos >> 20) + " of " + (it.total > 0 ? (it.total >> 20) + " MB" : "?"));
                }
                if (code != 200 && code != 206) throw new Exception("Server answered " + code);
                stallSince = 0;
                if ("Waiting for YouTube…".equals(it.phase) || "Refreshing link…".equals(it.phase)) it.phase = "";
                long before = pos;
                final long t0 = System.nanoTime();
                long sent = 0;
                final boolean yt = googlevideo(it.url);
                long winT = System.nanoTime(), winB = 0;
                try (InputStream in = c.getInputStream()) {
                    int r;
                    while (!it.stop && (r = in.read(buf)) > 0) {
                        ch.write(ByteBuffer.wrap(buf, 0, r), pos);
                        pos += r;
                        it.segPos.set(idx, pos);
                        if (!ranged) it.singleDone = pos;
                        sent += r;
                        if (yt) { // YouTube sometimes slows one connection to a crawl: drop it and ask again, a fresh connection is fast
                            winB += r;
                            long el = System.nanoTime() - winT;
                            if (el >= 6_000_000_000L) {
                                if (winB * 1_000_000_000L / el < 25_000) throw new java.io.IOException("slow connection");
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
                if (pos > before) attempts = 0;
                if (it.stop) return;
                if (!ranged) return;        // the whole file arrived
                if (pos > end) return;
                throw new Exception("Connection ended early");
            } catch (Exception e) {
                if (it.stop) return;
                if (pos > startPos) attempts = 0;
                if (++attempts > 6) throw e;
                if (!ranged) { pos = 0; it.segPos.set(idx, 0); it.singleDone = 0; ch.truncate(0); }
                Thread.sleep(1200L * attempts);
            }
        }
    }
}
