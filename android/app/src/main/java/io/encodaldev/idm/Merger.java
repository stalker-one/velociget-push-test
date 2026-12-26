package io.encodaldev.idm;

import android.content.ContentResolver;
import android.content.Context;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.nio.ByteBuffer;

/** Puts a separate audio file into a video-only download (what ffmpeg does on the PC), using Android's own media tools. */
final class Merger {
    private Merger() { }

    static File audioFile(Context c, Item it) { return new File(c.getCacheDir(), "a" + it.id + ".bin"); }

    /** Fetches the sound track while the picture track downloads, so both finish together (several connections, so it never trails the picture). */
    private static final java.util.Map<Integer, long[]> AUD = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<Integer, Long> AUD_TOTAL = new java.util.concurrent.ConcurrentHashMap<>();

    static long savedAudioBytes(Item it, File to) {
        if (it == null || to == null || !to.exists()) return 0;
        long[] sp = AUD.get(it.id);
        Long tot = AUD_TOTAL.get(it.id);
        if (sp == null || tot == null || tot <= 0 || to.length() != tot) return 0;
        long seg = (tot + sp.length - 1) / sp.length;
        long sum = 0;
        for (int q = 0; q < sp.length; q++) sum += Math.max(0, sp[q] - q * seg);
        return Math.min(tot, sum);
    }

