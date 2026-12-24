package io.encodaldev.idm;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMuxer;

import java.io.File;
import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Locale;

/** Turns a joined HLS stream (TS or fragmented MP4) into a normal MP4, without re-encoding. */
final class Remux {
    private Remux() { }

    /** Running state of one track while copying. */
    private static final class T {
        boolean has, video, hevc;
        long lastIn, maxOut, off, dur;
        int samples, keys, jumps;
        String mime = "";
    }

    static boolean toMp4(File in, File out) { return toMp4(in, out, null); }

    /**
     * Copies every sample into an MP4 whose clock is clean: it starts at 0, never jumps (ad breaks and segment joins
     * restart the clock in many streams) and marks every key frame, so a player can start and seek anywhere.
     * diag[0] receives a one-line check of the result.
     */
    static boolean toMp4(File in, File out, String[] diag) {
        MediaExtractor ex = new MediaExtractor();
        MediaMuxer mx = null;
        boolean ok = false;
        try {
            ex.setDataSource(in.getAbsolutePath());
            int tc = ex.getTrackCount();
            int[] map = new int[tc];
            Arrays.fill(map, -1);
            T[] st = new T[tc];
            mx = new MediaMuxer(out.getAbsolutePath(), MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4);
            int added = 0;
            for (int i = 0; i < tc; i++) {
                MediaFormat f = ex.getTrackFormat(i);
                String m = f.getString(MediaFormat.KEY_MIME);
                if (m != null && (m.startsWith("video/") || m.startsWith("audio/"))) {
                    map[i] = mx.addTrack(f);
                    ex.selectTrack(i);
                    added++;
                    st[i] = new T();
                    st[i].mime = m;
                    st[i].video = m.startsWith("video/");
                    st[i].hevc = m.equals("video/hevc");
                    st[i].dur = st[i].video ? 40000 : 21333;
                }
            }
            if (added == 0) return false;
            // the stream's clock rarely starts at 0 (TS streams start at 1.4 s or more)
            long base = 0;
            MediaExtractor pre = new MediaExtractor();
            try {
                pre.setDataSource(in.getAbsolutePath());
                for (int i = 0; i < pre.getTrackCount(); i++) if (map[i] >= 0) pre.selectTrack(i);
                base = Long.MAX_VALUE;
                for (int k = 0; k < 120 && pre.getSampleTime() >= 0; k++) { base = Math.min(base, pre.getSampleTime()); if (!pre.advance()) break; }
                if (base == Long.MAX_VALUE) base = 0;
            } catch (Throwable e) {
                base = 0;
            } finally {
                pre.release();
            }
            mx.start();
            ByteBuffer buf = ByteBuffer.allocate(8 * 1024 * 1024);
            MediaCodec.BufferInfo bi = new MediaCodec.BufferInfo();
            while (true) {
                buf.clear();
                int n = ex.readSampleData(buf, 0);
                if (n < 0) break;
                int ti = ex.getSampleTrackIndex();
                if (ti >= 0 && ti < tc && map[ti] >= 0) {
                    T s = st[ti];
                    long t = ex.getSampleTime();
                    if (!s.has) {
                        s.has = true;
                        s.off = -base;
                        s.maxOut = Math.max(0, t - base);
                    } else {
                        long d = t - s.lastIn;
                        if (d > 1_500_000 || d < -1_500_000) {
                            // the stream's clock jumped (ad break, joined segment): carry on right after the previous sample
                            s.off = s.maxOut + s.dur - t;
                            s.jumps++;
                        } else if (d > 0 && d < 200_000) {
                            s.dur = (s.dur * 7 + d) / 8;
                        }
                    }
                    s.lastIn = t;
                    long outT = Math.max(0, t + s.off);
                    if (!s.video && outT <= s.maxOut && s.samples > 0) outT = s.maxOut + 1;
                    s.maxOut = Math.max(s.maxOut, outT);
                    boolean key = (ex.getSampleFlags() & MediaExtractor.SAMPLE_FLAG_SYNC) != 0;
                    if (s.video && !key) key = looksLikeKey(buf, n, s.hevc);
                    if (s.video && s.samples == 0) key = true;
                    bi.offset = 0;
                    bi.size = n;
                    bi.presentationTimeUs = outT;
                    bi.flags = key ? MediaCodec.BUFFER_FLAG_KEY_FRAME : 0;
                    mx.writeSampleData(map[ti], buf, bi);
                    s.samples++;
                    if (key) s.keys++;
                }
                ex.advance();
            }
            mx.stop();
            ok = true;
            if (diag != null) {
                StringBuilder d = new StringBuilder();
                for (int i = 0; i < tc; i++) {
                    if (st[i] == null) continue;
                    T s = st[i];
                    if (d.length() > 0) d.append("  |  ");
                    d.append(s.video ? "video " : "audio ").append(s.mime.substring(s.mime.indexOf('/') + 1)).append(": ").append(s.samples).append(" samples");
                    if (s.video) d.append(", ").append(s.keys).append(" key frames");
                    if (s.jumps > 0) d.append(", ").append(s.jumps).append(" clock jumps fixed");
                }
                d.append("  |  seek test ").append(seekTest(out));
                diag[0] = d.toString();
            }
        } catch (Throwable e) {
            ok = false;
        } finally {
            try { if (mx != null) mx.release(); } catch (Throwable ignored) { }
            ex.release();
            if (!ok) out.delete();
        }
        return ok;
    }

    /** Key frame check on the raw bytes, for streams whose extractor does not flag them. */
    private static boolean looksLikeKey(ByteBuffer b, int n, boolean hevc) {
        int lim = Math.min(n, 8192) - 4;
        for (int i = 0; i < lim; i++) {
            if (b.get(i) == 0 && b.get(i + 1) == 0 && b.get(i + 2) == 1) {
                int h = b.get(i + 3) & 0xFF;
                if (hevc) { int t = (h >> 1) & 0x3F; if (t >= 16 && t <= 21) return true; }
                else if ((h & 0x1F) == 5) return true;
                i += 2;
            }
        }
        return false;
    }

    /** Opens the new file and jumps to the middle, as a player would. */
    private static String seekTest(File f) {
        MediaExtractor e = new MediaExtractor();
        try {
            e.setDataSource(f.getAbsolutePath());
            long dur = 0;
            for (int i = 0; i < e.getTrackCount(); i++) {
                MediaFormat tf = e.getTrackFormat(i);
                if (tf.containsKey(MediaFormat.KEY_DURATION)) dur = Math.max(dur, tf.getLong(MediaFormat.KEY_DURATION));
                e.selectTrack(i);
            }
            long want = dur / 2;
            e.seekTo(want, MediaExtractor.SEEK_TO_PREVIOUS_SYNC);
            long got = e.getSampleTime();
            return String.format(Locale.US, "asked %ds, landed %ds", want / 1_000_000, got / 1_000_000);
        } catch (Throwable x) {
            return "failed";
        } finally {
            e.release();
        }
    }
}
