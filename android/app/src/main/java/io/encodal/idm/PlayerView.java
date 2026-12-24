package io.encodal.idm;

import android.content.Context;
import android.net.Uri;
import android.view.SurfaceView;

import androidx.media3.common.C;
import androidx.media3.common.Format;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.common.TrackGroup;
import androidx.media3.common.TrackSelectionOverride;
import androidx.media3.common.Tracks;
import androidx.media3.common.VideoSize;
import androidx.media3.common.PlaybackParameters;
import androidx.media3.datasource.DataSource;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.DefaultRenderersFactory;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.MergingMediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.exoplayer.DefaultLoadControl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The video surface and the player behind it. One engine for every file and every stream: hardware decoders where the phone
 * has them, software decoders (FFmpeg) for everything else, so mkv / HEVC / AV1 / AC3 / DTS / flv / avi / ts ... all play.
 * The picture surface is attached before playback starts and is never resized by the engine, so there is no black screen.
 */
public class PlayerView extends SurfaceView {
    private ExoPlayer ex;
    private int vw, vh, mode;
    public String audioSlave;   // optional separate audio stream (video-only + audio-only pairs)
    public String audioSlaveHeaders; // request headers for a separate audio stream
    private Runnable readyCb, errorCb, endCb;
    private boolean readyFired;
    private Uri subtitleUri;

    // freeze watchdog: playing but the clock does not move (seen on 4K / long-GOP files) -> nudge, then restart the engine once
    private final android.os.Handler wd = new android.os.Handler(android.os.Looper.getMainLooper());
    private Uri lastUri;
    private Map<String, String> lastH;
    private int lastPos = -1, stuckMs, nudges, restartsLeft = 1;
    private boolean internalRestart;
    private volatile boolean swVideo; // set by the watchdog: decode video in software (FFmpeg) after a hardware stall
    private String vDec = "", aDec = "";
    // Some devices report STATE_READY and a valid duration but never render a video frame.
    // Detect that separately from a stalled playback clock and retry with the software decoder.
    private volatile boolean firstFrameSeen;
    private volatile long readySinceMs;
    private final Runnable watch = new Runnable() {
        @Override public void run() {
            try {
                if (ex != null) {
                    int st = ex.getPlaybackState();
                    int pos = (int) ex.getCurrentPosition();
                    boolean missingFrame = st == Player.STATE_READY
                            && !firstFrameSeen && readySinceMs > 0
                            && System.currentTimeMillis() - readySinceMs > 6000
                            && !swVideo && restartsLeft > 0;
                    if (missingFrame) {
                        // Metadata/duration loaded, but no picture was rendered: retry once using FFmpeg software video.
                        restartsLeft = 0;
                        swVideo = true;
                        nudges = 0;
                        internalRestart = true;
                        try { playMedia(lastUri, lastH, Math.max(0, pos), readyCb, errorCb); }
                        finally { internalRestart = false; }
                        return;
                    }
                    boolean local = lastUri != null && !"http".equals(lastUri.getScheme()) && !"https".equals(lastUri.getScheme());
                    boolean want = ex.getPlayWhenReady() && (st == Player.STATE_READY || (local && st == Player.STATE_BUFFERING));
                    if (want && pos == lastPos) stuckMs += 600; else stuckMs = 0;
                    lastPos = pos;
                    if (stuckMs >= (st == Player.STATE_READY ? 3000 : 5000)) {
                        stuckMs = 0;
                        nudges++;
                        if (nudges <= 2) {
                            ex.seekTo(pos);
                        } else if (restartsLeft > 0 && lastUri != null) {
                            restartsLeft--;
                            nudges = 0;
                            internalRestart = true;
                            swVideo = restartsLeft == 0; // first a clean restart on the phone's own decoder, FFmpeg software decoding only as the last step
                            try { playMedia(lastUri, lastH, pos, readyCb, errorCb); } finally { internalRestart = false; }
                            return;
                        }
                    }
                }
            } catch (Throwable ignored) { }
            wd.postDelayed(this, 600);
        }
    };

    /** 0 fit, 1 fill (crop), 2 stretch, 3 16:9, 4 4:3 */
    public void setMode(int m) { mode = m; requestLayout(); }
    public int getMode() { return mode; }

    public PlayerView(Context c) { super(c); }

    private volatile String lastError = "";
    public String lastError() { return lastError; }
    public int getVideoW() { return vw; }
    public int getVideoH() { return vh; }
    public int getAudioSessionId() { try { return ex != null ? ex.getAudioSessionId() : 0; } catch (Throwable e) { return 0; } }