    static void fetchAudio(final Item it, File to) throws Exception {
        long total = -1;
        try {
            Item.LinkSnap s0 = it.linkSnap();
            HttpURLConnection pc = Segmented.open(s0.audioUrl, 0, 0, 8, s0.audioHeaders);
            int pcode = pc.getResponseCode();
            if (pcode == 403 && Segmented.googlevideo(s0.audioUrl) && it.page != null && !it.page.isEmpty()) {
                pc.disconnect();
                if (Segmented.refresh(it, 0, true, true, s0.audioUrl)) {
                    s0 = it.linkSnap();
                    pc = Segmented.open(s0.audioUrl, 0, 0, 8, s0.audioHeaders);
                    pcode = pc.getResponseCode();
                }
            }
            String cr0 = pc.getHeaderField("Content-Range");
            if (pcode == 206 && cr0 != null && cr0.contains("/")) total = Long.parseLong(cr0.substring(cr0.indexOf('/') + 1).trim());
            pc.disconnect();
        } catch (Exception ignored) { }
        if (total > 1_000_000) {
            final int parts = total > 8_000_000 ? 6 : 3;
            final long seg = (total + parts - 1) / parts;
            // positions are kept between pause and resume: the sound track goes on where it stopped
            long[] sp = AUD.get(it.id);
            if (sp == null || sp.length != parts || AUD_TOTAL.get(it.id) == null || AUD_TOTAL.get(it.id) != total || !to.exists() || to.length() != total) {
                sp = new long[parts];
                for (int q = 0; q < parts; q++) sp[q] = q * seg;
                AUD.put(it.id, sp);
                AUD_TOTAL.put(it.id, total);
            }
            final long[] savedPos = sp;
            final long[] stall0 = new long[sp.length], lastRef = new long[sp.length];
            long already = 0;
            for (int q = 0; q < parts; q++) already += Math.max(0, savedPos[q] - q * seg);
            it.auxDone = already;
            final java.io.RandomAccessFile raf = new java.io.RandomAccessFile(to, "rw");
            final Throwable[] fail = new Throwable[1];
            final java.util.concurrent.atomic.AtomicLong got = new java.util.concurrent.atomic.AtomicLong(already);
            try {
                if (raf.length() != total) raf.setLength(total);
                Thread[] ts = new Thread[parts];
                for (int i = 0; i < parts; i++) {
                    final long from = i * seg, end = Math.min(total - 1, (i + 1) * seg - 1);
                    final int pi = i;
                    ts[i] = new Thread(() -> {
                        long pos = savedPos[pi];
                        int attempts = 0;
                        long chunk = 2L * 1024 * 1024;
                        boolean triedQuery = false;
                        byte[] b = new byte[65536];
                        while (!it.stop && pos <= end && fail[0] == null) {
                            try {
                                Item.LinkSnap ls = it.linkSnap();
                                boolean yt = Segmented.googlevideo(ls.audioUrl);
                                long reqEnd = yt ? Math.min(end, pos + chunk - 1) : end;
                                HttpURLConnection c = Segmented.open(ls.audioUrl, pos, reqEnd, 8, ls.audioHeaders, triedQuery);
                                int code = c.getResponseCode();
                                boolean rangeOk = (code == 206) || (triedQuery && code == 200);
                                if (!rangeOk) {
                                    c.disconnect();
                                    if (code == 403 && yt) {
                                        if (chunk > 512L * 1024) { chunk = 512L * 1024; continue; }
                                        if (!triedQuery) { triedQuery = true; continue; }
                                        long nowMs = System.currentTimeMillis();
                                        if (stall0[pi] == 0) stall0[pi] = nowMs;
                                        if (nowMs - stall0[pi] < 120_000L) {
                                            if (nowMs - lastRef[pi] > 6_000L) {
                                                lastRef[pi] = nowMs;
                                                if (Segmented.refresh(it, pos, true, true, ls.audioUrl)) triedQuery = false;
                                            }
                                            for (int w = 0; w < 8 && !it.stop; w++) Thread.sleep(250);
                                            continue;
                                        }
                                    }
                                    throw new Exception("Audio server answered " + code);
                                }
                                stall0[pi] = 0;
                                long wantBytes = reqEnd >= pos ? (reqEnd - pos + 1) : Long.MAX_VALUE;
                                long readSoFar = 0;
                                long winT = System.nanoTime(), winB = 0;
                                try (InputStream in = c.getInputStream()) {
                                    while (!it.stop && readSoFar < wantBytes) {
                                        int ask = (int) Math.min(b.length, wantBytes - readSoFar);
                                        int n = in.read(b, 0, ask);
                                        if (n <= 0) break;
                                        synchronized (raf) { raf.seek(pos); raf.write(b, 0, n); }
                                        pos += n;
                                        readSoFar += n;
                                        savedPos[pi] = pos;
                                        it.auxDone = got.addAndGet(n);
                                        if (yt) {
                                            winB += n;
                                            long el = System.nanoTime() - winT;
                                            if (el >= 4_000_000_000L) {
                                                if (winB * 1_000_000_000L / el < 40_000) throw new java.io.IOException("slow audio connection");
                                                winT = System.nanoTime(); winB = 0;
                                            }
                                        }
                                    }
                                }
                                c.disconnect();
                            } catch (Exception e) {
                                if (++attempts > 5) { fail[0] = e; return; }
                                try { Thread.sleep(800L * attempts); } catch (InterruptedException ie) { return; }
                            }
                        }
                    });
                    ts[i].start();
                }
                for (Thread t : ts) t.join();
            } finally {
                raf.close();
            }
            if (fail[0] != null) throw new Exception(String.valueOf(fail[0].getMessage()));
            if (it.stop) throw new Exception("stopped");
            return;
        }
        final long chunk = 2L * 1024 * 1024;
        long pos = 0;
        total = -1;
        int refreshes = 0;
        try (FileOutputStream out = new FileOutputStream(to)) {
            while (!it.stop && (total < 0 || pos < total)) {
                Item.LinkSnap ls = it.linkSnap();
                HttpURLConnection c = Segmented.open(ls.audioUrl, pos, pos + chunk - 1, 8, ls.audioHeaders);
                int code = c.getResponseCode();
                if (code == 403 && refreshes < 3 && Segmented.googlevideo(ls.audioUrl)) {
                    c.disconnect();
                    refreshes++;
                    if (Segmented.refresh(it, pos, true, true, ls.audioUrl)) continue;
                }
                if (code != 206 && code != 200) throw new Exception("Audio server answered " + code);
                String cr = c.getHeaderField("Content-Range");
                if (cr != null && cr.contains("/")) {
                    try { total = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); } catch (Exception ignored) { }
                }
                try (InputStream in = c.getInputStream()) {
                    byte[] b = new byte[65536];
                    int n;
                    while (!it.stop && (n = in.read(b)) > 0) { out.write(b, 0, n); pos += n; it.auxDone = pos; }
                }
                c.disconnect();
                if (code == 200 || total < 0) break;
            }
        }
        if (it.stop) throw new Exception("stopped");
    }

    private static void fetch(Item it, String url, String headers, File to) throws Exception {
        final long chunk = 2L * 1024 * 1024;
        long pos = 0, total = -1;
        int refreshes = 0;
        try (FileOutputStream out = new FileOutputStream(to)) {
            while (total < 0 || pos < total) {
                Item.LinkSnap ls = it != null ? it.linkSnap() : null;
                String u = ls != null ? ls.audioUrl : url;
                String h = ls != null ? ls.audioHeaders : headers;
                HttpURLConnection c = Segmented.open(u, pos, pos + chunk - 1, 8, h);
                int code = c.getResponseCode();
                if (code == 403 && it != null && refreshes < 3 && Segmented.googlevideo(u)) {
                    c.disconnect();
                    refreshes++;
                    if (Segmented.refresh(it, pos, true, true, u)) continue;
                }
                if (code != 206 && code != 200) throw new Exception("Audio server answered " + code);
                String cr = c.getHeaderField("Content-Range");
                if (cr != null && cr.contains("/")) {
                    try { total = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); } catch (Exception ignored) { }
                }
                try (InputStream in = c.getInputStream()) {
                    byte[] b = new byte[65536];
                    int n;
                    while ((n = in.read(b)) > 0) { out.write(b, 0, n); pos += n; }
                }
                c.disconnect();
                if (code == 200 || total < 0) break; // no ranges: the whole file came at once
            }
        }
    }

    private static int track(MediaExtractor e, String prefix) {
        for (int i = 0; i < e.getTrackCount(); i++) {
            String m = e.getTrackFormat(i).getString(MediaFormat.KEY_MIME);
            if (m != null && m.startsWith(prefix)) return i;
        }
        return -1;
    }

    static void merge(Context ctx, Item it) throws Exception {
        File audio = new File(ctx.getCacheDir(), "a" + it.id + ".bin");
        File out = new File(ctx.getCacheDir(), "m" + it.id + ".bin");
        ContentResolver cr = ctx.getContentResolver();
        Uri uri = Uri.parse(it.uri);
        try {
            if (!(it.audioReady && audio.exists() && audio.length() > 0)) fetch(it, it.audioUrl, it.audioHeaders, audio);

            try (ParcelFileDescriptor vp = cr.openFileDescriptor(uri, "r")) {
                MediaExtractor ve = new MediaExtractor();
                MediaExtractor ae = new MediaExtractor();
                MediaMuxer mx = null;
                try {
                    ve.setDataSource(vp.getFileDescriptor());
                    ae.setDataSource(audio.getAbsolutePath());
                    int vt = track(ve, "video/"), at = track(ae, "audio/");
                    if (vt < 0 || at < 0) throw new Exception("no tracks");
                    ve.selectTrack(vt);
                    ae.selectTrack(at);
                    boolean webm = it.name.toLowerCase().endsWith(".webm");
                    mx = new MediaMuxer(out.getAbsolutePath(), webm ? MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM : MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
                    int mv = mx.addTrack(ve.getTrackFormat(vt));
                    int ma = mx.addTrack(ae.getTrackFormat(at));
                    mx.start();

                    ByteBuffer buf = ByteBuffer.allocate(2 * 1024 * 1024);
                    MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
                    long vt0 = ve.getSampleTime(), at0 = ae.getSampleTime();
                    while (vt0 >= 0 || at0 >= 0) {
                        boolean useV = at0 < 0 || (vt0 >= 0 && vt0 <= at0);
                        MediaExtractor ex = useV ? ve : ae;
                        buf.clear();
                        int n = ex.readSampleData(buf, 0);
                        if (n < 0) {
                            if (useV) vt0 = -1; else at0 = -1;
                            continue;
                        }
                        bi.offset = 0;
                        bi.size = n;
                        bi.presentationTimeUs = ex.getSampleTime();
                        bi.flags = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0 ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                        mx.writeSampleData(useV ? mv : ma, buf, bi);
                        ex.advance();
                        if (useV) vt0 = ex.getSampleTime(); else at0 = ex.getSampleTime();
                    }
                    mx.stop();
                } finally {
                    try { if (mx != null) mx.release(); } catch (Exception ignored) { }
                    ve.release();
                    ae.release();
                }
            }

            try (InputStream in = new FileInputStream(out); OutputStream os = cr.openOutputStream(uri, "wt")) {
                if (os == null) throw new Exception("cannot write");
                byte[] b = new byte[1 << 20];
                int n;
                while ((n = in.read(b)) > 0) os.write(b, 0, n);
            }
        } finally {
            AUD.remove(it.id);
            AUD_TOTAL.remove(it.id);
            audio.delete();
            out.delete();
        }
    }
}
