package io.encodaldev.idm;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.StatFs;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.ImageSpan;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Downloads page of the YouTube shortcut, laid out like the YouTube app: storage, chips, play all, sort, grid, select, details. */
public class YtDownloadsActivity extends Activity {
    static final android.util.LruCache<String, Bitmap> THUMBS = new android.util.LruCache<>(200);
    static final Map<String, Long> DURS = Collections.synchronizedMap(new HashMap<String, Long>());
    static int BG = 0xFF0F0F0F, CARD = 0xFF272727, WHITE = 0xFFFFFFFF, GREYT = 0xFFAAAAAA, BLUE = 0xFF3EA6FF, RED = 0xFFFF0000, BAD = 0xFFFF8A80;
    static boolean LIGHT;

    /** Dark / light colours for the YouTube pages: follows the phone unless the person picked one (Downloads settings). */
    static void applyTheme(Context c) {
        String m = Prefs.getStr(c, "yt_theme", "system");
        boolean dark = "dark".equals(m) || (!"light".equals(m) && (c.getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES);
        LIGHT = !dark;
        BG = dark ? 0xFF0F0F0F : 0xFFFFFFFF;
        CARD = dark ? 0xFF272727 : 0xFFF1F1F1;
        WHITE = dark ? 0xFFFFFFFF : 0xFF0F0F0F;
        GREYT = dark ? 0xFFAAAAAA : 0xFF606060;
        BLUE = dark ? 0xFF3EA6FF : 0xFF065FD4;
        BAD = dark ? 0xFFFF8A80 : 0xFFD93025;
    }

    static void bars(Activity a) {
        a.getWindow().setStatusBarColor(BG);
        a.getWindow().setNavigationBarColor(BG);
        int f = LIGHT ? (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | (Build.VERSION.SDK_INT >= 26 ? View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR : 0)) : 0;
        a.getWindow().getDecorView().setSystemUiVisibility(f);
    }

    static int dlg() { return LIGHT ? android.R.style.Theme_DeviceDefault_Light_Dialog_Alert : android.R.style.Theme_DeviceDefault_Dialog_Alert; }

    interface Pick { void on(int i); }

    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final List<Item> all = new ArrayList<>();
    private final Map<Integer, long[]> spd = new HashMap<>();
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final List<Object[]> rows = new ArrayList<>();
    private final Set<String> sel = new HashSet<>();
    private final Set<String> scanning = new HashSet<>();
    private final List<Unit> visible = new ArrayList<>();
    private final List<Unit> doneNow = new ArrayList<>();
    private static final int R_SECTION = 0, R_UNIT = 1, R_PAIR = 2, R_EMPTY = 3, R_HEAD = 4;

    private ListView listView;
    private Adapter adapter;
    private FrameLayout storageHolder, bars;
    private LinearLayout barNormal, barSearch, barSelect;
    private TextView selTitle;
    private EditText searchBox;
    private final TextView[] chips = new TextView[6];
    private boolean gridMode, selecting, searching, everything;
    private int filter, sort;
    private String query = "", lastSig = "";
    private boolean scrolling;
    private static final String[] SORTS = {"Newest first", "Oldest first", "Name (A to Z)", "Name (Z to A)", "Largest first", "Smallest first", "Longest first"};
    private static final String[] CHIP_NAMES = {"All", "Videos", "Shorts", "Playlists", "Audio", "Downloaded"};
    private static final String[] HEADS = {"All downloads", "Downloaded videos", "Downloaded shorts", "Downloaded playlists", "Downloaded audio", "Downloaded"};

    /** One row of the page: a single download, or all episodes of one playlist. */
    static final class Unit {
        String list = "";
        final List<Item> eps = new ArrayList<>();
        Item first() { return eps.get(0); }
        boolean group() { return !list.isEmpty(); }
        boolean allDone() { for (Item i : eps) if (i.state != Item.DONE) return false; return true; }
        long newest() { long t = 0; for (Item i : eps) t = Math.max(t, i.finishedAt > 0 ? i.finishedAt : i.created); return t; }
        long size() { long t = 0; for (Item i : eps) t += Math.max(0, i.total); return t; }
        long length() { long t = 0; for (Item i : eps) { Long d = DURS.get(i.uri); if (d != null) t += d; } return t; }
        String name() { return group() ? list : title(first()); }
        String chan() { for (Item i : eps) if (i.chan != null && !i.chan.isEmpty()) return i.chan; return ""; }
        String key() { return group() ? "L:" + list : "I:" + first().id; }
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    // ------------------------------------------------------------------ small drawing helpers

    /** Line icons drawn in code so the page needs no image files. */
    static final class Icon extends View {
        static final int BACK = 0, SEARCH = 1, GEAR = 2, GRID = 3, LIST = 4, SORT = 5, PLAY = 6, SHUFFLE = 7, CLOSE = 8, TRASH = 9, ALL = 10, MORE = 11, CHECK = 12, SHARE = 13, GALLERY = 14;
        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int color;

        Icon(Context c, int kind, int color) { super(c); this.kind = kind; this.color = color; }

        @Override
        protected void onDraw(Canvas c) {
            float s = Math.min(getWidth(), getHeight());
            c.save();
            c.translate((getWidth() - s) / 2f, (getHeight() - s) / 2f);
            p.setColor(color);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(s * 0.085f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            Path pa = new Path();
            switch (kind) {
                case BACK:
                    c.drawLine(.82f * s, .5f * s, .2f * s, .5f * s, p);
                    pa.moveTo(.45f * s, .25f * s); pa.lineTo(.2f * s, .5f * s); pa.lineTo(.45f * s, .75f * s);
                    c.drawPath(pa, p);
                    break;
                case SEARCH:
                    c.drawCircle(.43f * s, .43f * s, .22f * s, p);
                    c.drawLine(.6f * s, .6f * s, .82f * s, .82f * s, p);
                    break;
                case GEAR:
                    c.drawCircle(.5f * s, .5f * s, .24f * s, p);
                    c.drawCircle(.5f * s, .5f * s, .09f * s, p);
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI * i / 4;
                        c.drawLine((float) (.5f * s + Math.cos(a) * .24f * s), (float) (.5f * s + Math.sin(a) * .24f * s),
                                (float) (.5f * s + Math.cos(a) * .36f * s), (float) (.5f * s + Math.sin(a) * .36f * s), p);
                    }
                    break;
                case GRID:
                    c.drawRoundRect(new RectF(.15f * s, .15f * s, .45f * s, .45f * s), .05f * s, .05f * s, p);
                    c.drawRoundRect(new RectF(.55f * s, .15f * s, .85f * s, .45f * s), .05f * s, .05f * s, p);
                    c.drawRoundRect(new RectF(.15f * s, .55f * s, .45f * s, .85f * s), .05f * s, .05f * s, p);
                    c.drawRoundRect(new RectF(.55f * s, .55f * s, .85f * s, .85f * s), .05f * s, .05f * s, p);
                    break;
                case LIST:
                    for (int i = 0; i < 3; i++) c.drawLine(.34f * s, (.25f + .25f * i) * s, .86f * s, (.25f + .25f * i) * s, p);
                    p.setStyle(Paint.Style.FILL);
                    for (int i = 0; i < 3; i++) c.drawCircle(.16f * s, (.25f + .25f * i) * s, .04f * s, p);
                    break;
                case SORT:
                    c.drawLine(.15f * s, .28f * s, .85f * s, .28f * s, p);
                    c.drawLine(.15f * s, .5f * s, .65f * s, .5f * s, p);
                    c.drawLine(.15f * s, .72f * s, .45f * s, .72f * s, p);
                    break;
                case SHARE:
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(.25f * s, .5f * s, .09f * s, p);
                    c.drawCircle(.75f * s, .25f * s, .09f * s, p);
                    c.drawCircle(.75f * s, .75f * s, .09f * s, p);
                    p.setStyle(Paint.Style.STROKE);
                    c.drawLine(.25f * s, .5f * s, .75f * s, .25f * s, p);
                    c.drawLine(.25f * s, .5f * s, .75f * s, .75f * s, p);
                    break;
                case GALLERY:
                    c.drawRoundRect(new RectF(.14f * s, .2f * s, .86f * s, .8f * s), .08f * s, .08f * s, p);
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(.34f * s, .38f * s, .06f * s, p);
                    pa.moveTo(.16f * s, .78f * s); pa.lineTo(.42f * s, .52f * s); pa.lineTo(.58f * s, .68f * s); pa.lineTo(.68f * s, .58f * s); pa.lineTo(.84f * s, .78f * s); pa.close();
                    c.drawPath(pa, p);
                    break;
                case PLAY:
                    p.setStyle(Paint.Style.FILL);
                    pa.moveTo(.3f * s, .18f * s); pa.lineTo(.82f * s, .5f * s); pa.lineTo(.3f * s, .82f * s); pa.close();
                    c.drawPath(pa, p);
                    break;
                case SHUFFLE:
                    pa.moveTo(.1f * s, .3f * s); pa.lineTo(.4f * s, .3f * s); pa.lineTo(.6f * s, .7f * s); pa.lineTo(.78f * s, .7f * s);
                    c.drawPath(pa, p);
                    Path pb = new Path();
                    pb.moveTo(.1f * s, .7f * s); pb.lineTo(.4f * s, .7f * s); pb.lineTo(.6f * s, .3f * s); pb.lineTo(.78f * s, .3f * s);
                    c.drawPath(pb, p);
                    p.setStyle(Paint.Style.FILL);
                    Path h1 = new Path();
                    h1.moveTo(.76f * s, .58f * s); h1.lineTo(.92f * s, .7f * s); h1.lineTo(.76f * s, .82f * s); h1.close();
                    c.drawPath(h1, p);
                    Path h2 = new Path();
                    h2.moveTo(.76f * s, .18f * s); h2.lineTo(.92f * s, .3f * s); h2.lineTo(.76f * s, .42f * s); h2.close();
                    c.drawPath(h2, p);
                    break;
                case CLOSE:
                    c.drawLine(.25f * s, .25f * s, .75f * s, .75f * s, p);
                    c.drawLine(.75f * s, .25f * s, .25f * s, .75f * s, p);
                    break;
                case TRASH:
                    c.drawLine(.18f * s, .3f * s, .82f * s, .3f * s, p);
                    pa.moveTo(.4f * s, .3f * s); pa.lineTo(.4f * s, .18f * s); pa.lineTo(.6f * s, .18f * s); pa.lineTo(.6f * s, .3f * s);
                    c.drawPath(pa, p);
                    Path tb = new Path();
                    tb.moveTo(.27f * s, .3f * s); tb.lineTo(.32f * s, .84f * s); tb.lineTo(.68f * s, .84f * s); tb.lineTo(.73f * s, .3f * s);
                    c.drawPath(tb, p);
                    c.drawLine(.45f * s, .46f * s, .45f * s, .7f * s, p);
                    c.drawLine(.55f * s, .46f * s, .55f * s, .7f * s, p);
                    break;
                case ALL:
                    c.drawRoundRect(new RectF(.16f * s, .16f * s, .84f * s, .84f * s), .1f * s, .1f * s, p);
                    pa.moveTo(.32f * s, .5f * s); pa.lineTo(.45f * s, .64f * s); pa.lineTo(.68f * s, .36f * s);
                    c.drawPath(pa, p);
                    break;
                case MORE:
                    p.setStyle(Paint.Style.FILL);
                    c.drawCircle(.5f * s, .2f * s, .07f * s, p);
                    c.drawCircle(.5f * s, .5f * s, .07f * s, p);
                    c.drawCircle(.5f * s, .8f * s, .07f * s, p);
                    break;
                default:
                    pa.moveTo(.22f * s, .52f * s); pa.lineTo(.42f * s, .72f * s); pa.lineTo(.78f * s, .3f * s);
                    c.drawPath(pa, p);
            }
            c.restore();
        }
    }

    /** Blue round tick shown next to "Downloaded". */
    static final class Tick extends Drawable {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        @Override public void draw(Canvas c) {
            float w = getBounds().width(), h = getBounds().height();
            p.setStyle(Paint.Style.FILL);
            p.setColor(BLUE);
            c.drawCircle(w / 2, h / 2, Math.min(w, h) / 2, p);
            p.setStyle(Paint.Style.STROKE);
            p.setColor(0xFF0F0F0F);
            p.setStrokeWidth(w * 0.13f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            Path pa = new Path();
            pa.moveTo(w * .27f, h * .52f); pa.lineTo(w * .43f, h * .68f); pa.lineTo(w * .74f, h * .34f);
            c.drawPath(pa, p);
        }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable shape(int fill, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private View iconBtn(int kind, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(this);
        f.addView(new Icon(this, kind, WHITE), new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        f.setOnClickListener(l);
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(48)));
        return f;
    }

    private LinearLayout bar() {
        LinearLayout l = new LinearLayout(this);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setPadding(dp(4), 0, dp(4), 0);
        return l;
    }

    // ------------------------------------------------------------------ page

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Gallery.apply(this);
        applyTheme(this);
        gridMode = "grid".equals(Prefs.getStr(this, "yt_dl_mode", "list"));
        try { sort = Math.max(0, Math.min(SORTS.length - 1, Integer.parseInt(Prefs.getStr(this, "yt_dl_sort", "0")))); } catch (Exception e) { sort = 0; }
        bars(this);
        everything = getIntent().getBooleanExtra("all", false);
        Store.load(this, DownloadService.ITEMS);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        bars = new FrameLayout(this);
        barNormal = bar();
        barNormal.addView(iconBtn(Icon.BACK, v -> finish()));
        TextView ttl = text("Downloads", 22, WHITE, false);
        ttl.setPadding(dp(6), 0, 0, 0);
        barNormal.addView(ttl, new LinearLayout.LayoutParams(0, -2, 1));
        barNormal.addView(iconBtn(Icon.SEARCH, v -> openSearch()));
        barNormal.addView(iconBtn(Icon.GEAR, v -> startActivity(new Intent(this, YtDownloadSettingsActivity.class))));
        View more = iconBtn(Icon.MORE, null);
        more.setOnClickListener(v -> topMenu(v));
        barNormal.addView(more);
        bars.addView(barNormal, new FrameLayout.LayoutParams(-1, dp(56)));

        barSearch = bar();
        barSearch.addView(iconBtn(Icon.BACK, v -> closeSearch()));
        searchBox = new EditText(this);
        searchBox.setHint("Search downloads");
        searchBox.setHintTextColor(GREYT);
        searchBox.setTextColor(WHITE);
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        searchBox.setSingleLine(true);
        searchBox.setBackground(null);
        searchBox.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            @Override public void afterTextChanged(Editable e) { query = e.toString().trim().toLowerCase(Locale.getDefault()); rebuild(); }
        });
        barSearch.addView(searchBox, new LinearLayout.LayoutParams(0, -2, 1));
        barSearch.addView(iconBtn(Icon.CLOSE, v -> searchBox.setText("")));
        bars.addView(barSearch, new FrameLayout.LayoutParams(-1, dp(56)));

        barSelect = bar();
        barSelect.addView(iconBtn(Icon.CLOSE, v -> endSelect()));
        selTitle = text("0 selected", 20, WHITE, false);
        selTitle.setPadding(dp(6), 0, 0, 0);
        barSelect.addView(selTitle, new LinearLayout.LayoutParams(0, -2, 1));
        barSelect.addView(iconBtn(Icon.ALL, v -> selectAll()));
        barSelect.addView(iconBtn(Icon.GALLERY, v -> gallerySelected()));
        barSelect.addView(iconBtn(Icon.SHARE, v -> shareSelected()));
        barSelect.addView(iconBtn(Icon.TRASH, v -> deleteSelected()));
        bars.addView(barSelect, new FrameLayout.LayoutParams(-1, dp(56)));
        root.addView(bars, new LinearLayout.LayoutParams(-1, dp(56)));
        showBar(0);

        listView = new ListView(this);
        listView.setDivider(null);
        listView.setSelector(new ColorDrawable(Color.TRANSPARENT));
        listView.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(android.widget.AbsListView v, int st) { scrolling = st != SCROLL_STATE_IDLE; }
            @Override public void onScroll(android.widget.AbsListView v, int a, int b, int c) { }
        });
        listView.addHeaderView(header(), null, false);
        adapter = new Adapter();
        listView.setAdapter(adapter);
        root.addView(listView, new LinearLayout.LayoutParams(-1, -1));
        setContentView(root);
        reload();
    }

    private void showBar(int m) {
        barNormal.setVisibility(m == 0 ? View.VISIBLE : View.GONE);
        barSearch.setVisibility(m == 1 ? View.VISIBLE : View.GONE);
        barSelect.setVisibility(m == 2 ? View.VISIBLE : View.GONE);
    }

    private View header() {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setPadding(dp(16), dp(4), dp(16), dp(4));
        storageHolder = new FrameLayout(this);
        h.addView(storageHolder);

        android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout cr = new LinearLayout(this);
        for (int i = 0; i < CHIP_NAMES.length; i++) {
            final int idx = i;
            TextView c = text(CHIP_NAMES[i], 14, WHITE, false);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(14), 0, dp(14), 0);
            c.setOnClickListener(v -> { filter = idx; refreshChips(); rebuild(); });
            chips[i] = c;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(36));
            lp.rightMargin = dp(8);
            cr.addView(c, lp);
        }
        hs.addView(cr);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(-1, -2);
        hl.topMargin = dp(16);
        h.addView(hs, hl);
        refreshChips();
        return h;
    }

    private void refreshChips() {
        for (int i = 0; i < chips.length; i++) {
            boolean on = i == filter;
            chips[i].setBackground(shape(on ? WHITE : CARD, 10));
            chips[i].setTextColor(on ? BG : WHITE);
        }
    }

    /** Device storage with the part used by these downloads in red, like the YouTube app. */
    static View storageCard(final Activity a, boolean legend, long ours, final Runnable manage) {
        float d = a.getResources().getDisplayMetrics().density;
        long total = 0, free = 0;
        try {
            StatFs fs = new StatFs(Environment.getExternalStorageDirectory().getPath());
            total = fs.getTotalBytes();
            free = fs.getAvailableBytes();
        } catch (Exception ignored) { }
        long usedAll = Math.max(ours, total - free);
        long other = Math.max(0, usedAll - ours);
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Math.round(16 * d), Math.round(14 * d), Math.round(16 * d), Math.round(14 * d));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(LIGHT ? 0xFFF1F1F1 : 0xFF1F1F1F);
        bg.setCornerRadius(14 * d);
        card.setBackground(bg);
        LinearLayout top = new LinearLayout(a);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = new TextView(a);
        t.setText(legend ? "Available storage" : "Storage");
        t.setTextColor(WHITE);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (manage != null) {
            TextView m = new TextView(a);
            m.setText("Manage storage");
            m.setTextColor(WHITE);
            m.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            m.setOnClickListener(v -> manage.run());
            top.addView(m);
        }
        card.addView(top);
        if (legend) {
            TextView s = new TextView(a);
            s.setText(MainActivity.sizeText(free) + " free  •  " + MainActivity.sizeText(ours) + " used");
            s.setTextColor(GREYT);
            s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            s.setPadding(0, Math.round(4 * d), 0, 0);
            card.addView(s);
        }
        LinearLayout track = new LinearLayout(a);
        GradientDrawable tb = new GradientDrawable();
        tb.setColor(0xFF4A4A4A);
        tb.setCornerRadius(4 * d);
        track.setBackground(tb);
        float sum = Math.max(1, total > 0 ? total : usedAll + free);
        float wo = ours > 0 ? Math.max(sum * 0.015f, ours) : 0;
        float wx = other;
        float wf = Math.max(0, sum - wo - wx);
        track.setWeightSum(wo + wx + wf);
        View vo = new View(a);
        GradientDrawable ob = new GradientDrawable();
        ob.setColor(RED);
        ob.setCornerRadii(new float[]{4 * d, 4 * d, 0, 0, 0, 0, 4 * d, 4 * d});
        vo.setBackground(ob);
        track.addView(vo, new LinearLayout.LayoutParams(0, -1, wo));
        View vx = new View(a);
        vx.setBackgroundColor(0xFF777777);
        track.addView(vx, new LinearLayout.LayoutParams(0, -1, wx));
        track.addView(new View(a), new LinearLayout.LayoutParams(0, -1, wf));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, Math.round(8 * d));
        tl.topMargin = Math.round(12 * d);
        card.addView(track, tl);
        TextView line = new TextView(a);
        line.setTextColor(GREYT);
        line.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        line.setPadding(0, Math.round(8 * d), 0, 0);
        if (legend) {
            SpannableStringBuilder sb = new SpannableStringBuilder();
            String[] nm = {"Downloads (" + MainActivity.sizeText(ours) + ")", "Other apps (" + MainActivity.sizeText(other) + ")", "Free (" + MainActivity.sizeText(free) + ")"};
            int[] cl = {RED, 0xFF777777, 0xFF4A4A4A};
            for (int i = 0; i < 3; i++) {
                int at = sb.length();
                sb.append("● ");
                sb.setSpan(new ForegroundColorSpan(cl[i]), at, at + 1, 0);
                sb.append(nm[i]).append(i < 2 ? "   " : "");
            }
            line.setText(sb);
        } else {
            line.setText(MainActivity.sizeText(usedAll) + (total > 0 ? " of " + MainActivity.sizeText(total) : "") + " used  •  " + MainActivity.sizeText(free) + " free");
        }
        card.addView(line);
        return card;
    }

    @Override protected void onResume() { super.onResume(); ui.removeCallbacks(tick); ui.post(tick); }
    @Override protected void onPause() { ui.removeCallbacks(tick); super.onPause(); }
    @Override protected void onDestroy() { ui.removeCallbacks(tick); pool.shutdownNow(); super.onDestroy(); }

    @Override
    public void onBackPressed() {
        if (selecting) endSelect();
        else if (searching) closeSearch();
        else super.onBackPressed();
    }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            boolean busy = reload();
            if (busy && !scrolling) adapter.notifyDataSetChanged();
            ui.postDelayed(this, busy ? 450 : 900);
        }
    };

    /** Live downloads (running ones come from the service) plus everything saved. Returns true while something is active. */
    private boolean reload() {
        Map<Integer, Item> m = new LinkedHashMap<>();
        for (Item it : Store.all(this)) m.put(it.id, it);
        for (Item it : DownloadService.ITEMS) if (it.state != Item.CANCELED) m.put(it.id, it);
        boolean busy = false;
        long now = System.currentTimeMillis();
        List<Item> fresh = new ArrayList<>();
        StringBuilder sig = new StringBuilder();
        for (Item it : m.values()) {
            if (!it.priv && !everything) continue;
            if (it.state == Item.DONE && (it.uri == null || it.uri.isEmpty())) continue;
            fresh.add(it);
            sig.append(it.id).append(':').append(it.state).append(it.stop ? 's' : 'r').append(':').append(it.name).append(':').append(it.total).append(';');
            scan(it);
            if (it.active()) {
                busy = true;
                long d = it.done();
                long[] sp = spd.get(it.id);
                if (sp == null || d < sp[0]) spd.put(it.id, new long[]{d, now, 0});
                else if (now - sp[1] >= 800) {
                    long inst = Math.max(0, (d - sp[0]) * 1000 / Math.max(1, now - sp[1]));
                    sp[2] = Math.max(0, sp[2] == 0 ? inst : (sp[2] * 6 + inst * 4) / 10);
                    sp[0] = d;
                    sp[1] = now;
                }
            } else {
                spd.remove(it.id);
            }
        }
        String s = sig.toString();
        if (busy || !s.equals(lastSig)) {
            lastSig = s;
            all.clear();
            all.addAll(fresh);
            rebuild();
        }
        return busy;
    }

    /** Reads the length of finished videos once, so shorts and sorting by length work. */
    private void scan(Item it) {
        if (it.state != Item.DONE || it.uri == null || it.uri.isEmpty() || DURS.containsKey(it.uri) || !scanning.add(it.uri)) return;
        final String key = it.uri;
        try {
            pool.execute(() -> {
                long len = 0;
                try {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    Uri u = Uri.parse(key);
                    if ("content".equals(u.getScheme())) r.setDataSource(this, u); else r.setDataSource(u.getPath() != null ? u.getPath() : key);
                    String ds = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (ds != null) len = Long.parseLong(ds);
                    r.release();
                } catch (Throwable ignored) { }
                DURS.put(key, len);
                runOnUiThread(() -> { if (!isDestroyed()) rebuild(); });
            });
        } catch (Exception ignored) { }
    }

    private List<Unit> units() {
        Map<String, Unit> groups = new LinkedHashMap<>();
        List<Unit> out = new ArrayList<>();
        for (Item it : all) {
            if (it.list != null && !it.list.isEmpty()) {
                Unit u = groups.get(it.list);
                if (u == null) { u = new Unit(); u.list = it.list; groups.put(it.list, u); out.add(u); }
                u.eps.add(it);
            } else {
                Unit u = new Unit();
                u.eps.add(it);
                out.add(u);
            }
        }
        for (Unit u : groups.values()) Collections.sort(u.eps, (a, b) -> Integer.compare(a.ep, b.ep));
        return out;
    }

    /** 1 video, 2 short, 3 playlist, 4 audio. */
    private int cat(Unit u) {
        if (u.group()) return 3;
        Item it = u.first();
        if (it.mime != null && it.mime.startsWith("audio")) return 4;
        if (it.mime != null && !it.mime.startsWith("video")) return 5;
        Long d = DURS.get(it.uri);
        if (d != null && d > 0 && d <= 61000) return 2;
        return 1;
    }

    private boolean inFilter(Unit u) {
        if (filter == 0 || filter == 5) return true;
        return cat(u) == filter;
    }

    private void rebuild() {
        List<Unit> run = new ArrayList<>(), done = new ArrayList<>();
        for (Unit u : units()) {
            if (!inFilter(u)) continue;
            if (!query.isEmpty() && !(u.name().toLowerCase(Locale.getDefault()).contains(query) || u.chan().toLowerCase(Locale.getDefault()).contains(query))) continue;
            if (u.allDone()) done.add(u);
            else if (filter != 5) run.add(u);
        }
        Comparator<Unit> base;
        switch (sort) {
            case 1: base = (a, b) -> Long.compare(a.newest(), b.newest()); break;
            case 2: base = (a, b) -> a.name().compareToIgnoreCase(b.name()); break;
            case 3: base = (a, b) -> b.name().compareToIgnoreCase(a.name()); break;
            case 4: base = (a, b) -> Long.compare(b.size(), a.size()); break;
            case 5: base = (a, b) -> Long.compare(a.size(), b.size()); break;
            case 6: base = (a, b) -> Long.compare(b.length(), a.length()); break;
            default: base = (a, b) -> Long.compare(b.newest(), a.newest());
        }
        Collections.sort(run, base);
        Collections.sort(done, base);
        visible.clear();
        visible.addAll(run);
        visible.addAll(done);
        doneNow.clear();
        doneNow.addAll(done);

        long ours = 0;
        for (Item it : all) if (it.state == Item.DONE) ours += Math.max(0, it.total);
        storageHolder.removeAllViews();
        storageHolder.addView(storageCard(this, false, ours, this::manage));

        rows.clear();
        if (!run.isEmpty()) {
            rows.add(new Object[]{R_SECTION, "Downloading  •  " + run.size(), true});
            addUnits(run);
        }
        rows.add(new Object[]{R_HEAD, done.size()});
        if (done.isEmpty() && run.isEmpty()) rows.add(new Object[]{R_EMPTY});
        addUnits(done);
        adapter.notifyDataSetChanged();
    }

    private void addUnits(List<Unit> list) {
        if (gridMode) {
            for (int i = 0; i < list.size(); i += 2) rows.add(new Object[]{R_PAIR, list.get(i), i + 1 < list.size() ? list.get(i + 1) : null});
        } else {
            for (Unit u : list) rows.add(new Object[]{R_UNIT, u});
        }
    }

    // ------------------------------------------------------------------ search, select, menus

    private void openSearch() {
        searching = true;
        showBar(1);
        searchBox.requestFocus();
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.showSoftInput(searchBox, 0);
    }

    private void closeSearch() {
        searching = false;
        searchBox.setText("");
        query = "";
        showBar(selecting ? 2 : 0);
        InputMethodManager im = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
        rebuild();
    }

    private void startSelect(Unit u) {
        selecting = true;
        if (u != null) sel.add(u.key());
        updateSelect();
    }

    private void endSelect() {
        selecting = false;
        sel.clear();
        showBar(searching ? 1 : 0);
        adapter.notifyDataSetChanged();
    }

    private void toggle(Unit u) {
        if (!sel.remove(u.key())) sel.add(u.key());
        updateSelect();
    }

    private void selectAll() {
        for (Unit u : visible) sel.add(u.key());
        updateSelect();
    }

    private void updateSelect() {
        selTitle.setText(sel.size() + " selected");
        showBar(2);
        adapter.notifyDataSetChanged();
    }

    private List<Item> chosenItems() {
        List<Item> l = new ArrayList<>();
        for (Unit u : visible) if (sel.contains(u.key())) for (Item it : u.eps) if (it.state == Item.DONE) l.add(it);
        return l;
    }

    private void shareSelected() {
        List<Item> l = chosenItems();
        ArrayList<Uri> us = new ArrayList<>();
        for (Item it : l) { Uri u = Gallery.shareUri(this, it); if (u != null) us.add(u); }
        if (us.isEmpty()) { android.widget.Toast.makeText(this, "Select finished downloads to share", android.widget.Toast.LENGTH_SHORT).show(); return; }
        try {
            Intent i = us.size() == 1 ? new Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, us.get(0)) : new Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, us);
            startActivity(Intent.createChooser(i.setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"));
        } catch (Exception ignored) { }
    }

    private void gallerySelected() { saveToGallery(chosenItems()); endSelect(); }

    /** Copies finished downloads into the phone's Gallery (Movies / Music) in the background. */
    private void saveToGallery(final List<Item> l) {
        if (l.isEmpty()) { android.widget.Toast.makeText(this, "Select finished downloads first", android.widget.Toast.LENGTH_SHORT).show(); return; }
        android.widget.Toast.makeText(this, "Saving to Gallery…", android.widget.Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            int n = Gallery.saveCopies(getApplicationContext(), l);
            int total = 0;
            for (Item it : l) if (Gallery.inGallery(it)) total++;
            final String msg = n > 0 ? "Saved " + n + (n == 1 ? " video" : " videos") + " to Gallery" : total > 0 ? "Already in Gallery" : "Could not save to Gallery";
            runOnUiThread(() -> android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_LONG).show());
        }).start();
    }

    private void deleteSelected() {
        final List<Unit> chosen = new ArrayList<>();
        for (Unit u : visible) if (sel.contains(u.key())) chosen.add(u);
        if (chosen.isEmpty()) return;
        new AlertDialog.Builder(this, dlg()).setTitle("Delete " + chosen.size() + (chosen.size() == 1 ? " download?" : " downloads?"))
                .setMessage("The files are removed from this app.")
                .setPositiveButton("Delete", (d, w) -> {
                    for (Unit u : chosen) for (Item it : new ArrayList<>(u.eps)) remove(this, it);
                    endSelect();
                    lastSig = "";
                    reload();
                }).setNegativeButton("Cancel", null).show();
    }

    private void topMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        pm.getMenu().add(0, 0, 0, "Select videos");
        pm.getMenu().add(0, 1, 1, "Sort by");
        pm.getMenu().add(0, 2, 2, gridMode ? "List view" : "Grid view");
        pm.getMenu().add(0, 3, 3, "Downloads settings");
        pm.setOnMenuItemClickListener(mi -> {
            switch (mi.getItemId()) {
                case 0: startSelect(null); break;
                case 1: sortMenu(anchor); break;
                case 2: flipView(); break;
                default: startActivity(new Intent(this, YtDownloadSettingsActivity.class));
            }
            return true;
        });
        pm.show();
    }

    private void sortMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        for (int i = 0; i < SORTS.length; i++) pm.getMenu().add(0, i, i, (i == sort ? "✓  " : "     ") + SORTS[i]);
        pm.setOnMenuItemClickListener(mi -> {
            sort = mi.getItemId();
            Prefs.putStr(this, "yt_dl_sort", String.valueOf(sort));
            rebuild();
            return true;
        });
        pm.show();
    }

    private void flipView() {
        gridMode = !gridMode;
        Prefs.putStr(this, "yt_dl_mode", gridMode ? "grid" : "list");
        rebuild();
    }

    private void manage() {
        sheet("Manage storage", new String[]{"Delete all finished downloads", "Clear failed downloads"}, w -> {
            if (w == 0) {
                new AlertDialog.Builder(this, dlg()).setTitle("Delete all finished downloads?")
                        .setMessage("The files are removed from this app.")
                        .setPositiveButton("Delete", (d2, w2) -> { for (Item it : new ArrayList<>(all)) if (it.state == Item.DONE) remove(this, it); lastSig = ""; reload(); })
                        .setNegativeButton("Cancel", null).show();
            } else {
                for (Item it : new ArrayList<>(all)) if (it.state == Item.ERROR) remove(this, it);
                lastSig = "";
                reload();
            }
        });
    }

    /** Dark sheet from the bottom with one row per choice. */
    private void sheet(String title, String[] labels, final Pick pick) {
        final Dialog dlg = new Dialog(this, android.R.style.Theme_DeviceDefault_Dialog);
        dlg.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(LIGHT ? 0xFFFFFFFF : 0xFF212121);
        bg.setCornerRadii(new float[]{dp(18), dp(18), dp(18), dp(18), 0, 0, 0, 0});
        box.setBackground(bg);
        box.setPadding(0, dp(14), 0, dp(14));
        TextView t = text(title, 14, GREYT, false);
        t.setPadding(dp(20), 0, dp(20), dp(8));
        t.setMaxLines(2);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        box.addView(t);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView r = text(labels[i], 16, WHITE, false);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(20), 0, dp(20), 0);
            r.setOnClickListener(v -> { dlg.dismiss(); pick.on(idx); });
            box.addView(r, new LinearLayout.LayoutParams(-1, dp(52)));
        }
        dlg.setContentView(box);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }
        dlg.show();
    }

    private void menu(final Unit u) {
        final boolean done = u.allDone();
        final String[] opts;
        if (u.group()) opts = done ? new String[]{"Open", "Play all episodes", "Details", "Select", "Delete playlist"} : new String[]{"Open", "Details", "Select", "Delete playlist"};
        else if (done && !u.first().priv) opts = new String[]{"Open", "Share", "Save to Gallery", "Details", "Rename", "Select", "Delete from downloads"};
        else if (done) opts = new String[]{"Play", "Share", "Save to Gallery", "Details", "Rename", "Select", "Delete from downloads"};
        else opts = new String[]{u.first().active() ? "Pause" : "Resume", "Details", "Select", "Cancel download"};
        sheet(u.name(), opts, w -> {
            String o = opts[w];
            if (o.equals("Open") || o.equals("Play")) open(u);
            else if (o.equals("Share")) {
                try {
                    Item s = u.first();
                    startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType(s.mime).putExtra(Intent.EXTRA_STREAM, Gallery.shareUri(this, s)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Share"));
                } catch (Exception ignored) { }
            }
            else if (o.equals("Save to Gallery")) saveToGallery(new ArrayList<>(u.eps));
            else if (o.equals("Play all episodes")) playUnits(Collections.singletonList(u), false);
            else if (o.equals("Pause") || o.equals("Resume")) pauseOrResume(u.first());
            else if (o.equals("Details")) details(u);
            else if (o.equals("Rename")) rename(u.first());
            else if (o.equals("Select")) startSelect(u);
            else confirmDelete(u, o.equals("Cancel download"));
        });
    }

    private void confirmDelete(final Unit u, boolean cancel) {
        new AlertDialog.Builder(this, dlg()).setTitle(cancel ? "Cancel download?" : u.group() ? "Delete playlist?" : "Delete download?").setMessage(u.name())
                .setPositiveButton(cancel ? "Cancel download" : "Delete", (d, w) -> { for (Item it : new ArrayList<>(u.eps)) remove(this, it); lastSig = ""; reload(); })
                .setNegativeButton("Keep", null).show();
    }

    private void rename(final Item it) {
        final EditText e = new EditText(this);
        e.setText(title(it));
        e.setSelectAllOnFocus(true);
        e.setTextColor(WHITE);
        FrameLayout f = new FrameLayout(this);
        f.setPadding(dp(20), dp(8), dp(20), 0);
        f.addView(e, new FrameLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this, dlg()).setTitle("Rename").setView(f)
                .setPositiveButton("Save", (d, w) -> {
                    String n = e.getText().toString().trim().replaceAll("[\\\\/:*?\"<>|]", "");
                    if (n.isEmpty()) return;
                    String old = it.name == null ? "" : it.name;
                    int dot = old.lastIndexOf('.');
                    String ext = dot > 0 && old.length() - dot <= 5 ? old.substring(dot) : "";
                    Store.load(this, DownloadService.ITEMS);
                    for (Item x : DownloadService.ITEMS) if (x.id == it.id) x.name = n + ext;
                    it.name = n + ext;
                    Store.save(this, DownloadService.ITEMS);
                    lastSig = "";
                    reload();
                }).setNegativeButton("Cancel", null).show();
    }

    private void kv(LinearLayout box, String k, String v) {
        if (v == null || v.isEmpty()) return;
        TextView a = text(k, 12, GREYT, false);
        a.setPadding(0, dp(10), 0, 0);
        box.addView(a);
        TextView b = text(v, 15, WHITE, false);
        b.setTextIsSelectable(true);
        box.addView(b);
    }

    private void details(Unit u) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(6), dp(22), dp(6));
        SimpleDateFormat df = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault());
        kv(box, "Title", u.name());
        kv(box, "Channel", u.chan());
        if (u.group()) {
            int d = 0;
            for (Item i : u.eps) if (i.state == Item.DONE) d++;
            kv(box, "Episodes", u.eps.size() + " in the playlist  •  " + d + " downloaded");
            kv(box, "Size", MainActivity.sizeText(u.size()));
            if (u.length() > 0) kv(box, "Total length", clock(u.length()));
        } else {
            Item it = u.first();
            String st;
            switch (it.state) {
                case Item.DONE: st = "Downloaded"; break;
                case Item.PAUSED: st = "Paused"; break;
                case Item.ERROR: st = "Failed" + (it.error == null || it.error.isEmpty() ? "" : "  •  " + it.error); break;
                case Item.QUEUED: st = "Waiting to start"; break;
                default: st = "Downloading  •  " + (it.total > 0 ? (int) (it.done() * 100 / it.total) + "%" : "…");
            }
            kv(box, "Status", st);
            if (it.total > 0) kv(box, "Size", MainActivity.sizeText(it.total));
            Long dur = DURS.get(it.uri);
            if (dur != null && dur > 0) kv(box, "Length", clock(dur));
            kv(box, "Format", it.mime);
            kv(box, "File check", it.diag);
            if (it.state == Item.DONE && it.uri != null && !it.uri.isEmpty()) {
                try {
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    Uri uri = Uri.parse(it.uri);
                    if ("content".equals(uri.getScheme())) r.setDataSource(this, uri); else r.setDataSource(uri.getPath() != null ? uri.getPath() : it.uri);
                    String w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                    String br = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE);
                    r.release();
                    if (w != null && h != null) kv(box, "Resolution", w + " × " + h);
                    if (br != null) kv(box, "Bitrate", Math.round(Long.parseLong(br) / 1000f) + " kbps");
                } catch (Throwable ignored) { }
            }
        }
        long when = u.newest();
        if (when > 0) kv(box, u.allDone() ? "Saved on" : "Started on", df.format(new Date(when)));
        kv(box, "Location", !u.group() && !u.first().priv ? "Downloads/" + Prefs.folder(this) : "Private to this app. It is not in your gallery or Downloads.");
        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this, dlg()).setTitle("Details").setView(sv).setPositiveButton("Close", null).show();
    }

    // ------------------------------------------------------------------ actions

    static String clock(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000;
        return s >= 3600 ? String.format(Locale.US, "%d:%02d:%02d", s / 3600, s % 3600 / 60, s % 60) : String.format(Locale.US, "%d:%02d", s / 60, s % 60);
    }

    static String title(Item it) {
        String n = it.name == null || it.name.isEmpty() ? it.url : it.name;
        int dot = n.lastIndexOf('.');
        return dot > 0 && n.length() - dot <= 5 ? n.substring(0, dot) : n;
    }


    private void play(Item it) {
        if (it.mime != null && !it.mime.startsWith("video") && !it.mime.startsWith("audio")) {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(it.uri), it.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (Exception e) { android.widget.Toast.makeText(this, "No app can open this file", android.widget.Toast.LENGTH_SHORT).show(); }
            return;
        }
        if (it.mime != null && it.mime.startsWith("video")) { playQueue(it); return; }
        ArrayList<String> u1 = new ArrayList<>(), n1 = new ArrayList<>(), m1 = new ArrayList<>();
        u1.add(it.uri); n1.add(it.name); m1.add(it.mime == null ? "" : it.mime);
        startActivity(new Intent(this, YtPlayerActivity.class).putStringArrayListExtra("uris", u1).putStringArrayListExtra("names", n1).putStringArrayListExtra("mimes", m1));
    }

    /** Opens the YouTube-style player with every finished video as the "Up next" list, starting at the chosen one. */
    private void playQueue(Item first) {
        ArrayList<String> uris = new ArrayList<>(), names = new ArrayList<>(), mimes = new ArrayList<>(), chans = new ArrayList<>(), thumbs = new ArrayList<>();
        int at = 0;
        for (Unit u : units()) for (Item x : u.eps) {
            if (x.state != Item.DONE || x.uri == null || x.uri.isEmpty() || x.mime == null || !x.mime.startsWith("video")) continue;
            if (x.id == first.id) at = uris.size();
            uris.add(x.uri); names.add(x.name); mimes.add(x.mime); chans.add(x.chan == null ? "" : x.chan); thumbs.add(x.thumb == null ? "" : x.thumb);
        }
        if (uris.isEmpty()) return;
        startActivity(new Intent(this, YtPlayerActivity.class).putStringArrayListExtra("uris", uris).putStringArrayListExtra("names", names)
                .putStringArrayListExtra("mimes", mimes).putStringArrayListExtra("chans", chans).putStringArrayListExtra("thumbs", thumbs).putExtra("index", at));
    }

    /** Plays every finished episode of the given rows as one queue. */
    private void playUnits(List<Unit> list, boolean shuffle) {
        List<Item> items = new ArrayList<>();
        for (Unit u : list) for (Item it : u.eps) if (it.state == Item.DONE && it.uri != null && !it.uri.isEmpty()) items.add(it);
        if (items.isEmpty()) return;
        if (shuffle) Collections.shuffle(items);
        ArrayList<String> uris = new ArrayList<>(), names = new ArrayList<>(), mimes = new ArrayList<>(), chans = new ArrayList<>(), thumbs = new ArrayList<>();
        boolean vid = true;
        for (Item it : items) { uris.add(it.uri); names.add(it.name); mimes.add(it.mime); chans.add(it.chan == null ? "" : it.chan); thumbs.add(it.thumb == null ? "" : it.thumb); if (it.mime == null || !it.mime.startsWith("video")) vid = false; }
        startActivity(new Intent(this, YtPlayerActivity.class).putStringArrayListExtra("uris", uris).putStringArrayListExtra("names", names)
                .putStringArrayListExtra("mimes", mimes).putStringArrayListExtra("chans", chans).putStringArrayListExtra("thumbs", thumbs).putExtra("index", 0));
    }

    private void open(Unit u) {
        if (u.group()) {
            startActivity(new Intent(this, YtSeriesActivity.class).putExtra("list", u.list));
        } else if (u.first().state == Item.DONE) play(u.first());
        else pauseOrResume(u.first());
    }

    static void pauseOrResume(Activity a, Item it) {
        if (it.active()) it.stop = true;
        else if (it.state != Item.DONE) {
            it.stop = false;
            if (it.state == Item.ERROR) it.error = "";
            a.startForegroundService(new Intent(a, DownloadService.class).setAction(DownloadService.RESUME).putExtra("id", it.id));
        }
    }

    private void pauseOrResume(Item it) {
        pauseOrResume(this, it);
        lastSig = "";
        ui.removeCallbacks(tick);
        ui.postDelayed(tick, 120);
        ui.postDelayed(tick, 700);
    }

    /** Stops the download if it is running, deletes the file and forgets the entry. */
    static void remove(Context c, Item it) {
        if (it.active()) { it.cancel = true; it.stop = true; }
        Store.load(c, DownloadService.ITEMS);
        for (Item x : DownloadService.ITEMS) {
            if (x.id != it.id) continue;
            if (x.active()) { x.cancel = true; x.stop = true; }
            DownloadService.ITEMS.remove(x);
        }
        Segmented.drop(c, it.uri);
        Store.save(c, DownloadService.ITEMS);
    }

    // ------------------------------------------------------------------ thumbnails

    static boolean dark(Bitmap b) {
        if (b == null) return true;
        long sum = 0;
        int n = 0;
        for (int y = 2; y < b.getHeight(); y += Math.max(1, b.getHeight() / 8))
            for (int x = 2; x < b.getWidth(); x += Math.max(1, b.getWidth() / 8)) {
                int p = b.getPixel(x, y);
                sum += (Color.red(p) + Color.green(p) + Color.blue(p)) / 3;
                n++;
            }
        return n == 0 || sum / n < 14;
    }

    private static java.io.File thumbFile(Context c, String url) {
        java.io.File d = new java.io.File(c.getCacheDir(), "ythumbs");
        if (!d.exists()) d.mkdirs();
        return new java.io.File(d, Integer.toHexString(url.hashCode()) + ".img");
    }

    static boolean online(Context c) {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            android.net.Network n = cm.getActiveNetwork();
            android.net.NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
            return nc != null && nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) { return true; }
    }

    /** Remote pictures are kept on the phone, so they still show when the internet is off. */
    static void loadRemote(final Activity a, ExecutorService pool, final String url, final ImageView img) {
        Bitmap c = THUMBS.get(url);
        if (c != null) { img.setImageBitmap(c); return; }
        try {
            pool.execute(() -> {
                try {
                    java.io.File f = thumbFile(a, url);
                    if (!f.exists() || f.length() < 200) {
                        try (java.io.InputStream in = new java.net.URL(url).openStream(); java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                            byte[] buf = new byte[16384];
                            int n;
                            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                        } catch (Exception e) { f.delete(); return; }
                    }
                    final Bitmap bm = android.graphics.BitmapFactory.decodeFile(f.getPath());
                    if (bm == null) { f.delete(); return; }
                    THUMBS.put(url, bm);
                    a.runOnUiThread(() -> img.setImageBitmap(bm));
                } catch (Exception ignored) { }
            });
        } catch (Exception ignored) { }
    }

    /** Fills the picture and the length of a finished video, reading the file in the background. */
    static void loadThumb(final Activity a, ExecutorService pool, final Item it, final ImageView img, final TextView dur) {
        final boolean remote = it.thumb != null && !it.thumb.isEmpty() && (THUMBS.get(it.thumb) != null || thumbFile(a, it.thumb).exists() || online(a));
        if (remote) loadRemote(a, pool, it.thumb, img);
        if (it.state != Item.DONE || it.uri == null || it.uri.isEmpty()) { if (dur != null) dur.setVisibility(View.GONE); return; }
        final String key = it.uri;
        Bitmap cached = remote ? null : THUMBS.get(key);
        Long d = DURS.get(key);
        if (cached != null) img.setImageBitmap(cached);
        if (dur != null) { if (d != null && d > 0) dur.setText(clock(d)); else dur.setVisibility(View.GONE); }
        if (remote ? d != null : (cached != null && d != null)) return;
        try {
            pool.execute(() -> {
                Bitmap bm = null;
                long len = 0;
                try {
                    Uri u = Uri.parse(it.uri);
                    MediaMetadataRetriever r = new MediaMetadataRetriever();
                    if ("content".equals(u.getScheme())) r.setDataSource(a, u); else r.setDataSource(u.getPath() != null ? u.getPath() : it.uri);
                    String ds = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION);
                    if (ds != null) len = Long.parseLong(ds);
                    if (!remote && Build.VERSION.SDK_INT >= 29 && "content".equals(u.getScheme())) {
                        try { Bitmap t = a.getContentResolver().loadThumbnail(u, new Size(480, 270), null); if (!dark(t)) bm = t; } catch (Exception ignored) { }
                    }
                    double[] at = {0.10, 0.25, 0.5, 0.05};
                    for (int i = 0; !remote && bm == null && i < at.length; i++) {
                        Bitmap f = r.getFrameAtTime((long) (len * 1000 * at[i]), MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (f != null && (!dark(f) || i == at.length - 1)) bm = f;
                    }
                    r.release();
                } catch (Throwable ignored) { }
                final Bitmap fb = bm;
                final long fl = len;
                if (fb != null) THUMBS.put(key, fb);
                DURS.put(key, fl);
                a.runOnUiThread(() -> {
                    if (fb != null && !remote) img.setImageBitmap(fb);
                    if (dur != null && fl > 0) { dur.setText(clock(fl)); dur.setVisibility(View.VISIBLE); }
                });
            });
        } catch (Exception ignored) { }
    }


    // ------------------------------------------------------------------ rows

    private String statusLine(Item it) {
        long[] sp = spd.get(it.id);
        long done = it.done();
        String size = it.total > 0 ? MainActivity.sizeText(done) + " of " + MainActivity.sizeText(it.total) : MainActivity.sizeText(done);
        switch (it.state) {
            case Item.DOWNLOADING: {
                String line = size;
                if (sp != null && sp[2] >= 1024) {
                    line += "  •  " + MainActivity.sizeText(sp[2]) + "/s";
                    if (it.total > done) {
                        long etaSec = (it.total - done) / sp[2];
                        if (etaSec > 0 && etaSec < 24L * 3600) line += "  •  ~" + clock(etaSec * 1000) + " left";
                    }
                } else if (sp != null && sp[2] > 0 && (it.phase == null || it.phase.isEmpty())) {
                    line += "  •  Waiting…";
                }
                return (it.phase != null && !it.phase.isEmpty() ? it.phase + "  •  " : "") + line;
            }
            case Item.QUEUED: return "Queued  •  Waiting to start";
            case Item.PAUSED: return size + "  •  Paused";
            case Item.ERROR: return "Failed  •  " + (it.error == null || it.error.isEmpty() ? "tap to retry" : it.error);
            default: return size;
        }
    }


    private SpannableStringBuilder subLine(Unit u, boolean doneAll) {
        SpannableStringBuilder s = new SpannableStringBuilder();
        List<String> parts = new ArrayList<>();
        if (!u.chan().isEmpty()) parts.add(u.chan());
        if (u.group()) parts.add(u.eps.size() + (u.eps.size() == 1 ? " video" : " videos"));
        parts.add(MainActivity.sizeText(u.size()));
        for (String p : parts) { if (s.length() > 0) s.append("  •  "); s.append(p); }
        s.append("  •  Downloaded ");
        int at = s.length();
        s.append(" ");
        Tick t = new Tick();
        t.setBounds(0, 0, dp(14), dp(14));
        s.setSpan(new ImageSpan(t, ImageSpan.ALIGN_BASELINE), at, at + 1, 0);
        if (!u.group()) {
            Long d = DURS.get(u.first().uri);
            if (d != null && d > 0) s.append("  •  ").append(clock(d));
        }
        return s;
    }

    private View unitView(final Unit u, boolean grid) {
        final boolean group = u.group();
        final Item it = u.first();
        final boolean doneAll = u.allDone();
        final boolean picked = sel.contains(u.key());
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(grid ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (!grid) cell.setPadding(dp(16), dp(8), dp(4), dp(8));
        if (picked) cell.setBackgroundColor(0x2200AAFF);

        FrameLayout box = new FrameLayout(this);
        final ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setBackground(shape(CARD, 10));
        img.setClipToOutline(true);
        box.addView(img, new FrameLayout.LayoutParams(-1, -1));
        final TextView dur = text("", 11, 0xFFFFFFFF, true);
        dur.setPadding(dp(5), dp(1), dp(5), dp(1));
        dur.setBackground(shape(0xCC000000, 4));
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        dl.setMargins(0, 0, dp(6), dp(6));
        box.addView(dur, dl);
        Item thumbItem = null;
        for (Item e : u.eps) if (e.state == Item.DONE || (e.thumb != null && !e.thumb.isEmpty())) { thumbItem = e; break; }
        if (thumbItem != null) {
            loadThumb(this, pool, thumbItem, img, group ? null : dur);
            if (group) dur.setVisibility(View.GONE);
        } else {
            TextView ar = text(it.state == Item.ERROR ? "!" : "↓", 24, 0xFF9CA3AF, true);
            ar.setGravity(Gravity.CENTER);
            box.addView(ar, new FrameLayout.LayoutParams(-1, -1));
            dur.setVisibility(View.GONE);
        }
        if (group) {
            TextView badge = text("≡  " + u.eps.size() + (u.eps.size() == 1 ? " video" : " videos"), 12, 0xFFFFFFFF, true);
            badge.setPadding(dp(8), dp(3), dp(8), dp(3));
            GradientDrawable bb = new GradientDrawable();
            bb.setColor(0xB3000000);
            bb.setCornerRadii(new float[]{0, 0, 0, 0, dp(10), dp(10), dp(10), dp(10)});
            badge.setBackground(bb);
            box.addView(badge, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        }
        if (selecting) {
            FrameLayout ring = new FrameLayout(this);
            GradientDrawable rg = new GradientDrawable();
            rg.setShape(GradientDrawable.OVAL);
            rg.setColor(picked ? BLUE : 0x66000000);
            rg.setStroke(dp(2), picked ? BLUE : WHITE);
            ring.setBackground(rg);
            if (picked) ring.addView(new Icon(this, Icon.CHECK, 0xFF0F0F0F), new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
            FrameLayout.LayoutParams rl = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.START);
            rl.setMargins(dp(6), dp(6), 0, 0);
            box.addView(ring, rl);
        }
        if (grid) {
            int w = (getResources().getDisplayMetrics().widthPixels - dp(44)) / 2;
            cell.addView(box, new LinearLayout.LayoutParams(-1, w * 9 / 16));
        } else {
            cell.addView(box, new LinearLayout.LayoutParams(dp(168), dp(94)));
        }

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(grid ? dp(2) : dp(12), grid ? dp(8) : 0, dp(2), 0);
        TextView title = text(group ? u.list : title(it), 14, WHITE, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(title);

        if (doneAll) {
            TextView st = text("", 12, GREYT, false);
            st.setText(subLine(u, true));
            st.setPadding(0, dp(4), 0, 0);
            info.addView(st);
        } else {
            long done = 0, total = 0;
            int finished = 0;
            for (Item e : u.eps) { done += e.done(); total += e.total > 0 ? e.total : 0; if (e.state == Item.DONE) finished++; }
            if (group) { for (Item e : u.eps) if (e.state == Item.DONE) done = done - e.done() + Math.max(0, e.total); }
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(1000);
            int pr = Math.max(0, Math.min(1000, group ? (int) (finished * 1000L / Math.max(1, u.eps.size())) : total > 0 ? (int) (done * 1000 / total) : 0));
            pb.setProgress(pr);
            pb.setIndeterminate(!group && it.state == Item.DOWNLOADING && it.total <= 0);
            pb.setProgressTintList(android.content.res.ColorStateList.valueOf(it.state == Item.ERROR && !group ? BAD : RED));
            pb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(LIGHT ? 0xFFD9D9D9 : 0xFF3F3F3F));
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, dp(4));
            pp.topMargin = dp(8);
            info.addView(pb, pp);
            String s;
            if (group) {
                Item cur = null;
                for (Item e : u.eps) if (e.state == Item.DOWNLOADING) { cur = e; break; }
                s = finished + " of " + u.eps.size() + " videos" + (cur != null ? "  •  " + statusLine(cur) : "  •  " + (anyFailed(u) ? "some failed" : "paused"));
            } else s = statusLine(it);
            TextView st = text(s, 12, !group && it.state == Item.ERROR ? BAD : GREYT, false);
            st.setPadding(0, dp(5), 0, 0);
            st.setMaxLines(3);
            st.setEllipsize(android.text.TextUtils.TruncateAt.END);
            info.addView(st);
        }

        if (grid) {
            LinearLayout line = new LinearLayout(this);
            line.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            if (!selecting) {
                FrameLayout mb = new FrameLayout(this);
                mb.addView(new Icon(this, Icon.MORE, WHITE), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
                mb.setOnClickListener(v -> menu(u));
                line.addView(mb, new LinearLayout.LayoutParams(dp(32), dp(40)));
            }
            cell.addView(line, new LinearLayout.LayoutParams(-1, -2));
        } else {
            cell.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
            if (!selecting) {
                FrameLayout mb = new FrameLayout(this);
                boolean pausable = !doneAll && !group;
                if (pausable) {
                    TextView act = text(it.active() ? "❚❚" : "▶", 12, WHITE, true);
                    act.setGravity(Gravity.CENTER);
                    act.setBackground(shape(CARD, 18));
                    act.setOnClickListener(v -> pauseOrResume(it));
                    LinearLayout two = new LinearLayout(this);
                    two.setGravity(Gravity.CENTER_VERTICAL);
                    two.addView(act, new LinearLayout.LayoutParams(dp(34), dp(34)));
                    FrameLayout mm = new FrameLayout(this);
                    mm.addView(new Icon(this, Icon.MORE, WHITE), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
                    mm.setOnClickListener(v -> menu(u));
                    two.addView(mm, new LinearLayout.LayoutParams(dp(32), dp(40)));
                    cell.addView(two, new LinearLayout.LayoutParams(-2, -2));
                } else {
                    mb.addView(new Icon(this, Icon.MORE, WHITE), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
                    mb.setOnClickListener(v -> menu(u));
                    cell.addView(mb, new LinearLayout.LayoutParams(dp(36), dp(40)));
                }
            }
            cell.setGravity(Gravity.CENTER_VERTICAL);
        }
        cell.setOnClickListener(v -> { if (selecting) toggle(u); else open(u); });
        cell.setOnLongClickListener(v -> { if (selecting) toggle(u); else startSelect(u); return true; });
        return cell;
    }

    private static boolean anyFailed(Unit u) { for (Item e : u.eps) if (e.state == Item.ERROR) return true; return false; }

    private View headRow(int count) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), dp(16), dp(16), dp(8));
        TextView h = text("", 16, WHITE, true);
        SpannableStringBuilder sb = new SpannableStringBuilder(HEADS[filter]);
        String noun = filter == 3 ? (count == 1 ? " playlist" : " playlists") : filter == 4 ? " audio" : count == 1 ? " video" : " videos";
        int at = sb.length();
        sb.append("  •  ").append(String.valueOf(count)).append(noun);
        sb.setSpan(new ForegroundColorSpan(GREYT), at, sb.length(), 0);
        h.setText(sb);
        l.addView(h);
        LinearLayout tools = new LinearLayout(this);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        if (count > 0) {
            tools.addView(pill(Icon.PLAY, "Play all", v -> playUnits(doneNow, false)));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-2, -2);
            sl.leftMargin = dp(8);
            tools.addView(pill(Icon.SHUFFLE, "Shuffle", v -> playUnits(doneNow, true)), sl);
        }
        tools.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        final View sortB = iconBtn(Icon.SORT, null);
        sortB.setOnClickListener(v -> sortMenu(sortB));
        tools.addView(sortB);
        tools.addView(iconBtn(gridMode ? Icon.LIST : Icon.GRID, v -> flipView()));
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(-1, -2);
        tl.topMargin = dp(8);
        l.addView(tools, tl);
        TextView cur = text(SORTS[sort], 12, GREYT, false);
        l.addView(cur);
        return l;
    }

    private View pill(int icon, String label, View.OnClickListener click) {
        LinearLayout p = new LinearLayout(this);
        p.setGravity(Gravity.CENTER_VERTICAL);
        p.setPadding(dp(14), dp(8), dp(16), dp(8));
        p.setBackground(shape(CARD, 18));
        p.addView(new Icon(this, icon, WHITE), new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView t = text(label, 14, WHITE, true);
        t.setPadding(dp(8), 0, 0, 0);
        p.addView(t);
        p.setOnClickListener(click);
        return p;
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int pos, View old, ViewGroup parent) {
            Object[] r = rows.get(pos);
            int type = (Integer) r[0];
            if (type == R_SECTION) {
                LinearLayout l = new LinearLayout(YtDownloadsActivity.this);
                l.setGravity(Gravity.CENTER_VERTICAL);
                l.setPadding(dp(16), dp(18), dp(16), dp(6));
                l.addView(text((String) r[1], 16, WHITE, true));
                return l;
            }
            if (type == R_HEAD) return headRow((Integer) r[1]);
            if (type == R_EMPTY) {
                TextView t = text( query.isEmpty() ? (everything ? "No downloads yet." : "No downloads yet.\nOpen a video in YouTube and tap the download button.") : "Nothing matches your search.", 14, GREYT, false);
                t.setGravity(Gravity.CENTER);
                t.setPadding(dp(30), dp(50), dp(30), dp(50));
                return t;
            }
            if (type == R_PAIR) {
                LinearLayout l = new LinearLayout(YtDownloadsActivity.this);
                l.setPadding(dp(16), dp(8), dp(16), dp(8));
                l.addView(unitView((Unit) r[1], true), new LinearLayout.LayoutParams(0, -2, 1));
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(0, -2, 1);
                rl.leftMargin = dp(12);
                if (r[2] != null) l.addView(unitView((Unit) r[2], true), rl); else l.addView(new View(YtDownloadsActivity.this), rl);
                return l;
            }
            return unitView((Unit) r[1], false);
        }
    }
}
