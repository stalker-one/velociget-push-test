package io.encodaldev.idm;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.IntentFilter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.media.AudioManager;
import android.os.Handler;
import android.os.Looper;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Plays a video or song, shows a picture or a text file, from a link (before downloading) or from the downloaded file. */
public class PreviewActivity extends Activity {
    private FrameLayout stage;
    private ProgressBar spinner;
    private TextView message;
    private PlayerView video;
    private Ico ccTop, auTop, moreTop;
    private View pipTop;
    private LinearLayout topWrap, strip;
    private HorizontalScrollView stripScroll;
    private TextView hwBtn;
    private boolean loop, shuffle, night, bgPlay = true;
    private int abState, abA, abB, aspect;
    private View nightView;
    private long sleepAt;
    private android.media.audiofx.Equalizer eq;
    private android.media.audiofx.LoudnessEnhancer boost;
    private boolean isImage, slide;
    private boolean inPip, bgOn, audioOnly, renderSeen;
    private BroadcastReceiver rx;

    private void startBg() {
        if (bgOn) return;
        bgOn = true;
        BgPlayService.target = PreviewActivity.class;
        rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if (BgPlayService.CLOSE.equals(a)) { finish(); return; }
                if (BgPlayService.NEXT.equals(a)) { step(1); return; }
                if (BgPlayService.MUTE.equals(a)) { setMuted(!muted); return; }
                if (BgPlayService.LOOP.equals(a)) { loop = !loop; lit("loop", loop); pushState(); return; }
                if (video != null) { if (video.isPlaying()) video.pause(); else video.start(); }
                BgPlayService.refresh(PreviewActivity.this, title == null ? "Playing" : title, video != null && video.isPlaying());
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(BgPlayService.TOGGLE);
        f.addAction(BgPlayService.CLOSE);
        f.addAction(BgPlayService.NEXT);
        f.addAction(BgPlayService.MUTE);
        f.addAction(BgPlayService.LOOP);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED); else registerReceiver(rx, f);
        BgPlayService.start(this);
        BgPlayService.refresh(this, title == null ? "Playing" : title, true);
        pushState();
    }

    private String curMode = "audio";
    private void pushState() { BgPlayService.state(this, curMode, muted, loop); }

    private void setMuted(boolean m) {
        muted = m;
        try { if (video != null) video.setVolumePct(muted ? 0 : 100); } catch (Exception ignored) { }
        lit("mute", muted);
        pushState();
    }

    /** Background AUDIO mode: leave the app, sound only, notification says "Background playing". */
    private void goBackgroundAudio() {
        if (video == null) return;
        curMode = "audio";
        audioOnly = false;
        startBg();
        pushState();
        if (!video.isPlaying()) video.start();
        toast("Background audio — playing with the screen off");
        moveTaskToBack(true);
    }

    /** Mini window (picture-in-picture) mode: floating video, notification says "Mini window". */
    private void goMiniWindow() {
        if (Build.VERSION.SDK_INT < 26) { toast("Mini window needs Android 8 or newer"); return; }
        curMode = "pip";
        startBg();
        pushState();
        try { enterPip(); } catch (Exception e) { toast("Allow picture-in-picture for this app in Android settings"); }
    }

    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        setIntent(in);
        if (in.getBooleanExtra("pipnow", false)) { in.removeExtra("pipnow"); goMiniWindow(); }
    }
    private String uri, mime, title;
    private String curAudioHeaders = "", curClient = "";
    private int ytRefreshTries;
    private final java.util.Set<String> triedClients = new java.util.LinkedHashSet<>();
    private boolean cachedTry;
    private java.util.ArrayList<String> plUris, plNames, plMimes;
    private int plIdx;
    private TextView titleView;
    private boolean muted, locked, shown = true, fullscreen, seeking;
    private boolean holdFast; private float holdY0, holdRate = 2f;
    private float speed = 1f;
    private int swipeSeekMs;
    private final Handler progress = new Handler(Looper.getMainLooper());
    private LinearLayout panel, bar;
    private SeekBar seek;
    private TextView cur, dur, hud, playBtn, muteBtn, speedBtn, lockBtn, unlockBtn;
    private final Runnable hide = () -> showControls(false);
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (video != null && !seeking) {
                int d = video.getDuration(), p = video.getCurrentPosition();
                if (d > 0) { seek.setMax(d); seek.setProgress(p); dur.setText(clock(d)); }
                cur.setText(clock(p));
                if (abState == 2 && p >= abB) video.seekTo(abA);
                ((Ico) playBtn).setKind(video.isPlaying() ? Ico.PAUSE : Ico.PLAY);
                if (viz != null) viz.setPlaying(video.isPlaying());
                if (eqBars != null) eqBars.setPlaying(video.isPlaying());
            }
            progress.postDelayed(this, 400);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        uri = getIntent().getStringExtra("uri");
        mime = getIntent().getStringExtra("mime");
        title = getIntent().getStringExtra("title");
        if (uri == null && getIntent().getData() != null) { // "Open with IDM By Encodal" from another app / file manager
            Uri d0 = getIntent().getData();
            uri = d0.toString();
            mime = getIntent().getType();
            String nm = d0.getLastPathSegment();
            try (android.database.Cursor c = getContentResolver().query(d0, new String[]{"_display_name"}, null, null, null)) {
                if (c != null && c.moveToFirst() && c.getString(0) != null) nm = c.getString(0);
            } catch (Exception ignored) { }
            title = nm;
        }
        final String headers = getIntent().getStringExtra("headers");
        curAudioHeaders = getIntent().getStringExtra("audio_headers");
        if (curAudioHeaders == null) curAudioHeaders = "";
        curClient = getIntent().getStringExtra("client");
        if (curClient == null) curClient = "";
        plUris = getIntent().getStringArrayListExtra("pl_uris");
        plNames = getIntent().getStringArrayListExtra("pl_names");
        plMimes = getIntent().getStringArrayListExtra("pl_mimes");
        plIdx = getIntent().getIntExtra("pl_index", 0);
        startAtMs = getIntent().getIntExtra("start_ms", 0);
        pendingPip = getIntent().getBooleanExtra("pipnow", false);
        if (uri == null) { finish(); return; }
        if (mime == null) mime = "";

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);

        bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(4), dp(4), dp(14));
        bar.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xCC000000, 0x00000000}));
        eqBars = new EqBars(this);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(dp(20), dp(20));
        elp.leftMargin = dp(14); elp.rightMargin = dp(10);
        bar.addView(eqBars, elp);
        TextView t = new TextView(this);
        t.setText(title == null || title.isEmpty() ? "Preview" : title);
        t.setTextColor(Color.WHITE);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.MARQUEE);
        t.setMarqueeRepeatLimit(-1);
        t.setSelected(true);
        titleView = t;
        subTitle = new TextView(this);   // kept for status messages, not shown
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        // flat icon row, like the reference player: info, audio, subtitles, speed, timer, more, close
        Ico info = new Ico(this, Ico.INFO);
        info.setOnClickListener(v -> new android.app.AlertDialog.Builder(this).setTitle(title == null ? "Details" : title)
                .setMessage("Source: " + uri + (video != null && video.getVideoW() > 0 ? "\nPicture: " + video.getVideoW() + " x " + video.getVideoH() : "")
                        + (video != null && video.getDuration() > 0 ? "\nLength: " + clock(video.getDuration()) : "")
                        + (video != null && !video.mediaInfo().isEmpty() ? "\n\n" + video.mediaInfo() : ""))
                .setPositiveButton("OK", null).show());
        hwBtn = info;
        pipTop = info;
        addTopIcon(info);
        auTop = new Ico(this, Ico.TRACKS);
        auTop.setOnClickListener(v -> audioMenu());
        addTopIcon(auTop);
        ccTop = new Ico(this, Ico.CC);
        ccTop.setOnClickListener(v -> subMenu());
        addTopIcon(ccTop);
        Ico spd = new Ico(this, Ico.SPEED);
        spd.setOnClickListener(v -> speedMenu());
        addTopIcon(spd);
        Ico tmr = new Ico(this, Ico.TIMER);
        tmr.setOnClickListener(v -> sleepMenu());
        addTopIcon(tmr);
        moreTop = new Ico(this, Ico.MORE);
        moreTop.setOnClickListener(v -> { stripScroll.setVisibility(stripScroll.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE); kick(); });
        addTopIcon(moreTop);
        Ico close = new Ico(this, Ico.BACK);
        close.setRotation(-90);
        close.setPadding(dp(9), dp(9), dp(9), dp(9));
        close.setBackground(glass(20, true));
        close.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(dp(38), dp(38));
        clp.leftMargin = dp(4); clp.rightMargin = dp(10);
        bar.addView(close, clp);
        topWrap = new LinearLayout(this);
        topWrap.setOrientation(LinearLayout.VERTICAL);
        topWrap.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        strip = new LinearLayout(this);
        buildStrip();
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setBackgroundColor(0x99000000);
        hs.addView(strip);
        hs.setTag("strip");
        topWrap.addView(hs, new LinearLayout.LayoutParams(-1, -2));
        stripScroll = hs;
        hs.setVisibility(View.GONE);

        stage = new FrameLayout(this);
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        spinner = new ProgressBar(this);
        stage.addView(spinner, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        message = new TextView(this);
        message.setTextColor(0xFFCBD5E1);
        message.setGravity(Gravity.CENTER);
        message.setPadding(dp(24), dp(24), dp(24), dp(24));
        message.setVisibility(View.GONE);
        stage.addView(message, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        setContentView(root);

        String ext = "";
        String name = (title == null ? "" : title).toLowerCase(Locale.US);
        int d = name.lastIndexOf('.');
        if (d >= 0) ext = name.substring(d + 1);
        String m = mime.toLowerCase(Locale.US);
        if (m.startsWith("video/") || m.startsWith("audio/") || ext.matches("mp4|m4v|webm|mkv|mov|3gp|mp3|m4a|aac|ogg|opus|wav|flac")) playMedia(headers, m.startsWith("audio/") || ext.matches("mp3|m4a|aac|ogg|opus|wav|flac"));
        else if (m.startsWith("image/") || ext.matches("jpg|jpeg|png|gif|webp|bmp")) showImage(headers);
        else if (m.startsWith("text/") || ext.matches("txt|log|md|json|csv|xml")) showText(headers);
        else { imageBar(); say("This file type cannot be previewed here.\nTap \"Open with…\" to use another app."); }
    }


    // ---- audio tracks, subtitles, playlist ----

    private TextView subView;

    private void trackMenu() {
        final java.util.List<String> items = new java.util.ArrayList<>();
        final java.util.List<Runnable> acts = new java.util.ArrayList<>();
        items.add("Audio track / language");
        acts.add(this::audioMenu);
        items.add("Subtitles");
        acts.add(this::subMenu);
        if (plUris != null && plUris.size() > 1) {
            items.add("Playlist (" + plUris.size() + " files)");
            acts.add(this::playlistMenu);
        }
        items.add("Playback speed");
        acts.add(() -> {
            final String[] n = {"0.5×", "0.75×", "1×  normal", "1.25×", "1.5×", "2×"};
            final float[] f = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
            new android.app.AlertDialog.Builder(this).setTitle("Speed").setItems(n, (d, i) -> { setSpeed(f[i]); toast("Speed " + f[i] + "×"); }).show();
        });
        new android.app.AlertDialog.Builder(this).setTitle("Player").setItems(items.toArray(new String[0]), (d, i) -> acts.get(i).run()).show();
    }

    private static String langName(String code) {
        if (code == null || code.isEmpty() || code.equals("und")) return "";
        try { return new Locale(code).getDisplayLanguage(); } catch (Exception e) { return code; }
    }

    private void trackMenu(final boolean audio) {
        if (video == null) return;
        final java.util.List<Integer> ids = new java.util.ArrayList<>();
        final java.util.List<String> names = video.trackNames(audio, ids);
        if (!audio) { names.add("Add subtitle file…"); ids.add(-99); }
        if (names.isEmpty() || (audio && names.size() < 1)) { toast(audio ? "No audio tracks" : "No subtitles in this file"); return; }
        int cur = video.currentTrack(audio), sel = -1;
        for (int i = 0; i < ids.size(); i++) if (ids.get(i) == cur) sel = i;
        new android.app.AlertDialog.Builder(this).setTitle(audio ? "Audio track / language" : "Subtitles")
                .setSingleChoiceItems(names.toArray(new String[0]), sel, (d, i) -> {
                    d.dismiss();
                    if (ids.get(i) == -99) {
                        Intent in = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);
                        startActivityForResult(in, 77);
                    } else video.selectTrack(audio, ids.get(i));
                }).show();
    }

    private void audioMenu() { trackMenu(true); }

    private void subMenu() { trackMenu(false); }

    private void ensureSubView() {
        if (subView != null) return;
        subView = new TextView(this);
        subView.setTextColor(Color.WHITE);
        subView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        subView.setGravity(Gravity.CENTER);
        subView.setShadowLayer(6, 0, 0, Color.BLACK);
        subView.setBackgroundColor(0x66000000);
        subView.setPadding(dp(10), dp(4), dp(10), dp(4));
        subView.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(150);
        stage.addView(subView, lp);
        video.setOnCues(t -> runOnUiThread(() -> {
            String s = t == null ? "" : t.toString().trim();
            subView.setText(s);
            subView.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        }));
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == 77 && res == RESULT_OK && data != null && data.getData() != null && video != null) {
            ensureSubView();
            video.addSubtitle(data.getData());
            toast("Subtitles loaded");
        }
    }

    private void playlistMenu() {
        new android.app.AlertDialog.Builder(this).setTitle("Playlist").setSingleChoiceItems(plNames.toArray(new String[0]), plIdx, (d, w) -> {
            step(w - plIdx);
            d.dismiss();
        }).show();
    }

    /** Next / previous file of the playlist (files opened from the Files screen). */
    private void step(int d) {
        if (plUris == null) return;
        int n = plIdx + d;
        if (shuffle && plUris.size() > 1) { do { n = (int) (Math.random() * plUris.size()); } while (n == plIdx); }
        if (n < 0 || n >= plUris.size()) return;
        String nm = plMimes == null || n >= plMimes.size() ? "" : plMimes.get(n);
        boolean nextVideo = nm.startsWith("video/") || nm.startsWith("audio/");
        if (video == null || !nextVideo) { // pictures (or a change between picture and video): open the neighbour in a fresh screen
            Intent i = new Intent(getIntent()).putExtra("uri", plUris.get(n)).putExtra("mime", nm).putExtra("title", plNames.get(n)).putExtra("pl_index", n).putExtra("slide", slide);
            startActivity(i);
            finish();
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
            return;
        }
        plIdx = n;
        uri = plUris.get(n);
        mime = plMimes.get(n);
        title = plNames.get(n);
        titleView.setText(title);
        message.setVisibility(View.GONE);
        spinner.setVisibility(View.VISIBLE);
        video.stopPlayback();
        if (subView != null) { stage.removeView(subView); subView = null; }
        ensureSubView();
        engineMode = false; playUri = null; cachedTry = false;
        ytRefreshTries = 0; triedClients.clear(); curClient = ""; curAudioHeaders = "";
        startEngine(getIntent().getStringExtra("headers"), 0);
    }


    // ---- MX-style controls: gestures, mute, speed, lock, rotate / full screen ----

    private static String clock(int ms) {
        int s = Math.max(0, ms) / 1000, h = s / 3600, m = s / 60 % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, s % 60) : String.format(Locale.US, "%02d:%02d", m, s % 60);
    }

    private TextView ctl(String t, View.OnClickListener l) {
        int k = "🔓".equals(t) ? Ico.UNLOCK : "🔊".equals(t) ? Ico.VOL : "⏪".equals(t) ? Ico.BACK10 : "⏸".equals(t) ? Ico.PAUSE
                : "⏩".equals(t) ? Ico.FWD10 : "⛶".equals(t) ? Ico.FULL : "cc".equals(t) ? Ico.CC : "list".equals(t) ? Ico.LIST : "prev".equals(t) ? Ico.PREV : "next".equals(t) ? Ico.NEXT : "aspect".equals(t) ? Ico.ASPECT : "rot".equals(t) ? Ico.ROTATE : "pip".equals(t) ? Ico.PIP : 0;
        TextView v;
        if (k != 0) {
            v = new Ico(this, k);
            v.setMinimumHeight(dp(44));
        } else {
            v = new TextView(this);
            v.setText(t);
            v.setTextColor(Color.WHITE);
            v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            v.setTypeface(Typeface.DEFAULT_BOLD);
            v.setGravity(Gravity.CENTER);
        }
        v.setPadding(dp(10), dp(10), dp(10), dp(10));
        v.setOnClickListener(x -> { l.onClick(x); kick(); });
        return v;
    }


    // ---- tool strip (MX-style) ----

    private final java.util.List<TextView> stripIcons = new java.util.ArrayList<>();

    private void toolItem(int kind, String label, View.OnClickListener l, String tag) {
        LinearLayout it = new LinearLayout(this);
        it.setOrientation(LinearLayout.VERTICAL);
        it.setGravity(Gravity.CENTER);
        it.setPadding(dp(4), dp(8), dp(4), dp(8));
        Ico ic = new Ico(this, kind);
        ic.setTag(tag);
        it.addView(ic, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        it.addView(t, new LinearLayout.LayoutParams(dp(68), -2));
        it.setOnClickListener(v -> { l.onClick(v); kick(); });
        strip.addView(it, new LinearLayout.LayoutParams(dp(72), -2));
    }

    private void lit(String tag, boolean on) {
        for (int i = 0; i < strip.getChildCount(); i++) {
            View c = ((LinearLayout) strip.getChildAt(i)).getChildAt(0);
            if (tag.equals(c.getTag())) {
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                g.setColor(on ? 0xFF1D4ED8 : 0x00000000);
                c.setBackground(g);
            }
        }
    }

    private void buildStrip() {
        toolItem(Ico.MOON, "Night mode", v -> {
            night = !night;
            if (nightView == null) {
                nightView = new View(this);
                nightView.setBackgroundColor(0xAA000000);
                nightView.setClickable(false);
                stage.addView(nightView, 1, new FrameLayout.LayoutParams(-1, -1));
            }
            nightView.setVisibility(night ? View.VISIBLE : View.GONE);
            lit("night", night);
        }, "night");
        toolItem(Ico.SHUFFLE, "Shuffle", v -> {
            if (plUris == null || plUris.size() < 2) { toast("Open a folder with several files to shuffle"); return; }
            shuffle = !shuffle;
            lit("shuffle", shuffle);
            toast(shuffle ? "Shuffle on" : "Shuffle off");
        }, "shuffle");
        toolItem(Ico.LOOP, "Loop", v -> { loop = !loop; lit("loop", loop); toast(loop ? "Repeat this video" : "Repeat off"); if (bgOn) pushState(); }, "loop");
        toolItem(Ico.VOL, "Mute", v -> {
            setMuted(!muted);
            ((Ico) ((LinearLayout) v).getChildAt(0)).setKind(muted ? Ico.MUTE : Ico.VOL);
            lit("mute", muted);
        }, "mute");
        toolItem(Ico.TIMER, "Sleep timer", v -> sleepMenu(), "sleep");
        toolItem(Ico.ABREP, "A - B repeat", v -> {
            if (video == null) return;
            if (abState == 0) { abA = video.getCurrentPosition(); abState = 1; toast("A set — tap again to set B"); }
            else if (abState == 1) { abB = video.getCurrentPosition(); if (abB <= abA + 500) { toast("B must be later than A"); return; } abState = 2; toast("Repeating A – B"); }
            else { abState = 0; toast("A – B repeat off"); }
            lit("ab", abState == 2);
        }, "ab");
        toolItem(Ico.FX, "Volume boost", v -> boostMenu(), "fx");
        toolItem(Ico.EQ, "Equalizer", v -> eqMenu(), "eq");
        toolItem(Ico.SPEED, "Speed", v -> speedMenu(), "speed");
        toolItem(Ico.PIP, "Mini player", v -> {
            goMiniWindow();
        }, "pip");
        toolItem(Ico.CAMERA, "Screenshot", v -> screenshot(), "shot");
        toolItem(Ico.HEADSET, "Background audio", v -> goBackgroundAudio(), "bg");
        if (plUris != null && plUris.size() > 1) toolItem(Ico.LIST, "Playlist", v -> playlistMenu(), "pl");
        toolItem(Ico.SHARE, "Open with", v -> {
            try {
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), mime.isEmpty() ? "*/*" : mime)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with"));
            } catch (Exception e) { toast("No app can open this file"); }
        }, "ow");
    }

    private void sleepMenu() {
        final String[] n = {"Off", "15 minutes", "30 minutes", "45 minutes", "60 minutes", "After this video"};
        new android.app.AlertDialog.Builder(this).setTitle("Sleep timer").setItems(n, (d, i) -> {
            progress.removeCallbacks(sleepRun);
            sleepAt = 0;
            lit("sleep", i != 0);
            if (i == 0) { toast("Sleep timer off"); return; }
            if (i == 5) { sleepAfter = true; toast("Will stop after this video"); return; }
            sleepAfter = false;
            sleepAt = System.currentTimeMillis() + i * 15L * 60000;
            progress.postDelayed(sleepRun, i * 15L * 60000);
            toast("Stops in " + n[i]);
        }).show();
    }

    private boolean sleepAfter;
    private final Runnable sleepRun = () -> { if (video != null) video.pause(); toast("Sleep timer: stopped"); finish(); };

    private void boostMenu() {
        if (video == null) return;
        final String[] n = {"Off", "+3 dB", "+6 dB", "+9 dB"};
        new android.app.AlertDialog.Builder(this).setTitle("Volume boost").setItems(n, (d, i) -> {
            try {
                if (boost == null) boost = new android.media.audiofx.LoudnessEnhancer(video.getAudioSessionId());
                boost.setTargetGain(i * 300);
                boost.setEnabled(i > 0);
                lit("fx", i > 0);
                toast("Volume boost " + n[i]);
            } catch (Exception e) { toast("Volume boost is not available on this phone"); }
        }).show();
    }

    private void eqMenu() {
        if (video == null) return;
        try {
            if (eq == null) eq = new android.media.audiofx.Equalizer(0, video.getAudioSessionId());
            final short np = eq.getNumberOfPresets();
            final String[] n = new String[np + 1];
            n[0] = "Off";
            for (short i = 0; i < np; i++) n[i + 1] = eq.getPresetName(i);
            new android.app.AlertDialog.Builder(this).setTitle("Equalizer").setItems(n, (d, i) -> {
                try {
                    if (i == 0) eq.setEnabled(false); else { eq.setEnabled(true); eq.usePreset((short) (i - 1)); }
                    lit("eq", i != 0);
                    toast("Equalizer: " + n[i]);
                } catch (Exception e) { toast("Equalizer error"); }
            }).show();
        } catch (Exception e) {
            toast("Equalizer is not available on this phone");
        }
    }

    private void screenshot() {
        if (video == null || Build.VERSION.SDK_INT < 26) { toast("Screenshot needs Android 8 or newer"); return; }
        try {
            final Bitmap bm = Bitmap.createBitmap(Math.max(2, video.getWidth()), Math.max(2, video.getHeight()), Bitmap.Config.ARGB_8888);
            android.view.PixelCopy.request(video, bm, res -> {
                if (res != android.view.PixelCopy.SUCCESS) { toast("Could not capture this frame"); return; }
                try {
                    android.content.ContentValues cv = new android.content.ContentValues();
                    cv.put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, "IDM_" + System.currentTimeMillis() + ".jpg");
                    cv.put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                    cv.put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/IDM By Encodal");
                    Uri u = getContentResolver().insert(android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cv);
                    try (java.io.OutputStream o = getContentResolver().openOutputStream(u)) { bm.compress(Bitmap.CompressFormat.JPEG, 95, o); }
                    toast("Saved to Pictures/IDM By Encodal");
                } catch (Exception e) { toast("Could not save the screenshot"); }
            }, new Handler(Looper.getMainLooper()));
        } catch (Exception e) {
            toast("Could not capture this frame");
        }
    }

    /** Rounded label button with a line icon (used for the player shortcuts). */
    private TextView pill(int kind, String label, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(" " + label);
        t.setTextColor(Color.WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(10), dp(6), dp(10), dp(6));
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x33FFFFFF);
        g.setCornerRadius(dp(20));
        t.setBackground(g);
        final Ico ic = new Ico(this, kind);
        t.setCompoundDrawablePadding(dp(2));
        final android.graphics.drawable.Drawable d = new android.graphics.drawable.Drawable() {
            @Override public void draw(Canvas c) {
                c.save();
                c.translate(getBounds().left, getBounds().top);
                ic.measure(View.MeasureSpec.makeMeasureSpec(getBounds().width(), View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(getBounds().height(), View.MeasureSpec.EXACTLY));
                ic.layout(0, 0, getBounds().width(), getBounds().height());
                ic.draw(c);
                c.restore();
            }
            @Override public void setAlpha(int a) { }
            @Override public void setColorFilter(android.graphics.ColorFilter cf) { }
            @Override public int getOpacity() { return android.graphics.PixelFormat.TRANSLUCENT; }
        };
        d.setBounds(0, 0, dp(18), dp(18));
        t.setCompoundDrawables(d, null, null, null);
        t.setOnClickListener(x -> { l.onClick(x); kick(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(34), 1);
        lp.setMargins(dp(4), dp(4), dp(4), 0);
        t.setLayoutParams(lp);
        return t;
    }

    private void kick() {
        progress.removeCallbacks(hide);
        if (video != null && video.isPlaying()) progress.postDelayed(hide, 3500);
    }

    private void showControls(boolean on) {
        shown = on;
        if (locked) { unlockBtn.setVisibility(on ? View.VISIBLE : View.GONE); panel.setVisibility(View.GONE); topWrap.setVisibility(View.GONE); return; }
        panel.setVisibility(on ? View.VISIBLE : View.GONE);
        topWrap.setVisibility(on ? View.VISIBLE : View.GONE);
        unlockBtn.setVisibility(View.GONE);
        if (on) kick();
    }

    private void setSpeed(float sp) {
        speed = sp;
        try {
            if (video != null) video.setRate(sp);
        } catch (Exception ignored) { }
        if (speedBtn != null) speedBtn.setText(" (" + String.format(Locale.US, "%.1f", sp) + "x)");
    }

    private void toast(String s) {
        hud.setText(s);
        hud.setVisibility(View.VISIBLE);
        hud.removeCallbacks(hudOff);
        hud.postDelayed(hudOff, 700);
    }

    private final Runnable hudOff = () -> hud.setVisibility(View.GONE);

    private void rotate() {
        fullscreen = !fullscreen;
        setRequestedOrientation(fullscreen ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        immersive(fullscreen);
    }

    private void immersive(boolean on) {
        getWindow().getDecorView().setSystemUiVisibility(on
                ? View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                : 0);
    }

    private void seekBy(int ms) {
        if (video == null) return;
        int t = Math.max(0, Math.min(video.getDuration(), video.getCurrentPosition() + ms));
        video.seekTo(t);
        toast((ms > 0 ? "+" : "−") + Math.abs(ms / 1000) + "s   " + clock(t));
    }

    private void attachControls(boolean audio) {
        final AudioManager am = (AudioManager) getSystemService(AUDIO_SERVICE);
        final int vmax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);

        // overlay that catches touches: tap = show/hide, double tap = ±10 s, swipes = brightness / volume / seek
        final View touch = new View(this);
        stage.addView(touch, new FrameLayout.LayoutParams(-1, -1));
        hud = new TextView(this);
        hud.setTextColor(Color.WHITE);
        hud.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        hud.setTypeface(Typeface.DEFAULT_BOLD);
        hud.setBackgroundColor(0x99000000);
        hud.setPadding(dp(18), dp(10), dp(18), dp(10));
        hud.setVisibility(View.GONE);
        stage.addView(hud, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            float startBright, seekDelta;
            int startVol, mode; // 1 brightness, 2 volume, 3 seek

            @Override public boolean onDown(MotionEvent e) {
                mode = 0;
                seekDelta = 0;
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
                toast("▶▶ 2× speed  ·  slide up for 3×");
            }

            @Override public boolean onSingleTapConfirmed(MotionEvent e) { showControls(!shown); return true; }

            @Override public boolean onDoubleTap(MotionEvent e) {
                if (locked) return true;
                float x = e.getX() / Math.max(1, touch.getWidth());
                if (x < 0.35f) seekBy(-10000);
                else if (x > 0.65f) seekBy(10000);
                else if (video.isPlaying()) { video.pause(); showControls(true); } else video.start();
                return true;
            }

            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (locked || a == null || video == null) return false;
                float tx = b.getX() - a.getX(), ty = b.getY() - a.getY();
                if (mode == 0) {
                    if (Math.abs(tx) < dp(14) && Math.abs(ty) < dp(14)) return true;
                    mode = Math.abs(ty) > Math.abs(tx) ? (a.getX() < touch.getWidth() / 2f ? 1 : 2) : 3;
                }
                float h = Math.max(1, touch.getHeight());
                if (mode == 1) {
                    float v = Math.max(0.02f, Math.min(1f, startBright - ty / h * 1.2f));
                    WindowManager.LayoutParams lp = getWindow().getAttributes();
                    lp.screenBrightness = v;
                    getWindow().setAttributes(lp);
                    toast("☀ Brightness " + Math.round(v * 100) + "%");
                } else if (mode == 2) {
                    int v = Math.max(0, Math.min(vmax, Math.round(startVol - ty / h * vmax * 1.2f)));
                    am.setStreamVolume(AudioManager.STREAM_MUSIC, v, 0);
                    toast((v == 0 ? "🔇" : "🔊") + " Volume " + Math.round(v * 100f / vmax) + "%");
                } else {
                    seekDelta = tx / Math.max(1, touch.getWidth()) * 120000f;
                    swipeSeekMs = Math.abs(seekDelta) > 500 ? (int) seekDelta : 0;
                    int t = Math.max(0, Math.min(video.getDuration(), video.getCurrentPosition() + (int) seekDelta));
                    toast((seekDelta >= 0 ? "+" : "−") + Math.abs(Math.round(seekDelta / 1000)) + "s   " + clock(t));
                }
                return true;
            }
        });
        touch.setOnTouchListener((v, e) -> {
            boolean r = gd.onTouchEvent(e);
            if (holdFast) {
                int ac = e.getActionMasked();
                if (ac == MotionEvent.ACTION_MOVE) {
                    float want = holdY0 - e.getY() > dp(60) ? 3f : 2f;
                    if (want != holdRate) { holdRate = want; video.setRate(want); toast("▶▶ " + (int) want + "× speed"); }
                } else if (ac == MotionEvent.ACTION_UP || ac == MotionEvent.ACTION_CANCEL) {
                    holdFast = false;
                    video.setRate(speed);
                }
                return true;
            }
            if (e.getAction() == MotionEvent.ACTION_UP || e.getAction() == MotionEvent.ACTION_CANCEL) {
                finishSwipe();
            }
            return r;
        });

        // bottom panel
        panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xE6000000, 0x00000000}));
        panel.setPadding(dp(16), dp(24), dp(16), dp(10));
        cur = new TextView(this);
        cur.setTextColor(Color.WHITE);
        cur.setText("00:00");
        dur = new TextView(this);
        dur.setTextColor(Color.WHITE);
        dur.setText("00:00");
        speedBtn = new TextView(this);
        speedBtn.setTextColor(0xB3FFFFFF);
        speedBtn.setText(" (1.0x)");
        TextView sl = new TextView(this);
        sl.setTextColor(0xB3FFFFFF);
        sl.setText(" / ");
        for (TextView x : new TextView[]{cur, sl, dur, speedBtn}) {
            x.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
            x.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
        LinearLayout info = new LinearLayout(this);
        info.setGravity(Gravity.CENTER_VERTICAL);
        info.addView(cur); info.addView(sl); info.addView(dur); info.addView(speedBtn);
        panel.addView(info);

        seek = new SeekBar(this);
        seek.setSplitTrack(false);
        seek.setPadding(dp(14), dp(10), dp(14), dp(10));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s2, int p, boolean user) { if (user) cur.setText(clock(p)); }
            public void onStartTrackingTouch(SeekBar s2) { seeking = true; progress.removeCallbacks(hide); }
            public void onStopTrackingTouch(SeekBar s2) { seeking = false; if (video != null) video.seekTo(s2.getProgress()); kick(); }
        });
        try {
            seek.setProgressTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
            seek.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0x55FFFFFF));
            seek.setThumbTintList(android.content.res.ColorStateList.valueOf(Color.WHITE));
        } catch (Throwable ignored) { }
        lockBtn = ctl("🔓", v -> { locked = true; showControls(false); toast("Locked — tap the lock to unlock"); });
        lockBtn.setPadding(dp(6), dp(6), dp(6), dp(6));
        LinearLayout sr = new LinearLayout(this);
        sr.setGravity(Gravity.CENTER_VERTICAL);
        sr.addView(lockBtn, new LinearLayout.LayoutParams(dp(34), dp(34)));
        sr.addView(seek, new LinearLayout.LayoutParams(0, -2, 1));
        panel.addView(sr);

        boolean multi = plUris != null && plUris.size() > 1;
        TextView prevB = multi ? ctl("prev", v -> step(-1)) : ctl("⏪", v -> seekBy(-10000));
        TextView nextB = multi ? ctl("next", v -> step(1)) : ctl("⏩", v -> seekBy(10000));
        playBtn = ctl("⏸", v -> { if (video.isPlaying()) video.pause(); else video.start(); });
        GradientDrawable pg = new GradientDrawable();
        pg.setShape(GradientDrawable.OVAL);
        pg.setColor(0x22FFFFFF);
        pg.setStroke(dp(2), Color.WHITE);
        playBtn.setBackground(pg);
        TextView asp = ctl("aspect", v -> {
            aspect = (aspect + 1) % 5;
            video.setMode(aspect);
            toast(new String[]{"Fit", "Fill (crop)", "Stretch", "16:9", "4:3"}[aspect]);
        });
        TextView rotB = ctl("rot", v -> rotate());
        TextView pipB = ctl("pip", v -> goMiniWindow());
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(2), 0, dp(2));
        r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        r.addView(prevB, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout.LayoutParams plp2 = new LinearLayout.LayoutParams(dp(60), dp(60));
        plp2.leftMargin = dp(14); plp2.rightMargin = dp(14);
        playBtn.setPadding(dp(15), dp(15), dp(15), dp(15));
        r.addView(playBtn, plp2);
        r.addView(nextB, new LinearLayout.LayoutParams(dp(46), dp(46)));
        r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        for (TextView x : new TextView[]{asp, rotB, pipB}) {
            x.setPadding(dp(9), dp(9), dp(9), dp(9));
            r.addView(x, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
        muteBtn = new Ico(this, Ico.VOL);
        panel.addView(r);
        stage.addView(panel, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));

        unlockBtn = new Ico(this, Ico.LOCK);
        unlockBtn.setPadding(dp(16), dp(10), dp(16), dp(10));
        unlockBtn.setBackgroundColor(0x99000000);
        unlockBtn.setVisibility(View.GONE);
        unlockBtn.setOnClickListener(v -> { locked = false; showControls(true); });
        stage.addView(unlockBtn, new FrameLayout.LayoutParams(dp(60), dp(60), Gravity.CENTER_VERTICAL | Gravity.START));
        stage.addView(topWrap, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        if (audio) panel.setVisibility(View.VISIBLE);
        kick();
    }

    private void finishSwipe() {
        // the gesture detector applies the seek on release through this hook
        if (swipeSeekMs != 0 && video != null) {
            video.seekTo(Math.max(0, Math.min(video.getDuration(), video.getCurrentPosition() + swipeSeekMs)));
            swipeSeekMs = 0;
        }
    }

    @Override
    public void onBackPressed() {
        if (fullscreen) { rotate(); return; }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        progress.removeCallbacksAndMessages(null);
        if (video != null) video.stopPlayback();
        if (bgOn) { try { unregisterReceiver(rx); } catch (Exception ignored) { } BgPlayService.stop(this); }
        super.onDestroy();
    }

    private Map<String, String> headerMap(String h) {
        Map<String, String> map = new HashMap<>();
        if (h != null) {
            for (String line : h.split("\n")) {
                int i = line.indexOf(':');
                if (i > 0) map.put(line.substring(0, i).trim(), line.substring(i + 1).trim());
            }
        }
        return map;
    }

    private void say(String s) {
        spinner.setVisibility(View.GONE);
        message.setText(s);
        message.setVisibility(View.VISIBLE);
    }

    private void playMedia(String headers, boolean audio) {
        audioOnly = audio;
        video = new PlayerView(this);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER);
        stage.addView(video, 0, lp);
        if (audio) {
            viz = new AudioViz(this);
            stage.addView(viz, 1, new FrameLayout.LayoutParams(-1, -1));
            loadArt();
        }
        attachControls(audio);
        video.setOnEnded(() -> {
            if (loop) { video.seekTo(0); video.start(); return; }
            if (sleepAfter) { finish(); return; }
            if (plUris != null && plUris.size() > 1 && (shuffle || plIdx < plUris.size() - 1)) step(1);
        });
        ensureSubView();
        startEngine(headers, 0);
    }

    private TextView subTitle;
    private EqBars eqBars;

    private void addTopIcon(TextView ic) {
        ic.setPadding(dp(8), dp(8), dp(8), dp(8));
        bar.addView(ic, new LinearLayout.LayoutParams(dp(36), dp(40)));
    }

    private void speedMenu() {
        final String[] n = {"0.5×", "0.75×", "1×  normal", "1.25×", "1.5×", "2×"};
        final float[] f = {0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f};
        new android.app.AlertDialog.Builder(this).setTitle("Speed").setItems(n, (d, i) -> { setSpeed(f[i]); toast("Speed " + f[i] + "×"); }).show();
    }

    private GradientDrawable glass(int radiusDp, boolean round) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(0x55000000);
        g.setStroke(dp(1), 0x26FFFFFF);
        if (round) g.setShape(GradientDrawable.OVAL); else g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private boolean engineMode, pendingPip;
    private int startAtMs;
    private String playUri;

    /** Starts (or restarts) playback of the current file / stream. */
    private void startEngine(final String headers, final int startMs) {
        if (engineMode) return;
        engineMode = true;
        spinner.setVisibility(View.VISIBLE);
        final String hdr = headers;
        final String src = playUri != null ? playUri : uri;
        progress.removeCallbacks(tick);
        progress.post(tick);
        String aUri = getIntent().getStringExtra("audio_uri");
        video.audioSlave = (aUri == null || aUri.isEmpty() || !src.startsWith("http")) ? null : aUri;
        video.audioSlaveHeaders = (video.audioSlave != null && curAudioHeaders != null && !curAudioHeaders.isEmpty()) ? headerMap(curAudioHeaders) : null;
        boolean ok = video.playMedia(Uri.parse(src), src.startsWith("http") ? headerMap(hdr) : null, startMs > 0 ? startMs : startAtMs, () -> {
            ytRefreshTries = 0;
            spinner.setVisibility(View.GONE);
            startAtMs = 0;
            renderSeen = true;
            if (speed != 1f) setSpeed(speed);
            if (muted) video.setVolumePct(0);
            startBg();
            kick();
            if (audioOnly) say("♪");
            if (pendingPip) { pendingPip = false; goMiniWindow(); }
        }, () -> {
            engineMode = false;
            final String pg = getIntent().getStringExtra("page");
            if (src.startsWith("http") && pg != null && !pg.isEmpty() && (Segmented.googlevideo(src) || src.contains(".m3u8")) && ytRefreshTries < 6) {
                final int attempt = ++ytRefreshTries;
                final int resumeMs = Math.max(0, video.getCurrentPosition());
                if (curClient != null && !curClient.isEmpty()) triedClients.add(curClient);
                if (triedClients.size() >= 6) triedClients.clear();
                final java.util.Set<String> skip = new java.util.LinkedHashSet<>(triedClients);
                final String au0 = aUri == null ? "" : aUri;
                spinner.setVisibility(View.VISIBLE);
                message.setText(attempt == 1 ? "Getting a fresh link…" : "Trying backup stream…");
                message.setVisibility(View.VISIBLE);
                new Thread(() -> {
                    final Segmented.Fresh fr = Segmented.freshFor(PreviewActivity.this, pg, uri, au0, 0, skip, attempt >= 2);
                    runOnUiThread(() -> {
                        if (isDestroyed()) return;
                        if (fr == null) {
                            message.setVisibility(View.GONE);
                            if (!cachedTry) { cachedTry = true; cacheAndPlay(hdr); }
                            else say("This file can't be played.\nTap \"Open with…\" or download it.");
                            return;
                        }
                        if (fr.client != null && !fr.client.isEmpty()) { curClient = fr.client; triedClients.add(fr.client); }
                        playUri = fr.url;
                        curAudioHeaders = fr.audioHeaders == null ? "" : fr.audioHeaders;
                        getIntent().putExtra("headers", fr.headers == null ? "" : fr.headers);
                        getIntent().putExtra("audio_uri", fr.audioUrl == null ? "" : fr.audioUrl);
                        getIntent().putExtra("audio_headers", curAudioHeaders);
                        getIntent().putExtra("client", curClient);
                        message.setVisibility(View.GONE);
                        startEngine(fr.headers == null ? "" : fr.headers, resumeMs);
                    });
                }).start();
                return;
            }
            if (src.startsWith("http") && !cachedTry) { cachedTry = true; cacheAndPlay(hdr); }
            else say("This file can't be played.\nTap \"Open with…\" or download it.");
        });
        if (!ok) { engineMode = false; say("Cannot start the player."); }
    }

    private AudioViz viz;

    /** Cover art for the music screen: embedded picture of a local file, else the music note stays. */
    private void loadArt() {
        final String u = uri;
        new Thread(() -> {
            try {
                android.media.MediaMetadataRetriever mr = new android.media.MediaMetadataRetriever();
                if (u.startsWith("http")) return;
                if (u.startsWith("content") || u.startsWith("file")) mr.setDataSource(this, Uri.parse(u)); else mr.setDataSource(u);
                byte[] pic = mr.getEmbeddedPicture();
                mr.release();
                if (pic == null) return;
                final Bitmap b = BitmapFactory.decodeByteArray(pic, 0, pic.length);
                if (b != null) runOnUiThread(() -> { if (viz != null) viz.setArt(b); });
            } catch (Throwable ignored) { }
        }).start();
    }

    /** Some servers refuse to stream to the phone's player: fetch the file into the cache with the right headers and play that. */
    private void cacheAndPlay(final String headers) {
        spinner.setVisibility(View.VISIBLE);
        message.setText("Loading preview…");
        message.setVisibility(View.VISIBLE);
        new Thread(() -> {
            try {
                final String srcUrl = playUri != null ? playUri : uri;
                final java.io.File f = new java.io.File(getCacheDir(), "preview.mp4");
                final long chunk = 2L * 1024 * 1024;
                long pos = 0, total = -1;
                try (java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                    while (total < 0 || pos < total) {
                        java.net.HttpURLConnection c = Segmented.open(srcUrl, pos, pos + chunk - 1, 8, headers);
                        int code = c.getResponseCode();
                        if (code != 206 && code != 200) { c.disconnect(); throw new Exception("HTTP " + code); }
                        String cr = c.getHeaderField("Content-Range");
                        if (cr != null && cr.contains("/")) {
                            try { total = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); } catch (Exception ignored) { }
                        } else if (code == 200 && c.getContentLengthLong() > 0) {
                            total = c.getContentLengthLong();
                        }
                        try (InputStream in = c.getInputStream()) {
                            byte[] b = new byte[65536];
                            int n;
                            while ((n = in.read(b)) > 0) {
                                out.write(b, 0, n);
                                pos += n;
                                final long pNow = pos, tNow = total;
                                if ((pNow & 0xFFFFF) < 65536) {
                                    runOnUiThread(() -> message.setText("Loading preview… " + MainActivity.sizeText(pNow) + (tNow > 0 ? " / " + MainActivity.sizeText(tNow) : "")));
                                }
                            }
                        }
                        c.disconnect();
                        if (code == 200) break;
                    }
                }
                runOnUiThread(() -> {
                    message.setVisibility(View.GONE);
                    video.stopPlayback();
                    playUri = Uri.fromFile(f).toString();
                    engineMode = false;
                    startEngine(null, video.getCurrentPosition());
                });
            } catch (Exception e) {
                runOnUiThread(() -> say("This file cannot be previewed (" + e.getMessage() + ").\nTap \"Open with…\" or download it."));
            }
        }).start();
    }

    /** Controls for pictures / text: just the top bar (title, counter, slideshow, share). */
    private void imageBar() {
        isImage = true;
        ccTop.setVisibility(View.GONE);
        auTop.setVisibility(View.GONE);
        pipTop.setVisibility(View.GONE);
        moreTop.setVisibility(View.GONE);
        if (plUris != null && plUris.size() > 1) {
            titleView.setText((plIdx + 1) + "/" + plUris.size() + "  " + (title == null ? "" : title));
            final Ico sl = new Ico(this, Ico.SLIDE);
            sl.color(slide ? 0xFF60A5FA : 0xFFFFFFFF);
            sl.setOnClickListener(v -> {
                slide = !slide;
                sl.color(slide ? 0xFF60A5FA : 0xFFFFFFFF);
                Toast.makeText(this, slide ? "Slideshow on — every 3 seconds" : "Slideshow off", Toast.LENGTH_SHORT).show();
                progress.removeCallbacks(slideTick);
                if (slide) progress.postDelayed(slideTick, 3000);
            });
            bar.addView(sl, bar.getChildCount() - 1, new LinearLayout.LayoutParams(dp(42), dp(40)));
            if (getIntent().getBooleanExtra("slide", false)) { slide = true; sl.color(0xFF60A5FA); progress.postDelayed(slideTick, 3000); }
        }
        stage.addView(topWrap, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
    }

    private final Runnable slideTick = new Runnable() {
        @Override public void run() {
            if (!slide) return;
            if (plUris != null && plIdx < plUris.size() - 1) step(1); else slide = false;
        }
    };

    private void showImage(final String headers) {
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        stage.addView(iv, 0, new FrameLayout.LayoutParams(-1, -1));
        imageBar();
        final GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) { topWrap.setVisibility(topWrap.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE); return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                if (Math.abs(vx) > Math.abs(vy) * 1.2f && Math.abs(vx) > 700) { step(vx < 0 ? 1 : -1); return true; }
                return false;
            }
        });
        iv.setOnTouchListener((v, ev) -> gd.onTouchEvent(ev));
        new Thread(() -> {
            try {
                final Bitmap bm;
                if (uri.startsWith("http")) {
                    bm = Extractor.bitmap(uri, headerMap(headers).get("Referer"));
                } else {
                    try (InputStream in = getContentResolver().openInputStream(Uri.parse(uri))) {
                        ByteArrayOutputStream bo = new ByteArrayOutputStream();
                        byte[] buf = new byte[32768];
                        int n;
                        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                        byte[] data = bo.toByteArray();
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(data, 0, data.length, o);
                        o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / 2400);
                        o.inJustDecodeBounds = false;
                        bm = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                    }
                }
                runOnUiThread(() -> {
                    if (bm == null) { say("This picture cannot be shown."); return; }
                    spinner.setVisibility(View.GONE);
                    iv.setImageBitmap(bm);
                });
            } catch (Exception e) {
                runOnUiThread(() -> say("This picture cannot be shown."));
            }
        }).start();
    }

    private void showText(final String headers) {
        imageBar();
        final TextView tv = new TextView(this);
        tv.setTextColor(0xFFE2E8F0);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        tv.setTextIsSelectable(true);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        stage.addView(sv, 0, new FrameLayout.LayoutParams(-1, -1));
        new Thread(() -> {
            try {
                InputStream in;
                if (uri.startsWith("http")) {
                    java.net.HttpURLConnection c = Segmented.open(uri, -1, -1, 8, headers);
                    in = c.getInputStream();
                } else {
                    in = getContentResolver().openInputStream(Uri.parse(uri));
                }
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0 && bo.size() < 524288) bo.write(buf, 0, n);
                in.close();
                final String text = bo.toString("UTF-8");
                runOnUiThread(() -> { spinner.setVisibility(View.GONE); tv.setText(text); });
            } catch (Exception e) {
                runOnUiThread(() -> say("This text cannot be shown."));
            }
        }).start();
    }

    @Override
    protected void onPause() {
        super.onPause();
        // keep playing when the app goes to the background / screen turns off (sound continues; picture returns when you come back)

    }

    @Override
    protected void onUserLeaveHint() {
        if (video != null && video.isPlaying() && !audioOnly && Build.VERSION.SDK_INT >= 26 && Prefs.getBool(this, "autopip", true)) {
            curMode = "pip"; pushState();
            try { enterPip(); } catch (Exception ignored) { }
        }
    }

    private void enterPip() {
        int w = 16, h = 9;
        if (video != null && video.getVideoW() > 0 && video.getVideoH() > 0) { w = video.getVideoW(); h = video.getVideoH(); }
        android.util.Rational r = new android.util.Rational(Math.max(1, Math.min(w, h * 2)), Math.max(1, Math.min(h, w * 2)));
        enterPictureInPictureMode(new android.app.PictureInPictureParams.Builder().setAspectRatio(r).build());
    }

    @Override
    public void onPictureInPictureModeChanged(boolean in, android.content.res.Configuration c) {
        super.onPictureInPictureModeChanged(in, c);
        inPip = in;
        if (topWrap != null) topWrap.setVisibility(in ? View.GONE : View.VISIBLE);
        if (panel != null && in) panel.setVisibility(View.GONE);
        if (!in) { showControls(true); curMode = "audio"; if (bgOn) pushState(); }
    }

    @Override
    protected void onStart() {
        super.onStart();
        BgPlayService.target = PreviewActivity.class;
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (!Prefs.getBool(this, "bgplay", true) && !isInPictureInPictureMode() && video != null && video.isPlaying()) video.pause();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
