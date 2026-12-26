package io.encodaldev.idm;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.animation.ValueAnimator;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The whole screen: link box, connection chips, and one live card per download. */
public class MainActivity extends Activity {
    private static final Pattern URL = Pattern.compile("https?://[^\\s\"'<>]+", Pattern.CASE_INSENSITIVE);

    private int BG, CARD, TXT, SUB, LINE, FIELD;
    private static final int PRIMARY = 0xFF2563EB, GOOD = 0xFF16A34A, BAD = 0xFFDC2626, WARN = 0xFFD97706;

    private final Handler h = new Handler(Looper.getMainLooper());
    private final Map<Integer, Card> cards = new HashMap<>();
    private EditText urlField;
    private TextView totalSpeed, summary, clear, empty, bannerText;
    private LinearLayout list, banner;
    private TextView[] chips;
    private final int[] chipValues = {4, 8, 16, 32};
    private int conns = 8;
    private String lastClip = "", bannerUrl;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refresh();
            h.postDelayed(this, 500);
        }
    };

    private final class Card {
        final Item it;
        final LinearLayout root = new LinearLayout(MainActivity.this);
        final LinearLayout actions = new LinearLayout(MainActivity.this);
        final TextView badge = new TextView(MainActivity.this);
        final TextView name = new TextView(MainActivity.this);
        final TextView status = new TextView(MainActivity.this);
        final TextView meta = new TextView(MainActivity.this);
        final ProgressBar bar;
        int shownState = -99;
        boolean shownStop;
        boolean indeterminate;

        Card(Item it) {
            this.it = it;
            bar = new ProgressBar(MainActivity.this, null, android.R.attr.progressBarStyleHorizontal);
        }
    }

    // ---------------------------------------------------------------- lifecycle

    @Override
    protected void onCreate(Bundle b) {
        SitesActivity.warmLogos(this);
        super.onCreate(b);
        // a YouTube link shared or opened here goes straight to the YouTube Downloader app, without showing this app at all
        if (getClass() == MainActivity.class && !getResources().getBoolean(R.bool.is_youtube)) {
            String yu = linkIn(getIntent());
            if (yu != null && YtHandoff.isYoutube(yu) && !getIntent().getBooleanExtra("details", false) && !getIntent().getBooleanExtra("playlist", false) && YtHandoff.open(this, yu)) {
                finish();
                return;
            }
        }
        if (getClass() == MainActivity.class) UpdateCheck.run(this);
        themeSeen = Prefs.theme(this);
        dark = !sheetOnly && (themeSeen == 2 || (themeSeen == 0 && (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES));
        conns = Prefs.conns(this);
        Prefs.refresh(this);
        BG = dark ? 0xFF0B1220 : 0xFFF1F5F9;
        CARD = dark ? 0xFF131C2E : 0xFFFFFFFF;
        TXT = dark ? 0xFFE5EAF3 : 0xFF0F172A;
        SUB = dark ? 0xFF93A0B8 : 0xFF64748B;
        LINE = dark ? 0xFF22304A : 0xFFE2E8F0;
        FIELD = dark ? 0xFF0E1626 : 0xFFF8FAFC;
        getWindow().setStatusBarColor(0xFF020617);
        getWindow().setNavigationBarColor(CARD);

        Store.load(this, DownloadService.ITEMS);
        PyEngine.warm(this);
        PoToken.warm(this);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);

        setContentView(build());
        handleIntent(getIntent());
    }

    private boolean dark;
    private int themeSeen;
    /** True in the YouTube overlay: only the download sheet shows, closing it returns to YouTube. */
    protected boolean sheetOnly = false;
    private boolean privDl;       // downloads from the YouTube shortcut stay inside the app
    private String curThumb = "", curChan = "", curPage = "";

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleIntent(i);
    }

    private LinearLayout sitesStrip;

    private void fillStrip() {
        if (sitesStrip == null) return;
        sitesStrip.removeAllViews();
        for (SitesActivity.Site st : SitesActivity.strip(this)) sitesStrip.addView(SitesActivity.tile(this, st, 50), new LinearLayout.LayoutParams(dp(72), -2));
    }

    @Override protected void onResume() {
        conns = Prefs.conns(this);
        super.onResume();
        if (Prefs.theme(this) != themeSeen) { recreate(); return; }
        fillStrip();
        h.post(tick);
    }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); Store.save(this, DownloadService.ITEMS); }

    @Override
    public void onWindowFocusChanged(boolean focus) {
        super.onWindowFocusChanged(focus);
        if (!focus || !Prefs.getBool(this, "clip", true)) return;
        String u = clipboardUrl();
        if (u != null && !u.equals(lastClip) && !u.equals(urlField.getText().toString().trim())) {
            bannerUrl = u;
            bannerText.setText(shorten(u, 56));
            Resolver.prefetch(this, u);
            banner.setVisibility(View.VISIBLE);
        }
    }

    private String linkIn(Intent i) {
        if (i == null) return null;
        if (Intent.ACTION_SEND.equals(i.getAction())) {
            CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
            return t == null ? null : firstUrl(t.toString());
        }
        if (Intent.ACTION_VIEW.equals(i.getAction()) && i.getData() != null) return i.getData().toString();
        return null;
    }

    private void handleIntent(Intent i) {
        if (i == null) return;
        String u = linkIn(i);
        if (u != null && YtHandoff.isYoutube(u) && !i.getBooleanExtra("details", false) && !i.getBooleanExtra("playlist", false) && YtHandoff.open(this, u)) {
            if (!sheetOnly) moveTaskToBack(true);
            return;
        }
        if (u != null && u.startsWith("http")) {
            urlField.setText(u);
            urlField.setSelection(u.length());
            privDl = i.getBooleanExtra("priv", false);
            if (i.getBooleanExtra("playlist", false)) PlaylistSheet.show(this, u, sheetOnly, privDl);
            else if (i.getBooleanExtra("details", false)) openDetails(u, false);
            else Toast.makeText(this, "Link ready — tap Start download", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------------------------------------------------------------- layout

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        // hero header: brand mark, title, live stats
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(18), dp(16), dp(18), dp(18));
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF020617, 0xFF0A2A6C, 0xFF1565FF});
        g.setCornerRadii(new float[]{0, 0, 0, 0, dp(26), dp(26), dp(26), dp(26)});
        head.setBackground(g);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageDrawable(getDrawable(R.drawable.logo));
        logo.setClipToOutline(true);
        logo.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(13)); }
        });
        logo.setScaleType(ImageView.ScaleType.FIT_XY);
        LinearLayout.LayoutParams lgp = new LinearLayout.LayoutParams(dp(46), dp(46));
        lgp.rightMargin = dp(12);
        top.addView(logo, lgp);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(text("IDM By Encodal", 21, Color.WHITE, true));
        titles.addView(text("Fast segmented downloads", 12, 0xCCFFFFFF, false));
        top.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        head.addView(top, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        totalSpeed = text("0 B/s", 16, Color.WHITE, true);
        statActive = text("0", 16, Color.WHITE, true);
        statDone = text("0", 16, Color.WHITE, true);
        stats.addView(statTile("Speed", totalSpeed, false));
        stats.addView(statTile("Active", statActive, true));
        stats.addView(statTile("Completed", statDone, true));
        LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(-1, -2);
        stp.topMargin = dp(16);
        head.addView(stats, stp);
        root.addView(head, new LinearLayout.LayoutParams(-1, -2));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(14), dp(14), dp(24));
        sv.addView(body, new ViewGroup.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(Nav.bar(this, Nav.HOME));

        // link card
        LinearLayout lc = card();
        lc.addView(text("Add a download", 15, TXT, true));
        lc.addView(text("Paste a link, or share one from any app", 12, SUB, false));
        urlField = new EditText(this);
        urlField.setHint("Paste a direct download link");
        urlField.setHintTextColor(SUB);
        urlField.setTextColor(TXT);
        urlField.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        urlField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        urlField.setSingleLine(true);
        urlField.setBackground(rect(FIELD, 10, LINE));
        urlField.addTextChangedListener(new android.text.TextWatcher() {
            private final Runnable fire = () -> {
                String u = firstUrl(urlField.getText().toString());
                if (u != null) Resolver.prefetch(MainActivity.this, u);
            };
            @Override public void beforeTextChanged(CharSequence a, int b, int c, int d) { }
            @Override public void onTextChanged(CharSequence a, int b, int c, int d) { }
            @Override public void afterTextChanged(android.text.Editable e) {
                h.removeCallbacks(fire);
                h.postDelayed(fire, 350);
            }
        });
        urlField.setPadding(dp(12), dp(11), dp(12), dp(11));
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.topMargin = dp(8);
        lc.addView(urlField, fp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(pill("Paste", PRIMARY, false, v -> {
            String u = clipboardUrl();
            if (u == null) { toast("No link in the clipboard"); return; }
            urlField.setText(u);
            urlField.setSelection(u.length());
        }));
        row.addView(pill("Clear", SUB, false, v -> urlField.setText("")));
        row.addView(pill("Link details", PRIMARY, false, v -> {
            String u = firstUrl(urlField.getText().toString());
            if (u == null) toast("Paste a link first"); else openDetails(u, false);
        }));
        row.addView(pill("History", SUB, false, v -> showHistory()));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.topMargin = dp(8);
        lc.addView(row, rp);

        LinearLayout go = new LinearLayout(this);
        go.setGravity(Gravity.CENTER);
        GradientDrawable gg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF4F46E5, 0xFF0EA5E9});
        gg.setCornerRadius(dp(14));
        go.setBackground(gg);
        Ico goIc = new Ico(this, Ico.DOWNLOAD);
        goIc.color(Color.WHITE);
        go.addView(goIc, new LinearLayout.LayoutParams(dp(22), dp(22)));
        TextView goT = text("Start download", 15, Color.WHITE, true);
        goT.setPadding(dp(8), 0, 0, 0);
        go.addView(goT);
        go.setOnClickListener(v -> start(urlField.getText().toString().trim()));
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(-1, dp(50));
        gp.topMargin = dp(14);
        lc.addView(go, gp);
        body.addView(lc);

        LinearLayout tiles = new LinearLayout(this);
        tiles.addView(tile(Ico.GLOBE, 0xFF0EA5E9, "Browse & grab", v -> {
            String u = firstUrl(urlField.getText().toString());
            startActivity(new Intent(this, BrowserActivity.class).putExtra("url", u == null ? "" : u));
        }));
        tiles.addView(tile(Ico.YT, 0xFFEF4444, "YouTube", v -> Nav.go(this, Nav.HOME, Nav.YOUTUBE)));
        tiles.addView(tile(Ico.GRID, 0xFF10B981, "Sites", v -> startActivity(new Intent(this, SitesActivity.class))));
        tiles.addView(tile(Ico.FOLDER, 0xFFF59E0B, "Files", v -> Nav.go(this, Nav.HOME, Nav.FILES)));
        tiles.addView(tile(Ico.LIST, 0xFF8B5CF6, "Batch", v -> showBatch()));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = dp(12);
        tlp.leftMargin = -dp(4); tlp.rightMargin = -dp(4);
        body.addView(tiles, tlp);

        // popular sites strip
        LinearLayout sh = new LinearLayout(this);
        sh.setGravity(Gravity.CENTER_VERTICAL);
        sh.addView(text("Popular sites", 14, TXT, true), new LinearLayout.LayoutParams(0, -2, 1));
        TextView allSites = text("All sites ›", 13, PRIMARY, true);
        allSites.setPadding(dp(8), dp(6), dp(4), dp(6));
        allSites.setOnClickListener(v -> startActivity(new Intent(this, SitesActivity.class)));
        sh.addView(allSites);
        LinearLayout.LayoutParams shp = new LinearLayout.LayoutParams(-1, -2);
        shp.topMargin = dp(16);
        body.addView(sh, shp);
        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        sitesStrip = new LinearLayout(this);
        fillStrip();
        hs.addView(sitesStrip);
        body.addView(hs, new LinearLayout.LayoutParams(-1, -2));

        // clipboard banner
        banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setPadding(dp(14), dp(10), dp(8), dp(10));
        banner.setBackground(rect(dark ? 0xFF14284D : 0xFFEAF2FF, 12, dark ? 0xFF1E3A6B : 0xFFBFD7FF));
        LinearLayout bt = new LinearLayout(this);
        bt.setOrientation(LinearLayout.VERTICAL);
        bt.addView(text("Link copied", 12, PRIMARY, true));
        bannerText = text("", 12, TXT, false);
        bannerText.setSingleLine(true);
        bt.addView(bannerText);
        banner.addView(bt, new LinearLayout.LayoutParams(0, -2, 1));
        banner.addView(pill("Use", PRIMARY, true, v -> {
            if (bannerUrl != null) { urlField.setText(bannerUrl); urlField.setSelection(bannerUrl.length()); lastClip = bannerUrl; }
            banner.setVisibility(View.GONE);
        }));
        banner.addView(pill("✕", SUB, false, v -> { if (bannerUrl != null) lastClip = bannerUrl; banner.setVisibility(View.GONE); }));
        banner.setVisibility(View.GONE);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.topMargin = dp(10);
        body.addView(banner, bp);

        // summary row
        LinearLayout sr = new LinearLayout(this);
        sr.setOrientation(LinearLayout.HORIZONTAL);
        sr.setGravity(Gravity.CENTER_VERTICAL);
        summary = text("Downloads", 14, TXT, true);
        sr.addView(summary, new LinearLayout.LayoutParams(0, -2, 1));
        TextView full = text("Full list", 13, PRIMARY, true);
        full.setPadding(dp(8), dp(6), dp(8), dp(6));
        full.setOnClickListener(v -> startActivity(new Intent(this, YtDownloadsActivity.class).putExtra("all", true)));
        sr.addView(full);
        clear = text("Clear finished", 13, PRIMARY, true);
        clear.setPadding(dp(8), dp(6), dp(8), dp(6));
        clear.setOnClickListener(v -> clearFinished());
        sr.addView(clear);
        LinearLayout.LayoutParams srp = new LinearLayout.LayoutParams(-1, -2);
        srp.topMargin = dp(18);
        srp.bottomMargin = dp(4);
        body.addView(sr, srp);

        LinearLayout fr = new LinearLayout(this);
        filterChips = new TextView[3];
        String[] fn = {"All", "Active", "Done"};
        for (int i = 0; i < 3; i++) {
            final int fi = i;
            TextView c = text(fn[i], 13, SUB, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(16), dp(6), dp(16), dp(6));
            c.setOnClickListener(v -> { filter = fi; styleFilters(); refresh(); });
            LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(-2, -2);
            fl.rightMargin = dp(8);
            fr.addView(c, fl);
            filterChips[i] = c;
        }
        styleFilters();
        LinearLayout.LayoutParams frp = new LinearLayout.LayoutParams(-1, -2);
        frp.bottomMargin = dp(10);
        body.addView(fr, frp);

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        body.addView(list, new LinearLayout.LayoutParams(-1, -2));

        empty = text("No downloads yet\nPaste a link above, or share one from your browser.", 13, SUB, false);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(16), dp(36), dp(16), dp(36));
        body.addView(empty, new LinearLayout.LayoutParams(-1, -2));
        return root;
    }

    private TextView statActive, statDone;
    private int filter; // 0 all, 1 active, 2 done
    private TextView[] filterChips;

    private LinearLayout statTile(String label, TextView value, boolean gap) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(12), dp(9), dp(12), dp(9));
        t.setBackground(rect(0x26FFFFFF, 14, 0x33FFFFFF));
        t.addView(text(label, 11, 0xCCFFFFFF, false));
        t.addView(value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        if (gap) lp.leftMargin = dp(8);
        t.setLayoutParams(lp);
        return t;
    }

    private View tile(int kind, int color, String label, View.OnClickListener l) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(4), dp(12), dp(4), dp(10));
        t.setBackground(rect(CARD, 14, LINE));
        Ico ic = new Ico(this, kind);
        ic.color(color);
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.OVAL);
        gd.setColor((color & 0x00FFFFFF) | (dark ? 0x33000000 : 0x1A000000));
        ic.setBackground(gd);
        ic.setPadding(dp(9), dp(9), dp(9), dp(9));
        t.addView(ic, new LinearLayout.LayoutParams(dp(42), dp(42)));
        TextView tv = text(label, 12, TXT, true);
        tv.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.topMargin = dp(6);
        t.addView(tv, lp);
        t.setOnClickListener(l);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.leftMargin = dp(4); tp.rightMargin = dp(4);
        t.setLayoutParams(tp);
        return t;
    }

    private void styleFilters() {
        for (int i = 0; i < filterChips.length; i++) {
            boolean on = i == filter;
            filterChips[i].setBackground(rect(on ? PRIMARY : CARD, 16, on ? PRIMARY : LINE));
            filterChips[i].setTextColor(on ? Color.WHITE : SUB);
        }
    }

    private void styleChips() {
        for (int i = 0; i < chips.length; i++) {
            boolean on = chipValues[i] == conns;
            chips[i].setBackground(rect(on ? PRIMARY : FIELD, 10, on ? PRIMARY : LINE));
            chips[i].setTextColor(on ? Color.WHITE : TXT);
        }
    }

    private Card makeCard(Item it) {
        Card c = new Card(it);
        c.root.setOrientation(LinearLayout.VERTICAL);
        c.root.setPadding(dp(14), dp(14), dp(14), dp(10));
        c.root.setBackground(rect(CARD, 14, LINE));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        c.badge.setGravity(Gravity.CENTER);
        c.badge.setTextColor(Color.WHITE);
        c.badge.setTypeface(Typeface.DEFAULT_BOLD);
        c.badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        top.addView(c.badge, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, 0, 0);
        c.name.setTextColor(TXT);
        c.name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        c.name.setTypeface(Typeface.DEFAULT_BOLD);
        c.name.setMaxLines(2);
        c.name.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        c.name.setOnLongClickListener(v -> {
            ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("link", it.url));
            lastClip = it.url;
            toast("Link copied");
            return true;
        });
        c.status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tx.addView(c.name);
        tx.addView(c.status);
        top.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        c.root.addView(top);

        c.bar.setMax(1000);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(6));
        bp.topMargin = dp(12);
        c.root.addView(c.bar, bp);

        c.meta.setTextColor(SUB);
        c.meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
        mp.topMargin = dp(8);
        c.root.addView(c.meta, mp);

        c.actions.setOrientation(LinearLayout.HORIZONTAL);
        c.actions.setGravity(Gravity.END);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-1, -2);
        ap.topMargin = dp(4);
        c.root.addView(c.actions, ap);
        return c;
    }

    // ---------------------------------------------------------------- live refresh

    private void refresh() {
        long now = SystemClock.elapsedRealtime();
        java.util.List<Item> items = DownloadService.ITEMS;

        for (Iterator<Map.Entry<Integer, Card>> ci = cards.entrySet().iterator(); ci.hasNext(); ) {
            Map.Entry<Integer, Card> e = ci.next();
            if (!items.contains(e.getValue().it)) {
                list.removeView(e.getValue().root);
                ci.remove();
            }
        }

        double total = 0;
        int active = 0, done = 0, pos = 0;
        for (Item it : items) {
            Card c = cards.get(it.id);
            if (c == null) {
                c = makeCard(it);
                cards.put(it.id, c);
            }
            if (list.getChildAt(pos) != c.root) {
                if (c.root.getParent() != null) ((ViewGroup) c.root.getParent()).removeView(c.root);
                list.addView(c.root, pos, margins());
            }
            pos++;
            bind(c, now);
            boolean isActive = it.state == Item.DOWNLOADING || it.state == Item.QUEUED;
            c.root.setVisibility(filter == 0 || (filter == 1 && isActive) || (filter == 2 && it.state == Item.DONE) ? View.VISIBLE : View.GONE);
            if (it.state == Item.DOWNLOADING && it.speed > 0) { total += it.speed; active++; }
            else if (it.state == Item.DOWNLOADING) active++;
            else if (it.state == Item.QUEUED) active++;
            if (it.state == Item.DONE) done++;
        }

        totalSpeed.setText(sizeText(Math.max(0, (long) total)) + "/s");
        statActive.setText(String.valueOf(active));
        statDone.setText(String.valueOf(done));
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
        summary.setText(items.isEmpty() ? "Downloads" : "Downloads · " + active + " active · " + done + " done");
        clear.setVisibility(done > 0 ? View.VISIBLE : View.GONE);
    }

    private void bind(Card c, long now) {
        Item it = c.it;
        long got = it.done();
        long tot = it.total;

        if (it.state == Item.DOWNLOADING) {
            if (it.lastTime == 0 || got < it.lastDone) { it.lastTime = now; it.lastDone = got; it.speed = 0; }
            else if (now - it.lastTime >= 500) {
                double inst = Math.max(0, (got - it.lastDone) * 1000.0 / (now - it.lastTime));
                it.speed = Math.max(0, it.speed == 0 ? inst : it.speed * 0.6 + inst * 0.4);
                it.lastDone = got;
                it.lastTime = now;
            }
        } else {
            it.speed = 0;
            it.lastTime = 0;
        }

        String nm = it.name.isEmpty() ? shorten(it.url, 60) : it.name;
        if (!nm.contentEquals(c.name.getText())) {
            c.name.setText(nm);
            String[] b = badge(it.name.isEmpty() ? it.url : it.name, it.mime);
            c.badge.setText(b[0]);
            c.badge.setBackground(rect(Color.parseColor(b[1]), 12, 0));
        }

        int pct = tot > 0 ? (int) Math.min(1000, got * 1000 / tot) : 0;
        String sizes = tot > 0 ? sizeText(got) + " of " + sizeText(tot) : sizeText(got);
        String stat, meta = "";
        int color = SUB, tint = PRIMARY;
        switch (it.state) {
            case Item.QUEUED: stat = "Waiting…"; break;
            case Item.DOWNLOADING:
                if (!it.phase.isEmpty()) { stat = it.phase; color = PRIMARY; }
                else if (it.stop) { stat = "Pausing…"; color = WARN; tint = WARN; }
                else { stat = tot > 0 ? (pct / 10) + "% · " + sizes : "Downloading · " + sizes; color = PRIMARY; }
                if (it.speed >= 1024) {
                    meta = sizeText((long) it.speed) + "/s";
                    if (tot > got) {
                        long etaSec = (long) ((tot - got) / it.speed);
                        if (etaSec > 0 && etaSec < 24L * 3600) meta += " · " + eta(etaSec) + " left";
                    }
                    meta += " · " + it.connections + (it.connections == 1 ? " connection" : " connections");
                } else meta = !it.phase.isEmpty() ? it.phase : "Connecting…";
                break;
            case Item.PAUSED: stat = (it.error.isEmpty() ? "Paused" : it.error) + " · " + (tot > 0 ? (pct / 10) + "% · " : "") + sizes; color = WARN; tint = WARN; break;
            case Item.DONE: stat = "Complete · " + sizeText(Math.max(tot, got)); color = GOOD; tint = GOOD; pct = 1000; meta = it.error.isEmpty() ? "Saved in Downloads/" + Prefs.folder(this) : it.error; break;
            case Item.ERROR: stat = it.error.isEmpty() ? "Failed" : it.error; color = BAD; tint = BAD; break;
            default: stat = ""; break;
        }
        c.status.setText(stat);
        c.status.setTextColor(color);
        c.meta.setText(meta);
        c.meta.setVisibility(meta.isEmpty() ? View.GONE : View.VISIBLE);

        boolean indet = it.state == Item.DOWNLOADING && ((tot <= 0 && !it.stop) || !it.phase.isEmpty());
        if (indet != c.indeterminate) { c.bar.setIndeterminate(indet); c.indeterminate = indet; }
        c.bar.setProgressTintList(ColorStateList.valueOf(tint));
        c.bar.setProgressBackgroundTintList(ColorStateList.valueOf(dark ? 0xFF22304A : 0xFFE2E8F0));
        if (!indet) c.bar.setProgress(pct);

        if (c.shownState != it.state || c.shownStop != it.stop) {
            c.shownState = it.state;
            c.shownStop = it.stop;
            c.actions.removeAllViews();
            switch (it.state) {
                case Item.DOWNLOADING:
                    if (!it.stop) { c.actions.addView(pill("Pause", WARN, false, v -> it.stop = true)); c.actions.addView(pill("Cancel", BAD, false, v -> cancel(it))); }
                    break;
                case Item.QUEUED:
                    c.actions.addView(pill("Pause", WARN, false, v -> it.stop = true));
                    c.actions.addView(pill("Cancel", BAD, false, v -> cancel(it)));
                    break;
                case Item.PAUSED:
                    c.actions.addView(pill("Resume", PRIMARY, true, v -> resume(it)));
                    c.actions.addView(pill("Cancel", BAD, false, v -> cancel(it)));
                    break;
                case Item.ERROR:
                    c.actions.addView(pill("Retry", PRIMARY, true, v -> resume(it)));
                    c.actions.addView(pill("Remove", BAD, false, v -> cancel(it)));
                    break;
                case Item.DONE:
                    if (previewable(it.mime, it.name.contains(".") ? it.name.substring(it.name.lastIndexOf('.') + 1) : "")) {
                        c.actions.addView(pill("Preview", GOOD, true, v -> openPreview(it.uri, "", it.mime, it.name)));
                    }
                    c.actions.addView(pill("Open", PRIMARY, false, v -> openFile(it)));
                    c.actions.addView(pill("More", SUB, false, v -> more(it)));
                    break;
                default: break;
            }
        }
    }

    // ---------------------------------------------------------------- actions

    private void start(String raw) {
        String u = firstUrl(raw);
        if (u == null) { toast("Enter a valid http or https link"); return; }
        openDetails(u, true);
    }

    private void startDownload(String url, String headers, String name, String mime) {
        startDownload(url, headers, name, mime, "", "");
    }

    /** TikTok photo post -> one MP4: a single picture with the sound, or several pictures sliding by with the sound. */
    private void makeSlideshow(final Extractor.Info in) {
        final java.util.List<String> imgs = new java.util.ArrayList<>();
        String h = "", au = "", ah = "";
        for (Extractor.Fmt f : in.fmts) {
            if (f.mime.startsWith("image/")) { imgs.add(f.url); h = f.headers; }
            else if (f.audio && !f.video && au.isEmpty()) { au = f.url; ah = f.headers; }
        }
        final String imgHdr = h, audioUrl = au, audioHdr = ah;
        final String name = Extractor.fileName(in.title + " slideshow", "mp4");
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(18), dp(22), dp(8));
        final TextView msg = text("Starting…", 14, 0xFF0F172A, false);
        final android.widget.ProgressBar pb = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        box.addView(msg);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, dp(8));
        plp.topMargin = dp(12);
        box.addView(pb, plp);
        final AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Making the slideshow video").setView(box).setCancelable(false).create();
        dlg.show();
        new Thread(() -> {
            try {
                final Uri u = Slideshow.make(this, imgs, imgHdr, audioUrl, audioHdr, name, (t, pc) -> runOnUiThread(() -> { msg.setText(t); pb.setProgress(pc); }));
                runOnUiThread(() -> {
                    dlg.dismiss();
                    new AlertDialog.Builder(this).setTitle("Slideshow saved").setMessage(name + "\n\nSaved in Downloads/" + Prefs.folder(this))
                            .setPositiveButton("Play", (d, w) -> startActivity(new Intent(this, PreviewActivity.class).putExtra("uri", u.toString()).putExtra("mime", "video/mp4").putExtra("title", name)))
                            .setNegativeButton("Close", null).show();
                });
            } catch (Exception e) {
                runOnUiThread(() -> { dlg.dismiss(); toast("Could not make the video: " + e.getMessage()); });
            }
        }).start();
    }

    private void startDownload(String url, String headers, String name, String mime, String audio, String audioHeaders) {
        startDownload(url, headers, name, mime, audio, audioHeaders, false);
    }

    private void startDownload(String url, String headers, String name, String mime, String audio, String audioHeaders, boolean hls) {
        startDownload(url, headers, name, mime, audio, audioHeaders, hls, "");
    }

    private void startDownload(String url, String headers, String name, String mime, String audio, String audioHeaders, boolean hls, String client) {
        enqueue(url, headers, name, audio, audioHeaders, hls, client);
        urlField.setText("");
        lastClip = url;
        banner.setVisibility(View.GONE);
        toast("Download started");
    }

    private void enqueue(String url, String headers, String name, String audio, String audioHeaders) {
        enqueue(url, headers, name, audio, audioHeaders, false, "");
    }

    private void enqueue(String url, String headers, String name, String audio, String audioHeaders, boolean hls) {
        enqueue(url, headers, name, audio, audioHeaders, hls, "");
    }

    private void enqueue(String url, String headers, String name, String audio, String audioHeaders, boolean hls, String client) {
        headers = (headers == null ? "" : headers) + advancedHeaders();
        Intent s = new Intent(this, DownloadService.class).setAction(DownloadService.ADD)
                .putExtra("url", url).putExtra("connections", conns);
        if (headers != null && !headers.isEmpty()) s.putExtra("headers", headers);
        if (name != null && !name.isEmpty()) s.putExtra("name", name);
        if (audio != null && !audio.isEmpty()) s.putExtra("audio", audio).putExtra("audioHeaders", audioHeaders);
        if (hls) s.putExtra("hls", true);
        if (!curThumb.isEmpty()) s.putExtra("thumb", curThumb);
        if (!curChan.isEmpty()) s.putExtra("chan", curChan);
        if (!curPage.isEmpty() && url.contains("googlevideo.com")) s.putExtra("page", curPage);
        if (client != null && !client.isEmpty()) s.putExtra("client", client);
        if (privDl) s.putExtra("priv", true);
        if (ytApp()) s.putExtra("gallery", saveGal);
        startForegroundService(s);
    }

    private void resume(Item it) {
        if (it.state == Item.ERROR && it.error.startsWith("This link is a web page")) {
            String u = it.url;
            cancel(it);
            openDetails(u, false);
            return;
        }
        if (it.state == Item.ERROR) it.error = "";
        startForegroundService(new Intent(this, DownloadService.class).setAction(DownloadService.RESUME).putExtra("id", it.id));
    }

    // ---------------------------------------------------------------- link details

    private static final Map<String, Bitmap> THUMBS = new HashMap<>();

    /** A grey bar with a light band sliding across it: shown while a link is being read. */
    static final class Shimmer extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final int base, hi;
        private final float radius;
        private float phase;
        private final ValueAnimator an = ValueAnimator.ofFloat(0f, 1f);

        Shimmer(Context c, int base, int hi, float radius) {
            super(c);
            this.base = base;
            this.hi = hi;
            this.radius = radius;
            an.setDuration(1100);
            an.setRepeatCount(ValueAnimator.INFINITE);
            an.addUpdateListener(a -> { phase = (Float) a.getAnimatedValue(); invalidate(); });
        }

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); an.start(); }
        @Override protected void onDetachedFromWindow() { an.cancel(); super.onDetachedFromWindow(); }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = Math.max(1, getWidth());
            float x = phase * w * 2 - w;
            p.setShader(new LinearGradient(x, 0, x + w, 0, new int[]{base, hi, base}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            r.set(0, 0, getWidth(), getHeight());
            canvas.drawRoundRect(r, radius, radius, p);
        }
    }

    private Shimmer bar(int heightDp, int widthPercent, int radiusDp, int bottomDp) {
        Shimmer s = new Shimmer(this, dark ? 0xFF1B2740 : 0xFFE8EDF4, dark ? 0xFF2C3E63 : 0xFFF8FAFD, dp(radiusDp));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(widthPercent >= 100 ? -1 : (int) (getResources().getDisplayMetrics().widthPixels * 0.82f * widthPercent / 100f), dp(heightDp));
        lp.bottomMargin = dp(bottomDp);
        s.setLayoutParams(lp);
        return s;
    }

    private void skeletonHead(LinearLayout head) {
        head.removeAllViews();
        head.addView(bar(180, 100, 12, 12));
        head.addView(bar(18, 75, 6, 8));
        head.addView(bar(12, 45, 6, 4));
    }

    private void skeletonBody(final LinearLayout body) {
        body.removeAllViews();
        body.setTag("loading");
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setIndeterminate(true);
        pb.setIndeterminateTintList(ColorStateList.valueOf(PRIMARY));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, dp(4));
        pp.topMargin = dp(14);
        body.addView(pb, pp);
        final String[] msgs = {"Reading the link…", "Finding every quality…", "Checking file sizes…", "Almost ready…"};
        final TextView st = text(msgs[0], 12, SUB, true);
        st.setPadding(0, dp(8), 0, dp(10));
        body.addView(st);
        for (int i = 0; i < 4; i++) body.addView(bar(58, 100, 12, 6));
        final int[] k = {0};
        h.postDelayed(new Runnable() {
            @Override public void run() {
                if (!"loading".equals(body.getTag())) return;
                k[0] = Math.min(k[0] + 1, msgs.length - 1);
                st.setText(msgs[k[0]]);
                h.postDelayed(this, 700);
            }
        }, 700);
    }

    private boolean alive(AlertDialog d) {
        return !isFinishing() && d.isShowing();
    }

    private void openDetails(final String url, final boolean autoStartDirect) {
        if (!ytApp() && !sheetOnly && YtHandoff.isYoutube(url) && YtHandoff.open(this, url)) return;
        History.add(this, "Opened", "", url);
        curThumb = "";
        curChan = "";
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(16), dp(16), dp(12));
        final LinearLayout headBox = new LinearLayout(this);
        headBox.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout bodyBox = new LinearLayout(this);
        bodyBox.setOrientation(LinearLayout.VERTICAL);
        sheetTab = 0; sheetPick = null; sheetAudOpen = false; sheetRedraw = null; sheetPlay = null;
        box.setPadding(dp(14), dp(12), dp(14), dp(8));
        final AlertDialog[] dref = new AlertDialog[1];
        box.addView(sheetBar(dref));
        box.addView(headBox);
        box.addView(bodyBox);
        ScrollView sv = new ScrollView(this);
        sheetScroll = sv;
        sv.addView(box);
        // the Download button and the Copy row stay in view under the scrolling list
        sheetBottom = new LinearLayout(this);
        sheetBottom.setOrientation(LinearLayout.VERTICAL);
        sheetBottom.setPadding(dp(14), 0, dp(14), dp(10));
        sheetDyn = new LinearLayout(this);
        sheetDyn.setOrientation(LinearLayout.VERTICAL);
        sheetBottom.addView(sheetDyn);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        wrap.addView(sheetBottom, new LinearLayout.LayoutParams(-1, -2));
        final AlertDialog dlg = (sheetOnly ? new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Light_Dialog_Alert) : new AlertDialog.Builder(this)).setView(wrap).create();
        dref[0] = dlg;
        if (sheetOnly) dlg.setOnDismissListener(d -> finish());
        dlg.show();
        if (dlg.getWindow() != null) dlg.getWindow().setBackgroundDrawable(rect(CARD, 28, 0));
        skeletonHead(headBox);
        skeletonBody(bodyBox);

        // title and picture first (usually under a second) ...
        new Thread(() -> {
            try {
                final Extractor.Info m = Resolver.meta(this, url);
                runOnUiThread(() -> {
                    if (alive(dlg) && "loading".equals(bodyBox.getTag())) fillHeader(headBox, m, true);
                });
            } catch (Exception ignored) { }
        }).start();

        // ... then the full list of qualities
        new Thread(() -> {
            Extractor.Info got = null;
            String err = null;
            try {
                got = Resolver.get(this, url, false);
            } catch (Exception e) {
                err = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final Extractor.Info info = got;
            final String error = err;
            runOnUiThread(() -> {
                if (!alive(dlg)) return;
                if (info != null && autoStartDirect && info.direct && info.fmts.size() == 1) {
                    bodyBox.setTag("done");
                    dlg.dismiss();
                    Extractor.Fmt f = info.fmts.get(0);
                    startDownload(f.url, f.headers, null, null, "", "");
                    return;
                }
                bodyBox.setTag("done");
                if (info == null) {
                    headBox.removeAllViews();
                    bodyBox.removeAllViews();
                    bodyBox.addView(text("Could not read this link", 15, TXT, true));
                    TextView m = text(error, 12, BAD, false);
                    m.setPadding(0, dp(6), 0, dp(10));
                    bodyBox.addView(m);
                    LinearLayout fr = new LinearLayout(this);
                    fr.setGravity(Gravity.END);
                    if (!ytApp()) fr.addView(pill("Sign in", WARN, false, v -> { dlg.dismiss(); startActivity(new Intent(this, BrowserActivity.class).putExtra("url", url)); }));
                    fr.addView(pill("Close", PRIMARY, true, v -> dlg.dismiss()));
                    bodyBox.addView(fr);
                    return;
                }
                fillHeader(headBox, info, false);
                fillBody(bodyBox, dlg, info);
            });
        }).start();
    }

    private void fillHeader(LinearLayout head, final Extractor.Info in, boolean partial) {
        if (partial && in.title.isEmpty() && in.thumb.isEmpty()) return;
        head.removeAllViews();
        if (!in.thumb.isEmpty()) {
            final ImageView iv = new ImageView(this);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setBackground(rect(FIELD, 12, 0));
            iv.setClipToOutline(true);
            Bitmap cached = THUMBS.get(in.thumb);
            if (cached != null) {
                iv.setImageBitmap(cached);
            } else {
                iv.setAlpha(0f);
                new Thread(() -> {
                    try {
                        final Bitmap bm = Extractor.bitmap(in.thumb, in.thumbReferer);
                        if (bm != null) {
                            THUMBS.put(in.thumb, bm);
                            runOnUiThread(() -> { iv.setImageBitmap(bm); iv.animate().alpha(1f).setDuration(250).start(); });
                        }
                    } catch (Exception ignored) { }
                }).start();
                iv.animate().alpha(1f).setDuration(1).start();
            }
            iv.setBackground(rect(FIELD, 24, 0));
            android.widget.FrameLayout fl = new android.widget.FrameLayout(this);
            fl.addView(iv, new android.widget.FrameLayout.LayoutParams(-1, -1));
            android.widget.FrameLayout pb = circleBtn(0xFFFFFFFF, Ico.PLAY, 0xFF111111, v -> { if (sheetPlay != null) sheetPlay.run(); else toast("Still reading the qualities…"); });
            android.widget.FrameLayout.LayoutParams pp = new android.widget.FrameLayout.LayoutParams(dp(52), dp(52), Gravity.CENTER);
            fl.addView(pb, pp);
            head.addView(fl, new LinearLayout.LayoutParams(-1, dp(150)));
        }
        TextView title = text(in.title.isEmpty() ? in.url : in.title, 17, TXT, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setPadding(0, dp(10), 0, 0);
        title.setTextIsSelectable(true);
        head.addView(title);

        StringBuilder sub = new StringBuilder(in.site);
        if (!in.uploader.isEmpty() && !in.uploader.equals(in.site)) sub.append(" • ").append(in.uploader);
        if (in.duration > 0) sub.append(" • ").append(clock(in.duration / 1000));
        TextView st = text(sub.toString(), 12, SUB, false);
        st.setPadding(0, dp(3), 0, 0);
        head.addView(st);

        if (!in.desc.isEmpty()) {
            final TextView ds = text(in.desc, 12, SUB, false);
            ds.setMaxLines(2);
            ds.setEllipsize(android.text.TextUtils.TruncateAt.END);
            ds.setPadding(0, dp(6), 0, 0);
            head.addView(ds);
            final LinearLayout more = new LinearLayout(this);
            more.setGravity(Gravity.CENTER_VERTICAL);
            more.setPadding(0, dp(4), 0, dp(2));
            final TextView mt = text("See more", 13, PRIMARY, true);
            final View mc = chevron(0xFF2563EB);
            more.addView(mt);
            more.addView(mc, new LinearLayout.LayoutParams(dp(18), dp(18)));
            more.setVisibility(View.GONE);
            more.setOnClickListener(v -> {
                boolean open = ds.getMaxLines() > 2;
                ds.setMaxLines(open ? 2 : 500);
                ds.setEllipsize(open ? android.text.TextUtils.TruncateAt.END : null);
                mt.setText(open ? "See more" : "See less");
                mc.animate().rotation(open ? 0 : 180).setDuration(150).start();
            });
            head.addView(more);
            ds.post(() -> {
                android.text.Layout l = ds.getLayout();
                if (l != null && l.getLineCount() > 0 && l.getEllipsisCount(l.getLineCount() - 1) > 0) more.setVisibility(View.VISIBLE);
            });
        }
        head.setAlpha(0.2f);
        head.animate().alpha(1f).setDuration(220).start();
    }

    /** A thin rounded chevron (points down; rotate it 180 degrees when the list above it is open). */
    private View chevron(final int color) {
        return new View(this) {
            private final android.graphics.Paint p = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            private final android.graphics.Path path = new android.graphics.Path();
            @Override protected void onDraw(android.graphics.Canvas c) {
                p.setStyle(android.graphics.Paint.Style.STROKE);
                p.setStrokeWidth(getResources().getDisplayMetrics().density * 1.5f);
                p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                p.setStrokeJoin(android.graphics.Paint.Join.ROUND);
                p.setColor(color);
                float w = getWidth(), h = getHeight();
                path.reset();
                path.moveTo(w * 0.26f, h * 0.38f);
                path.lineTo(w * 0.5f, h * 0.62f);
                path.lineTo(w * 0.74f, h * 0.38f);
                c.drawPath(path, p);
            }
        };
    }

    private TextView link(String label, int color, View.OnClickListener l) {
        TextView t = text(label, 12, color, true);
        t.setPadding(0, dp(6), dp(14), dp(2));
        t.setOnClickListener(l);
        return t;
    }

    private void showHistory() {
        final List<History.Entry> l = History.list(this);
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(8));
        final AlertDialog[] dlg = new AlertDialog[1];
        if (l.isEmpty()) {
            box.addView(text("Nothing here yet. Links you open, downloads you start, pages you visit and searches you make are listed here.", 13, SUB, false));
        } else {
            ScrollView sv = new ScrollView(this);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            java.text.DateFormat df = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.SHORT, java.text.DateFormat.SHORT);
            for (final History.Entry e : l) {
                LinearLayout r = new LinearLayout(this);
                r.setOrientation(LinearLayout.VERTICAL);
                r.setPadding(0, dp(8), 0, dp(8));
                TextView tt = text(e.text, 14, TXT, true);
                tt.setMaxLines(2);
                tt.setEllipsize(android.text.TextUtils.TruncateAt.END);
                r.addView(tt);
                r.addView(text(e.type + " · " + df.format(new java.util.Date(e.time)), 11, SUB, false));
                r.setOnClickListener(v -> {
                    if (dlg[0] != null) dlg[0].dismiss();
                    if (e.type.equals("Search") || e.url.isEmpty()) { startActivity(new Intent(this, BrowserActivity.class).putExtra("url", e.url.isEmpty() ? "https://www.google.com/search?q=" + Uri.encode(e.text) : e.url)); return; }
                    urlField.setText(e.url);
                    urlField.setSelection(e.url.length());
                    if (e.type.equals("Opened") || e.type.equals("Download")) openDetails(e.url, false);
                    else startActivity(new Intent(this, BrowserActivity.class).putExtra("url", e.url));
                });
                col.addView(r);
            }
            sv.addView(col);
            box.addView(sv, new LinearLayout.LayoutParams(-1, dp(420)));
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("History").setView(box).setPositiveButton("Close", null);
        if (!l.isEmpty()) b.setNeutralButton("Clear all", (d, w) -> { History.clear(this); toast("History cleared"); });
        dlg[0] = b.show();
    }

    private void fillBody(LinearLayout body, final AlertDialog dlg, final Extractor.Info in) {
        body.removeAllViews();
        String noteText = in.note;
        if (ytApp() && (noteText.contains("confirm you") || noteText.contains("Sign in"))) {
            noteText = "YouTube is checking this network, so the qualities did not come back. Tap Try again, or switch between Wi-Fi and mobile data.";
        }
        if (!noteText.isEmpty()) {
            TextView n = text(noteText, 12, in.fmts.isEmpty() ? BAD : WARN, false);
            n.setPadding(0, dp(12), 0, 0);
            body.addView(n);
        }

        int imgs = 0;
        for (Extractor.Fmt f : in.fmts) if (f.mime.startsWith("image/")) imgs++;
        if (imgs >= 1) {
            final int total = imgs;
            TextView mk = pill(total == 1 ? "Make video: 1 picture + sound" : "Make slideshow video: " + total + " pictures + sound", PRIMARY, true, v -> { dlg.dismiss(); makeSlideshow(in); });
            LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-2, -2);
            mp.topMargin = dp(12);
            body.addView(mk, mp);
        }
        if (imgs >= 2) {
            final int total = imgs;
            TextView all = pill("Download all " + total + " images", PRIMARY, true, v -> {
                dlg.dismiss();
                for (Extractor.Fmt f : in.fmts) if (f.mime.startsWith("image/")) enqueue(f.url, f.headers, f.name, "", "");
                toast(total + " images added");
            });
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(-2, -2);
            ap.topMargin = dp(12);
            body.addView(all, ap);
        }

        curThumb = in.thumb == null ? "" : in.thumb;
        curChan = in.uploader == null ? "" : in.uploader;
        curPage = in.url == null ? "" : in.url;
        if (!in.fmts.isEmpty()) {
            boolean vids = false;
            for (Extractor.Fmt f : in.fmts) if (f.video && !f.mime.startsWith("image/")) { vids = true; break; }
            if (vids) {
                condensed(body, dlg, in);
                sheetFooter(body, dlg, in);
                return;
            } else {
                TextView hd = text("Available downloads · " + in.fmts.size(), 13, SUB, true);
                hd.setPadding(0, dp(14), 0, dp(6));
                body.addView(hd);
                renderRows(body, dlg, in, in.fmts, true);
            }
        }

        LinearLayout copies = new LinearLayout(this);
        copies.setGravity(Gravity.END);
        if (!in.title.isEmpty()) copies.addView(pill("Copy title", SUB, false, v -> copy("Title", in.title)));
        if (!in.desc.isEmpty()) copies.addView(pill("Copy description", SUB, false, v -> copy("Description", in.desc)));
        copies.addView(pill("Copy link", SUB, false, v -> copy("Link", in.url)));
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(8);
        body.addView(copies, cp);

        LinearLayout foot = new LinearLayout(this);
        foot.setGravity(Gravity.END);
        if (ytApp() && in.fmts.isEmpty()) foot.addView(pill("Try again", PRIMARY, true, v -> { dlg.dismiss(); Resolver.forget(in.url); openDetails(in.url, false); }));
        foot.addView(pill("Copy all details", PRIMARY, false, v -> copy("Details", allDetails(in))));
        if (!ytApp()) foot.addView(pill("Browse & grab", PRIMARY, false, v -> {
            dlg.dismiss();
            startActivity(new Intent(this, BrowserActivity.class).putExtra("url", in.url));
        }));
        if (in.fmts.isEmpty() && !ytApp()) {
            foot.addView(pill("Sign in", WARN, false, v -> {
                dlg.dismiss();
                startActivity(new Intent(this, BrowserActivity.class).putExtra("url", in.url));
            }));
        }
        foot.addView(pill("Close", PRIMARY, true, v -> dlg.dismiss()));
        body.addView(foot, new LinearLayout.LayoutParams(-1, -2));
    }

    // ---------------------------------------------------------------- YouTube-style short list

    private String ytLang = "";

    private static String langName(String code) {
        if (code == null || code.isEmpty()) return "";
        String n = new Locale(code).getDisplayLanguage(Locale.ENGLISH);
        if (n == null || n.isEmpty()) n = code;
        return n.length() > 0 ? Character.toUpperCase(n.charAt(0)) + n.substring(1) : n;
    }

    private static int heightOfLabel(String label) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+)p").matcher(label == null ? "" : label);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private static int fpsOfLabel(String label) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^\\d+p(\\d+)").matcher(label == null ? "" : label);
        return m.find() ? Integer.parseInt(m.group(1)) : 30;
    }

    private static boolean betterVideo(Extractor.Fmt n, Extractor.Fmt o) {
        boolean na = n.audio || !n.audioUrl.isEmpty(), oa = o.audio || !o.audioUrl.isEmpty();
        if (na != oa) return na;
        boolean n30 = fpsOfLabel(n.label) <= 30, o30 = fpsOfLabel(o.label) <= 30;
        if (n30 != o30) return n30;
        if (n.rank != o.rank) return n.rank < o.rank;
        return false;
    }

    /** The sound track to merge into a video row, in the language chosen at the top of the list. */
    private Extractor.Fmt soundFor(Extractor.Info in, Extractor.Fmt v) {
        if (v.audioUrl.isEmpty() || ytLang.isEmpty()) return null;
        boolean mp4 = v.ext.matches("mp4|m4v|mov");
        Extractor.Fmt best = null;
        for (Extractor.Fmt a : in.fmts) {
            if (a.video || !a.audio || !ytLang.equals(a.lang)) continue;
            boolean ok = mp4 ? a.ext.matches("m4a|mp4") : a.ext.matches("webm|opus|ogg");
            if (ok && (best == null || a.size > best.size)) best = a;
        }
        return best;
    }

    // ---------------------------------------------------------------- quality picker (pick, then one big Download button)

    private String renameTo = "";

    private static String vmVideoLabel(Extractor.Fmt f) {
        int h = heightOfLabel(f.label);
        String q = h + "P" + (h >= 2160 ? " 4K" : h >= 1440 ? " 2K" : h >= 720 ? " HD" : "");
        return q + " (" + (f.ext == null || f.ext.isEmpty() ? "MP4" : f.ext.toUpperCase(Locale.US)) + ")";
    }

    private static String vmAudioLabel(Extractor.Fmt f) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*kbps").matcher(f.label + " " + f.detail);
        String k = m.find() ? m.group(1) + "K" : "Audio";
        return k + " (" + (f.ext == null || f.ext.isEmpty() ? "M4A" : f.ext.toUpperCase(Locale.US)) + ")";
    }

    private String freeSpace() {
        try {
            android.os.StatFs st = new android.os.StatFs(android.os.Environment.getExternalStorageDirectory().getPath());
            return String.format(Locale.US, "%.1fGB FREE/%.1fGB", st.getAvailableBytes() / 1e9, st.getTotalBytes() / 1e9);
        } catch (Exception e) { return ""; }
    }

    private static int kbpsOf(Extractor.Fmt f) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)\\s*kbps").matcher(f.label + " " + f.detail);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    // state of the open download sheet
    private Extractor.Fmt sheetPick;
    private int sheetTab;            // 0 all, 1 video, 2 audio
    private boolean sheetAudOpen;
    private Runnable sheetRedraw, sheetPlay;
    private LinearLayout sheetBottom, sheetDyn;
    private boolean saveGal = true;
    private ScrollView sheetScroll;

    private android.widget.FrameLayout circleBtn(int fill, int kind, int icoColor, View.OnClickListener l) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(fill);
        f.setBackground(g);
        f.addView(new Ico(this, kind).color(icoColor), new android.widget.FrameLayout.LayoutParams(-1, -1));
        if (l != null) f.setOnClickListener(l);
        return f;
    }

    /** Top of the download sheet: logo, title, Video / Audio / All tabs and a close button. */
    private View sheetBar(final AlertDialog[] dref) {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, 0, 0, dp(8));
        bar.addView(circleBtn(dark ? 0xFF1E293B : 0xFF0F172A, Ico.DOWNLOAD, Color.WHITE, null), new LinearLayout.LayoutParams(dp(38), dp(38)));
        TextView t = text("Downloader", 20, TXT, true);
        t.setPadding(dp(10), 0, 0, 0);
        t.setSingleLine(true);
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        final LinearLayout tabs = new LinearLayout(this);
        tabs.setPadding(dp(3), dp(3), dp(3), dp(3));
        tabs.setBackground(rect(dark ? 0xFF1B2640 : 0xFFEEF1F6, 20, 0));
        final String[] names = {"Video", "Audio", "All"};
        final int[] vals = {1, 2, 0};
        final TextView[] tv = new TextView[3];
        final Runnable paintTabs = () -> {
            for (int i = 0; i < 3; i++) {
                boolean on = sheetTab == vals[i];
                tv[i].setTextColor(on ? (dark ? Color.WHITE : 0xFF0F172A) : SUB);
                tv[i].setBackground(on ? rect(dark ? 0xFF2A3A5C : 0xFFFFFFFF, 17, 0) : null);
            }
        };
        for (int i = 0; i < 3; i++) {
            final int val = vals[i];
            tv[i] = text(names[i], 13, SUB, true);
            tv[i].setGravity(Gravity.CENTER);
            tv[i].setPadding(dp(10), dp(7), dp(10), dp(7));
            tv[i].setOnClickListener(v -> {
                sheetTab = val;
                paintTabs.run();
                if (sheetRedraw != null) sheetRedraw.run();
            });
            tabs.addView(tv[i]);
        }
        paintTabs.run();
        bar.addView(tabs);
        android.widget.FrameLayout x = circleBtn(dark ? 0xFF1B2640 : 0xFFEEF1F6, Ico.CLOSE, TXT, v -> { if (dref[0] != null) dref[0].dismiss(); });
        LinearLayout.LayoutParams xp = new LinearLayout.LayoutParams(dp(38), dp(38));
        xp.leftMargin = dp(8);
        bar.addView(x, xp);
        return bar;
    }

    /**
     * YouTube serves only the first part of a stream at once (a limit of roughly half a minute of video, growing as time goes by).
     * A WebM file keeps its index at the very end, far beyond that, so the player waits on a blank screen. MP4 keeps it at the start:
     * for the preview use the MP4 of the same video (the highest one not above the chosen height). The download is not changed.
     */
    private Extractor.Fmt previewPick(Extractor.Info in, Extractor.Fmt f) {
        if (f == null || !f.video || f.hls || f.url == null || !Segmented.googlevideo(f.url) || !f.ext.matches("webm|mkv")) return f;
        int h = heightOfLabel(f.label);
        Extractor.Fmt best = null, low = null;
        for (Extractor.Fmt a : in.fmts) {
            if (!a.video || a.hls || a.url == null || !Segmented.googlevideo(a.url) || a.audioUrl.isEmpty() || !a.ext.matches("mp4|m4v")) continue;
            int ah = heightOfLabel(a.label);
            if (ah <= h) { if (best == null || ah > heightOfLabel(best.label)) best = a; }
            else if (low == null || ah < heightOfLabel(low.label)) low = a;
        }
        return best != null ? best : low != null ? low : f;
    }

    private void previewFmt(Extractor.Info in, Extractor.Fmt f) {
        if (f == null || f.hls) { toast("Preview is not available for this one"); return; }
        Extractor.Fmt p = previewPick(in, f);
        Extractor.Fmt s2 = soundFor(in, p);
        String au = s2 != null ? s2.url : p.audioUrl;
        String ah = s2 != null ? s2.headers : p.audioHeaders;
        String cl = p.client != null && !p.client.isEmpty() ? p.client : (in.client == null ? "" : in.client);
        openPreview(p.url, p.headers, p.mime, p.name, au, ah, cl);
    }

    private void startPicked(AlertDialog dlg, Extractor.Info in, Extractor.Fmt f) {
        if (f == null) return;
        dlg.dismiss();
        Extractor.Fmt s2 = soundFor(in, f);
        String nm = f.name;
        if (nm != null && !renameTo.isEmpty()) { int d = nm.lastIndexOf('.'); nm = renameTo.replaceAll("[\\\\/:*?\"<>|]+", "_") + (d > 0 ? nm.substring(d) : ""); }
        if (s2 != null && nm != null) { int d = nm.lastIndexOf('.'); nm = d > 0 ? nm.substring(0, d) + " [" + langName(ytLang) + "]" + nm.substring(d) : nm; }
        String cl = f.client != null && !f.client.isEmpty() ? f.client : (in.client == null ? "" : in.client);
        startDownload(f.url, f.headers, nm, f.mime, s2 != null ? s2.url : f.audioUrl, s2 != null ? s2.headers : f.audioHeaders, f.hls, cl);
    }

    private static String vmQuality(Extractor.Fmt f) {
        int h = heightOfLabel(f.label);
        if (h > 0) return h + "p";
        String l = f.label == null ? "" : f.label.split(" · ")[0].trim();
        return l.isEmpty() ? "Video" : l;
    }

    private static String extUp(Extractor.Fmt f) {
        return f.ext == null || f.ext.isEmpty() ? "" : f.ext.toUpperCase(Locale.US);
    }

    private static String audioTitle(Extractor.Fmt f) {
        int k = kbpsOf(f);
        return (k >= 128 ? "High" : k >= 64 ? "Medium" : k > 0 ? "Low" : "Audio") + (k > 0 ? " " + k + " kbps" : "");
    }

    private View sheetCaption(Integer ico, String name, String hint) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(2), dp(12), dp(2), dp(6));
        if (ico != null) {
            r.addView(new Ico(this, ico).color(TXT), new LinearLayout.LayoutParams(dp(30), dp(24)));
        }
        TextView t = text(name, 14, TXT, true);
        t.setLetterSpacing(0.14f);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(text(hint, 13, SUB, false));
        return r;
    }

    private View sheetCards(final Extractor.Info in, final List<Extractor.Fmt> list, final Extractor.Fmt[] picked, final List<Runnable> paint) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout line = null;
        for (int i = 0; i < list.size(); i++) {
            if (i % 3 == 0) { line = new LinearLayout(this); col.addView(line, new LinearLayout.LayoutParams(-1, -2)); }
            final Extractor.Fmt f = list.get(i);
            final LinearLayout cell = new LinearLayout(this);
            cell.setGravity(Gravity.CENTER_VERTICAL);
            cell.setPadding(dp(9), dp(7), dp(5), dp(7));
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            LinearLayout top = new LinearLayout(this);
            top.setGravity(Gravity.CENTER_VERTICAL);
            TextView q = text(vmQuality(f), 15, TXT, true);
            q.setSingleLine(true);
            top.addView(q);
            if (i == 0 && list.size() > 1) {
                TextView best = text("BEST", 8, 0xFF111111, true);
                best.setPadding(dp(5), dp(1), dp(5), dp(1));
                best.setBackground(rect(0xFFFFE600, 8, 0));
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
                bp.leftMargin = dp(4);
                top.addView(best, bp);
            }
            tx.addView(top);
            TextView sub = text((f.size > 0 ? sizeText(f.size) + " • " : "") + extUp(f), 10, SUB, false);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tx.addView(sub);
            cell.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            if (!f.hls) cell.addView(circleBtn(0xFFFFFFFF, Ico.PLAY, 0xFF111111, v -> previewFmt(in, f)), new LinearLayout.LayoutParams(dp(24), dp(24)));
            cell.setOnClickListener(v -> { picked[0] = f; sheetPick = f; for (Runnable r : paint) r.run(); });
            paint.add(() -> {
                boolean on = picked[0] == f;
                GradientDrawable g = rect(on ? (dark ? 0xFF14284D : 0xFFEAF1FF) : (dark ? 0xFF182238 : 0xFFF1F3F6), 16, 0);
                if (on) g.setStroke(dp(2), 0xFF1D6FF2);
                cell.setBackground(g);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            lp.setMargins(dp(3), dp(3), dp(3), dp(3));
            line.addView(cell, lp);
        }
        if (line != null) for (int k = list.size() % 3; k != 0 && k < 3; k++) line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        return col;
    }

    private View sheetAudio(final Extractor.Info in, final List<Extractor.Fmt> auds, final Extractor.Fmt[] picked, final List<Runnable> paint) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        List<Extractor.Fmt> shown = new ArrayList<>();
        if (sheetAudOpen) shown.addAll(auds);
        else shown.add(auds.contains(picked[0]) ? picked[0] : auds.get(0));
        for (int i = 0; i < shown.size(); i++) {
            final Extractor.Fmt f = shown.get(i);
            final LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(8), dp(7), dp(8), dp(7));
            row.setBackground(rect(dark ? 0xFF182238 : 0xFFFFFFFF, 16, LINE));
            android.widget.FrameLayout ic = new android.widget.FrameLayout(this);
            ic.setBackground(rect(0xFF2563EB, 12, 0));
            ic.addView(new Ico(this, Ico.NOTE).color(Color.WHITE), new android.widget.FrameLayout.LayoutParams(-1, -1));
            row.addView(ic, new LinearLayout.LayoutParams(dp(34), dp(34)));
            TextView t = text(audioTitle(f) + " • " + (extUp(f).isEmpty() ? "M4A" : extUp(f)) + (f.size > 0 ? " • " + sizeText(f.size) : ""), 13, TXT, true);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t.setPadding(dp(12), 0, dp(6), 0);
            row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            final android.widget.FrameLayout ck = new android.widget.FrameLayout(this);
            final Ico cki = new Ico(this, Ico.CHECK).color(Color.WHITE);
            ck.addView(cki, new android.widget.FrameLayout.LayoutParams(-1, -1));
            row.addView(ck, new LinearLayout.LayoutParams(dp(26), dp(26)));
            if (i == 0 && auds.size() > 1) {
                View chev = chevron(0xFFB4BBC8);
                chev.setRotation(sheetAudOpen ? 180 : 0);
                chev.setOnClickListener(v -> { sheetAudOpen = !sheetAudOpen; if (sheetRedraw != null) sheetRedraw.run(); });
                row.addView(chev, new LinearLayout.LayoutParams(dp(34), dp(34)));
            }
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(32), dp(32));
            pl.leftMargin = dp(2);
            row.addView(circleBtn(dark ? 0xFF2A3A5C : 0xFFEDEFF3, Ico.PLAY, TXT, v -> previewFmt(in, f)), pl);
            row.setOnClickListener(v -> { picked[0] = f; sheetPick = f; for (Runnable r : paint) r.run(); });
            paint.add(() -> {
                boolean on = picked[0] == f;
                GradientDrawable g = new GradientDrawable();
                g.setShape(GradientDrawable.OVAL);
                if (on) g.setColor(0xFF1D6FF2); else { g.setColor(0x00000000); g.setStroke(dp(2), 0xFF94A3B8); }
                ck.setBackground(g);
                cki.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(6);
            col.addView(row, lp);
        }
        return col;
    }

    /** The download sheet: video qualities as cards, audio-only below, More options, one Download button. */
    private void sheet(final LinearLayout box, final AlertDialog dlg, final Extractor.Info in, final List<Extractor.Fmt> vlist, final List<Extractor.Fmt> auds, final List<Extractor.Fmt> more) {
        sheetDyn.removeAllViews();
        final boolean showV = sheetTab != 2 && !vlist.isEmpty();
        final boolean showA = sheetTab != 1 && !auds.isEmpty();
        final Extractor.Fmt[] picked = new Extractor.Fmt[1];
        if (sheetPick != null && ((showV && vlist.contains(sheetPick)) || (showA && auds.contains(sheetPick)))) picked[0] = sheetPick;
        if (picked[0] == null && showV) {
            for (Extractor.Fmt f : vlist) if (heightOfLabel(f.label) <= 1080 && picked[0] == null) picked[0] = f;
            if (picked[0] == null) picked[0] = vlist.get(vlist.size() - 1);
        }
        if (picked[0] == null && showA) picked[0] = auds.get(0);
        sheetPick = picked[0];
        final List<Runnable> paint = new ArrayList<>();

        if (showV) {
            box.addView(sheetCaption(Ico.MOVIE, "VIDEO", vlist.size() + (vlist.size() == 1 ? " quality" : " qualities")));
            box.addView(sheetCards(in, vlist, picked, paint));
        }
        if (showA) {
            box.addView(sheetCaption(null, "AUDIO ONLY", auds.size() + (auds.size() == 1 ? " option" : " options")));
            box.addView(sheetAudio(in, auds, picked, paint));
        }
        sheetPlay = () -> previewFmt(in, picked[0]);

        if (!more.isEmpty() && sheetTab == 0) {
            final LinearLayout moreBox = new LinearLayout(this);
            moreBox.setOrientation(LinearLayout.VERTICAL);
            moreBox.setVisibility(View.GONE);
            LinearLayout mh = new LinearLayout(this);
            mh.setGravity(Gravity.CENTER_VERTICAL);
            mh.setPadding(dp(2), dp(8), dp(2), dp(6));
            mh.addView(text("More options", 15, TXT, true), new LinearLayout.LayoutParams(0, -2, 1));
            TextView chip = text(more.size() + " more", 12, SUB, true);
            chip.setPadding(dp(10), dp(4), dp(10), dp(4));
            chip.setBackground(rect(dark ? 0xFF1B2640 : 0xFFEEF1F6, 12, 0));
            mh.addView(chip);
            final View chev = chevron(0xFFB4BBC8);
            LinearLayout.LayoutParams cvp = new LinearLayout.LayoutParams(dp(28), dp(28));
            cvp.leftMargin = dp(6);
            mh.addView(chev, cvp);
            final LinearLayout mhf = mh;
            mh.setOnClickListener(v -> {
                boolean open = moreBox.getVisibility() == View.VISIBLE;
                if (!open && moreBox.getChildCount() == 0) renderRows(moreBox, dlg, in, more, false);
                moreBox.setVisibility(open ? View.GONE : View.VISIBLE);
                chev.animate().rotation(open ? 0 : 180).setDuration(150).start();
                // the list opens below the part you can see: bring it into view
                if (!open && sheetScroll != null) sheetScroll.post(() -> sheetScroll.smoothScrollTo(0, Math.max(0, mhf.getTop() - dp(8))));
            });
            box.addView(mh);
            box.addView(moreBox);
        }

        // what will be downloaded
        LinearLayout sr = new LinearLayout(this);
        sr.setGravity(Gravity.CENTER_VERTICAL);
        sr.setPadding(dp(2), dp(6), dp(2), dp(6));
        final TextView sum = text("", 13, SUB, false);
        sum.setSingleLine(true);
        sum.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sr.addView(sum, new LinearLayout.LayoutParams(0, -2, 1));
        sr.addView(link("Rename", PRIMARY, v -> {
            final EditText et = new EditText(this);
            et.setText(renameTo.isEmpty() ? in.title : renameTo);
            et.setSingleLine(true);
            new AlertDialog.Builder(this).setTitle("Rename").setView(et)
                    .setPositiveButton("OK", (d, w) -> renameTo = et.getText().toString().trim())
                    .setNegativeButton("Cancel", null).show();
        }));
        sheetDyn.addView(sr);

        final LinearLayout dl = new LinearLayout(this);
        dl.setGravity(Gravity.CENTER);
        GradientDrawable dg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF0B2A6B, 0xFF2F80FF});
        dg.setCornerRadius(dp(25));
        dl.setBackground(dg);
        dl.addView(new Ico(this, Ico.DOWNLOAD).color(Color.WHITE), new LinearLayout.LayoutParams(dp(30), dp(30)));
        final TextView dt = text("Download", 17, Color.WHITE, true);
        dt.setPadding(dp(6), 0, 0, 0);
        dl.addView(dt);
        dl.setOnClickListener(v -> startPicked(dlg, in, picked[0]));
        sheetDyn.addView(dl, new LinearLayout.LayoutParams(-1, dp(50)));

        paint.add(() -> {
            Extractor.Fmt f = picked[0];
            if (f == null) { sum.setText(""); dt.setText("Download"); return; }
            String q = f.video ? vmQuality(f) : audioTitle(f);
            sum.setText(q + (extUp(f).isEmpty() ? "" : " • " + extUp(f)) + (f.size > 0 ? " • " + sizeText(f.size) : ""));
            dt.setText(f.size > 0 ? "Download • " + sizeText(f.size) : "Download");
        });
        for (Runnable r : paint) r.run();

        TextView ready = text("⚡ Ready • No ads • Fast servers", 12, SUB, false);
        ready.setGravity(Gravity.CENTER);
        ready.setPadding(0, dp(6), 0, dp(2));
        sheetDyn.addView(ready);
    }

    /** Copy chips and Close under the sheet. */
    private void sheetFooter(LinearLayout body, final AlertDialog dlg, final Extractor.Info in) {
        View line = new View(this);
        line.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, dp(1));
        lp.topMargin = dp(6);
        sheetBottom.addView(line, lp);
        if (ytApp()) {
            // where this download is saved: also in the phone's Gallery, or only inside the app
            saveGal = Gallery.on(this);
            LinearLayout gr = new LinearLayout(this);
            gr.setGravity(Gravity.CENTER_VERTICAL);
            gr.setPadding(0, dp(8), 0, 0);
            gr.addView(text("Save in Gallery", 13, TXT, true), new LinearLayout.LayoutParams(0, -2, 1));
            final android.widget.Switch gsw = new android.widget.Switch(this);
            gsw.setChecked(saveGal);
            gsw.setOnCheckedChangeListener((b, on) -> { saveGal = on; Prefs.putBool(this, Gallery.KEY, on); });
            gr.addView(gsw);
            gr.setOnClickListener(v -> gsw.toggle());
            sheetBottom.addView(gr);
        }
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, dp(8), 0, 0);
        r.addView(text("Copy", 13, SUB, true));
        int chipBg = dark ? 0xFF1B2640 : 0xFFEEF1F6;
        String[] names = {"Title", "Description", "Link", "All"};
        for (final String n : names) {
            if (n.equals("Title") && in.title.isEmpty()) continue;
            if (n.equals("Description") && in.desc.isEmpty()) continue;
            TextView c = text(n, 12, TXT, true);
            c.setPadding(dp(9), dp(7), dp(9), dp(7));
            c.setBackground(rect(chipBg, 16, 0));
            c.setOnClickListener(v -> {
                if (n.equals("Title")) copy("Title", in.title);
                else if (n.equals("Description")) copy("Description", in.desc);
                else if (n.equals("Link")) copy("Link", in.url);
                else copy("Details", allDetails(in));
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
            cp.leftMargin = dp(5);
            r.addView(c, cp);
        }
        View sp = new View(this);
        r.addView(sp, new LinearLayout.LayoutParams(0, 1, 1));
        TextView cl = text("✕ Close", 12, TXT, true);
        cl.setPadding(dp(10), dp(7), dp(10), dp(7));
        cl.setBackground(rect(chipBg, 16, 0));
        cl.setOnClickListener(v -> dlg.dismiss());
        r.addView(cl);
        sheetBottom.addView(r);
        if (!ytApp()) {
            TextView bg = text("Browse & grab", 13, PRIMARY, true);
            bg.setGravity(Gravity.CENTER);
            bg.setPadding(0, dp(8), 0, dp(2));
            bg.setOnClickListener(v -> { dlg.dismiss(); startActivity(new Intent(this, BrowserActivity.class).putExtra("url", in.url)); });
            sheetBottom.addView(bg);
        }
    }

    private void condensed(final LinearLayout body, final AlertDialog dlg, final Extractor.Info in) {
        // languages the sound comes in
        final List<String> langs = new ArrayList<>();
        String def = "";
        for (Extractor.Fmt a : in.fmts) if (!a.video && a.audio && !a.lang.isEmpty()) { if (!langs.contains(a.lang)) langs.add(a.lang); if (a.dflt) def = a.lang; }
        final String defLang = def.isEmpty() && !langs.isEmpty() ? langs.get(0) : def;
        ytLang = "";
        renameTo = "";
        final LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        final Runnable[] draw = new Runnable[1];
        if (langs.size() > 1) {
            TextView lh = text("Audio language · " + langs.size(), 13, SUB, true);
            lh.setPadding(0, dp(14), 0, dp(6));
            body.addView(lh);
            final LinearLayout chipRow = new LinearLayout(this);
            chipRow.setOrientation(LinearLayout.VERTICAL);
            body.addView(chipRow);
            final Runnable[] chips = new Runnable[1];
            chips[0] = () -> {
                chipRow.removeAllViews();
                LinearLayout line = null;
                int n = 0;
                for (final String l : langs) {
                    if (n % 3 == 0) { line = new LinearLayout(this); chipRow.addView(line); }
                    boolean on = (ytLang.isEmpty() ? defLang : ytLang).equals(l);
                    TextView c = pill(langName(l) + (l.equals(defLang) ? " (default)" : ""), on ? PRIMARY : SUB, on, v -> { ytLang = l.equals(defLang) ? "" : l; chips[0].run(); draw[0].run(); });
                    line.addView(c);
                    n++;
                }
            };
            chips[0].run();
        }
        body.addView(box);
        draw[0] = () -> {
            box.removeAllViews();
            final List<Extractor.Fmt> vlist = new ArrayList<>(), more = new ArrayList<>(), auds = new ArrayList<>(), plain = new ArrayList<>();
            java.util.TreeMap<Integer, Extractor.Fmt> best = new java.util.TreeMap<>(java.util.Collections.reverseOrder());
            List<Extractor.Fmt> rest = new ArrayList<>();
            Extractor.Fmt snd = null;
            for (Extractor.Fmt f : in.fmts) {
                if (f.mime.startsWith("image/")) { more.add(f); continue; }
                if (f.video) {
                    int h = heightOfLabel(f.label);
                    Extractor.Fmt o = best.get(h);
                    if (h <= 0) plain.add(f);
                    else if (o == null) best.put(h, f);
                    else if (betterVideo(f, o)) { rest.add(o); best.put(h, f); } else rest.add(f);
                } else if (f.audio) {
                    String lg = ytLang.isEmpty() ? defLang : ytLang;
                    boolean langOk = langs.isEmpty() || f.lang.isEmpty() || f.lang.equals(lg);
                    if (langOk && snd == null) snd = f;
                    if (langOk && auds.size() < 4 && !(f.detail + f.label).contains("drc")) auds.add(f);
                    else if (!(langOk && snd == f)) rest.add(f);
                } else rest.add(f);
            }
            List<Extractor.Fmt> vs = new ArrayList<>(best.values());
            if (vs.isEmpty()) vs.addAll(plain); else rest.addAll(plain);
            for (int i = 0; i < vs.size(); i++) { if (i < 8) vlist.add(vs.get(i)); else more.add(vs.get(i)); }
            more.addAll(rest);
            sheet(box, dlg, in, vlist, auds, more);
        };
        sheetRedraw = draw[0];
        draw[0].run();
    }

    private void renderRows(LinearLayout body, final AlertDialog dlg, final Extractor.Info in, List<Extractor.Fmt> rows, boolean headers) {
        int idx = 0;
        int grp = -1;
        for (final Extractor.Fmt f : rows) {
            int g = f.mime.startsWith("image/") ? 2 : f.video ? 0 : 1;
            if (headers && g != grp && rows.size() > 3) {
                grp = g;
                TextView gh = text(g == 0 ? "Video · with sound" : g == 1 ? "Sound only" : "Pictures", 12, SUB, true);
                gh.setPadding(dp(2), dp(idx == 0 ? 0 : 10), 0, dp(4));
                body.addView(gh);
            }
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(12), dp(10), dp(10), dp(8));
            row.setBackground(rect(FIELD, 12, LINE));
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            String tierName = f.video ? tierOf(f.label) : "";
            String rowTitle = tierName.isEmpty() ? f.label : f.label + "  ·  " + tierName;
            if (ytApp()) {
                if (f.video && !tierName.isEmpty()) rowTitle = tierName + " (" + f.label.replaceAll("^(\\d+p).*", "$1") + ")";
                else if (!f.video && f.mime != null && f.mime.startsWith("audio/")) rowTitle = "Audio only · " + f.label.replace("Audio · ", "");
                if (!f.video && !f.lang.isEmpty()) rowTitle += " · " + langName(f.lang);
            }
            tx.addView(text(rowTitle, 14, TXT, true));
            String det = f.detail;
            if (f.video && !ytLang.isEmpty() && !f.audioUrl.isEmpty()) det += " · " + langName(ytLang);
            tx.addView(text(det, 12, SUB, false));
            LinearLayout links = new LinearLayout(this);
            if (!f.hls && previewable(f.mime, f.ext)) links.addView(link("▶ Preview", PRIMARY, v -> {
                previewFmt(in, f);
            }));
            links.addView(link("Copy URL", SUB, v -> copy("Direct URL", f.url)));
            tx.addView(links);
            row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(pill("Download", PRIMARY, true, v -> {
                dlg.dismiss();
                Extractor.Fmt s2 = soundFor(in, f);
                String nm = f.name;
                if (s2 != null && nm != null) { int d = nm.lastIndexOf('.'); nm = d > 0 ? nm.substring(0, d) + " [" + langName(ytLang) + "]" + nm.substring(d) : nm; }
                String cl = f.client != null && !f.client.isEmpty() ? f.client : (in.client == null ? "" : in.client);
                startDownload(f.url, f.headers, nm, f.mime, s2 != null ? s2.url : f.audioUrl, s2 != null ? s2.headers : f.audioHeaders, f.hls, cl);
            }));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.bottomMargin = dp(6);
            body.addView(row, rp);
            row.setAlpha(0f);
            row.setTranslationY(dp(10));
            row.animate().alpha(1f).translationY(0f).setStartDelay(Math.min(idx, 10) * 35L).setDuration(220).start();
            idx++;
        }
    }

    static boolean previewable(String mime, String ext) {
        String m = mime == null ? "" : mime.toLowerCase(Locale.US);
        String e = ext == null ? "" : ext.toLowerCase(Locale.US);
        return m.startsWith("video/") || m.startsWith("audio/") || m.startsWith("image/") || m.startsWith("text/")
                || e.matches("mp4|m4v|webm|mkv|mov|3gp|mp3|m4a|aac|ogg|opus|wav|flac|jpg|jpeg|png|gif|webp|bmp|txt|log|md|json|csv|xml");
    }

    private void openPreview(String uri, String headers, String mime, String title) { openPreview(uri, headers, mime, title, "", ""); }

    private boolean ytApp() { return getResources().getBoolean(R.bool.is_youtube); }

    private void openPreview(String uri, String headers, String mime, String title, String audio) {
        openPreview(uri, headers, mime, title, audio, "");
    }

    private void openPreview(String uri, String headers, String mime, String title, String audio, String audioHeaders) {
        openPreview(uri, headers, mime, title, audio, audioHeaders, "");
    }

    private void openPreview(String uri, String headers, String mime, String title, String audio, String audioHeaders, String client) {
        if (ytApp() && (mime == null || mime.startsWith("video/") || mime.startsWith("audio/") || mime.isEmpty())) {
            java.util.ArrayList<String> u = new java.util.ArrayList<>(), n = new java.util.ArrayList<>();
            u.add(uri);
            n.add(title == null ? "" : title);
            startActivity(new Intent(this, YtPlayerActivity.class).putStringArrayListExtra("uris", u).putStringArrayListExtra("names", n)
                    .putStringArrayListExtra("thumbs", new java.util.ArrayList<>(java.util.Collections.singletonList(uri != null && uri.startsWith("http") && curThumb != null ? curThumb : "")))
                    .putExtra("headers", headers == null ? "" : headers)
                    .putExtra("audio_uri", audio == null ? "" : audio)
                    .putExtra("audio_headers", audioHeaders == null ? "" : audioHeaders)
                    .putExtra("client", client == null ? "" : client)
                    .putExtra("page", curPage));
            return;
        }
        startActivity(new Intent(this, PreviewActivity.class).putExtra("audio_uri", audio == null ? "" : audio).putExtra("uri", uri).putExtra("headers", headers == null ? "" : headers)
                .putExtra("audio_headers", audioHeaders == null ? "" : audioHeaders).putExtra("client", client == null ? "" : client)
                .putExtra("mime", mime == null ? "" : mime).putExtra("title", title == null ? "" : title).putExtra("page", curPage));
    }

    private void copy(String what, String text) {
        ((ClipboardManager) getSystemService(CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText(what, text));
        toast(what + " copied");
    }

    private String allDetails(Extractor.Info in) {
        StringBuilder b = new StringBuilder();
        b.append("Title: ").append(in.title).append('\n');
        b.append("Site: ").append(in.site).append('\n');
        if (!in.uploader.isEmpty()) b.append("Uploader: ").append(in.uploader).append('\n');
        if (in.duration > 0) b.append("Duration: ").append(clock(in.duration / 1000)).append('\n');
        b.append("Link: ").append(in.url).append('\n');
        if (!in.thumb.isEmpty()) b.append("Thumbnail: ").append(in.thumb).append('\n');
        if (!in.desc.isEmpty()) b.append("\nDescription:\n").append(in.desc).append('\n');
        if (!in.fmts.isEmpty()) b.append("\nDownloads:\n");
        for (Extractor.Fmt f : in.fmts) {
            b.append("- ").append(f.label).append(" · ").append(f.detail).append('\n').append("  ").append(f.url).append('\n');
            if (!f.audioUrl.isEmpty()) b.append("  audio: ").append(f.audioUrl).append('\n');
        }
        return b.toString();
    }

    // ---------------------------------------------------------------- batch and advanced options

    private EditText field(String hint, boolean multi) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(SUB);
        e.setTextColor(TXT);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        e.setBackground(rect(FIELD, 10, LINE));
        e.setPadding(dp(12), dp(9), dp(12), dp(9));
        if (multi) { e.setMinLines(3); e.setGravity(Gravity.TOP); e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE); }
        else e.setSingleLine(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(6);
        e.setLayoutParams(lp);
        return e;
    }

    private static String txt(EditText e) {
        return e == null ? "" : e.getText().toString().trim();
    }

    private String advancedHeaders() { return advancedHeaders(this); }

    static String advancedHeaders(android.content.Context c) {
        StringBuilder b = new StringBuilder();
        String ref = Prefs.getStr(c, "adv_ref", "").trim(), ck = Prefs.getStr(c, "adv_cookie", "").trim(), ua = Prefs.getStr(c, "adv_ua", "").trim();
        String hd = Prefs.getStr(c, "adv_headers", ""), us = Prefs.getStr(c, "adv_user", "").trim(), pw = Prefs.getStr(c, "adv_pass", "");
        if (!ref.isEmpty()) b.append("Referer: ").append(ref).append('\n');
        if (!ck.isEmpty()) b.append("Cookie: ").append(ck).append('\n');
        if (!ua.isEmpty()) b.append("User-Agent: ").append(ua).append('\n');
        for (String line : hd.split("\n")) if (line.contains(":")) b.append(line.trim()).append('\n');
        if (!us.isEmpty()) b.append("Authorization: Basic ").append(android.util.Base64.encodeToString((us + ":" + pw).getBytes(), android.util.Base64.NO_WRAP)).append('\n');
        return b.toString();
    }

    private static java.util.List<String> expand(String s) {
        java.util.List<String> out = new java.util.ArrayList<>();
        Matcher m = Pattern.compile("\\[(\\d+)-(\\d+)\\]").matcher(s);
        if (m.find()) {
            int w = m.group(1).length();
            long a = Long.parseLong(m.group(1)), b = Long.parseLong(m.group(2));
            if (b - a > 2000) b = a + 2000;
            for (long i = a; i <= b; i++) {
                out.addAll(expand(s.substring(0, m.start()) + String.format(Locale.US, "%0" + w + "d", i) + s.substring(m.end())));
            }
            return out;
        }
        m = Pattern.compile("\\[([a-z])-([a-z])\\]").matcher(s);
        if (m.find()) {
            for (char c = m.group(1).charAt(0); c <= m.group(2).charAt(0); c++) {
                out.addAll(expand(s.substring(0, m.start()) + c + s.substring(m.end())));
            }
            return out;
        }
        out.add(s);
        return out;
    }

    private void showBatch() {
        final EditText e = field("One address per line", true);
        e.setMinLines(7);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(8), dp(18), 0);
        TextView hint = text("Paste many links, one per line. Patterns work too:\nhttp://site.com/photo[001-020].jpg  or  file[a-e].zip", 12, SUB, false);
        box.addView(hint);
        box.addView(e);
        new AlertDialog.Builder(this).setTitle("Batch download").setView(box)
                .setPositiveButton("Download all", (d, w) -> {
                    int n = 0;
                    for (String line : e.getText().toString().split("\n")) {
                        String u = firstUrl(line.trim());
                        if (u == null) continue;
                        for (String x : expand(u)) { enqueue(x, "", null, "", ""); n++; }
                    }
                    toast(n == 0 ? "No links found" : n + " downloads added");
                })
                .setNegativeButton("Cancel", null).show();
    }

    private void more(final Item it) {
        final String[] names = {"Share file", "Copy link", "Download again", "Delete…"};
        new AlertDialog.Builder(this).setTitle(it.name).setItems(names, (d, which) -> {
            if (which == 0) {
                try {
                    Intent s = new Intent(Intent.ACTION_SEND).setType(it.mime).putExtra(Intent.EXTRA_STREAM, Uri.parse(it.uri))
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivity(Intent.createChooser(s, "Share file"));
                } catch (Exception e) { toast("The file is no longer in Downloads"); }
            } else if (which == 1) copy("Link", it.url);
            else if (which == 2) { enqueue(it.url, it.headers, null, "", ""); toast("Download started"); }
            else confirmDelete(it);
        }).show();
    }

    private static String clock(long s) {
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
                : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    /** Cancel a running download, or drop a paused / failed one together with its partial file. */
    private void cancel(Item it) {
        if (it.active()) {
            it.cancel = true;
            it.stop = true;
            return;
        }
        removeFile(it);
        DownloadService.ITEMS.remove(it);
        Store.save(this, DownloadService.ITEMS);
        refresh();
    }

    private void removeFile(Item it) {
        if (it.uri == null || it.uri.isEmpty()) return;
        try {
            Segmented.drop(this, it.uri);
        } catch (Exception ignored) { }
    }

    private void confirmDelete(final Item it) {
        new AlertDialog.Builder(this)
                .setTitle("Delete download")
                .setMessage(it.name)
                .setPositiveButton("Delete file", (d, w) -> {
                    removeFile(it);
                    DownloadService.ITEMS.remove(it);
                    Store.save(this, DownloadService.ITEMS);
                    refresh();
                })
                .setNeutralButton("Remove from list", (d, w) -> {
                    DownloadService.ITEMS.remove(it);
                    Store.save(this, DownloadService.ITEMS);
                    refresh();
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void clearFinished() {
        for (Item it : DownloadService.ITEMS) if (it.state == Item.DONE) DownloadService.ITEMS.remove(it);
        Store.save(this, DownloadService.ITEMS);
        refresh();
    }

    private void openFile(Item it) {
        String mm = it.mime == null ? "" : it.mime;
        String nn = it.name == null ? "" : it.name.toLowerCase(Locale.US);
        if (mm.startsWith("video/") || mm.startsWith("audio/") || mm.startsWith("image/") || nn.matches(".*\\.(mp4|mkv|webm|mov|avi|3gp|m4v|ts|flv|mp3|m4a|aac|ogg|opus|wav|flac|jpg|jpeg|png|gif|webp)$")) {
            if (ytApp() && !mm.startsWith("image/") && !nn.matches(".*\\.(jpg|jpeg|png|gif|webp)$")) { openPreview(it.uri, "", mm, it.name); return; }
            startActivity(new Intent(this, PreviewActivity.class).putExtra("uri", it.uri).putExtra("mime", mm).putExtra("title", it.name));
            return;
        }
        try {
            Intent v = new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(it.uri), it.mime)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(v);
        } catch (ActivityNotFoundException e) {
            toast("No app can open this file");
        } catch (Exception e) {
            toast("The file is no longer in Downloads");
        }
    }

    // ---------------------------------------------------------------- helpers

    private String clipboardUrl() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return null;
            ClipData d = cm.getPrimaryClip();
            if (d == null || d.getItemCount() == 0) return null;
            CharSequence t = d.getItemAt(0).coerceToText(this);
            return t == null ? null : firstUrl(t.toString());
        } catch (Exception e) {
            return null;
        }
    }

    private static String firstUrl(String s) {
        if (s == null) return null;
        Matcher m = URL.matcher(s);
        return m.find() ? m.group() : null;
    }

    private static String shorten(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n - 1) + "…";
    }

    static String sizeText(long b) {
        if (b < 0) b = 0;
        if (b < 1024) return b + " B";
        double v = b / 1024.0;
        String[] u = {"KB", "MB", "GB", "TB"};
        int i = 0;
        while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
        return String.format(Locale.US, v >= 100 ? "%.0f %s" : "%.1f %s", v, u[i]);
    }

    private static String eta(long s) {
        if (s < 0) s = 0;
        if (s >= 3600) return (s / 3600) + "h " + String.format(Locale.US, "%02d", (s % 3600) / 60) + "m";
        if (s >= 60) return (s / 60) + "m " + String.format(Locale.US, "%02d", s % 60) + "s";
        return s + "s";
    }

    /** {label, color} for the little file-type tile. */
    private static String[] badge(String name, String mime) {
        String ext = "";
        String n = name;
        int q = n.indexOf('?');
        if (q > 0) n = n.substring(0, q);
        int dot = n.lastIndexOf('.');
        if (dot >= 0 && dot < n.length() - 1) ext = n.substring(dot + 1).toLowerCase(Locale.US);
        if (mime.startsWith("video/") || ext.matches("mp4|mkv|webm|mov|avi|m4v|ts")) return new String[]{"VIDEO", "#DC2626"};
        if (mime.startsWith("audio/") || ext.matches("mp3|m4a|aac|flac|wav|ogg|opus")) return new String[]{"AUDIO", "#9333EA"};
        if (mime.startsWith("image/") || ext.matches("jpg|jpeg|png|gif|webp|svg")) return new String[]{"IMAGE", "#0D9488"};
        if (ext.matches("zip|rar|7z|tar|gz|xz|bz2")) return new String[]{"ZIP", "#D97706"};
        if (ext.equals("apk")) return new String[]{"APK", "#16A34A"};
        if (ext.equals("pdf")) return new String[]{"PDF", "#E11D48"};
        if (ext.matches("exe|msi|dmg|iso")) return new String[]{ext.toUpperCase(Locale.US), "#475569"};
        if (ext.matches("doc|docx|xls|xlsx|ppt|pptx|txt")) return new String[]{"DOC", "#2563EB"};
        return new String[]{ext.isEmpty() ? "FILE" : ext.substring(0, Math.min(4, ext.length())).toUpperCase(Locale.US), "#64748B"};
    }

    /** YouTube-style names for the picture sizes. */
    static String tierOf(String label) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(\\d+)p").matcher(label == null ? "" : label);
        if (!m.find()) return "";
        int h = Integer.parseInt(m.group(1));
        return h <= 144 ? "Lowest" : h <= 240 ? "Low" : h <= 360 ? "Medium" : h <= 480 ? "Good" : h <= 720 ? "High · HD" : h <= 1080 ? "Full HD" : h <= 1440 ? "2K" : h <= 2160 ? "4K" : "8K";
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable rect(int fill, int radiusDp, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (stroke != 0) d.setStroke(dp(1), stroke);
        return d;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(14), dp(14), dp(14));
        c.setBackground(rect(CARD, 14, LINE));
        return c;
    }

    private LinearLayout.LayoutParams margins() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(10);
        return p;
    }

    private TextView pill(String label, int color, boolean filled, View.OnClickListener l) {
        TextView t = text(label, 13, filled ? Color.WHITE : color, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(8), dp(14), dp(8));
        if (filled) t.setBackground(rect(color, 18, 0));
        t.setOnClickListener(l);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.leftMargin = dp(6);
        t.setLayoutParams(p);
        return t;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
