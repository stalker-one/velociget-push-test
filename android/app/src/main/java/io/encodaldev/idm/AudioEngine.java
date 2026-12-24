package io.encodaldev.idm;

import android.content.Context;
import android.net.Uri;

import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultDataSource;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory;

import java.util.HashMap;
import java.util.Map;

/** Sound-only playback with the same engine as the video player (used for YouTube with the screen off). */
final class AudioEngine {
    private ExoPlayer ex;

    AudioEngine(Context ctx, Uri u, Map<String, String> headers, double posSec, final Runnable ready, final Runnable ended, final Runnable error) {
        Context c = ctx.getApplicationContext();
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true);
        if (headers != null && !headers.isEmpty()) {
            Map<String, String> copy = new HashMap<>(headers);
            String ua = null;
            for (String k : new java.util.ArrayList<>(copy.keySet())) if (k.equalsIgnoreCase("User-Agent")) ua = copy.remove(k);
            if (ua != null) http.setUserAgent(ua);
            http.setDefaultRequestProperties(copy);
        }
        ex = new ExoPlayer.Builder(c).setMediaSourceFactory(new DefaultMediaSourceFactory(new DefaultDataSource.Factory(c, http)))
                .setHandleAudioBecomingNoisy(true).build();
        ex.setAudioAttributes(new androidx.media3.common.AudioAttributes.Builder().setUsage(androidx.media3.common.C.USAGE_MEDIA)
                .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MUSIC).build(), true);
        ex.addListener(new Player.Listener() {
            boolean fired;
            @Override public void onPlaybackStateChanged(int s) {
                if (s == Player.STATE_READY && !fired) { fired = true; if (ready != null) ready.run(); }
                else if (s == Player.STATE_ENDED && ended != null) ended.run();
            }
            @Override public void onPlayerError(PlaybackException e) { if (error != null) error.run(); }
        });
        ex.setMediaItem(MediaItem.fromUri(u));
        if (posSec > 0) ex.seekTo((long) (posSec * 1000));
        ex.prepare();
        ex.setPlayWhenReady(true);
    }

    void setVolume(float v) { try { ex.setVolume(v); } catch (Throwable ignored) { } }
    boolean isPlaying() { try { return ex != null && ex.isPlaying(); } catch (Throwable e) { return false; } }
    void pause() { try { ex.pause(); } catch (Throwable ignored) { } }
    void start() { try { ex.play(); } catch (Throwable ignored) { } }
    int getCurrentPosition() { try { return (int) ex.getCurrentPosition(); } catch (Throwable e) { return 0; } }
    void release() { try { if (ex != null) ex.release(); } catch (Throwable ignored) { } ex = null; }
}