    public void setOnEnded(Runnable r) { endCb = r; }

    private java.util.function.Consumer<CharSequence> cueCb;
    public void setOnCues(java.util.function.Consumer<CharSequence> c) { cueCb = c; }

    /** Plays a file or stream. Returns false if the engine could not start. */
    public boolean playMedia(Uri u, Map<String, String> h, int startMs, Runnable ready, Runnable error) {
        try {
            // moving on to the next video keeps the same player and its decoder (a fresh one for every video is what left the old picture frozen on screen)
            final boolean reuse = ex != null && !internalRestart && !swVideo;
            wd.removeCallbacks(watch);
            if (reuse) { setAlpha(0f); try { ex.stop(); ex.clearMediaItems(); } catch (Throwable t) { release(); } }
            else release();
            final boolean fresh = ex == null;
            lastUri = u; lastH = h; lastPos = -1; stuckMs = 0; nudges = 0;
            firstFrameSeen = false;
            readySinceMs = 0;
            vw = 0;
            vh = 0;
            if (!internalRestart) { restartsLeft = 2; swVideo = false; }
            readyCb = ready; errorCb = error; readyFired = false; subtitleUri = null;
            Context c = getContext().getApplicationContext();

            DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(15000).setReadTimeoutMs(25000);
            if (h != null && !h.isEmpty()) {
                Map<String, String> copy = new HashMap<>(h);
                String ua = null;
                for (String k : new ArrayList<>(copy.keySet())) if (k.equalsIgnoreCase("User-Agent")) ua = copy.remove(k);
                if (ua != null) http.setUserAgent(ua);
                http.setDefaultRequestProperties(copy);
            }
            DataSource.Factory df = YtChunked.wrap(new DefaultDataSource.Factory(c, http)); // YouTube streams are read in pieces: a plain open-ended request gets HTTP 403
            DataSource.Factory audioDf = df;
            if (audioSlave != null && !audioSlave.isEmpty() && audioSlaveHeaders != null && !audioSlaveHeaders.isEmpty()) {
                DefaultHttpDataSource.Factory audioHttp = new DefaultHttpDataSource.Factory()
                        .setAllowCrossProtocolRedirects(true).setConnectTimeoutMs(15000).setReadTimeoutMs(25000);
                Map<String, String> audioCopy = new HashMap<>();
                for (String ln : audioSlaveHeaders.split("\\n")) {
                    int sep = ln.indexOf(':');
                    if (sep > 0) audioCopy.put(ln.substring(0, sep).trim(), ln.substring(sep + 1).trim());
                }
                String audioUa = null;
                for (String k : new ArrayList<>(audioCopy.keySet())) if (k.equalsIgnoreCase("User-Agent")) audioUa = audioCopy.remove(k);
                if (audioUa != null) audioHttp.setUserAgent(audioUa);
                audioHttp.setDefaultRequestProperties(audioCopy);
                audioDf = YtChunked.wrap(new DefaultDataSource.Factory(c, audioHttp));
            }
            DefaultMediaSourceFactory msf = new DefaultMediaSourceFactory(df, new androidx.media3.extractor.DefaultExtractorsFactory()
                    .setMp4ExtractorFlags(androidx.media3.extractor.mp4.Mp4Extractor.FLAG_WORKAROUND_IGNORE_EDIT_LISTS));

            if (fresh) {
                // software decoders (FFmpeg) are used whenever the phone has no hardware decoder for a track
                DefaultRenderersFactory rf = new io.github.anilbeesetti.nextlib.media3ext.ffdecoder.NextRenderersFactory(c)
                        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
                        .setEnableDecoderFallback(true)
                        .forceEnableMediaCodecAsynchronousQueueing()
                        .setMediaCodecSelector((mime, secure, tunneling) -> {
                            // the phone's AAC decoder (c2.android.aac.decoder) hangs on MP4A-LATM / HE-AAC from HLS downloads: FFmpeg decodes AAC instead
                            if ("audio/mp4a-latm".equals(mime)) return java.util.Collections.<androidx.media3.exoplayer.mediacodec.MediaCodecInfo>emptyList();
                            // after a hardware stall the video is decoded in software too
                            if (swVideo && mime != null && mime.startsWith("video/")) return java.util.Collections.<androidx.media3.exoplayer.mediacodec.MediaCodecInfo>emptyList();
                            return androidx.media3.exoplayer.mediacodec.MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling);
                        });

                DefaultLoadControl lc = new DefaultLoadControl.Builder()
                        .setBufferDurationsMs(20000, 90000, 800, 2000).setBackBuffer(30000, true).setPrioritizeTimeOverSizeThresholds(true).build();

                ex = new ExoPlayer.Builder(c).setRenderersFactory(rf).setMediaSourceFactory(msf).setLoadControl(lc)
                        .setHandleAudioBecomingNoisy(true).build();
                vDec = ""; aDec = "";
                ex.addAnalyticsListener(new androidx.media3.exoplayer.analytics.AnalyticsListener() {
                    @Override public void onVideoDecoderInitialized(androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime t, String name, long initAt, long initDur) { vDec = name; }
                    @Override public void onAudioDecoderInitialized(androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime t, String name, long initAt, long initDur) { aDec = name; }
                });
                ex.setVideoSurfaceView(this);
                ex.setSeekParameters(androidx.media3.exoplayer.SeekParameters.CLOSEST_SYNC);
                ex.setVideoScalingMode(androidx.media3.common.C.VIDEO_SCALING_MODE_SCALE_TO_FIT);
                ex.addListener(new Player.Listener() {
                    @Override public void onPlaybackStateChanged(int s) {
                        if (s == Player.STATE_READY) {
                            if (readySinceMs == 0) readySinceMs = System.currentTimeMillis();
                            wd.postDelayed(() -> setAlpha(1f), 900); // audio-only files show nothing anyway
                        } else if (s == Player.STATE_IDLE || s == Player.STATE_BUFFERING) {
                            readySinceMs = 0;
                        }
                        if (s == Player.STATE_READY && !readyFired) {
                            readyFired = true;
                            VideoSize vs = ex.getVideoSize();
                            applySize(vs);
                            if (readyCb != null) readyCb.run();
                        } else if (s == Player.STATE_ENDED && endCb != null) endCb.run();
                    }
                    @Override public void onVideoSizeChanged(VideoSize vs) { applySize(vs); }
                    @Override public void onRenderedFirstFrame() {
                        firstFrameSeen = true;
                        setAlpha(1f);
                    }
                    @Override public void onCues(androidx.media3.common.text.CueGroup cg) {
                        if (cueCb == null) return;
                        StringBuilder sb = new StringBuilder();
                        for (androidx.media3.common.text.Cue c : cg.cues) if (c.text != null) { if (sb.length() > 0) sb.append('\n'); sb.append(c.text); }
                        cueCb.accept(sb);
                    }
                    @Override public void onPlayerError(PlaybackException e) {
                        lastError = e.getErrorCodeName() + (e.getCause() != null ? " · " + e.getCause().getClass().getSimpleName() + ": " + e.getCause().getMessage() : "");
                        if (e.getCause() instanceof androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                            androidx.media3.datasource.DataSpec ds = ((androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) e.getCause()).dataSpec;
                            lastError += " at " + (ds.position >> 20) + " MB" + (ds.uri.getQueryParameter("range") != null ? " (range " + ds.uri.getQueryParameter("range") + ")" : "");
                        }
                        // a hardware decoder that refuses a file (4K / 1440p H.264 / HEVC, or still busy after the previous video): try once more with FFmpeg
                        if (!swVideo && restartsLeft > 0 && lastUri != null) {
                            restartsLeft--;
                            final Uri u2 = lastUri; final Map<String, String> h2 = lastH; final Runnable r2 = readyCb, e2 = errorCb;
                            final int at = Math.max(0, lastPos);
                            wd.postDelayed(() -> {
                                internalRestart = true;
                                swVideo = true;
                                try { playMedia(u2, h2, at, r2, e2); } finally { internalRestart = false; }
                            }, 250);
                            return;
                        }
                        if (errorCb != null) errorCb.run();
                    }
                });
            }

            MediaItem item = MediaItem.fromUri(u);
            if (audioSlave != null && !audioSlave.isEmpty()) {
                MediaSource v = msf.createMediaSource(item);
                MediaSource a = new ProgressiveMediaSource.Factory(audioDf).createMediaSource(MediaItem.fromUri(Uri.parse(audioSlave)));
                ex.setMediaSource(new MergingMediaSource(v, a));
            } else {
                ex.setMediaSource(msf.createMediaSource(item)); // the source of this video, with its own headers
            }
            if (startMs > 0) ex.seekTo(startMs);
            ex.prepare();
            ex.setPlayWhenReady(true);
            wd.removeCallbacks(watch);
            wd.postDelayed(watch, 1500);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    private void applySize(VideoSize vs) {
        if (vs == null || vs.width <= 0 || vs.height <= 0) return;
        vw = Math.round(vs.width * (vs.pixelWidthHeightRatio > 0 ? vs.pixelWidthHeightRatio : 1f));
        vh = vs.height;
        requestLayout();
    }

    public void setRate(float r) { try { if (ex != null) ex.setPlaybackParameters(new PlaybackParameters(r)); } catch (Throwable ignored) { } }
    public void setVolumePct(int pct) { try { if (ex != null) ex.setVolume(Math.max(0f, Math.min(1f, pct / 100f))); } catch (Throwable ignored) { } }

    /** names[i] / ids[i]. Subtitles start with "Off" (-1). ids are positions in the file's list of tracks of that kind. */
    public List<String> trackNames(boolean audio, List<Integer> ids) {
        List<String> names = new ArrayList<>();
        try {
            if (!audio) { names.add("Off"); ids.add(-1); }
            Tracks t = ex.getCurrentTracks();
            int type = audio ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_TEXT, n = 0;
            for (Tracks.Group g : t.getGroups()) {
                if (g.getType() != type) continue;
                Format f = g.getTrackFormat(0);
                StringBuilder s = new StringBuilder();
                if (f.label != null && !f.label.isEmpty()) s.append(f.label);
                else if (f.language != null && !f.language.equals("und")) s.append(new java.util.Locale(f.language).getDisplayLanguage());
                else s.append(audio ? "Audio " : "Subtitle ").append(n + 1);
                if (audio) {
                    if (f.channelCount > 0) s.append(" · ").append(f.channelCount > 2 ? f.channelCount - 1 + ".1" : f.channelCount == 2 ? "stereo" : "mono");
                    if (f.sampleMimeType != null) s.append(" · ").append(f.sampleMimeType.replace("audio/", ""));
                }
                names.add(s.toString());
                ids.add(n++);
            }
        } catch (Throwable ignored) { }
        return names;
    }

    public int currentTrack(boolean audio) {
        try {
            int type = audio ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_TEXT, n = 0;
            if (!audio && ex.getTrackSelectionParameters().disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)) return -1;
            for (Tracks.Group g : ex.getCurrentTracks().getGroups()) {
                if (g.getType() != type) continue;
                if (g.isSelected()) return n;
                n++;
            }
        } catch (Throwable ignored) { }
        return audio ? 0 : -1;
    }

