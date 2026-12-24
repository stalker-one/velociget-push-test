package io.encodaldev.idm;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.Size;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.webkit.MimeTypeMap;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Files: downloads, every video / picture / audio file on the phone and a full folder browser (with hidden files).
 * List or grid view, sorting, multi-select, share, recycle bin.
 */
public class DeviceFilesActivity extends Activity {
    private static final int DOWNLOADS = 0, VIDEO = 1, IMAGE = 2, AUDIO = 3, FOLDERS = 4, HOME = 5, DOCS = 6, APKS = 7;
    private static final int K_VIDEO = 1, K_IMAGE = 2, K_AUDIO = 3, K_OTHER = 5, K_DIR = 6;
    private static final String[] TABS = {"Downloads", "Videos", "Images", "Audio", "Folders", "Home", "Documents", "APKs"};
    private static final int[] ORDER = {HOME, DOWNLOADS, VIDEO, IMAGE, AUDIO, DOCS, APKS, FOLDERS};
    private static boolean flat(int t) { return t == DOWNLOADS || t == DOCS || t == APKS; }
    private EditText searchBox;
    private static final String[] SORTS = {"Date", "Name", "Size"};

    private static final class M {
        String name = "", mime = "", folder = "", path = "";
        long size, date, dur, expires;
        Uri uri;
        File file;
        int kind;
        Bin.Entry bin;
        boolean sysTrash;

        String key() { return uri != null ? uri.toString() : file != null ? file.getAbsolutePath() : name; }
    }

    private int BG, CARD, TXT, SUB, LINE, FIELD, PRIMARY = 0xFF2563EB;
    private int tab = HOME, sortKey = 0;
    private boolean asc, grid, hidden, binMode, selMode;
    private String openFolder; // media tabs: null = folder overview, "*" = all
    private File dir;          // folders tab: null = storage list
    private String query = "";
    private LinearLayout content, chips, headRight;
    private TextView title, sub;
    private final List<M> media = new ArrayList<>();
    private final Map<String, M> selected = new LinkedHashMap<>();
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private static final android.util.LruCache<String, Bitmap> cache = new android.util.LruCache<>(400);
    private static final Map<Integer, List<M>> CACHED = new java.util.HashMap<>();
    /** Items just deleted: hidden at once, because Android's own list can take a moment to catch up. */
    private static final Map<String, Long> GONE = new java.util.HashMap<>();
    private final List<String> pendingGone = new ArrayList<>();

    private static boolean isGone(M m) {
        long now = System.currentTimeMillis();
        Long a = GONE.get(m.key()), b = m.path == null || m.path.isEmpty() ? null : GONE.get(m.path);
        return (a != null && now - a < 30000) || (b != null && now - b < 30000);
    }

    private void hide(List<M> items) {
        long now = System.currentTimeMillis();
        for (M m : items) {
            GONE.put(m.key(), now);
            pendingGone.add(m.key());
            if (m.path != null && !m.path.isEmpty()) { GONE.put(m.path, now); pendingGone.add(m.path); }
        }
        for (List<M> l : CACHED.values()) { for (int i = l.size() - 1; i >= 0; i--) if (isGone(l.get(i))) l.remove(i); }
        for (int i = media.size() - 1; i >= 0; i--) if (isGone(media.get(i))) media.remove(i);
        render();
    }

