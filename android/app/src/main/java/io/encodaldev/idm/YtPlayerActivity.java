package io.encodaldev.idm;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.app.AlertDialog;
import android.app.PictureInPictureParams;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Rational;
import android.util.Size;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The YouTube-style player for downloaded videos: the picture on top, title / channel / actions below and an "Up next" list,
 * tap to show the controls, double-tap left / right for 10 seconds, full screen by turning the phone or the corner button.
 */
public class YtPlayerActivity extends Activity {
    private static final int BG = 0xFF0F0F0F, CARD = 0xFF272727, WHITE = 0xFFFFFFFF, GREYT = 0xFFAAAAAA, RED = 0xFFFF0000;

    private ArrayList<String> uris, names, mimes, chans;
    private int idx;
    private PlayerView video;
    private FrameLayout stage;
    private LinearLayout page, controls, upList;
    private ScrollView scroll;
    private TextView titleV, metaV, curT, durT, toastV, speedChip, loopChip, autoChip;
    private SeekBar seek;
    private Glyph playBtn, fullBtn;
    private ProgressBar spinner;
    private View scrim;
    private int pBG, pCARD, pTXT, pSUB;
    private int playToken, aspect, swipeSeekMs;
    private boolean locked, muted, bgOn;
    private boolean holdFast; private float holdY0, holdRate = 2f;
    private long sleepAt;
    private TextView subView, aspectChip, muteChip, bgChip, sleepChip, unlockPill;
    private BroadcastReceiver rx;
    private String curMode = "audio";
    private String curHeaders = "";
    private String curAudio = "";
    private String curAudioHeaders = "";
    private String curClient = "";
    private String origVideoUrl = "";
    private String origAudioUrl = "";
    private int lastPlayedIdx = -1;
    private int resumeAtMs;
    private int refreshTries;
    private final java.util.Set<String> triedClients = new java.util.LinkedHashSet<>();
    private boolean seeking, shown = true, full, loop, auto = true, userPaused, ended, inPip;
    private float speed = 1f;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    /** Pictures for the list are made one at a time at low priority, so they never take time from the video that is playing. */
    private final ExecutorService thumbPool = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "yt-thumbs"); t.setPriority(Thread.MIN_PRIORITY); t.setDaemon(true); return t; });
    private ArrayList<String> thumbs = new ArrayList<>();
    private final Runnable hide = () -> showControls(false);
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (video != null && !seeking) {
                int d = video.getDuration(), p = video.getCurrentPosition();
                if (d > 0) { seek.setMax(d); seek.setProgress(p); durT.setText(YtDownloadsActivity.clock(d)); }
                curT.setText(YtDownloadsActivity.clock(p));
                playBtn.kind(video.isPlaying() ? Glyph.PAUSE : (ended ? Glyph.REPLAY : Glyph.PLAY));
            }
            if (sleepAt > 0 && System.currentTimeMillis() >= sleepAt) {
                sleepAt = 0;
                if (sleepChip != null) sleepChip.setText("Sleep timer");
                if (video != null) video.pause();
                say("Sleep timer: paused", 2500);
                BgPlayService.refresh(YtPlayerActivity.this, clean(names.get(idx)), false);
            }
            h.postDelayed(this, 500);
        }
    };

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    // ------------------------------------------------------------------ small drawn icons

    static final class Glyph extends View {
        static final int ROT = 9, PLAY = 0, PAUSE = 1, NEXT = 2, PREV = 3, FULL = 4, EXIT = 5, DOWN = 6, REPLAY = 7, PIP = 8;
        private int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Glyph(Context c, int kind) { super(c); this.kind = kind; }

        void kind(int k) { if (k != kind) { kind = k; invalidate(); } }

        @Override protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            c.save();
            c.translate((getWidth() - s) / 2f, (getHeight() - s) / 2f);
            p.setColor(Color.WHITE);
            p.setStyle(Paint.Style.FILL);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            Path a = new Path();
            switch (kind) {
                case PLAY:
                    a.moveTo(.30f * s, .18f * s); a.lineTo(.84f * s, .5f * s); a.lineTo(.30f * s, .82f * s); a.close();
                    c.drawPath(a, p);
                    break;
                case PAUSE:
                    c.drawRoundRect(new RectF(.24f * s, .18f * s, .42f * s, .82f * s), .04f * s, .04f * s, p);
                    c.drawRoundRect(new RectF(.58f * s, .18f * s, .76f * s, .82f * s), .04f * s, .04f * s, p);
                    break;
                case NEXT:
                    a.moveTo(.24f * s, .22f * s); a.lineTo(.66f * s, .5f * s); a.lineTo(.24f * s, .78f * s); a.close();
                    c.drawPath(a, p);
                    c.drawRect(.70f * s, .22f * s, .80f * s, .78f * s, p);
                    break;
                case PREV:
                    a.moveTo(.76f * s, .22f * s); a.lineTo(.34f * s, .5f * s); a.lineTo(.76f * s, .78f * s); a.close();
                    c.drawPath(a, p);
                    c.drawRect(.20f * s, .22f * s, .30f * s, .78f * s, p);
                    break;
                case FULL:
                case EXIT:
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(s * .09f);
                    float o = kind == FULL ? 0f : .12f;
                    // four corners (pointing outwards for full screen, inwards for leaving it)
                    a.moveTo(.2f * s, (.40f + o) * s); a.lineTo(.2f * s, (.2f + o) * s); a.lineTo((.40f + o) * s, .2f * s);
                    a.moveTo(.8f * s, (.40f + o) * s); a.lineTo(.8f * s, (.2f + o) * s); a.lineTo((.6f - o) * s, .2f * s);
                    a.moveTo(.2f * s, (.6f - o) * s); a.lineTo(.2f * s, (.8f - o) * s); a.lineTo((.40f + o) * s, .8f * s);
                    a.moveTo(.8f * s, (.6f - o) * s); a.lineTo(.8f * s, (.8f - o) * s); a.lineTo((.6f - o) * s, .8f * s);
                    c.drawPath(a, p);
                    break;
                case DOWN:
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(s * .09f);
                    a.moveTo(.22f * s, .38f * s); a.lineTo(.5f * s, .66f * s); a.lineTo(.78f * s, .38f * s);
                    c.drawPath(a, p);
                    break;
                case REPLAY:
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(s * .09f);
                    c.drawArc(new RectF(.2f * s, .2f * s, .8f * s, .8f * s), -60, 300, false, p);
                    p.setStyle(Paint.Style.FILL);
                    a.moveTo(.62f * s, .08f * s); a.lineTo(.62f * s, .34f * s); a.lineTo(.84f * s, .22f * s); a.close();
                    c.drawPath(a, p);
                    break;
                case ROT: {
                    // a phone turning: upright phone outline and a curved arrow around it
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(s * .07f);
                    c.drawRoundRect(new RectF(.36f * s, .26f * s, .64f * s, .74f * s), .05f * s, .05f * s, p);
                    c.drawArc(new RectF(.14f * s, .14f * s, .86f * s, .86f * s), 200, 110, false, p);
                    c.drawArc(new RectF(.14f * s, .14f * s, .86f * s, .86f * s), 20, 110, false, p);
                    p.setStyle(Paint.Style.FILL);
                    a.moveTo(.62f * s, .10f * s); a.lineTo(.62f * s, .30f * s); a.lineTo(.80f * s, .20f * s); a.close();
                    a.moveTo(.38f * s, .90f * s); a.lineTo(.38f * s, .70f * s); a.lineTo(.20f * s, .80f * s); a.close();
                    c.drawPath(a, p);
                    break;
                }
                case PIP:
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(s * .08f);
                    c.drawRoundRect(new RectF(.15f * s, .25f * s, .85f * s, .75f * s), .06f * s, .06f * s, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawRect(.5f * s, .45f * s, .78f * s, .68f * s, p);
                    break;
                default: break;
            }
            c.restore();
        }
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        YtDownloadsActivity.applyTheme(this);
        pBG = YtDownloadsActivity.BG; pCARD = YtDownloadsActivity.CARD; pTXT = YtDownloadsActivity.WHITE; pSUB = YtDownloadsActivity.GREYT;
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(pBG);
        if (YtDownloadsActivity.LIGHT && Build.VERSION.SDK_INT >= 26) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        uris = getIntent().getStringArrayListExtra("uris");
        names = getIntent().getStringArrayListExtra("names");
        mimes = getIntent().getStringArrayListExtra("mimes");
        chans = getIntent().getStringArrayListExtra("chans");
        thumbs = getIntent().getStringArrayListExtra("thumbs");
        if (thumbs == null) thumbs = new ArrayList<>();
        idx = getIntent().getIntExtra("index", 0);
        if (uris == null || uris.isEmpty()) { finish(); return; }
        if (names == null) names = new ArrayList<>(uris);
        if (mimes == null) mimes = new ArrayList<>();
        if (chans == null) chans = new ArrayList<>();
        if (idx < 0 || idx >= uris.size()) idx = 0;
        curHeaders = getIntent().getStringExtra("headers");
        if (curHeaders == null) curHeaders = "";
        curAudio = getIntent().getStringExtra("audio_uri");
        if (curAudio == null) curAudio = "";
        curAudioHeaders = getIntent().getStringExtra("audio_headers");
        if (curAudioHeaders == null) curAudioHeaders = "";
        curClient = getIntent().getStringExtra("client");
        if (curClient == null) curClient = "";

        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(pBG);

        buildStage();
        page.addView(stage, new LinearLayout.LayoutParams(-1, stageHeight()));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ViewGroup.LayoutParams(-1, -2));
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        buildBody(body);
        setContentView(page);

        h.post(tick);
        play(idx);
    }

    private int stageHeight() {
        int w = getResources().getDisplayMetrics().widthPixels;
        return full ? ViewGroup.LayoutParams.MATCH_PARENT : Math.round(w * 9f / 16f);
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        setFull(c.orientation == Configuration.ORIENTATION_LANDSCAPE, false);
    }

    private void setFull(boolean on, boolean rotate) {
        full = on;
        if (rotate) setRequestedOrientation(on ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        scroll.setVisibility(on ? View.GONE : View.VISIBLE);
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) stage.getLayoutParams();
        lp.height = on ? 0 : stageHeight();
        if (!on) h.post(this::fitStage);
        lp.weight = on ? 1 : 0;
        stage.setLayoutParams(lp);
        fullBtn.kind(Glyph.ROT);
        View d = getWindow().getDecorView();
        d.setSystemUiVisibility(on ? View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_STABLE : View.SYSTEM_UI_FLAG_VISIBLE);
    }

    @Override
    public void onBackPressed() {
        if (full) { setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT); setFull(false, false); h.postDelayed(() -> setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED), 1500); return; }
        super.onBackPressed();
    }

    @Override
    protected void onUserLeaveHint() {
        if (video != null && video.isPlaying() && Build.VERSION.SDK_INT >= 26 && !userPaused && !bgOn) {
            curMode = "pip";
            enterPipNow();
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean in, Configuration c) {
        super.onPictureInPictureModeChanged(in, c);
        inPip = in;
        if (in) { showControls(false); scroll.setVisibility(View.GONE); }
        else if (!full) scroll.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (!inPip) stopBg();            // back in the app: the notification goes away
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (video == null) return;
        if (video.isPlaying()) {
            if (Prefs.getBool(this, "yt_bg_play", true) || inPip) { if (!inPip) curMode = "audio"; startBg(); }
            else video.pause();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
        pool.shutdownNow();
        thumbPool.shutdownNow();
        stopBg();
        if (video != null) video.stopPlayback();
    }

    // ------------------------------------------------------------------ the picture and its controls

    private void buildStage() {
        stage = new FrameLayout(this);
        stage.setBackgroundColor(Color.BLACK);
        video = new PlayerView(this);
        stage.addView(video, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        spinner = new ProgressBar(this);
        stage.addView(spinner, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));

        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        scrim = new View(this);
        scrim.setBackgroundColor(0x66000000);
        stage.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        toastV = new TextView(this);
        toastV.setTextColor(WHITE);
        toastV.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        toastV.setTypeface(Typeface.DEFAULT_BOLD);
        toastV.setPadding(dp(14), dp(8), dp(14), dp(8));
        toastV.setBackground(round(0x99000000, 20));
        toastV.setVisibility(View.GONE);
        stage.addView(toastV, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL | Gravity.TOP));
        ((FrameLayout.LayoutParams) toastV.getLayoutParams()).topMargin = dp(56);

        // top: minimise on the left, the feature icons on the right (sized from the screen width so they fit every phone)
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Glyph down = new Glyph(this, Glyph.DOWN);
        down.setOnClickListener(v -> onBackPressed());
        top.addView(down, new LinearLayout.LayoutParams(dp(34), dp(34)));
        top.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        top.addView(ibtn(Ico.CC, v -> trackMenu(false)));
        top.addView(ibtn(Ico.TRACKS, v -> trackMenu(true)));
        top.addView(ibtn(Ico.HEADSET, v -> goBackgroundAudio()));
        top.addView(ibtn(Ico.PIP, v -> { userPaused = false; onUserLeaveHint(); }));
        top.addView(ibtn(Ico.MORE, v -> moreMenu()));
        FrameLayout.LayoutParams tp = new FrameLayout.LayoutParams(-1, -2, Gravity.TOP);
        tp.setMargins(dp(2), dp(2), dp(2), 0);
        stage.addView(top, tp);
        top.setTag("ctl");

        // centre: previous / play / next
        LinearLayout mid = new LinearLayout(this);
        mid.setGravity(Gravity.CENTER);
        Glyph prev = new Glyph(this, Glyph.PREV);
        prev.setOnClickListener(v -> step(-1));
        mid.addView(prev, new LinearLayout.LayoutParams(dp(36), dp(36)));
        playBtn = new Glyph(this, Glyph.PAUSE);
        playBtn.setBackground(round(0x55000000, 40));
        playBtn.setPadding(dp(11), dp(11), dp(11), dp(11));
        playBtn.setOnClickListener(v -> toggle());
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(50), dp(50));
        pl.setMargins(dp(22), 0, dp(22), 0);
        mid.addView(playBtn, pl);
        Glyph next = new Glyph(this, Glyph.NEXT);
        next.setOnClickListener(v -> step(1));
        mid.addView(next, new LinearLayout.LayoutParams(dp(36), dp(36)));
        stage.addView(mid, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        mid.setTag("ctl");

        // bottom: time, full screen and the red bar
        LinearLayout bot = new LinearLayout(this);
        bot.setOrientation(LinearLayout.VERTICAL);
        LinearLayout tr = new LinearLayout(this);
        tr.setGravity(Gravity.CENTER_VERTICAL);
        curT = text("0:00", 12, WHITE, true);
        durT = text("0:00", 12, 0xFFCCCCCC, false);
        tr.addView(curT);
        TextView sl = text(" / ", 12, 0xFFCCCCCC, false);
        tr.addView(sl);
        tr.addView(durT);
        tr.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        tr.addView(ibtn(Ico.LOCK, v -> { locked = true; showControls(false); say("Locked", 1200); }));
        muteBtn = ibtn(Ico.VOL, v -> setMuted(!muted));
        tr.addView(muteBtn);
        tr.addView(ibtn(Ico.SPEED, v -> speedMenu()));
        tr.addView(ibtn(Ico.ASPECT, v -> aspectChip.performClick()));
        fullBtn = new Glyph(this, Glyph.ROT);
        fullBtn.setOnClickListener(v -> setFull(!full, true));
        tr.addView(fullBtn, new LinearLayout.LayoutParams(isz(), isz()));
        bot.addView(tr, new LinearLayout.LayoutParams(-1, -2));
        seek = new SeekBar(this);
        seek.setProgressTintList(android.content.res.ColorStateList.valueOf(RED));
        seek.setThumbTintList(android.content.res.ColorStateList.valueOf(RED));
        seek.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x66FFFFFF));
        seek.setPadding(dp(8), 0, dp(8), 0);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) curT.setText(YtDownloadsActivity.clock(p)); }
            public void onStartTrackingTouch(SeekBar s) { seeking = true; h.removeCallbacks(hide); }
            public void onStopTrackingTouch(SeekBar s) { seeking = false; ended = false; video.seekTo(s.getProgress()); kick(); }
        });
        bot.addView(seek, new LinearLayout.LayoutParams(-1, dp(28)));
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        bp.setMargins(dp(12), 0, dp(8), dp(2));
        stage.addView(bot, bp);
        bot.setTag("ctl");

        // touch: tap = controls, double tap = 10 s (left / right) or play / pause (middle), swipe up/down on the left = brightness,
        // on the right = volume, swipe sideways = seek
        final AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        final int vmax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            float startBright, seekDelta;
            int startVol, mode; // 1 brightness, 2 volume, 3 seek

            @Override public boolean onDown(MotionEvent e) {
                mode = 0; seekDelta = 0; swipeSeekMs = 0;
                WindowManager.LayoutParams lp = getWindow().getAttributes();
                startBright = lp.screenBrightness < 0 ? 0.5f : lp.screenBrightness;
                startVol = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                return true;
            }
            @Override public void onLongPress(MotionEvent e) {
                // hold the picture: 2x speed, slide up while holding for 3x; letting go returns to the normal speed
                if (locked || video == null || holdFast) return;
                holdFast = true; holdY0 = e.getY(); holdRate = 2f;
                video.setRate(2f);
                say("▶▶ 2× speed  ·  slide up for 3×", 1200);
            }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (locked) { unlockPill.setVisibility(View.VISIBLE); h.removeCallbacks(hideUnlock); h.postDelayed(hideUnlock, 2500); return true; }
                showControls(!shown);
                return true;
            }
            @Override public boolean onDoubleTap(MotionEvent e) {
                if (locked) return true;
                float x = e.getX() / Math.max(1, stage.getWidth());
                if (x < 0.35f) jump(-10000);
                else if (x > 0.65f) jump(10000);
                else toggle();
                return true;
            }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (locked || a == null || b == null || video == null) return false;
                float tx = b.getX() - a.getX(), ty = b.getY() - a.getY();
                if (mode == 0) {
                    if (Math.abs(tx) < dp(14) && Math.abs(ty) < dp(14)) return true;
                    mode = Math.abs(ty) > Math.abs(tx) ? (a.getX() < stage.getWidth() / 2f ? 1 : 2) : 3;
                }
                float hh = Math.max(dp(260), stage.getHeight());
                if (mode == 1) {
                    float v = Math.max(0.02f, Math.min(1f, startBright - ty / hh * 1.3f));
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    lp.screenBrightness = v;
                    getWindow().setAttributes(lp);
                    say("Brightness " + Math.round(v * 100) + "%", 800);
                } else if (mode == 2) {
                    int v = Math.max(0, Math.min(vmax, Math.round(startVol - ty / hh * vmax * 1.3f)));
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
                    say((v == 0 ? "Muted" : "Volume " + Math.round(v * 100f / vmax) + "%"), 800);
                } else {
                    seekDelta = tx / Math.max(1, stage.getWidth()) * 120000f;
                    swipeSeekMs = Math.abs(seekDelta) > 500 ? (int) seekDelta : 0;
                    int t = Math.max(0, Math.min(video.getDuration(), video.getCurrentPosition() + (int) seekDelta));
                    say((seekDelta >= 0 ? "+" : "−") + Math.abs(Math.round(seekDelta / 1000)) + "s   " + YtDownloadsActivity.clock(t), 800);
                }
                return true;
            }
        });
        scrim.setOnTouchListener((v, e) -> {
            boolean r = gd.onTouchEvent(e);
            int ac = e.getActionMasked();
            if (holdFast) {
                if (ac == MotionEvent.ACTION_MOVE) {
                    float want = holdY0 - e.getY() > dp(60) ? 3f : 2f;
                    if (want != holdRate) { holdRate = want; video.setRate(want); say("▶▶ " + (int) want + "× speed", 1200); }
                } else if (ac == MotionEvent.ACTION_UP || ac == MotionEvent.ACTION_CANCEL) {
                    holdFast = false;
                    video.setRate(speed);
                }
                return true;
            }
            if ((ac == MotionEvent.ACTION_UP || ac == MotionEvent.ACTION_CANCEL) && swipeSeekMs != 0 && video != null) {
                int t = Math.max(0, Math.min(video.getDuration(), video.getCurrentPosition() + swipeSeekMs));
                swipeSeekMs = 0;
                ended = false;
                video.seekTo(t);
            }
            return r;
        });
        // subtitles line and the unlock button
        subView = new TextView(this);
        subView.setTextColor(WHITE);
        subView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        subView.setGravity(Gravity.CENTER);
        subView.setShadowLayer(6, 0, 0, Color.BLACK);
        subView.setBackgroundColor(0x66000000);
        subView.setPadding(dp(10), dp(3), dp(10), dp(3));
        subView.setVisibility(View.GONE);
        FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        sp.bottomMargin = dp(56);
        stage.addView(subView, sp);
        unlockPill = text("Unlock", 14, WHITE, true);
        unlockPill.setPadding(dp(18), dp(10), dp(18), dp(10));
        unlockPill.setBackground(round(0xCC000000, 22));
        unlockPill.setVisibility(View.GONE);
        unlockPill.setOnClickListener(v -> { locked = false; unlockPill.setVisibility(View.GONE); showControls(true); say("Unlocked", 700); });
        stage.addView(unlockPill, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        scrim.setClickable(true);
    }

    private final Runnable hideUnlock = () -> { if (unlockPill != null) unlockPill.setVisibility(View.GONE); };

    private Ico muteBtn;

    /** Icon size from the screen width: 36-44 dp, so six icons always fit next to the minimise arrow. */
    private int isz() {
        float wdp = getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density;
        return dp(Math.round(Math.max(30, Math.min(38, wdp / 9.5f))));
    }

    private Ico ibtn(int kind, View.OnClickListener l) {
        Ico i = new Ico(this, kind);
        i.setOnClickListener(l);
        i.setLayoutParams(new LinearLayout.LayoutParams(isz(), isz()));
        return i;
    }

    /** Everything that does not have its own icon on the picture. */
    private void moreMenu() {
        final String[] n = {"Playback speed", loop ? "Loop: on" : "Loop: off", auto ? "Autoplay: on" : "Autoplay: off", "Background audio", sleepAt > 0 ? "Sleep timer: on" : "Sleep timer", "Video details"};
        new AlertDialog.Builder(this, YtDownloadsActivity.dlg()).setTitle("More").setItems(n, (d, w) -> {
            if (w == 0) speedMenu();
            else if (w == 1) loopChip.performClick();
            else if (w == 2) autoChip.performClick();
            else if (w == 3) goBackgroundAudio();
            else if (w == 4) sleepMenu();
            else info();
        }).show();
    }

    private void jump(int ms) {
        int d = video.getDuration();
        int to = Math.max(0, Math.min(d > 0 ? d : Integer.MAX_VALUE, video.getCurrentPosition() + ms));
        ended = false;
        video.seekTo(to);
        say((ms > 0 ? "+" : "−") + Math.abs(ms / 1000) + " seconds");
        if (shown) kick();
    }

    private void say(String s) { say(s, 700); }

    private void say(String s, int ms) {
        toastV.setText(s);
        toastV.setVisibility(View.VISIBLE);
        final int mine = ++toastGen;
        h.postDelayed(() -> { if (mine == toastGen) toastV.setVisibility(View.GONE); }, ms);
    }

    private int toastGen;

    private void showControls(boolean on) {
        shown = on;
        scrim.setBackgroundColor(on ? 0x66000000 : 0x00000000);
        for (int i = 0; i < stage.getChildCount(); i++) {
            final View c = stage.getChildAt(i);
            if (!"ctl".equals(c.getTag())) continue;
            if (on) {
                c.setVisibility(View.VISIBLE);
                c.animate().alpha(1f).setDuration(160).withEndAction(null).start();
            } else {
                c.animate().alpha(0f).setDuration(160).withEndAction(() -> { if (!shown) c.setVisibility(View.INVISIBLE); }).start();
            }
        }
        h.removeCallbacks(hide);
        if (on) kick();
    }

    private void kick() {
        h.removeCallbacks(hide);
        if (video != null && video.isPlaying()) h.postDelayed(hide, 3500);
    }

    private void toggle() {
        if (ended) { ended = false; video.seekTo(0); video.start(); userPaused = false; kick(); return; }
        if (video.isPlaying()) { video.pause(); userPaused = true; h.removeCallbacks(hide); }
        else { video.start(); userPaused = false; kick(); }
        playBtn.kind(video.isPlaying() ? Glyph.PAUSE : Glyph.PLAY);
    }

    // ------------------------------------------------------------------ title, actions, up next

    private void buildBody(LinearLayout body) {
        titleV = text("", 18, pTXT, true);
        titleV.setMaxLines(2);
        titleV.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleV.setPadding(dp(14), dp(12), dp(14), 0);
        body.addView(titleV);
        metaV = text("", 12, pSUB, false);
        metaV.setPadding(dp(14), dp(4), dp(14), dp(8));
        body.addView(metaV);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = new LinearLayout(this);
        chips.setPadding(dp(10), 0, dp(10), dp(8));
        speedChip = chip("Speed 1x", v -> speedMenu());
        loopChip = chip("Loop: off", v -> { loop = !loop; loopChip.setText(loop ? "Loop: on" : "Loop: off"); loopChip.setBackground(round(loop ? 0xFF3EA6FF : CARD, 18)); loopChip.setTextColor(loop ? Color.BLACK : WHITE); if (bgOn) pushState(); });
        autoChip = chip("Autoplay: on", v -> { auto = !auto; autoChip.setText(auto ? "Autoplay: on" : "Autoplay: off"); autoChip.setBackground(round(auto ? 0xFF3EA6FF : CARD, 18)); autoChip.setTextColor(auto ? Color.BLACK : WHITE); });
        autoChip.setBackground(round(0xFF3EA6FF, 18));
        autoChip.setTextColor(Color.BLACK);
        aspectChip = chip("Aspect: Fit", v -> {
            aspect = (aspect + 1) % 5;
            video.setMode(aspect);
            aspectChip.setText("Aspect: " + new String[]{"Fit", "Fill", "Stretch", "16:9", "4:3"}[aspect]);
            say(new String[]{"Fit", "Fill (crop)", "Stretch", "16:9", "4:3"}[aspect], 700);
        });
        TextView rot = chip("Rotate", v -> setFull(!full, true));
        TextView subs = chip("Subtitles", v -> trackMenu(false));
        TextView audio = chip("Sound track", v -> trackMenu(true));
        bgChip = chip("Background audio", v -> goBackgroundAudio());
        muteChip = chip("Mute", v -> setMuted(!muted));
        TextView lock = chip("Lock", v -> { locked = true; showControls(false); say("Locked", 1200); });
        sleepChip = chip("Sleep timer", v -> sleepMenu());
        TextView info = chip("Info", v -> info());
        for (TextView t : new TextView[]{speedChip, aspectChip, rot, subs, audio, bgChip, loopChip, autoChip, muteChip, lock, sleepChip, info}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
            lp.rightMargin = dp(8);
            chips.addView(t, lp);
        }

        View line = new View(this);
        line.setBackgroundColor(pCARD);
        body.addView(line, new LinearLayout.LayoutParams(-1, dp(1)));
        TextView up = text("Up next", 15, pTXT, true);
        up.setPadding(dp(14), dp(12), dp(14), dp(6));
        body.addView(up);
        upList = new LinearLayout(this);
        upList.setOrientation(LinearLayout.VERTICAL);
        body.addView(upList, new LinearLayout.LayoutParams(-1, -2));
    }

    private void drawUpNext() {
        upList.removeAllViews();
        for (int i = 0; i < uris.size(); i++) {
            final int at = i;
            final boolean now = i == idx;
            LinearLayout r = new LinearLayout(this);
            r.setPadding(dp(12), dp(6), dp(12), dp(6));
            if (now) r.setBackgroundColor(pCARD);
            FrameLayout tf = new FrameLayout(this);
            final ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(round(pCARD, 8));
            iv.setClipToOutline(true);
            tf.addView(iv, new FrameLayout.LayoutParams(-1, -1));
            Long dl = YtDownloadsActivity.DURS.get(uris.get(i));
            if (dl != null && dl > 0) {
                TextView d = text(YtDownloadsActivity.clock(dl), 10, WHITE, true);
                d.setPadding(dp(4), dp(1), dp(4), dp(1));
                d.setBackground(round(0xCC000000, 4));
                FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
                dlp.setMargins(0, 0, dp(4), dp(4));
                tf.addView(d, dlp);
            }
            loadThumb(uris.get(i), i < thumbs.size() ? thumbs.get(i) : "", iv);
            r.addView(tf, new LinearLayout.LayoutParams(dp(150), dp(84)));
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            tx.setPadding(dp(12), 0, 0, 0);
            TextView n = text(clean(names.get(i)), 14, pTXT, true);
            n.setMaxLines(3);
            n.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tx.addView(n);
            String ch = i < chans.size() ? chans.get(i) : "";
            TextView m = text(now ? "Now playing" : (ch == null || ch.isEmpty() ? "Downloaded" : ch), 12, now ? RED : pSUB, now);
            m.setPadding(0, dp(3), 0, 0);
            tx.addView(m);
            r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            r.setOnClickListener(v -> { if (at != idx) play(at); });
            upList.addView(r, new LinearLayout.LayoutParams(-1, -2));
        }
    }

    private void loadThumb(final String uri, final String remote, final ImageView iv) {
        Bitmap c = YtDownloadsActivity.THUMBS.get(uri);
        if (c != null) { iv.setImageBitmap(c); return; }
        // the video's own picture (the same one the list shows) comes first; a frame of the file is the fallback
        if (remote != null && remote.startsWith("http")) {
            Bitmap rc = YtDownloadsActivity.THUMBS.get(remote);
            if (rc != null) { iv.setImageBitmap(rc); return; }
            if (YtDownloadsActivity.online(this)) { YtDownloadsActivity.loadRemote(this, thumbPool, remote, iv); }
        }
        try {
            thumbPool.execute(() -> {
                if (remote != null && remote.startsWith("http") && YtDownloadsActivity.THUMBS.get(remote) != null) return;
                Bitmap bm = null;
                try {
                    Uri u = Uri.parse(uri);
                    if (Build.VERSION.SDK_INT >= 29 && "content".equals(u.getScheme())) {
                        try { bm = getContentResolver().loadThumbnail(u, new Size(480, 270), null); } catch (Exception ignored) { }
                    }
                    if (bm == null) {
                        MediaMetadataRetriever r = new MediaMetadataRetriever();
                        if ("content".equals(u.getScheme())) r.setDataSource(this, u); else r.setDataSource(u.getPath() != null ? u.getPath() : uri);
                        bm = r.getFrameAtTime(1000000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (bm == null) bm = r.getFrameAtTime(-1);
                        if (bm == null) bm = r.getFrameAtTime(0);
                        r.release();
                        if (bm != null && bm.getWidth() > 480) bm = Bitmap.createScaledBitmap(bm, 480, Math.max(1, bm.getHeight() * 480 / bm.getWidth()), true);
                    }
                } catch (Throwable ignored) { }
                if (bm == null) return;
                YtDownloadsActivity.THUMBS.put(uri, bm);
                final Bitmap fb = bm;
                runOnUiThread(() -> { if (!isDestroyed()) iv.setImageBitmap(fb); });
            });
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------ playing

    private void play(int at) {
        if (at != lastPlayedIdx) {
            lastPlayedIdx = at;
            refreshTries = 0;
            triedClients.clear();
            resumeAtMs = 0;
            origVideoUrl = uris.get(at);
            curHeaders = getIntent().getStringExtra("headers");
            if (curHeaders == null) curHeaders = "";
            curAudio = getIntent().getStringExtra("audio_uri");
            if (curAudio == null) curAudio = "";
            origAudioUrl = curAudio;
            curAudioHeaders = getIntent().getStringExtra("audio_headers");
            if (curAudioHeaders == null) curAudioHeaders = "";
            curClient = getIntent().getStringExtra("client");
            if (curClient == null) curClient = "";
        }
        idx = at;
        ended = false;
        userPaused = false;
        String name = names.get(at);
        titleV.setText(clean(name));
        String ch = at < chans.size() ? chans.get(at) : "";
        metaV.setText((ch == null || ch.isEmpty() ? "Downloaded video" : ch) + "  ·  " + (at + 1) + " of " + uris.size());
        speedChip.setText("Speed " + (speed == (int) speed ? String.valueOf((int) speed) : String.valueOf(speed)) + "x");
        spinner.setVisibility(View.VISIBLE);
        seek.setProgress(0);
        drawUpNext();
        video.setOnEnded(() -> {
            if (loop) { video.seekTo(0); video.start(); return; }
            if (auto && idx < uris.size() - 1) { play(idx + 1); return; }
            ended = true;
            showControls(true);
        });
        final String src = uris.get(at);
        // a new picture surface for every video: reusing the old one made big (1440p / 4K) files fail right after another video
        stage.removeView(video);
        video.stopPlayback();
        video = new PlayerView(this);
        stage.addView(video, 0, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        final PlayerView pv = video;
        pv.setMode(aspect);
        subView.setVisibility(View.GONE);
        pv.setOnCues(t -> runOnUiThread(() -> {
            String x = t == null ? "" : t.toString().trim();
            subView.setText(x);
            subView.setVisibility(x.isEmpty() ? View.GONE : View.VISIBLE);
        }));
        final int token = ++playToken;
        final int startAt = resumeAtMs;
        resumeAtMs = 0;
        h.postDelayed(() -> {
            if (token != playToken || isDestroyed()) return;
            pv.setOnEnded(() -> {
                if (loop) { pv.seekTo(0); pv.start(); return; }
                if (auto && idx < uris.size() - 1) { play(idx + 1); return; }
                ended = true;
                showControls(true);
            });
            java.util.Map<String, String> hm = null;
            if (curHeaders != null && !curHeaders.isEmpty() && src.startsWith("http")) {
                hm = new java.util.HashMap<>();
                for (String ln : curHeaders.split("\\n")) { int c = ln.indexOf(':'); if (c > 0) hm.put(ln.substring(0, c).trim(), ln.substring(c + 1).trim()); }
            }
            java.util.Map<String, String> ahm = null;
            if (curAudioHeaders != null && !curAudioHeaders.isEmpty() && curAudio != null && curAudio.startsWith("http")) {
                ahm = new java.util.HashMap<>();
                for (String ln : curAudioHeaders.split("\\n")) { int c = ln.indexOf(':'); if (c > 0) ahm.put(ln.substring(0, c).trim(), ln.substring(c + 1).trim()); }
            }
            pv.audioSlave = curAudio == null || curAudio.isEmpty() || !src.startsWith("http") ? null : curAudio;
            pv.audioSlaveHeaders = ahm;
            boolean ok = pv.playMedia(Uri.parse(src), hm, startAt, () -> {
                if (token != playToken) return;
                refreshTries = 0;
                spinner.setVisibility(View.GONE);
                if (speed != 1f) pv.setRate(speed);
                if (muted) pv.setVolumePct(0);
                if (bgOn) BgPlayService.refresh(YtPlayerActivity.this, clean(src.equals(uris.get(idx)) ? names.get(idx) : ""), true);
                long d = pv.getDuration();
                if (d > 0) YtDownloadsActivity.DURS.put(src, d);
                fitStage();
                kick();
            }, () -> {
                if (token != playToken) return;
                spinner.setVisibility(View.GONE);
                String why = pv.lastError();
                final String pg = getIntent().getStringExtra("page");
                if (refreshTries < 12 && pg != null && !pg.isEmpty() && src.startsWith("http") && (Segmented.googlevideo(src) || src.contains(".m3u8"))) {
                    final int attempt = ++refreshTries;
                    resumeAtMs = Math.max(0, pv.getCurrentPosition());
                    spinner.setVisibility(View.VISIBLE);
                    say(attempt == 1 ? "Switching to a smoother link…" : "Trying backup stream…", 4500);
                    // Mark the client that just failed so the very first refresh rotates to a different client.
                    if (curClient != null && !curClient.isEmpty()) triedClients.add(curClient);
                    if (triedClients.size() >= 6) triedClients.clear();
                    final String wantV = origVideoUrl != null && !origVideoUrl.isEmpty() ? origVideoUrl : src;
                    final String wantA = origAudioUrl != null && !origAudioUrl.isEmpty() ? origAudioUrl : curAudio;
                    final java.util.Set<String> skip = new java.util.LinkedHashSet<>(triedClients);
                    final boolean allowFallbackHls = attempt >= 2;
                    new Thread(() -> {
                        final Segmented.Fresh fr = Segmented.freshFor(YtPlayerActivity.this, pg, wantV, wantA, 0, skip, allowFallbackHls);
                        runOnUiThread(() -> {
                            if (token != playToken || isDestroyed()) return;
                            if (fr == null) { spinner.setVisibility(View.GONE); say("This video can't be played" + (why.isEmpty() ? "" : "\n" + why), 8000); return; }
                            if (fr.client != null && !fr.client.isEmpty()) {
                                curClient = fr.client;
                                triedClients.add(fr.client);
                            }
                            uris.set(at, fr.url);
                            curHeaders = fr.headers == null ? "" : fr.headers;
                            curAudio = fr.audioUrl == null ? "" : fr.audioUrl;
                            curAudioHeaders = fr.audioHeaders == null ? "" : fr.audioHeaders;
                            getIntent().putExtra("headers", curHeaders);
                            getIntent().putExtra("audio_uri", curAudio);
                            getIntent().putExtra("audio_headers", curAudioHeaders);
                            getIntent().putExtra("client", curClient);
                            play(at);
                        });
                    }).start();
                    return;
                }
                say("This video can't be played" + (why.isEmpty() ? "" : "\n" + why), 8000);
            });
            if (!ok) { spinner.setVisibility(View.GONE); say("Cannot start the player"); }
        }, 120);
        showControls(true);
    }

    /** Wide video: 16:9. Vertical video: a taller picture, like the YouTube app, so it is not a thin strip. */
    private void fitStage() {
        if (full || video == null) return;
        int vw = video.getVideoW(), vh = video.getVideoH();
        if (vw <= 0 || vh <= 0) return;
        int w = getResources().getDisplayMetrics().widthPixels, sh = getResources().getDisplayMetrics().heightPixels;
        int hh = vw >= vh ? Math.round(w * 9f / 16f) : Math.min(Math.round(w * 1.25f), Math.round(sh * 0.62f));
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) stage.getLayoutParams();
        if (lp.height != hh) { lp.height = hh; stage.setLayoutParams(lp); }
    }

    private void step(int d) {
        int n = idx + d;
        if (n < 0) { video.seekTo(0); return; }
        if (n >= uris.size()) { say("Last video"); return; }
        play(n);
    }

    private void speedMenu() {
        final float[] v = {0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f};
        String[] t = new String[v.length];
        int cur = 3;
        for (int i = 0; i < v.length; i++) { t[i] = v[i] == 1f ? "Normal" : v[i] + "x"; if (v[i] == speed) cur = i; }
        new AlertDialog.Builder(this, YtDownloadsActivity.dlg()).setTitle("Playback speed")
                .setSingleChoiceItems(t, cur, (d, w) -> {
                    speed = v[w];
                    video.setRate(speed);
                    speedChip.setText("Speed " + (speed == 1f ? "1" : String.valueOf(speed)) + "x");
                    d.dismiss();
                }).show();
    }

    private void trackMenu(final boolean audio) {
        if (video == null) return;
        final java.util.List<Integer> ids = new ArrayList<>();
        final java.util.List<String> nm = video.trackNames(audio, ids);
        if (!audio) { nm.add("Add subtitle file…"); ids.add(-99); }
        if (nm.isEmpty()) { say("No sound track", 1200); return; }
        int cur = video.currentTrack(audio), sel = -1;
        for (int i = 0; i < ids.size(); i++) if (ids.get(i) == cur) sel = i;
        new AlertDialog.Builder(this, YtDownloadsActivity.dlg()).setTitle(audio ? "Sound track / language" : "Subtitles")
                .setSingleChoiceItems(nm.toArray(new String[0]), sel, (d, i) -> {
                    d.dismiss();
                    if (ids.get(i) == -99) startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), 77);
                    else video.selectTrack(audio, ids.get(i));
                }).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 77 && res == RESULT_OK && data != null && data.getData() != null && video != null) {
            video.addSubtitle(data.getData());
            say("Subtitles loaded", 1500);
        }
    }

    private void sleepMenu() {
        final String[] n = {"Off", "10 minutes", "20 minutes", "30 minutes", "60 minutes", "90 minutes"};
        final int[] m = {0, 10, 20, 30, 60, 90};
        new AlertDialog.Builder(this, YtDownloadsActivity.dlg()).setTitle("Sleep timer").setItems(n, (d, w) -> {
            sleepAt = m[w] == 0 ? 0 : System.currentTimeMillis() + m[w] * 60000L;
            sleepChip.setText(m[w] == 0 ? "Sleep timer" : "Sleep: " + m[w] + " min");
            say(m[w] == 0 ? "Sleep timer off" : "Pauses in " + m[w] + " minutes", 1500);
        }).show();
    }

    private void setMuted(boolean m) {
        muted = m;
        if (video != null) video.setVolumePct(muted ? 0 : 100);
        muteChip.setText(muted ? "Unmute" : "Mute");
        if (muteBtn != null) muteBtn.setKind(muted ? Ico.MUTE : Ico.VOL);
        muteChip.setBackground(round(muted ? 0xFF3EA6FF : CARD, 18));
        muteChip.setTextColor(muted ? Color.BLACK : WHITE);
        if (bgOn) pushState();
    }

    // ---- background playback: notification only while the app is in the background and something plays

    private void pushState() { BgPlayService.state(this, curMode, muted, loop); }

    private void startBg() {
        if (bgOn) { BgPlayService.refresh(this, clean(names.get(idx)), video != null && video.isPlaying()); return; }
        bgOn = true;
        BgPlayService.target = YtPlayerActivity.class;
        rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if (BgPlayService.CLOSE.equals(a)) { stopBg(); if (video != null) video.pause(); finish(); return; }
                if (BgPlayService.NEXT.equals(a)) { step(1); return; }
                if (BgPlayService.MUTE.equals(a)) { setMuted(!muted); return; }
                if (BgPlayService.LOOP.equals(a)) { loop = !loop; loopChip.setText(loop ? "Loop: on" : "Loop: off"); pushState(); return; }
                if (video != null) { if (video.isPlaying()) video.pause(); else video.start(); }
                BgPlayService.refresh(YtPlayerActivity.this, clean(names.get(idx)), video != null && video.isPlaying());
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(BgPlayService.TOGGLE); f.addAction(BgPlayService.CLOSE); f.addAction(BgPlayService.NEXT); f.addAction(BgPlayService.MUTE); f.addAction(BgPlayService.LOOP);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED); else registerReceiver(rx, f);
        BgPlayService.start(this);
        BgPlayService.refresh(this, clean(names.get(idx)), true);
        pushState();
    }

    private void stopBg() {
        if (!bgOn) return;
        bgOn = false;
        try { unregisterReceiver(rx); } catch (Exception ignored) { }
        BgPlayService.stop(this);
    }

    /** "Background audio": keep the sound going, leave the app, notification shows the controls. */
    private void goBackgroundAudio() {
        if (video == null) return;
        curMode = "audio";
        if (!video.isPlaying()) video.start();
        startBg();
        say("Playing in the background", 1500);
        moveTaskToBack(true);
    }

    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        if (in.getBooleanExtra("pipnow", false)) { in.removeExtra("pipnow"); curMode = "pip"; startBg(); userPaused = false; enterPipNow(); }
    }

    private void enterPipNow() {
        try {
            int vw = Math.max(1, video.getVideoW()), vh = Math.max(1, video.getVideoH());
            float r = Math.max(0.42f, Math.min(2.38f, vw / (float) vh));
            enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(new Rational(Math.round(r * 100), 100)).build());
        } catch (Throwable ignored) { say("Allow picture-in-picture for this app in Android settings", 2500); }
    }

    private void info() {
        StringBuilder b = new StringBuilder();
        b.append(clean(names.get(idx)));
        if (video.getVideoW() > 0) b.append("\n\nPicture: ").append(video.getVideoW()).append(" x ").append(video.getVideoH());
        if (video.getDuration() > 0) b.append("\nLength: ").append(YtDownloadsActivity.clock(video.getDuration()));
        String mi = video.mediaInfo();
        if (!mi.isEmpty()) b.append("\n\n").append(mi);
        new AlertDialog.Builder(this, YtDownloadsActivity.dlg()).setTitle("Video details").setMessage(b.toString()).setPositiveButton("OK", null).show();
    }

    // ------------------------------------------------------------------ helpers

    private static String clean(String n) {
        if (n == null) return "";
        int dot = n.lastIndexOf('.');
        return dot > 0 && n.length() - dot <= 5 ? n.substring(0, dot) : n;
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private TextView chip(String s, View.OnClickListener l) {
        TextView t = text(s, 13, WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), 0, dp(14), 0);
        t.setBackground(round(CARD, 18));
        t.setOnClickListener(l);
        return t;
    }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }
}