    public void selectTrack(boolean audio, int id) {
        try {
            int type = audio ? C.TRACK_TYPE_AUDIO : C.TRACK_TYPE_TEXT, n = 0;
            if (!audio && id < 0) {
                ex.setTrackSelectionParameters(ex.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build());
                return;
            }
            for (Tracks.Group g : ex.getCurrentTracks().getGroups()) {
                if (g.getType() != type) continue;
                if (n++ == id) {
                    TrackGroup tg = g.getMediaTrackGroup();
                    ex.setTrackSelectionParameters(ex.getTrackSelectionParameters().buildUpon()
                            .setTrackTypeDisabled(type, false)
                            .setOverrideForType(new TrackSelectionOverride(tg, 0)).build());
                    return;
                }
            }
        } catch (Throwable ignored) { }
    }

    /** Loads an external subtitle file (srt, vtt, ass, ttml) and shows it. */
    public void addSubtitle(Uri u) {
        try {
            String name = u.getLastPathSegment() == null ? "" : u.getLastPathSegment().toLowerCase(java.util.Locale.US);
            String mime = name.endsWith(".vtt") ? "text/vtt" : name.endsWith(".ass") || name.endsWith(".ssa") ? "text/x-ssa" : name.endsWith(".ttml") || name.endsWith(".xml") ? "application/ttml+xml" : "application/x-subrip";
            MediaItem cur = ex.getCurrentMediaItem();
            if (cur == null) return;
            MediaItem.SubtitleConfiguration sc = new MediaItem.SubtitleConfiguration.Builder(u).setMimeType(mime).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).setLanguage("und").build();
            List<MediaItem.SubtitleConfiguration> subs = new ArrayList<>();
            subs.add(sc);
            MediaItem next = cur.buildUpon().setSubtitleConfigurations(subs).build();
            long pos = ex.getCurrentPosition();
            boolean play = ex.getPlayWhenReady();
            ex.setTrackSelectionParameters(ex.getTrackSelectionParameters().buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).build());
            ex.setMediaItem(next, pos);
            ex.prepare();
            ex.setPlayWhenReady(play);
        } catch (Throwable ignored) { }
    }

    /** Subtitles drawn by the player itself (kept simple: the engine renders them on the surface overlay). */
    public ExoPlayer engine() { return ex; }

    /** Codec, size, decoder and dropped frames of what is playing, like the details panel of a desktop player. */
    public String mediaInfo() {
        StringBuilder s = new StringBuilder();
        try {
            if (ex == null) return "";
            Format v = ex.getVideoFormat(), a = ex.getAudioFormat();
            if (v != null) {
                s.append("VIDEO\n");
                s.append("Codec: ").append(v.sampleMimeType == null ? "?" : v.sampleMimeType.replace("video/", "")).append(v.codecs != null ? " (" + v.codecs + ")" : "").append('\n');
                s.append("Resolution: ").append(v.width).append(" x ").append(v.height).append('\n');
                if (v.frameRate > 0) s.append("Frame rate: ").append(String.format(java.util.Locale.US, "%.2f", v.frameRate)).append('\n');
                if (v.bitrate > 0) s.append("Bitrate: ").append(v.bitrate / 1000).append(" kb/s\n");
                if (!vDec.isEmpty()) s.append("Decoder: ").append(vDec).append(vDec.startsWith("c2.android") || vDec.startsWith("OMX.google") || vDec.toLowerCase(java.util.Locale.US).contains("ffmpeg") ? " (software)" : " (hardware)").append('\n');
                androidx.media3.exoplayer.DecoderCounters dc = ex.getVideoDecoderCounters();
                if (dc != null) { dc.ensureUpdated(); s.append("Dropped frames: ").append(dc.droppedBufferCount).append('\n'); }
            }
            if (a != null) {
                s.append("\nAUDIO\n");
                s.append("Codec: ").append(a.sampleMimeType == null ? "?" : a.sampleMimeType.replace("audio/", "")).append('\n');
                if (a.channelCount > 0) s.append("Channels: ").append(a.channelCount).append('\n');
                if (a.sampleRate > 0) s.append("Sample rate: ").append(a.sampleRate).append(" Hz\n");
                if (!aDec.isEmpty()) s.append("Decoder: ").append(aDec).append('\n');
            }
        } catch (Throwable ignored) { }
        return s.toString();
    }

    public void start() { try { if (ex != null) ex.play(); } catch (Throwable ignored) { } }
    public void pause() { try { if (ex != null) ex.pause(); } catch (Throwable ignored) { } }
    public boolean isPlaying() { try { return ex != null && ex.isPlaying(); } catch (Throwable e) { return false; } }
    public int getDuration() { try { long d = ex == null ? 0 : ex.getDuration(); return d == C.TIME_UNSET ? 0 : (int) d; } catch (Throwable e) { return 0; } }
    public int getCurrentPosition() { try { return ex == null ? 0 : (int) Math.max(0, ex.getCurrentPosition()); } catch (Throwable e) { return 0; } }
    public void seekTo(int ms) { try { if (ex != null) ex.seekTo(ms); } catch (Throwable ignored) { } }
    public void stopPlayback() { release(); }

    private void release() {
        wd.removeCallbacks(watch);
        try {
            if (ex != null) {
                setAlpha(0f); // the last picture of the previous video must not stay on screen while the next one loads
                ex.clearVideoSurface(); ex.stop(); ex.release();
                try { Thread.sleep(60); } catch (InterruptedException ignored) { } // let the phone's decoder let go of the surface
            }
        } catch (Throwable ignored) { }
        ex = null;
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int sw = MeasureSpec.getSize(wSpec), sh = MeasureSpec.getSize(hSpec);
        int w = getDefaultSize(vw, wSpec), h = getDefaultSize(vh, hSpec);
        if (vw > 0 && vh > 0) {
            float ar = mode == 3 ? 16f / 9f : mode == 4 ? 4f / 3f : (float) vw / vh;
            if (mode == 2) { w = sw; h = sh; }
            else if (mode == 1) { if (sw * 1f / sh > ar) { w = sw; h = (int) (sw / ar); } else { h = sh; w = (int) (sh * ar); } }
            else { if (sw / ar > sh) { h = sh; w = (int) (sh * ar); } else { w = sw; h = (int) (sw / ar); } }
        }
        setMeasuredDimension(w, h);
    }
}