    private int gen;
    private static int sTab = -1;
    private static String sOpen, sDir;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        boolean dk = Nav.dark(this);
        BG = dk ? 0xFF0B1220 : 0xFFF1F5F9;
        CARD = dk ? 0xFF131C2E : 0xFFFFFFFF;
        TXT = dk ? 0xFFE5EAF3 : 0xFF0F172A;
        SUB = dk ? 0xFF93A0B8 : 0xFF64748B;
        LINE = dk ? 0xFF22304A : 0xFFE2E8F0;
        FIELD = dk ? 0xFF0E1626 : 0xFFF8FAFC;
        if (sTab >= 0) { tab = sTab; openFolder = sOpen; dir = sDir == null ? null : new File(sDir); }   // come back to the same folder after playing a file
        sortKey = Prefs.getInt(this, "dsort", 0);
        asc = Prefs.getBool(this, "dasc", false);
        grid = Prefs.getBool(this, "dgrid", false);
        getWindow().setStatusBarColor(0xFF1D4ED8);
        getWindow().setNavigationBarColor(CARD);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(10), dp(6), dp(10));
        head.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF1D4ED8, 0xFF3B82F6}));
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        title = tv("Files", 19, Color.WHITE, true);
        sub = tv("Downloads, videos, pictures and audio", 11, 0xCCFFFFFF, false);
        sub.setSingleLine(true);
        tt.addView(title);
        tt.addView(sub);
        head.addView(tt, new LinearLayout.LayoutParams(0, -2, 1));
        headRight = new LinearLayout(this);
        headRight.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(headRight);
        root.addView(head, new LinearLayout.LayoutParams(-1, -2));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        chips = new LinearLayout(this);
        chips.setPadding(dp(12), dp(10), dp(12), dp(2));
        hs.addView(chips);
        root.addView(hs, new LinearLayout.LayoutParams(-1, -2));

        EditText search = new EditText(this);
        search.setHint("Search");
        search.setHintTextColor(SUB);
        search.setTextColor(TXT);
        search.setSingleLine(true);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        search.setPadding(dp(14), dp(8), dp(14), dp(8));
        search.setBackground(rect(CARD, 12, LINE));
        searchBox = search;
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) { }
            public void onTextChanged(CharSequence s, int a, int b2, int c) { }
            public void afterTextChanged(Editable s) { query = s.toString().trim().toLowerCase(Locale.US); render(); }
        });
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(dp(12), dp(8), dp(12), dp(4));
        root.addView(search, sp);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(12), dp(4), dp(12), dp(16));
        ScrollView sv = new ScrollView(this);
        sv.addView(content);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(Nav.bar(this, Nav.FILES));
        setContentView(root);
        if (!hasMedia()) askMedia();
        drawChips();
        drawHead();
    }

    @Override
    protected void onPause() {
        super.onPause();
        sTab = tab; sOpen = openFolder; sDir = dir == null ? null : dir.getAbsolutePath();
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    @Override
    public void onRequestPermissionsResult(int rc, String[] p, int[] r) { reload(); }

    // ---------------------------------------------------------------- permissions

    /** Drops files that are listed by the system but no longer on disk. Checked on several threads: one by one this is what made big folders slow to open. */
    private static void keepExisting(List<M> list) {
        if (list.size() < 40) { for (int i = list.size() - 1; i >= 0; i--) { M m = list.get(i); if (!m.path.isEmpty() && !new File(m.path).exists()) list.remove(i); } return; }
        final boolean[] gone = new boolean[list.size()];
        final java.util.concurrent.atomic.AtomicInteger next = new java.util.concurrent.atomic.AtomicInteger();
        final List<M> src = new ArrayList<>(list);
        Thread[] ts = new Thread[8];
        for (int t = 0; t < ts.length; t++) {
            ts[t] = new Thread(() -> {
                int i;
                while ((i = next.getAndIncrement()) < src.size()) { M m = src.get(i); gone[i] = !m.path.isEmpty() && !new File(m.path).exists(); }
            });
            ts[t].start();
        }
        for (Thread t : ts) { try { t.join(); } catch (InterruptedException ignored) { } }
        list.clear();
        for (int i = 0; i < src.size(); i++) if (!gone[i]) list.add(src.get(i));
    }

    private boolean allFiles() {
        return Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager();
    }

    private boolean hasMedia() {
        if (allFiles()) return true;
        if (Build.VERSION.SDK_INT >= 33) {
            return checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
                    || checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) == PackageManager.PERMISSION_GRANTED;
        }
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    private void askMedia() {
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_AUDIO}, 100);
        else requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, 100);
    }

    private void askAllFiles() {
        try {
            startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
        } catch (Exception e) {
            startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
        }
    }

    // ---------------------------------------------------------------- header / chips

    private Ico hbtn(int kind, View.OnClickListener l) {
        Ico i = new Ico(this, kind);
        i.setOnClickListener(l);
        i.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        return i;
    }

    private void drawHead() {
        headRight.removeAllViews();
        if (selMode) {
            headRight.addView(hbtn(Ico.SELECT, v -> selectAll()));
            if (binMode) {
                headRight.addView(hbtn(Ico.RESTORE, v -> binRestore(new ArrayList<>(selected.values()))));
                headRight.addView(hbtn(Ico.TRASH, v -> binPurge(new ArrayList<>(selected.values()))));
            } else {
                headRight.addView(hbtn(Ico.SHARE, v -> shareMany(new ArrayList<>(selected.values()))));
                headRight.addView(hbtn(Ico.TRASH, v -> deleteMany(new ArrayList<>(selected.values()))));
            }
            headRight.addView(hbtn(Ico.CLOSE, v -> endSelect()));
            title.setText(selected.size() + " selected");
            return;
        }
        if (binMode) {
            headRight.addView(hbtn(Ico.SELECT, v -> { selMode = true; drawHead(); render(); }));
            headRight.addView(hbtn(Ico.TRASH, v -> emptyBin()));
            headRight.addView(hbtn(Ico.CLOSE, v -> { binMode = false; openFolder = null; drawHead(); reload(); }));
            return;
        }
        if (searchBox != null) searchBox.setVisibility(tab == HOME ? View.GONE : View.VISIBLE);
        if (tab != HOME) {
            headRight.addView(hbtn(Ico.SORT, v -> sortMenu()));
            headRight.addView(hbtn(grid ? Ico.LIST : Ico.GRID, v -> { grid = !grid; Prefs.putBool(this, "dgrid", grid); drawHead(); render(); }));
            headRight.addView(hbtn(Ico.SELECT, v -> { selMode = true; drawHead(); render(); }));
        }
        headRight.addView(hbtn(Ico.BIN, v -> { binMode = true; selected.clear(); drawHead(); reload(); }).color(0xFFFFFFFF));
    }

    private void drawChips() {
        chips.removeAllViews();
        for (int oi = 0; oi < ORDER.length; oi++) {
            final int idx = ORDER[oi];
            final int i = idx;
            TextView c = tv(TABS[i], 13, i == tab ? Color.WHITE : TXT, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(16), dp(7), dp(16), dp(7));
            c.setBackground(rect(i == tab ? PRIMARY : CARD, 20, i == tab ? PRIMARY : LINE));
            c.setOnClickListener(v -> { tab = idx; openFolder = null; query = ""; binMode = false; endSelect(); drawChips(); drawHead(); reload(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(6);
            chips.addView(c, lp);
        }
    }

    private void sortMenu() {
        final String[] items = {"Date", "Name", "Size", asc ? "Order: oldest / A–Z / smallest first" : "Order: newest / Z–A / largest first"};
        new AlertDialog.Builder(this).setTitle("Sort by").setSingleChoiceItems(new String[]{"Date", "Name", "Size"}, sortKey, (d, w) -> {
            sortKey = w;
            Prefs.putInt(this, "dsort", w);
            d.dismiss();
            render();
        }).setPositiveButton(asc ? "Ascending ✓" : "Descending ✓", (d, w) -> { asc = !asc; Prefs.putBool(this, "dasc", asc); render(); }).show();
    }

    // ---------------------------------------------------------------- data

    private void reload() {
        if (content == null) return;
        final int g = ++gen;
        if (binMode) { loadBin(g); return; }
        if (tab == HOME) { if (!dReady) loadDashCache(); render(); dashLoad(g); return; }
        if (tab == FOLDERS) { render(); return; }
        if (!hasMedia()) { render(); return; }
        final int t = tab;
        // show the last known list at once, then refresh quietly in the background
        List<M> known = CACHED.get(t);
        if (known != null) { media.clear(); media.addAll(known); render(); }
        new Thread(() -> {
            List<M> list = new ArrayList<>();
            final Uri base = baseUri(t);
            final String sel = selFor(t);
            final String[] args = argsFor(t);
            boolean hasDur = t == VIDEO || t == AUDIO;
            String[] cols = hasDur
                    ? new String[]{"_id", "_display_name", "mime_type", "_size", "date_modified", "relative_path", "_data", "duration"}
                    : new String[]{"_id", "_display_name", "mime_type", "_size", "date_modified", "relative_path", "_data"};
            try (Cursor c = getContentResolver().query(base, cols, sel, args, "date_modified DESC")) {
                while (c != null && c.moveToNext()) {
                    M m = new M();
                    m.name = c.getString(1) == null ? "" : c.getString(1);
                    m.mime = c.getString(2) == null ? "" : c.getString(2);
                    m.size = c.getLong(3);
                    m.date = c.getLong(4) * 1000L;
                    String rp = c.getString(5);
                    m.folder = rp == null || rp.isEmpty() ? "Other" : rp.replaceAll("/+$", "");
                    m.path = c.getString(6) == null ? "" : c.getString(6);
                    if (hasDur) m.dur = c.getLong(7);
                    m.uri = ContentUris.withAppendedId(base, c.getLong(0));
                    m.kind = t == VIDEO ? K_VIDEO : t == IMAGE ? K_IMAGE : t == AUDIO ? K_AUDIO : kindFor(m.name, m.mime);
                    if (m.name.startsWith(".") || isGone(m)) continue;
                    list.add(m);
                }
            } catch (Exception ignored) { }
            if (allFiles()) keepExisting(list);
            runOnUiThread(() -> {
                List<M> old = CACHED.get(t);
                final boolean same = sameList(old, list);
                CACHED.put(t, list);
                if (g != gen || same) return;
                media.clear(); media.addAll(list); render();
            });
        }).start();
    }


    private Uri baseUri(int t) {
        if (t == DOWNLOADS) return MediaStore.Downloads.EXTERNAL_CONTENT_URI;
        if (t == DOCS || t == APKS) return MediaStore.Files.getContentUri("external");
        return t == VIDEO ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : t == IMAGE ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
    }

    private String selFor(int t) {
        if (t == DOWNLOADS) return "relative_path LIKE ? AND is_pending=0";
        if (t == APKS) return "is_pending=0 AND (mime_type=? OR _display_name LIKE ?)";
        if (t == DOCS) return "is_pending=0 AND media_type=0 AND mime_type IS NOT NULL AND (mime_type LIKE 'application/%' OR mime_type LIKE 'text/%') AND mime_type<>'application/vnd.android.package-archive' AND mime_type<>'application/octet-stream' AND _display_name NOT LIKE '%.apk'";
        return null;
    }

    private String[] argsFor(int t) {
        if (t == DOWNLOADS) return new String[]{Environment.DIRECTORY_DOWNLOADS + "/" + Prefs.folder(this) + "/%"};
        if (t == APKS) return new String[]{"application/vnd.android.package-archive", "%.apk"};
        return null;
    }

    // ---------------------------------------------------------------- dashboard (home)

    private static final long[] D_CNT = new long[8], D_SZ = new long[8];
    private static List<M> D_RECENT = new ArrayList<>();
    private static boolean dReady;

    private void loadDashCache() {
        try {
            android.content.SharedPreferences sp = getSharedPreferences("dash", MODE_PRIVATE);
            if (!sp.contains("c0")) return;
            for (int i = 0; i < 8; i++) { D_CNT[i] = sp.getLong("c" + i, 0); D_SZ[i] = sp.getLong("s" + i, 0); }
            dReady = true;
        } catch (Throwable ignored) { }
    }

    private void dashLoad(final int g) {
        new Thread(() -> {
            if (!hasMedia()) return;
            final long[] cnt = new long[8], sz = new long[8];
            final int[] ts = {DOWNLOADS, VIDEO, IMAGE, AUDIO, DOCS, APKS};
            Thread[] th = new Thread[ts.length];
            for (int k = 0; k < ts.length; k++) {
                final int t = ts[k];
                th[k] = new Thread(() -> {
                    List<M> rows = new ArrayList<>();
                    // counted exactly like the list is: items in the recycle bin or no longer on disk are not counted
                    try (Cursor c = getContentResolver().query(baseUri(t), new String[]{"_size", "_id", "_display_name", "_data"}, selFor(t), argsFor(t), null)) {
                        while (c != null && c.moveToNext()) {
                            M m = new M();
                            m.size = c.getLong(0);
                            m.uri = ContentUris.withAppendedId(baseUri(t), c.getLong(1));
                            m.name = c.getString(2) == null ? "" : c.getString(2);
                            m.path = c.getString(3) == null ? "" : c.getString(3);
                            if (m.name.startsWith(".") || isGone(m)) continue;
                            rows.add(m);
                        }
                    } catch (Exception ignored) { }
                    if (allFiles()) keepExisting(rows);
                    long n = 0, z = 0;
                    for (M m : rows) { n++; z += m.size; }
                    cnt[t] = n; sz[t] = z;
                });
                th[k].start();
            }
            for (Thread x : th) { try { x.join(); } catch (InterruptedException ignored) { } }
            try {
                android.content.SharedPreferences.Editor ed = getSharedPreferences("dash", MODE_PRIVATE).edit();
                for (int i = 0; i < 8; i++) ed.putLong("c" + i, cnt[i]).putLong("s" + i, sz[i]);
                ed.apply();
            } catch (Throwable ignored) { }
            List<M> recent = new ArrayList<>();
            try {
                Bundle q = new Bundle();
                q.putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, "media_type IN (1,2,3) AND is_pending=0");
                q.putStringArray(android.content.ContentResolver.QUERY_ARG_SORT_COLUMNS, new String[]{"date_modified"});
                q.putInt(android.content.ContentResolver.QUERY_ARG_SORT_DIRECTION, android.content.ContentResolver.QUERY_SORT_DIRECTION_DESCENDING);
                q.putInt(android.content.ContentResolver.QUERY_ARG_LIMIT, 14);
                Uri files = MediaStore.Files.getContentUri("external");
                try (Cursor c = getContentResolver().query(files, new String[]{"_id", "_display_name", "mime_type", "_size", "date_modified", "relative_path", "_data", "media_type"}, q, null)) {
                    while (c != null && c.moveToNext()) {
                        M m = new M();
                        m.name = c.getString(1) == null ? "" : c.getString(1);
                        m.mime = c.getString(2) == null ? "" : c.getString(2);
                        m.size = c.getLong(3);
                        m.date = c.getLong(4) * 1000L;
                        String rp = c.getString(5);
                        m.folder = rp == null || rp.isEmpty() ? "Other" : rp.replaceAll("/+$", "");
                        m.path = c.getString(6) == null ? "" : c.getString(6);
                        int mt = c.getInt(7);
                        m.kind = mt == 3 ? K_VIDEO : mt == 1 ? K_IMAGE : K_AUDIO;
                        Uri tb = mt == 3 ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : mt == 1 ? MediaStore.Images.Media.EXTERNAL_CONTENT_URI : MediaStore.Audio.Media.EXTERNAL_CONTENT_URI;
                        m.uri = ContentUris.withAppendedId(tb, c.getLong(0));
                        recent.add(m);
                    }
                }
            } catch (Exception ignored) { }
            runOnUiThread(() -> {
                System.arraycopy(cnt, 0, D_CNT, 0, 8);
                System.arraycopy(sz, 0, D_SZ, 0, 8);
                D_RECENT = recent;
                dReady = true;
                if (g == gen && tab == HOME && !binMode && !isDestroyed()) render();
            });
        }).start();
    }

    private TextView section(String t) {
        TextView h = tv(t, 13, SUB, true);
        h.setPadding(dp(4), dp(14), 0, dp(6));
        return h;
    }

    private void dashboard() {
        sub.setText("Your phone's files at a glance");
        if (!hasMedia()) { permissionCard("Allow access to your videos, pictures and audio so the dashboard can show them.", "Allow access", v -> askMedia()); return; }
        content.addView(dashStorage(), rowLp());

        content.addView(section("Categories"));
        int[][] cat = {{DOWNLOADS, Ico.DOWNLOAD, 0xFF2563EB}, {VIDEO, Ico.MOVIE, 0xFFEF4444}, {IMAGE, Ico.PICTURE, 0xFF10B981}, {AUDIO, Ico.NOTE, 0xFFF59E0B},
                {DOCS, Ico.DOC, 0xFF8B5CF6}, {APKS, Ico.APK, 0xFF22C55E}, {FOLDERS, Ico.FOLDER, 0xFF0EA5E9}, {-1, Ico.BIN, 0xFF64748B}};
        LinearLayout rowL = null;
        for (int i = 0; i < cat.length; i++) {
            if (i % 2 == 0) {
                rowL = new LinearLayout(this);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.bottomMargin = dp(8);
                content.addView(rowL, rp);
            }
            final int t = cat[i][0];
            String name = t < 0 ? "Recycle bin" : TABS[t];
            String info = t < 0 ? "Kept for 30 days" : t == FOLDERS ? "Browse all folders" : !dReady ? "…" : D_CNT[t] + " items · " + MainActivity.sizeText(D_SZ[t]);
            LinearLayout tile = new LinearLayout(this);
            tile.setGravity(Gravity.CENTER_VERTICAL);
            tile.setPadding(dp(10), dp(10), dp(8), dp(10));
            tile.setBackground(rect(CARD, 14, LINE));
            Ico ic = new Ico(this, cat[i][1]);
            ic.setBackground(rect(cat[i][2], 12, 0));
            tile.addView(ic, new LinearLayout.LayoutParams(dp(42), dp(42)));
            LinearLayout tx = new LinearLayout(this);
            tx.setOrientation(LinearLayout.VERTICAL);
            tx.setPadding(dp(10), 0, 0, 0);
            TextView n = tv(name, 14, TXT, true);
            n.setSingleLine(true);
            tx.addView(n);
            TextView in = tv(info, 11, SUB, false);
            in.setSingleLine(true);
            tx.addView(in);
            tile.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
            tile.setOnClickListener(v -> {
                if (t < 0) { binMode = true; selected.clear(); drawHead(); reload(); return; }
                tab = t; openFolder = null; query = ""; if (t == FOLDERS) dir = null; endSelect(); drawChips(); drawHead(); reload();
            });
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i % 2 == 0) tp.rightMargin = dp(8);
            rowL.addView(tile, tp);
        }

        if (!D_RECENT.isEmpty()) {
            content.addView(section("Recent files"));
            HorizontalScrollView hs = new HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout strip = new LinearLayout(this);
            final List<M> rec = D_RECENT;
            int side = dp(104);
            for (M m : rec) {
                FrameLayout f = new FrameLayout(this);
                f.addView(thumb(m, side), new FrameLayout.LayoutParams(-1, -1));
                TextView nm = tv(m.name, 10, Color.WHITE, true);
                nm.setSingleLine(true);
                nm.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                nm.setPadding(dp(6), dp(16), dp(6), dp(5));
                nm.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xCC000000, 0x00000000}));
                f.addView(nm, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
                f.setOnClickListener(v -> tap(m, rec));
                LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(side, side);
                fp.rightMargin = dp(8);
                strip.addView(f, fp);
            }
            hs.addView(strip);
            content.addView(hs);
        }

        content.addView(section("Quick access"));
        String[][] q = {{"Download", Environment.DIRECTORY_DOWNLOADS}, {"DCIM", Environment.DIRECTORY_DCIM}, {"Movies", Environment.DIRECTORY_MOVIES}, {"Pictures", Environment.DIRECTORY_PICTURES}, {"Music", Environment.DIRECTORY_MUSIC}, {"Documents", Environment.DIRECTORY_DOCUMENTS}};
        HorizontalScrollView qs = new HorizontalScrollView(this);
        qs.setHorizontalScrollBarEnabled(false);
        LinearLayout ql = new LinearLayout(this);
        for (String[] e : q) {
            final File f = Environment.getExternalStoragePublicDirectory(e[1]);
            if (f == null || !f.isDirectory()) continue;
            TextView c = tv("  " + e[0] + "  ", 13, TXT, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(14), dp(9), dp(14), dp(9));
            c.setBackground(rect(CARD, 20, LINE));
            c.setOnClickListener(v -> { tab = FOLDERS; dir = f; query = ""; drawChips(); drawHead(); reload(); });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
            cp.rightMargin = dp(6);
            ql.addView(c, cp);
        }
        qs.addView(ql);
        content.addView(qs);
    }

    /** Big storage card: used / free and a bar split by kind of file. */
    private View dashStorage() {
        File root = Environment.getExternalStorageDirectory();
        long total = root.getTotalSpace(), free = root.getFreeSpace(), used = Math.max(0, total - free);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        c.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF1D4ED8, 0xFF3B82F6}));
        ((GradientDrawable) c.getBackground()).setCornerRadius(dp(18));
        TextView t1 = tv("Internal storage", 13, 0xCCFFFFFF, true);
        c.addView(t1);
        TextView t2 = tv(MainActivity.sizeText(used) + " used", 24, Color.WHITE, true);
        c.addView(t2);
        TextView t3 = tv("of " + MainActivity.sizeText(total) + " · " + MainActivity.sizeText(free) + " free", 12, 0xCCFFFFFF, false);
        c.addView(t3);
        LinearLayout bar = new LinearLayout(this);
        bar.setBackground(rect(0x33FFFFFF, 6, 0));
        bar.setClipToOutline(true);
        long[] parts = {D_SZ[VIDEO], D_SZ[IMAGE], D_SZ[AUDIO], D_SZ[DOCS] + D_SZ[APKS]};
        int[] cols = {0xFFFCA5A5, 0xFF6EE7B7, 0xFFFCD34D, 0xFFC4B5FD};
        String[] names = {"Videos", "Pictures", "Audio", "Files"};
        long known = 0;
        for (long p : parts) known += p;
        long other = Math.max(0, used - known);
        long scale = Math.max(1, total);
        for (int i = 0; i < parts.length; i++) {
            if (parts[i] <= 0) continue;
            View v = new View(this);
            v.setBackgroundColor(cols[i]);
            bar.addView(v, new LinearLayout.LayoutParams(0, -1, parts[i] * 1000f / scale));
        }
        if (other > 0) {
            View v = new View(this);
            v.setBackgroundColor(0xFFFFFFFF);
            bar.addView(v, new LinearLayout.LayoutParams(0, -1, other * 1000f / scale));
        }
        View rest = new View(this);
        bar.addView(rest, new LinearLayout.LayoutParams(0, -1, Math.max(0f, free * 1000f / scale)));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(10));
        bp.topMargin = dp(12);
        c.addView(bar, bp);
        LinearLayout lg = new LinearLayout(this);
        lg.setPadding(0, dp(8), 0, 0);
        for (int i = 0; i < parts.length; i++) {
            if (!dReady) break;
            TextView d = tv("● " + names[i] + " " + MainActivity.sizeText(parts[i]), 10, cols[i], true);
            d.setPadding(0, 0, dp(10), 0);
            lg.addView(d);
        }
        HorizontalScrollView lgs = new HorizontalScrollView(this);
        lgs.setHorizontalScrollBarEnabled(false);
        lgs.addView(lg);
        c.addView(lgs);
        return c;
    }

    private static boolean sameList(List<M> a, List<M> b) {
        if (a == null || a.size() != b.size()) return false;
        for (int i = 0; i < b.size(); i++) if (!a.get(i).key().equals(b.get(i).key())) return false;
        return true;
    }

    private void loadBin(final int g) {
        new Thread(() -> {
            List<M> list = new ArrayList<>();
            if (allFiles()) {
                for (Bin.Entry e : Bin.list()) {
                    M m = new M();
                    m.name = e.name;
                    m.file = e.file;
                    m.size = e.size;
                    m.date = e.time;
                    m.expires = e.time + Bin.KEEP_MS;
                    m.kind = e.dir ? K_DIR : kindFor(e.name, mimeOf(e.name));
                    m.mime = mimeOf(e.name);
                    m.bin = e;
                    list.add(m);
                }
            }
            if (Build.VERSION.SDK_INT >= 30) {
                Uri[] tables = {MediaStore.Video.Media.EXTERNAL_CONTENT_URI, MediaStore.Images.Media.EXTERNAL_CONTENT_URI, MediaStore.Audio.Media.EXTERNAL_CONTENT_URI};
                int[] kinds = {K_VIDEO, K_IMAGE, K_AUDIO};
                for (int i = 0; i < tables.length; i++) {
                    Bundle q = new Bundle();
                    q.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_ONLY);
                    try (Cursor c = getContentResolver().query(tables[i], new String[]{"_id", "_display_name", "mime_type", "_size", "date_modified", "date_expires"}, q, null)) {
                        while (c != null && c.moveToNext()) {
                            M m = new M();
                            m.name = c.getString(1) == null ? "" : c.getString(1);
                            m.mime = c.getString(2) == null ? "" : c.getString(2);
                            m.size = c.getLong(3);
                            m.date = c.getLong(4) * 1000L;
                            m.expires = c.getLong(5) * 1000L;
                            m.uri = ContentUris.withAppendedId(tables[i], c.getLong(0));
                            m.kind = kinds[i];
                            m.sysTrash = true;
                            list.add(m);
                        }
                    } catch (Exception ignored) { }
                }
            }
            runOnUiThread(() -> { if (g != gen) return; media.clear(); media.addAll(list); render(); });
        }).start();
    }

    private List<M> sorted(List<M> in) {
        List<M> l = new ArrayList<>(in);
        final int dirSign = asc ? 1 : -1;
        Collections.sort(l, new Comparator<M>() {
            @Override public int compare(M a, M b) {
                if (a.kind == K_DIR && b.kind != K_DIR) return -1;
                if (a.kind != K_DIR && b.kind == K_DIR) return 1;
                int r;
                if (sortKey == 1) r = a.name.compareToIgnoreCase(b.name);
                else if (sortKey == 2) r = Long.compare(a.size, b.size);
                else r = Long.compare(a.date, b.date);
                return r * dirSign;
            }
        });
        return l;
    }

    // ---------------------------------------------------------------- render

    private void render() {
        paintGen++;
        content.removeAllViews();
        if (!selMode) title.setText(binMode ? "Recycle bin" : tab == FOLDERS ? "Folders" : tab == HOME ? "Files" : openFolder == null || flat(tab) ? TABS[tab] : openFolder.equals("*") ? "All " + TABS[tab].toLowerCase(Locale.US) : lastPart(openFolder));
        if (binMode) { binList(); return; }
        if (tab == HOME) { dashboard(); return; }
        if (tab == FOLDERS) { folders(); return; }
        if (!hasMedia()) { permissionCard("Allow access to your videos, pictures and audio so they can be listed here.", "Allow access", v -> askMedia()); return; }
        if (media.isEmpty()) { empty(tab == DOWNLOADS ? "Nothing downloaded yet.\nFinished downloads appear here." : tab == DOCS || tab == APKS ? "Nothing found here yet.\nDocuments and APK files need \"All files access\"." : "Nothing found here yet."); return; }
        if (!flat(tab) && openFolder == null && query.isEmpty()) overview(); else list();
    }

    private void overview() {
        Map<String, List<M>> g = new LinkedHashMap<>();
        for (M m : media) { List<M> l = g.get(m.folder); if (l == null) { l = new ArrayList<>(); g.put(m.folder, l); } l.add(m); }
        long total = 0;
        for (M m : media) total += m.size;
        sub.setText(media.size() + " items · " + g.size() + " folders · " + MainActivity.sizeText(total));
        if (!grid) {
            addFolderRow("All " + TABS[tab].toLowerCase(Locale.US), media.size() + " items", media.get(0), "*");
            for (Map.Entry<String, List<M>> e : g.entrySet()) {
                addFolderRow(lastPart(e.getKey()), e.getValue().size() + " items · " + e.getKey(), e.getValue().get(0), e.getKey());
            }
            return;
        }
        // grid: two big tiles per line, the first picture of the folder as the cover
        List<View> tiles = new ArrayList<>();
        tiles.add(folderTile(thumb(media.get(0), dp(150)), "All " + TABS[tab].toLowerCase(Locale.US), media.size() + " items", v -> { openFolder = "*"; render(); }, null));
        for (final Map.Entry<String, List<M>> e : g.entrySet()) {
            tiles.add(folderTile(thumb(e.getValue().get(0), dp(150)), lastPart(e.getKey()), e.getValue().size() + " items", v -> { openFolder = e.getKey(); render(); }, null));
        }
        addTileRows(tiles);
    }

    private void addFolderRow(String name, String subText, final M first, final String key) {
        LinearLayout r = row();
        r.addView(thumb(first, dp(54)), new LinearLayout.LayoutParams(dp(54), dp(54)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, dp(6), 0);
        tx.addView(tv(name, 15, TXT, true));
        TextView s = tv(subText, 11, SUB, false);
        s.setSingleLine(true);
        s.setEllipsize(android.text.TextUtils.TruncateAt.START);
        tx.addView(s);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(chev(), new LinearLayout.LayoutParams(dp(18), dp(24)));
        r.setOnClickListener(v -> { openFolder = key; render(); });
        r.setOnLongClickListener(v -> {
            new AlertDialog.Builder(this).setTitle(name).setItems(new String[]{"Open", "Share this folder"}, (d, w) -> { if (w == 0) { openFolder = key; render(); } else shareGroup(key); }).show();
            return true;
        });
        content.addView(r, rowLp());
    }

    private List<M> shownList() {
        List<M> shown = new ArrayList<>();
        for (M m : media) {
            if (openFolder != null && !openFolder.equals("*") && !flat(tab) && !openFolder.equals(m.folder)) continue;
            if (!query.isEmpty() && !m.name.toLowerCase(Locale.US).contains(query)) continue;
            shown.add(m);
        }
        return sorted(shown);
    }

    private void list() {
        final List<M> shown = shownList();
        long total = 0;
        for (M m : shown) total += m.size;
        sub.setText(shown.size() + " items · " + MainActivity.sizeText(total) + " · " + SORTS[sortKey] + (asc ? " ↑" : " ↓"));
        if (shown.isEmpty()) { empty("No matches."); return; }
        fill(shown, shown);
    }

    private int paintGen;

    /** Adds views in small batches: the first screen appears at once, the rest follows while the person already scrolls. */
    private void chunk(final int total, final java.util.function.IntFunction<View> make, final java.util.function.IntFunction<LinearLayout.LayoutParams> lp) { chunk(total, make, lp, null); }

    private void chunk(final int total, final java.util.function.IntFunction<View> make, final java.util.function.IntFunction<LinearLayout.LayoutParams> lp, final Runnable done) {
        final int mine = paintGen;
        final int[] at = {0};
        final Runnable[] step = new Runnable[1];
        step[0] = () -> {
            if (mine != paintGen || isDestroyed()) return;
            int end = Math.min(total, at[0] + (at[0] == 0 ? 18 : 40));
            for (; at[0] < end; at[0]++) content.addView(make.apply(at[0]), lp.apply(at[0]));
            if (at[0] < total) content.postDelayed(step[0], 16);
            else if (done != null) done.run();
        };
        step[0].run();
    }

    /** Draws the items as rows or as a 3-column grid. */
    private void fill(final List<M> items, final List<M> playlist) { fill(items, playlist, null); }

    private void fill(final List<M> items, final List<M> playlist, final Runnable done) {
        if (!grid) {
            chunk(Math.min(items.size(), 5000), n -> fileRow(items.get(n), playlist), n -> rowLp(), done);
            return;
        }
        final int cols = 3, gap = dp(6);
        final int cell = (getResources().getDisplayMetrics().widthPixels - dp(24) - gap * (cols - 1)) / cols;
        final int total = Math.min(items.size(), 5000);
        chunk((total + cols - 1) / cols, rw -> {
            LinearLayout r = new LinearLayout(this);
            for (int c = 0; c < cols; c++) {
                int n = rw * cols + c;
                if (n >= total) break;
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(cell, cell);
                if (c != cols - 1) cp.rightMargin = gap;
                r.addView(gridCell(items.get(n), playlist, cell), cp);
            }
            return r;
        }, rw -> {
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
            rp.bottomMargin = gap;
            return rp;
        }, done);
    }

    // ---------------------------------------------------------------- folders tab

    private void folders() {
        if (!allFiles() && Build.VERSION.SDK_INT >= 30) {
            permissionCard("To browse every folder of your phone, including hidden files and folders, Android needs \"All files access\" for this app.", "Allow all files access", v -> askAllFiles());
            return;
        }
        if (!hasMedia()) { permissionCard("Allow storage access to browse folders.", "Allow access", v -> askMedia()); return; }
        LinearLayout tb = new LinearLayout(this);
        tb.setGravity(Gravity.CENTER_VERTICAL);
        HorizontalScrollView crumbs = new HorizontalScrollView(this);
        crumbs.setHorizontalScrollBarEnabled(false);
        LinearLayout cl = new LinearLayout(this);
        cl.setGravity(Gravity.CENTER_VERTICAL);
        addCrumb(cl, "Storage", null, dir == null);
        if (dir != null) {
            File root = Environment.getExternalStorageDirectory();
            boolean inRoot = dir.getAbsolutePath().startsWith(root.getAbsolutePath());
            ArrayList<File> chain = new ArrayList<>();
            for (File f = dir; f != null; f = f.getParentFile()) {
                if (inRoot && f.equals(root)) break;
                chain.add(0, f);
            }
            if (inRoot) addCrumb(cl, "Internal storage", root, chain.isEmpty());
            for (int k = 0; k < chain.size(); k++) addCrumb(cl, chain.get(k).getName().isEmpty() ? "/" : chain.get(k).getName(), chain.get(k), k == chain.size() - 1);
        }
        crumbs.addView(cl);
        tb.addView(crumbs, new LinearLayout.LayoutParams(0, -2, 1));
        crumbs.post(() -> crumbs.fullScroll(View.FOCUS_RIGHT));
        TextView hid = tv(hidden ? "Hidden: ON" : "Hidden: OFF", 12, hidden ? Color.WHITE : TXT, true);
        hid.setPadding(dp(12), dp(6), dp(12), dp(6));
        hid.setBackground(rect(hidden ? PRIMARY : CARD, 16, hidden ? PRIMARY : LINE));
        hid.setOnClickListener(v -> { hidden = !hidden; render(); });
        tb.addView(hid);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-1, -2);
        tp.bottomMargin = dp(8);
        content.addView(tb, tp);
        sub.setText(hidden ? "Showing hidden files" : "Hidden files are not shown");

        if (dir == null) {
            content.addView(storageCard(Environment.getExternalStorageDirectory()), rowLp());
            File[] roots = new File("/storage").listFiles();
            addDirRow(Environment.getExternalStorageDirectory(), "Internal storage");
            if (roots != null) for (File r : roots) {
                String n = r.getName();
                if (n.equals("emulated") || n.equals("self") || !r.isDirectory() || !r.canRead()) continue;
                addDirRow(r, "SD card / USB · " + n);
            }
            // quick folders
            String[][] q = {{"Download", Environment.DIRECTORY_DOWNLOADS}, {"DCIM", Environment.DIRECTORY_DCIM}, {"Movies", Environment.DIRECTORY_MOVIES}, {"Pictures", Environment.DIRECTORY_PICTURES}, {"Music", Environment.DIRECTORY_MUSIC}, {"Documents", Environment.DIRECTORY_DOCUMENTS}};
            TextView qh = tv("Quick access", 12, SUB, true);
            qh.setPadding(dp(4), dp(10), 0, dp(4));
            content.addView(qh);
            for (String[] e : q) {
                File f = Environment.getExternalStoragePublicDirectory(e[1]);
                if (f != null && f.isDirectory()) addDirRow(f, e[0], false);
            }
            return;
        }
        final File d0 = dir;
        final int mine = paintGen;
        final TextView ld = tv("Loading…", 12, SUB, false);
        ld.setPadding(dp(4), dp(8), 0, 0);
        content.addView(ld);
        new Thread(() -> {
            File[] fs = d0.listFiles();
            final List<M> items = new ArrayList<>();
            if (fs != null) for (File f : fs) {
                if (!hidden && f.getName().startsWith(".")) continue;
                if (!query.isEmpty() && !f.getName().toLowerCase(Locale.US).contains(query)) continue;
                M m = new M();
                m.name = f.getName();
                m.file = f;
                m.path = f.getAbsolutePath();
                boolean isDir = f.isDirectory();
                if (isDir && query.isEmpty() && !hasAnyFile(f, 3)) continue; // folders with nothing inside stay hidden
                m.size = isDir ? 0 : f.length();
                m.date = f.lastModified();
                m.mime = mimeOf(f.getName());
                m.kind = isDir ? K_DIR : kindFor(f.getName(), m.mime);
                items.add(m);
            }
            final List<M> sortedItems = sorted(items);
            final boolean unreadable = fs == null;
            runOnUiThread(() -> {
                if (mine != paintGen || isDestroyed()) return;
                content.removeView(ld);
                if (unreadable) { empty("This folder can't be read."); return; }
                if (sortedItems.isEmpty()) { empty("This folder is empty."); return; }
                final List<M> dirs = new ArrayList<>(), files = new ArrayList<>();
                for (M m : sortedItems) (m.kind == K_DIR ? dirs : files).add(m);
                int nd = dirs.size();
                sub.setText(nd + " folders · " + files.size() + " files");
                fillDirs(dirs, sortedItems, () -> fill(files, sortedItems));
            });
        }).start();
    }

    /** True when the folder holds at least one file (looking a few levels down); unreadable folders count as non-empty so nothing real is hidden. */
    private boolean hasAnyFile(File d, int depth) {
        File[] fs = d.listFiles();
        if (fs == null) return true;
        for (File f : fs) {
            if (f.getName().equals(".nomedia")) continue;
            if (!f.isDirectory()) return true;
            if (depth > 0 && hasAnyFile(f, depth - 1)) return true;
        }
        return false;
    }

    private void addCrumb(LinearLayout cl, String label, final File to, boolean last) {
        TextView t = tv(label, 12, last ? Color.WHITE : TXT, true);
        t.setPadding(dp(10), dp(6), dp(10), dp(6));
        t.setBackground(rect(last ? PRIMARY : CARD, 16, last ? PRIMARY : LINE));
        t.setOnClickListener(v -> { dir = to; query = ""; render(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(6);
        cl.addView(t, lp);
    }

    /** Used / free space of the phone as a bar, like a file manager's home page. */
    private View storageCard(File root) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        c.setBackground(rect(CARD, 14, LINE));
        long total = root.getTotalSpace(), free = root.getFreeSpace(), used = Math.max(0, total - free);
        c.addView(tv("Internal storage", 14, TXT, true));
        android.widget.ProgressBar pb = new android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(1000);
        pb.setProgress(total > 0 ? (int) (used * 1000 / total) : 0);
        pb.setProgressTintList(android.content.res.ColorStateList.valueOf(used * 10 > total * 9 ? 0xFFEF4444 : PRIMARY));
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, dp(8));
        pp.topMargin = dp(8);
        c.addView(pb, pp);
        TextView t = tv(MainActivity.sizeText(used) + " used · " + MainActivity.sizeText(free) + " free · " + MainActivity.sizeText(total) + " total", 11, SUB, false);
        t.setPadding(0, dp(6), 0, 0);
        c.addView(t);
        return c;
    }

    /** A square-ish card for the grid view of folders: big picture on top, name and details below. */
    private View folderTile(View visual, String name, String subText, View.OnClickListener click, View.OnLongClickListener lc) {
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(dp(6), dp(6), dp(6), dp(8));
        t.setBackground(rect(CARD, 14, LINE));
        t.addView(visual, new LinearLayout.LayoutParams(-1, dp(92)));
        TextView n = tv(name, 13, TXT, true);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        n.setPadding(dp(4), dp(6), dp(4), 0);
        t.addView(n);
        TextView s2 = tv(subText, 11, SUB, false);
        s2.setSingleLine(true);
        s2.setPadding(dp(4), 0, dp(4), 0);
        t.addView(s2);
        t.setTag(s2);
        t.setOnClickListener(click);
        if (lc != null) t.setOnLongClickListener(lc);
        return t;
    }

    private void addTileRows(List<View> tiles) {
        LinearLayout r = null;
        for (int i = 0; i < tiles.size(); i++) {
            if (i % 2 == 0) {
                r = new LinearLayout(this);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
                rp.bottomMargin = dp(8);
                content.addView(r, rp);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i % 2 == 0) lp.rightMargin = dp(8);
            r.addView(tiles.get(i), lp);
        }
        if (tiles.size() % 2 == 1) r.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    }

    private View dirTile(final M m) {
        final String when = m.date > 0 ? DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(m.date)) : "";
        final boolean on = selMode && selected.containsKey(m.key());
        FrameLayout ib = new FrameLayout(this);
        ib.addView(icoBox(Ico.FOLDER, 0xFFF59E0B), new FrameLayout.LayoutParams(-1, -1));
        if (selMode) ib.addView(selBadge(on), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.START));
        final View t = folderTile(ib, m.name, when, v -> { if (selMode) toggle(m); else { dir = m.file; query = ""; render(); } }, v -> { startSelect(m); return true; });
        pool.execute(() -> {
            String[] ch = m.file.list();
            final String txt = (ch == null ? 0 : ch.length) + " items" + (when.isEmpty() ? "" : " · " + when);
            runOnUiThread(() -> ((TextView) t.getTag()).setText(txt));
        });
        if (on) t.setBackground(rect(Nav.dark(this) ? 0xFF1E3A8A : 0xFFDBEAFE, 14, PRIMARY));
        return t;
    }

    /** Folders as rows or as a 2-column grid, then the files below. */
    private void fillDirs(final List<M> dirs, final List<M> all, final Runnable done) {
        if (!grid) { chunk(dirs.size(), n -> dirRow(dirs.get(n), all), n -> rowLp(), done); return; }
        final int total = (dirs.size() + 1) / 2;
        chunk(total, rw -> {
            LinearLayout r = new LinearLayout(this);
            for (int c = 0; c < 2; c++) {
                int n = rw * 2 + c;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
                if (c == 0) lp.rightMargin = dp(8);
                r.addView(n < dirs.size() ? dirTile(dirs.get(n)) : new View(this), lp);
            }
            return r;
        }, rw -> { LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2); rp.bottomMargin = dp(8); return rp; }, done);
    }

    private View dirRow(final M m, final List<M> playlist) {
        LinearLayout r = row();
        boolean on = selMode && selected.containsKey(m.key());
        if (on) r.setBackground(rect(Nav.dark(this) ? 0xFF1E3A8A : 0xFFDBEAFE, 14, PRIMARY));
        FrameLayout ib = new FrameLayout(this);
        ib.addView(icoBox(Ico.FOLDER, 0xFFF59E0B), new FrameLayout.LayoutParams(-1, -1));
        if (selMode) ib.addView(selBadge(on), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.START));
        r.addView(ib, new LinearLayout.LayoutParams(dp(54), dp(54)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, dp(6), 0);
        tx.addView(tv(m.name, 15, TXT, true));
        final String when = m.date > 0 ? DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(m.date)) : "";
        final TextView info = tv(when, 11, SUB, false);
        tx.addView(info);
        pool.execute(() -> {
            String[] ch = m.file.list();
            final String txt = (ch == null ? 0 : ch.length) + " items" + (when.isEmpty() ? "" : " · " + when);
            runOnUiThread(() -> info.setText(txt));
        });
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(chev(), new LinearLayout.LayoutParams(dp(18), dp(24)));
        r.setOnClickListener(v -> { if (selMode) toggle(m); else { dir = m.file; query = ""; render(); } });
        r.setOnLongClickListener(v -> { startSelect(m); return true; });
        return r;
    }

    private void addDirRow(final File f, String label) { addDirRow(f, label, true); }

    private void addDirRow(final File f, String label, boolean space) {
        LinearLayout r = row();
        r.addView(icoBox(Ico.FOLDER, 0xFF3B82F6), new LinearLayout.LayoutParams(dp(54), dp(54)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, dp(6), 0);
        tx.addView(tv(label, 15, TXT, true));
        tx.addView(tv(space ? MainActivity.sizeText(f.getFreeSpace()) + " free of " + MainActivity.sizeText(f.getTotalSpace()) : f.getAbsolutePath(), 11, SUB, false));
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(chev(), new LinearLayout.LayoutParams(dp(18), dp(24)));
        r.setOnClickListener(v -> { dir = f; render(); });
        content.addView(r, rowLp());
    }

    // ---------------------------------------------------------------- recycle bin

    private TextView binPill(String text, int fill, int textColor, View.OnClickListener l) {
        TextView t = tv(text, 13, textColor, true);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(14), dp(9), dp(14), dp(9));
        t.setBackground(rect(fill, 20, fill));
        t.setOnClickListener(l);
        return t;
    }

    private void binList() {
        if (media.isEmpty()) { sub.setText("Deleted files stay here for 30 days"); empty("The recycle bin is empty."); return; }
        long total = 0, soon = Long.MAX_VALUE;
        for (M m : media) { total += m.size; if (m.expires > 0) soon = Math.min(soon, m.expires); }
        sub.setText(media.size() + " items · " + MainActivity.sizeText(total));
        // summary card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(rect(CARD, 16, LINE));
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Ico bi = new Ico(this, Ico.BIN);
        bi.color(0xFFF87171);
        top.addView(bi, new LinearLayout.LayoutParams(dp(34), dp(34)));
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.setPadding(dp(12), 0, 0, 0);
        tt.addView(tv(media.size() + (media.size() == 1 ? " item" : " items") + " · " + MainActivity.sizeText(total), 16, TXT, true));
        long left = soon == Long.MAX_VALUE ? -1 : Math.max(0, (soon - System.currentTimeMillis()) / 86400000L);
        tt.addView(tv(left >= 0 ? "Kept for 30 days · the oldest goes in " + left + (left == 1 ? " day" : " days") : "Kept for 30 days", 12, SUB, false));
        top.addView(tt, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(top);
        LinearLayout btns = new LinearLayout(this);
        btns.setPadding(0, dp(12), 0, 0);
        TextView rest = binPill("Restore all", PRIMARY, Color.WHITE, v -> binRestore(new ArrayList<>(media)));
        TextView empt = binPill("Empty bin", Nav.dark(this) ? 0xFF3B1D1D : 0xFFFEE2E2, 0xFFEF4444, v -> emptyBin());
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, -2, 1);
        bl.rightMargin = dp(8);
        btns.addView(rest, bl);
        btns.addView(empt, new LinearLayout.LayoutParams(0, -2, 1));
        card.addView(btns);
        content.addView(card, rowLp());
        if (!allFiles()) {
            TextView n = tv("Items deleted without \"All files access\" are kept by Android itself.", 11, SUB, false);
            n.setPadding(dp(4), dp(6), 0, dp(6));
            content.addView(n);
        }
        final List<M> l = sorted(media);
        chunk(Math.min(l.size(), 3000), n -> binRow(l.get(n), l), n -> rowLp());
    }

    /** One deleted item: picture, name, size, days left, and its own Restore / Delete forever buttons. */
    private View binRow(final M m, final List<M> all) {
        boolean on = selected.containsKey(m.key());
        LinearLayout r = row();
        if (on) r.setBackground(rect(Nav.dark(this) ? 0xFF1E3A8A : 0xFFDBEAFE, 14, PRIMARY));
        FrameLayout tf = new FrameLayout(this);
        tf.addView(thumb(m, dp(54)), new FrameLayout.LayoutParams(-1, -1));
        if (selMode) tf.addView(selBadge(on), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.START));
        r.addView(tf, new LinearLayout.LayoutParams(dp(54), dp(54)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, dp(6), 0);
        TextView n = tv(m.name, 14, TXT, true);
        n.setMaxLines(2);
        n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        tx.addView(n);
        long days = m.expires > 0 ? Math.max(0, (m.expires - System.currentTimeMillis()) / 86400000L) : -1;
        TextView meta = tv(MainActivity.sizeText(m.size) + (days >= 0 ? " · " + days + (days == 1 ? " day left" : " days left") : ""), 11, days >= 0 && days <= 3 ? 0xFFEF4444 : SUB, false);
        tx.addView(meta);
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        if (!selMode) {
            Ico rs = new Ico(this, Ico.RESTORE);
            rs.color(PRIMARY);
            rs.setOnClickListener(v -> { List<M> one = new ArrayList<>(); one.add(m); binRestore(one); });
            rs.setPadding(dp(8), dp(8), dp(8), dp(8));
            rs.setBackground(rect(Nav.dark(this) ? 0xFF1E3A8A : 0xFFDBEAFE, 20, 0));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(dp(40), dp(40));
            rlp.rightMargin = dp(8);
            r.addView(rs, rlp);
            Ico del = new Ico(this, Ico.TRASH);
            del.color(0xFFEF4444);
            del.setOnClickListener(v -> { List<M> one = new ArrayList<>(); one.add(m); binPurge(one); });
            del.setPadding(dp(8), dp(8), dp(8), dp(8));
            del.setBackground(rect(Nav.dark(this) ? 0xFF3B1D1D : 0xFFFEE2E2, 20, 0));
            r.addView(del, new LinearLayout.LayoutParams(dp(40), dp(40)));
        }
        r.setOnClickListener(v -> { if (selMode) toggle(m); else actions(m, all); });
        r.setOnLongClickListener(v -> { if (!selMode) startSelect(m); return true; });
        return r;
    }

    private void binRestore(final List<M> items) {
        if (items.isEmpty()) return;
        List<Uri> sys = new ArrayList<>();
        int ok = 0;
        for (M m : items) {
            if (m.bin != null) { if (Bin.restore(this, m.bin)) ok++; }
            else if (m.sysTrash && m.uri != null) sys.add(m.uri);
        }
        if (!sys.isEmpty() && Build.VERSION.SDK_INT >= 30) {
            try { startIntentSenderForResult(MediaStore.createTrashRequest(getContentResolver(), sys, false).getIntentSender(), 92, null, 0, 0, 0); } catch (Exception e) { toast("Could not restore"); }
        }
        if (ok > 0) toast(ok + " restored");
        endSelect();
        reload();
    }

    private void binPurge(final List<M> items) {
        if (items.isEmpty()) return;
        new AlertDialog.Builder(this).setTitle("Delete " + items.size() + " item" + (items.size() > 1 ? "s" : "") + " forever?").setMessage("This cannot be undone.")
                .setPositiveButton("Delete forever", (d, w) -> {
                    List<Uri> sys = new ArrayList<>();
                    for (M m : items) {
                        if (m.bin != null) Bin.purge(m.bin);
                        else if (m.sysTrash && m.uri != null) sys.add(m.uri);
                    }
                    if (!sys.isEmpty() && Build.VERSION.SDK_INT >= 30) {
                        try { startIntentSenderForResult(MediaStore.createDeleteRequest(getContentResolver(), sys).getIntentSender(), 93, null, 0, 0, 0); } catch (Exception e) { toast("Could not delete"); }
                    }
                    endSelect();
                    reload();
                }).setNegativeButton("Cancel", null).show();
    }

    private void emptyBin() {
        if (media.isEmpty()) { toast("The recycle bin is already empty"); return; }
        binPurge(new ArrayList<>(media));
    }

    // ---------------------------------------------------------------- selection, delete, share

    private void startSelect(M m) {
        selMode = true;
        selected.put(m.key(), m);
        drawHead();
        render();
    }

    private void endSelect() {
        selMode = false;
        selected.clear();
        drawHead();
        if (content != null) render();
    }

    private void toggle(M m) {
        String k = m.key();
        if (selected.containsKey(k)) selected.remove(k); else selected.put(k, m);
        if (selected.isEmpty()) { endSelect(); return; }
        render();
        selTitle();
    }

    private void selTitle() {
        long t = 0;
        for (M x : selected.values()) t += x.size;
        title.setText(selected.size() + " selected");
        if (sub != null) sub.setText(MainActivity.sizeText(t) + " selected");
    }

    private void selectAll() {
        List<M> src;
        if (binMode) src = media;
        else if (tab == FOLDERS) {
            src = new ArrayList<>();
            File[] fs = dir == null ? null : dir.listFiles();
            if (fs != null) for (File f : fs) {
                if (!hidden && f.getName().startsWith(".")) continue;
                M m = new M();
                m.name = f.getName(); m.file = f; m.path = f.getAbsolutePath(); m.size = f.length(); m.date = f.lastModified();
                m.mime = mimeOf(f.getName()); m.kind = f.isDirectory() ? K_DIR : kindFor(f.getName(), m.mime);
                src.add(m);
            }
        } else src = shownList();
        boolean all = selected.size() >= src.size();
        selected.clear();
        if (!all) for (M m : src) selected.put(m.key(), m);
        if (selected.isEmpty()) { endSelect(); return; }
        render();
        selTitle();
    }

    private void collectFiles(File d, List<File> out, int depth) {
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) { if (depth > 0) collectFiles(f, out, depth - 1); } else out.add(f);
            if (out.size() >= 200) return;
        }
    }

    private Uri fileUri(File f) {
        M t = new M();
        t.name = f.getName(); t.file = f; t.path = f.getAbsolutePath(); t.size = f.length();
        t.mime = mimeOf(f.getName()); t.kind = kindFor(f.getName(), t.mime);
        Uri u = contentUri(t);
        return u != null ? u : providerUri(f);
    }

    /** Any file the app can read can be shared through the app's own file provider. */
    private Uri providerUri(File f) {
        try { return androidx.core.content.FileProvider.getUriForFile(this, getPackageName() + ".files", f); } catch (Exception e) { return null; }
    }

    /** Shares every file of one folder shown in the Videos / Images / Audio folder list. */
    private void shareGroup(String key) {
        List<M> in = new ArrayList<>();
        for (M m : media) if ("*".equals(key) || key.equals(m.folder)) in.add(m);
        if (in.size() > 200) in = in.subList(0, 200);
        shareMany(in);
    }

    private void shareMany(List<M> items) {
        ArrayList<Uri> us = new ArrayList<>();
        for (M m : items) {
            if (m.kind == K_DIR && m.file != null) {
                List<File> fl = new ArrayList<>();
                collectFiles(m.file, fl, 3);
                for (File f : fl) { Uri u = fileUri(f); if (u != null) us.add(u); if (us.size() >= 200) break; }
            } else if (m.kind != K_DIR) { Uri u = contentUri(m); if (u == null && m.file != null) u = providerUri(m.file); if (u != null) us.add(u); }
        }
        if (us.isEmpty()) { toast("Nothing here can be shared"); return; }
        Intent i = new Intent(us.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE).setType("*/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (us.size() == 1) i.putExtra(Intent.EXTRA_STREAM, us.get(0)); else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, us);
        startActivity(Intent.createChooser(i, "Share"));
    }

    private void deleteMany(final List<M> items) {
        if (items.isEmpty()) return;
        String what = items.size() == 1 ? items.get(0).name : items.size() + " items";
        new AlertDialog.Builder(this).setTitle("Move " + what + " to the recycle bin?").setMessage("You can restore " + (items.size() == 1 ? "it" : "them") + " within 30 days.")
                .setPositiveButton("Move", (d, w) -> {
                    int ok = 0;
                    pendingGone.clear();
                    hide(items);
                    List<Uri> sys = new ArrayList<>();
                    for (M m : items) {
                        File f = m.file != null ? m.file : (!m.path.isEmpty() ? new File(m.path) : null);
                        if (allFiles() && f != null && f.exists()) { if (Bin.trash(this, f)) ok++; continue; }
                        if (m.uri != null) sys.add(m.uri);
                    }
                    if (!sys.isEmpty()) {
                        if (Build.VERSION.SDK_INT >= 30) {
                            try { startIntentSenderForResult(MediaStore.createTrashRequest(getContentResolver(), sys, true).getIntentSender(), 94, null, 0, 0, 0); } catch (Exception e) { toast("Could not delete"); }
                        } else {
                            for (Uri u : sys) { try { getContentResolver().delete(u, null, null); ok++; } catch (Exception ignored) { } }
                        }
                    }
                    if (ok > 0) toast(ok + " moved to the recycle bin");
                    endSelect();
                    reload();
                }).setNegativeButton("Cancel", null).show();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent d) {
        super.onActivityResult(req, res, d);
        if (req >= 91 && req <= 94) {
            if (res != RESULT_OK) { for (String k : pendingGone) GONE.remove(k); }   // the person said no: the items come back
            pendingGone.clear();
            endSelect();
            reload();
        }
    }

    // ---------------------------------------------------------------- rows

    private View selBadge(boolean on) {
        FrameLayout f = new FrameLayout(this);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(on ? PRIMARY : 0x66000000);
        g.setStroke(dp(2), Color.WHITE);
        f.setBackground(g);
        if (on) f.addView(new Ico(this, Ico.CHECK), new FrameLayout.LayoutParams(-1, -1));
        return f;
    }

    private View fileRow(final M m, final List<M> playlist) {
        boolean on = selected.containsKey(m.key());
        LinearLayout r = row();
        if (on) r.setBackground(rect(Nav.dark(this) ? 0xFF1E3A8A : 0xFFDBEAFE, 14, PRIMARY));
        FrameLayout tf = new FrameLayout(this);
        tf.addView(thumb(m, dp(54)), new FrameLayout.LayoutParams(-1, -1));
        if (selMode) tf.addView(selBadge(on), new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.TOP | Gravity.START));
        r.addView(tf, new LinearLayout.LayoutParams(dp(54), dp(54)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(dp(12), 0, dp(6), 0);
        TextView n = tv(m.name, 14, TXT, true);
        n.setMaxLines(2);
        n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        tx.addView(n);
        StringBuilder s = new StringBuilder(MainActivity.sizeText(m.size));
        String ex = m.name.lastIndexOf('.') > 0 ? m.name.substring(m.name.lastIndexOf('.') + 1).toUpperCase(Locale.US) : "";
        if (!ex.isEmpty() && ex.length() <= 5) s.append(" · ").append(ex);
        if (m.dur > 0) s.append(" · ").append(clock(m.dur / 1000));
        if (binMode && m.expires > 0) s.append(" · ").append(Math.max(0, (m.expires - System.currentTimeMillis()) / 86400000L)).append(" days left");
        else if (m.date > 0) s.append(" · ").append(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(new Date(m.date)));
        tx.addView(tv(s.toString(), 11, SUB, false));
        r.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        if (!selMode) {
            Ico more = new Ico(this, Ico.MORE);
            more.color(SUB);
            more.setOnClickListener(v -> actions(m, playlist));
            r.addView(more, new LinearLayout.LayoutParams(dp(34), dp(44)));
        }
        r.setOnClickListener(v -> tap(m, playlist));
        r.setOnLongClickListener(v -> { if (!selMode) startSelect(m); return true; });
        return r;
    }

    private View gridCell(final M m, final List<M> playlist, int size) {
        boolean on = selected.containsKey(m.key());
        FrameLayout f = new FrameLayout(this);
        f.addView(thumb(m, size), new FrameLayout.LayoutParams(-1, -1));
        if (m.kind != K_IMAGE) {
            TextView n = tv(m.name, 10, Color.WHITE, true);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            n.setPadding(dp(6), dp(14), dp(6), dp(4));
            n.setBackground(new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xCC000000, 0x00000000}));
            f.addView(n, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        }
        if (m.dur > 0) {
            TextView d = tv(clock(m.dur / 1000), 10, Color.WHITE, true);
            d.setPadding(dp(5), dp(1), dp(5), dp(1));
            d.setBackground(rect(0x99000000, 8, 0));
            FrameLayout.LayoutParams dp1 = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.END);
            dp1.setMargins(0, dp(4), dp(4), 0);
            f.addView(d, dp1);
        }
        if (selMode) {
            FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.START);
            bp.setMargins(dp(5), dp(5), 0, 0);
            f.addView(selBadge(on), bp);
            if (on) f.setForeground(new android.graphics.drawable.ColorDrawable(0x552563EB));
        }
        f.setOnClickListener(v -> tap(m, playlist));
        f.setOnLongClickListener(v -> { if (!selMode) startSelect(m); return true; });
        return f;
    }

    private View thumb(final M m, int px) {
        if (m.kind == K_DIR) return icoBox(Ico.FOLDER, 0xFFF59E0B);
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(rect(FIELD, 10, 0));
        iv.setClipToOutline(true);
        final String key = m.key() + "@" + px;
        Bitmap c = cache.get(key);
        if (c != null) { iv.setImageBitmap(c); return iv; }
        final int side = Math.max(160, px);
        final boolean media = m.kind == K_VIDEO || m.kind == K_IMAGE;
        if (!media) iv.setImageBitmap(extTile(m, side));          // instant: file-type tile, replaced below when a real preview exists
        pool.execute(() -> {
            Bitmap bm = null;
            try {
                if (m.kind == K_VIDEO || m.kind == K_IMAGE) {
                    Size sz = new Size(side, side);
                    try {
                        if (m.file != null) bm = m.kind == K_VIDEO ? ThumbnailUtils.createVideoThumbnail(m.file, sz, null) : ThumbnailUtils.createImageThumbnail(m.file, sz, null);
                        else bm = getContentResolver().loadThumbnail(m.uri, sz, null);
                    } catch (Exception ignored) { }
                    if (bm == null && m.kind == K_VIDEO) bm = frameFallback(m, side);
                    if (bm == null && m.kind == K_VIDEO) bm = placeholder(m, side);
                } else if (m.kind == K_AUDIO) {
                    bm = audioArt(m, side);
                } else {
                    String n = m.name.toLowerCase(Locale.US);
                    if (n.endsWith(".apk")) bm = apkIcon(m, side);
                    else if (n.endsWith(".pdf")) bm = pdfPage(m, side);
                }
            } catch (Throwable ignored) { }
            if (bm != null) {
                cache.put(key, bm);
                final Bitmap fb = bm;
                runOnUiThread(() -> iv.setImageBitmap(fb));
            }
        });
        return iv;
    }

    private String pathOf(M m) { return m.file != null ? m.file.getAbsolutePath() : m.path; }

    private Bitmap apkIcon(M m, int side) {
        PackageManager pm = getPackageManager();
        String p = pathOf(m);
        if (p == null || p.isEmpty()) return null;
        android.content.pm.PackageInfo pi = pm.getPackageArchiveInfo(p, 0);
        if (pi == null || pi.applicationInfo == null) return null;
        pi.applicationInfo.sourceDir = p;
        pi.applicationInfo.publicSourceDir = p;
        android.graphics.drawable.Drawable dr = pi.applicationInfo.loadIcon(pm);
        Bitmap b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint bgp = new Paint(Paint.ANTI_ALIAS_FLAG);
        bgp.setColor(0xFFF1F5F9);
        cv.drawRect(0, 0, side, side, bgp);
        int pad = side / 8;
        dr.setBounds(pad, pad, side - pad, side - pad);
        dr.draw(cv);
        return b;
    }

    private Bitmap pdfPage(M m, int side) {
        android.os.ParcelFileDescriptor pfd = null;
        android.graphics.pdf.PdfRenderer r = null;
        try {
            pfd = m.file != null ? android.os.ParcelFileDescriptor.open(m.file, android.os.ParcelFileDescriptor.MODE_READ_ONLY) : getContentResolver().openFileDescriptor(m.uri, "r");
            if (pfd == null) return null;
            r = new android.graphics.pdf.PdfRenderer(pfd);
            if (r.getPageCount() < 1) return null;
            android.graphics.pdf.PdfRenderer.Page pg = r.openPage(0);
            Bitmap b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
            b.eraseColor(Color.WHITE);
            float s = side / (float) pg.getWidth();
            android.graphics.Matrix mx = new android.graphics.Matrix();
            mx.setScale(s, s);
            pg.render(b, null, mx, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            pg.close();
            return b;
        } catch (Throwable e) {
            return null;
        } finally {
            try { if (r != null) r.close(); } catch (Throwable ignored) { }
            try { if (pfd != null) pfd.close(); } catch (Throwable ignored) { }
        }
    }

    private Bitmap audioArt(M m, int side) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            if (m.file != null) r.setDataSource(m.file.getAbsolutePath()); else r.setDataSource(this, m.uri);
            byte[] pic = r.getEmbeddedPicture();
            if (pic == null) return null;
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
            o.inSampleSize = Math.max(1, Math.min(o.outWidth, o.outHeight) / side);
            o.inJustDecodeBounds = false;
            return android.graphics.BitmapFactory.decodeByteArray(pic, 0, pic.length, o);
        } catch (Throwable e) {
            return null;
        } finally {
            try { r.release(); } catch (Throwable ignored) { }
        }
    }

    /** File-type tile: coloured rounded square with a folded corner and the extension (PDF, DOC, ZIP, APK ...). */
    private Bitmap extTile(M m, int side) {
        String name = m.name == null ? "" : m.name;
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 && dot < name.length() - 1 ? name.substring(dot + 1).toUpperCase(Locale.US) : "FILE";
        if (ext.length() > 4) ext = ext.substring(0, 4);
        int col;
        switch (ext) {
            case "PDF": col = 0xFFEF4444; break;
            case "DOC": case "DOCX": case "RTF": case "ODT": col = 0xFF2563EB; break;
            case "XLS": case "XLSX": case "CSV": case "ODS": col = 0xFF16A34A; break;
            case "PPT": case "PPTX": case "ODP": col = 0xFFEA580C; break;
            case "ZIP": case "RAR": case "7Z": case "TAR": case "GZ": col = 0xFFD97706; break;
            case "APK": case "XAPK": case "APKS": col = 0xFF22C55E; break;
            case "TXT": case "LOG": case "MD": case "JSON": case "XML": col = 0xFF64748B; break;
            case "HTML": case "HTM": case "JS": case "CSS": col = 0xFF0EA5E9; break;
            case "EXE": case "MSI": case "DMG": case "ISO": col = 0xFF7C3AED; break;
            case "TTF": case "OTF": col = 0xFFDB2777; break;
            default:
                col = m.kind == K_AUDIO ? 0xFFA855F7 : 0xFF6366F1;
                if (m.kind == K_AUDIO && dot < 0) ext = "AUDIO";
        }
        Bitmap b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new android.graphics.LinearGradient(0, 0, side, side, col, darker(col), android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, side, side, p);
        p.setShader(null);
        float f = side * 0.26f;
        p.setColor(0x33FFFFFF);
        android.graphics.Path fold = new android.graphics.Path();
        fold.moveTo(side - f, 0); fold.lineTo(side, 0); fold.lineTo(side, f); fold.close();
        c.drawPath(fold, p);
        p.setColor(Color.WHITE);
        p.setTextAlign(Paint.Align.CENTER);
        p.setFakeBoldText(true);
        float ts = side * (ext.length() <= 3 ? 0.34f : 0.27f);
        p.setTextSize(ts);
        c.drawText(ext, side / 2f, side / 2f + ts * 0.36f, p);
        return b;
    }

    private static int darker(int c) {
        return Color.rgb((int) (Color.red(c) * 0.72f), (int) (Color.green(c) * 0.72f), (int) (Color.blue(c) * 0.72f));
    }

    private String detailsText(M m) {
        String path = !m.path.isEmpty() ? m.path : m.file != null ? m.file.getAbsolutePath() : m.folder;
        StringBuilder s = new StringBuilder();
        s.append("#File\nFile\t").append(m.name).append("\nLocation\t").append(path).append("\nSize\t").append(MainActivity.sizeText(m.size)).append(" (").append(String.format(Locale.US, "%,d", m.size)).append(" bytes)");
        if (m.date > 0) s.append("\nDate\t").append(new java.text.SimpleDateFormat("d MMMM yyyy 'at' h:mm a", Locale.getDefault()).format(new Date(m.date)));
        if (!m.mime.isEmpty()) s.append("\nType\t").append(m.mime);
        if (m.kind == K_VIDEO || m.kind == K_AUDIO || m.kind == K_IMAGE) s.append("\n#Media\nFormat\t").append(formatName(m));
        try {
            if (m.kind == K_VIDEO || m.kind == K_AUDIO) {
                android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                try {
                    if (m.file != null) r.setDataSource(m.file.getAbsolutePath()); else r.setDataSource(this, m.uri);
                    String w = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH), h = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT);
                    String du = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION), br = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE);
                    String fr = Build.VERSION.SDK_INT >= 23 ? r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE) : null;
                    if (w != null && h != null) s.append("\nResolution\t").append(w).append(" x ").append(h);
                    if (du != null) s.append("\nLength\t").append(clock(Long.parseLong(du) / 1000));
                    if (br != null) s.append("\nBitrate\t").append(Long.parseLong(br) / 1000).append(" kbps");
                    if (fr != null) s.append("\nFrame rate\t").append(fr).append(" fps");
                    String ar = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST), al = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM);
                    if (ar != null) s.append("\nArtist\t").append(ar);
                    if (al != null) s.append("\nAlbum\t").append(al);
                } finally { try { r.release(); } catch (Throwable ignored) { } }
            } else if (m.kind == K_IMAGE) {
                android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                o.inJustDecodeBounds = true;
                try (java.io.InputStream in = m.file != null ? new java.io.FileInputStream(m.file) : getContentResolver().openInputStream(m.uri)) {
                    android.graphics.BitmapFactory.decodeStream(in, null, o);
                }
                if (o.outWidth > 0) s.append("\nResolution\t").append(o.outWidth).append(" x ").append(o.outHeight).append("  (").append(String.format(Locale.US, "%.1f", o.outWidth * (double) o.outHeight / 1e6)).append(" MP)");
            } else if (m.name.toLowerCase(Locale.US).endsWith(".apk")) {
                android.content.pm.PackageInfo pi = getPackageManager().getPackageArchiveInfo(pathOf(m), 0);
                if (pi != null) s.append("\n#App\nPackage\t").append(pi.packageName).append("\nVersion\t").append(pi.versionName);
            }
        } catch (Throwable ignored) { }
        return s.toString();
    }

    private static String formatName(M m) {
        String n = m.name.toLowerCase(Locale.US);
        int i = n.lastIndexOf('.');
        String e = i >= 0 ? n.substring(i + 1) : "";
        switch (e) {
            case "mp4": case "m4v": return "MPEG-4";
            case "mkv": return "Matroska";
            case "webm": return "WebM";
            case "mov": return "QuickTime";
            case "3gp": return "3GPP";
            case "mp3": return "MP3";
            case "m4a": return "MPEG-4 audio";
            case "jpg": case "jpeg": return "JPEG";
            case "png": return "PNG";
            case "webp": return "WebP";
            case "gif": return "GIF";
            default: return e.isEmpty() ? m.mime : e.toUpperCase(Locale.US);
        }
    }

    /** Sectioned details card: File / Media blocks with label and value columns. */
    private void showDetails(M m) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(22), dp(6), dp(22), dp(0));
        for (String line : detailsText(m).split("\n")) {
            if (line.startsWith("#")) {
                TextView h = new TextView(this);
                h.setText(line.substring(1));
                h.setTextSize(17);
                h.setTextColor(TXT);
                h.setPadding(0, dp(14), 0, dp(4));
                box.addView(h);
                continue;
            }
            int k = line.indexOf('\t');
            if (k < 0) continue;
            LinearLayout r = new LinearLayout(this);
            r.setPadding(0, dp(6), 0, dp(6));
            TextView a = new TextView(this);
            a.setText(line.substring(0, k));
            a.setTextSize(14);
            a.setTextColor(SUB);
            TextView v = new TextView(this);
            v.setText(line.substring(k + 1));
            v.setTextSize(14);
            v.setTextColor(TXT);
            v.setTextIsSelectable(true);
            r.addView(a, new LinearLayout.LayoutParams(dp(92), -2));
            r.addView(v, new LinearLayout.LayoutParams(0, -2, 1));
            box.addView(r);
        }
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(box);
        new AlertDialog.Builder(this).setTitle(m.name).setView(sv).setPositiveButton("Okay", null).show();
    }

    /** Frame grab for files the media database could not make a thumbnail of (VP9 / AV1 / HEVC / odd containers). */
    private Bitmap frameFallback(M m, int side) {
        android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
        try {
            if (m.file != null) r.setDataSource(m.file.getAbsolutePath()); else r.setDataSource(this, m.uri);
            long dur = 0;
            try { dur = Long.parseLong(r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)); } catch (Exception ignored) { }
            long[] at = {Math.min(dur * 1000 / 5, 8_000_000L), 1_000_000L, 0};
            for (long t : at) {
                Bitmap b = Build.VERSION.SDK_INT >= 27
                        ? r.getScaledFrameAtTime(t, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC, side, side)
                        : r.getFrameAtTime(t, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                if (b != null) return b;
            }
        } catch (Exception ignored) {
        } finally {
            try { r.release(); } catch (Exception ignored) { }
        }
        return null;
    }

    /** Never leave a blank tile: dark gradient, play mark and the file type. */
    private Bitmap placeholder(M m, int side) {
        Bitmap b = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        pt.setShader(new android.graphics.LinearGradient(0, 0, side, side, 0xFF1E1B4B, 0xFF0EA5E9, android.graphics.Shader.TileMode.CLAMP));
        c.drawRect(0, 0, side, side, pt);
        pt.setShader(null);
        pt.setColor(0x33FFFFFF);
        c.drawCircle(side / 2f, side * 0.42f, side * 0.24f, pt);
        pt.setColor(Color.WHITE);
        android.graphics.Path tri = new android.graphics.Path();
        float cx = side / 2f + side * 0.02f, cy = side * 0.42f, r = side * 0.11f;
        tri.moveTo(cx - r * .7f, cy - r); tri.lineTo(cx + r * 1.1f, cy); tri.lineTo(cx - r * .7f, cy + r);
        tri.close();
        c.drawPath(tri, pt);
        String name = m.name == null ? "" : m.name;
        int dot = name.lastIndexOf('.');
        String ext = dot >= 0 ? name.substring(dot + 1).toUpperCase(Locale.US) : "VIDEO";
        pt.setTextAlign(Paint.Align.CENTER);
        pt.setTextSize(side * 0.12f);
        pt.setFakeBoldText(true);
        c.drawText(ext, side / 2f, side * 0.86f, pt);
        return b;
    }

    private View chev() {
        Ico c = new Ico(this, Ico.BACK).color(SUB);
        c.setRotation(180);
        return c;
    }

    private View icoBox(int kind, int color) {
        Ico t = new Ico(this, kind);
        t.color(color);
        t.setBackground(rect(FIELD, 10, LINE));
        return t;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(10), dp(8), dp(8), dp(8));
        r.setBackground(rect(CARD, 14, LINE));
        return r;
    }

    private LinearLayout.LayoutParams rowLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = dp(7);
        return p;
    }

    private void empty(String msg) {
        TextView e = tv(msg, 14, SUB, false);
        e.setGravity(Gravity.CENTER);
        e.setPadding(0, dp(60), 0, 0);
        content.addView(e);
    }

    private void permissionCard(String msg, String btn, View.OnClickListener l) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER_HORIZONTAL);
        c.setPadding(dp(20), dp(24), dp(20), dp(20));
        c.setBackground(rect(CARD, 16, LINE));
        TextView m = tv(msg, 14, TXT, false);
        m.setGravity(Gravity.CENTER);
        c.addView(m);
        TextView b = tv(btn, 14, Color.WHITE, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(rect(PRIMARY, 12, 0));
        b.setOnClickListener(l);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(46));
        bp.topMargin = dp(16);
        c.addView(b, bp);
        content.addView(c, new LinearLayout.LayoutParams(-1, -2));
    }

    // ---------------------------------------------------------------- open / actions

    private void tap(M m, List<M> playlist) {
        if (selMode) { toggle(m); return; }
        if (binMode) { actions(m, playlist); return; }
        open(m, playlist);
    }

    private static boolean visual(M m) { return m.kind == K_VIDEO || m.kind == K_IMAGE; }

    private void open(M m, List<M> playlist) {
        if (m.kind == K_DIR) { dir = m.file; render(); return; }
        Uri u = m.uri != null ? m.uri : Uri.fromFile(m.file);
        String mime = m.mime.isEmpty() ? (m.kind == K_VIDEO ? "video/*" : m.kind == K_AUDIO ? "audio/*" : m.kind == K_IMAGE ? "image/*" : "") : m.mime;
        if (m.kind == K_VIDEO || m.kind == K_AUDIO || m.kind == K_IMAGE || mime.startsWith("text/")) {
            Intent i = new Intent(this, PreviewActivity.class).putExtra("uri", u.toString()).putExtra("mime", mime).putExtra("title", m.name);
            if (m.kind != K_OTHER) {
                ArrayList<String> us = new ArrayList<>(), ns = new ArrayList<>(), ms = new ArrayList<>();
                int idx = 0;
                for (M g : playlist) {
                    boolean same = m.kind == K_AUDIO ? g.kind == K_AUDIO : visual(g) && visual(m);
                    if (!same) continue;
                    if (g == m) idx = us.size();
                    us.add((g.uri != null ? g.uri : Uri.fromFile(g.file)).toString());
                    ns.add(g.name);
                    ms.add(g.mime.isEmpty() ? (g.kind == K_VIDEO ? "video/*" : g.kind == K_AUDIO ? "audio/*" : "image/*") : g.mime);
                    if (us.size() >= 400) break;
                }
                if (us.size() > 1) i.putStringArrayListExtra("pl_uris", us).putStringArrayListExtra("pl_names", ns).putStringArrayListExtra("pl_mimes", ms).putExtra("pl_index", idx);
            }
            startActivity(i);
        } else {
            openWith(m);
        }
    }

    private Uri contentUri(M m) {
        if (m.uri != null) return m.uri;
        if (m.file == null) return null;
        try (Cursor c = getContentResolver().query(MediaStore.Files.getContentUri("external"), new String[]{"_id"}, "_data=?", new String[]{m.file.getAbsolutePath()}, null)) {
            if (c != null && c.moveToFirst()) return ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), c.getLong(0));
        } catch (Exception ignored) { }
        return null;
    }

    private void openWith(M m) {
        Uri u = contentUri(m);
        if (u == null) { toast("Android can't hand this file to another app from here"); return; }
        try {
            startActivity(Intent.createChooser(new Intent(Intent.ACTION_VIEW).setDataAndType(u, m.mime.isEmpty() ? "*/*" : m.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), "Open with"));
        } catch (Exception e) { toast("No app can open this file"); }
    }

    private void actions(final M m, final List<M> playlist) {
        final List<String> names = new ArrayList<>();
        if (binMode) { names.add("Restore"); names.add("Delete forever"); names.add("Details"); }
        else if (m.kind == K_DIR) { names.add("Open"); names.add("Share folder"); names.add("Select"); names.add("Details"); names.add("Move to recycle bin"); }
        else { names.add("Open"); names.add("Open with…"); names.add("Share"); names.add("Select"); names.add("Details"); names.add("Move to recycle bin"); }
        new AlertDialog.Builder(this).setTitle(m.name).setItems(names.toArray(new String[0]), (d, w) -> {
            String a = names.get(w);
            List<M> one = new ArrayList<>();
            one.add(m);
            if (a.equals("Open")) open(m, playlist);
            else if (a.startsWith("Open with")) openWith(m);
            else if (a.equals("Share") || a.equals("Share folder")) shareMany(one);
            else if (a.equals("Select")) startSelect(m);
            else if (a.equals("Restore")) binRestore(one);
            else if (a.equals("Delete forever")) binPurge(one);
            else if (a.equals("Details")) {
                showDetails(m);
            } else deleteMany(one);
        }).show();
    }

    @Override
    public void onBackPressed() {
        if (selMode) { endSelect(); return; }
        if (binMode) { binMode = false; drawHead(); reload(); return; }
        if (tab == FOLDERS) {
            if (dir != null) {
                File p = dir.getParentFile();
                File internal = Environment.getExternalStorageDirectory();
                dir = dir.equals(internal) || p == null || p.getAbsolutePath().equals("/storage") ? null : p;
                render();
                return;
            }
        } else if (openFolder != null && !flat(tab)) {
            openFolder = null;
            render();
            return;
        } else if (tab != HOME) {
            tab = HOME; openFolder = null; query = ""; drawChips(); drawHead(); reload();
            return;
        }
        sTab = -1; sOpen = null; sDir = null;
        Nav.go(this, Nav.FILES, Nav.HOME);
    }

    // ---------------------------------------------------------------- helpers

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private static String lastPart(String p) {
        String s = p.replaceAll("/+$", "");
        int i = s.lastIndexOf('/');
        return i >= 0 ? s.substring(i + 1) : s;
    }

    private static String mimeOf(String name) {
        int d = name.lastIndexOf('.');
        if (d < 0) return "";
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substring(d + 1).toLowerCase(Locale.US));
        return m == null ? "" : m;
    }

    private static int kindFor(String name, String mime) {
        String n = name.toLowerCase(Locale.US);
        if (mime.startsWith("video/") || n.matches(".*\\.(mp4|mkv|webm|mov|avi|3gp|m4v|ts|flv|wmv|mpg|mpeg)$")) return K_VIDEO;
        if (mime.startsWith("audio/") || n.matches(".*\\.(mp3|m4a|aac|ogg|opus|wav|flac|amr|wma)$")) return K_AUDIO;
        if (mime.startsWith("image/") || n.matches(".*\\.(jpg|jpeg|png|gif|webp|bmp|heic|heif)$")) return K_IMAGE;
        return K_OTHER;
    }

    private static String clock(long s) {
        long h = s / 3600, m = (s % 3600) / 60, x = s % 60;
        return h > 0 ? String.format(Locale.US, "%d:%02d:%02d", h, m, x) : String.format(Locale.US, "%d:%02d", m, x);
    }

    private TextView tv(String s, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(s);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private GradientDrawable rect(int fill, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(1, stroke);
        return g;
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
