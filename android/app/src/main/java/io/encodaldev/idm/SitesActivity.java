package io.encodaldev.idm;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** All the sites the app can read video from: tap one to open it in the built-in browser, then grab. */
public class SitesActivity extends Activity {
    static final class Site {
        final String name, url, glyph;
        final int color;
        int grp;
        Site(String n, String u, int c, String g) { name = n; url = u; color = c; glyph = g; }
    }

    static final String[] GROUPS = {"Favorite", "Entertainment", "More sites", "My sites"};
    private static final int[] PALETTE = {0xFF2563EB, 0xFF10B981, 0xFFF59E0B, 0xFF8B5CF6, 0xFFEF4444, 0xFF0EA5E9, 0xFFEC4899, 0xFF14B8A6};

    /** The saved list of sites (built-in ones on first run). Every site can be edited or deleted. */
    static synchronized java.util.List<Site> all(Context c) {
        java.util.List<Site> l = new java.util.ArrayList<>();
        String js = Prefs.getStr(c, "sites_json", "");
        if (!js.isEmpty()) {
            try {
                org.json.JSONArray a = new org.json.JSONArray(js);
                for (int i = 0; i < a.length(); i++) {
                    org.json.JSONObject o = a.getJSONObject(i);
                    Site st = new Site(o.getString("n"), o.getString("u"), o.optInt("c", PALETTE[0]), o.optString("g", "•"));
                    st.grp = o.optInt("p", 3);
                    l.add(st);
                }
                return l;
            } catch (Exception ignored) { l.clear(); }
        }
        return defaults();
    }

    static java.util.List<Site> defaults() {
        java.util.List<Site> l = new java.util.ArrayList<>();
        Site[][] g = {FAVORITE, ENTERTAINMENT, MORE};
        for (int i = 0; i < g.length; i++) for (Site st : g[i]) { Site n = new Site(st.name, st.url, st.color, st.glyph); n.grp = i; l.add(n); }
        return l;
    }

    static synchronized void save(Context c, java.util.List<Site> l) {
        try {
            org.json.JSONArray a = new org.json.JSONArray();
            for (Site st : l) a.put(new org.json.JSONObject().put("n", st.name).put("u", st.url).put("c", st.color).put("g", st.glyph).put("p", st.grp));
            Prefs.putStr(c, "sites_json", a.toString());
        } catch (Exception ignored) { }
    }

    /** The sites shown in the strip on the home screen: the favourites, or the first few when none are left. */
    static java.util.List<Site> strip(Context c) {
        java.util.List<Site> all = all(c), out = new java.util.ArrayList<>();
        for (Site st : all) if (st.grp == 0) out.add(st);
        if (out.isEmpty()) for (Site st : all) { out.add(st); if (out.size() >= 8) break; }
        return out;
    }

    static String fixUrl(String u) {
        u = u == null ? "" : u.trim();
        if (u.isEmpty()) return "";
        if (!u.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) u = "https://" + u;
        return u;
    }

    static final Site[] FAVORITE = {
        new Site("YouTube", "https://m.youtube.com/", 0xFFEF4444, "▶"),
        new Site("Facebook", "https://m.facebook.com/", 0xFF1877F2, "f"),
        new Site("Instagram", "https://www.instagram.com/", 0xFFD6249F, "◎"),
        new Site("Google", "https://www.google.com/", 0xFF4285F4, "G"),
        new Site("TikTok", "https://www.tiktok.com/", 0xFF111111, "♪"),
        new Site("Vimeo", "https://vimeo.com/", 0xFF1AB7EA, "V"),
        new Site("Pinterest", "https://www.pinterest.com/", 0xFFE60023, "P"),
        new Site("Dailymotion", "https://www.dailymotion.com/", 0xFF0066DC, "d"),
    };
    static final Site[] ENTERTAINMENT = {
        new Site("TED", "https://www.ted.com/", 0xFFE62B1E, "TED"),
        new Site("Snapchat", "https://www.snapchat.com/", 0xFFFFD400, "◌"),
        new Site("Snack Video", "https://www.snackvideo.com/", 0xFFFFA000, "▶"),
        new Site("Threads", "https://www.threads.net/", 0xFF111111, "@"),
        new Site("X", "https://x.com/", 0xFF000000, "X"),
        new Site("Reddit", "https://www.reddit.com/", 0xFFFF4500, "r"),
        new Site("Twitch", "https://www.twitch.tv/", 0xFF9146FF, "T"),
        new Site("SoundCloud", "https://soundcloud.com/", 0xFFFF5500, "☁"),
    };
    static final Site[] MORE = {
        new Site("Bilibili", "https://www.bilibili.com/", 0xFF00A1D6, "B"),
        new Site("Likee", "https://likee.video/", 0xFF7C3AED, "L"),
        new Site("Bandcamp", "https://bandcamp.com/", 0xFF1DA0C3, "b"),
        new Site("Rumble", "https://rumble.com/", 0xFF85C742, "R"),
        new Site("Odysee", "https://odysee.com/", 0xFFEF1970, "O"),
        new Site("Streamable", "https://streamable.com/", 0xFF0F90FA, "S"),
        new Site("Tumblr", "https://www.tumblr.com/", 0xFF001935, "t"),
        new Site("LinkedIn", "https://www.linkedin.com/", 0xFF0A66C2, "in"),
    };

    static void open(Activity a, Site s) {
        if (YtHandoff.isYoutube(s.url) && YtHandoff.open(a, null)) return;
        if (YtHandoff.isYoutube(s.url)) { a.startActivity(new Intent(a, YouTubeActivity.class)); return; }
        a.startActivity(new Intent(a, BrowserActivity.class).putExtra("url", s.url));
    }

    private static final java.util.concurrent.ExecutorService POOL = java.util.concurrent.Executors.newFixedThreadPool(4);
    private static final java.util.Map<String, android.graphics.Bitmap> LOGOS = new java.util.concurrent.ConcurrentHashMap<>();

    interface Got { void on(android.graphics.Bitmap b); }

    /** The site's own logo (its icon), fetched once and kept on the phone; the coloured mark shows until it arrives. */
    static void loadLogo(final Activity a, final Site s, final Got got) {
        final String host = android.net.Uri.parse(s.url).getHost();
        if (host == null) return;
        android.graphics.Bitmap c = LOGOS.get(host);
        if (c != null) { got.on(c); return; }
        POOL.execute(() -> {
            try {
                final android.graphics.Bitmap bm = logoBitmap(a, host);
                if (bm == null) return;
                LOGOS.put(host, bm);
                a.runOnUiThread(() -> got.on(bm));
            } catch (Exception ignored) { }
        });
    }

    /** The saved logo of a site (kept in the app's own storage so it also shows offline); fetched when missing and the phone is online. */
    static android.graphics.Bitmap logoBitmap(Context a, String host) {
        try {
            java.io.File dir = new java.io.File(a.getFilesDir(), "sites");
            dir.mkdirs();
            java.io.File f = new java.io.File(dir, host + ".png");
            if (!f.exists() || f.length() < 300) {
                java.io.File old = new java.io.File(new java.io.File(a.getCacheDir(), "sites"), host + ".png");
                if (old.exists() && old.length() > 300) { java.io.FileInputStream in = new java.io.FileInputStream(old); java.io.FileOutputStream out = new java.io.FileOutputStream(f); byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) out.write(b, 0, n); in.close(); out.close(); }
            }
            if (!f.exists() || f.length() < 300) {
                String[] urls = {"https://www.google.com/s2/favicons?domain=" + host + "&sz=128", "https://icons.duckduckgo.com/ip3/" + host + ".ico"};
                for (String u : urls) {
                    java.net.URLConnection cn = new java.net.URL(u).openConnection();
                    cn.setConnectTimeout(6000); cn.setReadTimeout(8000);
                    try (java.io.InputStream in = cn.getInputStream(); java.io.FileOutputStream out = new java.io.FileOutputStream(f)) {
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    } catch (Exception e) { f.delete(); continue; }
                    if (f.length() > 300) break;
                }
            }
            android.graphics.Bitmap bm = android.graphics.BitmapFactory.decodeFile(f.getPath());
            if (bm == null || bm.getWidth() < 32) { f.delete(); return null; }
            return bm;
        } catch (Exception e) { return null; }
    }

    private static boolean warmed;

    /** While the phone is online, saves the logo of every site once, so the real logos are there when it is offline. */
    static synchronized void warmLogos(final Context ctx) {
        if (warmed) return;
        warmed = true;
        final Context c = ctx.getApplicationContext();
        POOL.execute(() -> {
            try {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
                android.net.Network n = cm.getActiveNetwork();
                android.net.NetworkCapabilities nc = n == null ? null : cm.getNetworkCapabilities(n);
                if (nc == null || !nc.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET)) { warmed = false; return; }
                for (Site st : all(c)) {
                    String host = android.net.Uri.parse(st.url).getHost();
                    if (host != null && !LOGOS.containsKey(host)) { android.graphics.Bitmap b = logoBitmap(c, host); if (b != null) LOGOS.put(host, b); }
                }
            } catch (Throwable ignored) { }
        });
    }

    /** A site tile: coloured rounded square with a mark, the name below. */
    static View tile(final Activity a, final Site s, int sizeDp) { return tile(a, s, sizeDp, null, null); }

    /** In edit mode: tapping the tile edits it, the red mark deletes it. */
    static View tile(final Activity a, final Site s, int sizeDp, final Runnable onEdit, final Runnable onDelete) {
        float d = a.getResources().getDisplayMetrics().density;
        boolean dark = (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        final android.widget.FrameLayout ic = new android.widget.FrameLayout(a);
        final GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(sizeDp * 0.26f * d);
        g.setColor(s.color);
        ic.setBackground(g);
        final TextView gl = new TextView(a);
        gl.setText(s.glyph);
        gl.setGravity(Gravity.CENTER);
        gl.setTextColor(s.color == 0xFFFFD400 ? Color.BLACK : Color.WHITE);
        gl.setTextSize(s.glyph.length() > 2 ? 15 : 26);
        gl.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        ic.addView(gl, new android.widget.FrameLayout.LayoutParams(-1, -1));
        final android.widget.ImageView logo = new android.widget.ImageView(a);
        logo.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        int pad = (int) (sizeDp * 0.16f * d);
        logo.setPadding(pad, pad, pad, pad);
        logo.setVisibility(View.GONE);
        ic.addView(logo, new android.widget.FrameLayout.LayoutParams(-1, -1));
        loadLogo(a, s, bmp -> {
            logo.setImageBitmap(bmp);
            logo.setVisibility(View.VISIBLE);
            gl.setVisibility(View.GONE);
            g.setColor(dark ? 0xFFFFFFFF : 0xFFFFFFFF);
            g.setStroke((int) d, dark ? 0xFF22344A : 0xFFE2E8F0);
        });
        if (onDelete != null) {
            TextView x = new TextView(a);
            x.setText("✕");
            x.setTextColor(Color.WHITE);
            x.setTextSize(11);
            x.setGravity(Gravity.CENTER);
            x.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            GradientDrawable xb = new GradientDrawable();
            xb.setShape(GradientDrawable.OVAL);
            xb.setColor(0xFFEF4444);
            x.setBackground(xb);
            x.setOnClickListener(v -> onDelete.run());
            ic.addView(x, new android.widget.FrameLayout.LayoutParams((int) (22 * d), (int) (22 * d), Gravity.TOP | Gravity.END));
        }
        col.addView(ic, new LinearLayout.LayoutParams((int) (sizeDp * d), (int) (sizeDp * d)));
        TextView t = new TextView(a);
        t.setText(s.name);
        t.setTextSize(12);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(dark ? 0xFFB8C4D6 : 0xFF475569);
        t.setPadding(0, (int) (6 * d), 0, 0);
        col.addView(t);
        if (onEdit != null) col.setOnClickListener(v -> onEdit.run());
        else col.setOnClickListener(v -> open(a, s));
        return col;
    }

    private boolean dark, editing;
    private LinearLayout body;
    private float d;

    private void section(String title, java.util.List<Site> sites, boolean last) {
        TextView h = new TextView(this);
        h.setText(title);
        h.setTextSize(19);
        h.setTextColor(dark ? Color.WHITE : 0xFF0F172A);
        h.setPadding((int) (16 * d), (int) (22 * d), 0, (int) (6 * d));
        body.addView(h);
        LinearLayout line = null;
        for (int i = 0; i < sites.size(); i++) {
            final Site st = sites.get(i);
            if (i % 4 == 0) { line = new LinearLayout(this); line.setPadding((int) (8 * d), 0, (int) (8 * d), 0); body.addView(line); }
            View t = editing ? tile(this, st, 56, () -> editDialog(st), () -> confirmDelete(st)) : tile(this, st, 56);
            t.setOnLongClickListener(v -> { optionsDialog(st); return true; });
            line.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        if (line != null) for (int k = sites.size() % 4; k != 0 && k < 4; k++) line.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    }

    private void build() {
        body.removeAllViews();
        java.util.List<Site> all = all(this);
        for (int g = 0; g < GROUPS.length; g++) {
            java.util.List<Site> part = new java.util.ArrayList<>();
            for (Site st : all) if (st.grp == g) part.add(st);
            if (!part.isEmpty()) section(GROUPS[g], part, g == GROUPS.length - 1);
        }
        if (all.isEmpty()) {
            TextView e = new TextView(this);
            e.setText("No sites. Tap + to add one, or Reset to bring the built-in list back.");
            e.setGravity(Gravity.CENTER);
            e.setTextColor(dark ? 0xFF94A3B8 : 0xFF64748B);
            e.setPadding((int) (28 * d), (int) (40 * d), (int) (28 * d), 0);
            body.addView(e);
        }
        if (editing) {
            TextView rs = new TextView(this);
            rs.setText("Reset to the built-in list");
            rs.setTextColor(0xFFEF4444);
            rs.setTextSize(14);
            rs.setGravity(Gravity.CENTER);
            rs.setPadding(0, (int) (24 * d), 0, (int) (8 * d));
            rs.setOnClickListener(v -> new android.app.AlertDialog.Builder(this).setTitle("Reset sites?")
                    .setMessage("This brings back the built-in sites and removes the ones you added.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Reset", (x, w) -> { Prefs.putStr(this, "sites_json", ""); build(); }).show());
            body.addView(rs);
        }
        TextView note = new TextView(this);
        note.setText(editing ? "Tap a site to change it, or the red mark to delete it. You can also press and hold a site any time."
                : "Open a site, play a video or page, and the app finds the download for you. Press and hold a site to edit or delete it, or tap + to add your own.");
        note.setTextSize(13);
        note.setGravity(Gravity.CENTER);
        note.setTextColor(dark ? 0xFF94A3B8 : 0xFF64748B);
        note.setPadding((int) (28 * d), (int) (20 * d), (int) (28 * d), (int) (40 * d));
        body.addView(note);
    }

    private void optionsDialog(final Site st) {
        new android.app.AlertDialog.Builder(this).setTitle(st.name)
                .setItems(new String[]{"Open", "Edit", "Delete"}, (x, w) -> {
                    if (w == 0) open(this, st); else if (w == 1) editDialog(st); else confirmDelete(st);
                }).show();
    }

    private void confirmDelete(final Site st) {
        new android.app.AlertDialog.Builder(this).setTitle("Delete " + st.name + "?")
                .setMessage("It is removed from your list. You can add it again with +, or use Reset.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (x, w) -> {
                    java.util.List<Site> l = all(this);
                    for (int i = 0; i < l.size(); i++) if (l.get(i).url.equals(st.url) && l.get(i).name.equals(st.name)) { l.remove(i); break; }
                    save(this, l);
                    build();
                }).show();
    }

    /** Add a site (old == null) or change one. */
    private void editDialog(final Site old) {
        LinearLayout f = new LinearLayout(this);
        f.setOrientation(LinearLayout.VERTICAL);
        f.setPadding((int) (22 * d), (int) (8 * d), (int) (22 * d), 0);
        final android.widget.EditText nm = new android.widget.EditText(this);
        nm.setHint("Name");
        nm.setSingleLine(true);
        final android.widget.EditText ur = new android.widget.EditText(this);
        ur.setHint("Address, like example.com");
        ur.setSingleLine(true);
        ur.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_URI);
        if (old != null) { nm.setText(old.name); ur.setText(old.url); }
        f.addView(nm);
        f.addView(ur);
        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this).setTitle(old == null ? "Add a site" : "Edit site").setView(f)
                .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dlg.setOnShowListener(x -> dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String url = fixUrl(ur.getText().toString());
            String host = url.isEmpty() ? null : android.net.Uri.parse(url).getHost();
            if (host == null || !host.contains(".")) { ur.setError("Enter a web address"); return; }
            String name = nm.getText().toString().trim();
            if (name.isEmpty()) name = host.replaceFirst("^www\\.", "");
            String g = name.substring(0, 1).toUpperCase(java.util.Locale.US);
            java.util.List<Site> l = all(this);
            Site ns;
            if (old != null) {
                int at = -1;
                for (int i = 0; i < l.size(); i++) if (l.get(i).url.equals(old.url) && l.get(i).name.equals(old.name)) { at = i; break; }
                ns = new Site(name, url, old.color, old.name.equals(name) ? old.glyph : g);
                ns.grp = old.grp;
                if (at >= 0) l.set(at, ns); else l.add(ns);
            } else {
                ns = new Site(name, url, PALETTE[Math.abs(host.hashCode()) % PALETTE.length], g);
                ns.grp = 3;
                l.add(ns);
            }
            save(this, l);
            dlg.dismiss();
            build();
        }));
        dlg.show();
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        d = getResources().getDisplayMetrics().density;
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        int bg = dark ? 0xFF0B1220 : 0xFFF6F8FC;
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        if (!dark) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding((int) (8 * d), (int) (30 * d), (int) (12 * d), (int) (10 * d));
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(30);
        back.setTextColor(dark ? Color.WHITE : 0xFF0F172A);
        back.setGravity(Gravity.CENTER);
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams((int) (48 * d), (int) (44 * d)));
        TextView ti = new TextView(this);
        ti.setText("Sites");
        ti.setTextSize(20);
        ti.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        ti.setTextColor(dark ? Color.WHITE : 0xFF0F172A);
        bar.addView(ti, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView edit = new TextView(this);
        edit.setText("Edit");
        edit.setTextSize(15);
        edit.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        edit.setTextColor(0xFF2563EB);
        edit.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (8 * d));
        edit.setOnClickListener(v -> { editing = !editing; edit.setText(editing ? "Done" : "Edit"); build(); });
        bar.addView(edit);
        TextView add = new TextView(this);
        add.setText("+");
        add.setTextSize(24);
        add.setGravity(Gravity.CENTER);
        add.setTextColor(Color.WHITE);
        GradientDrawable ab = new GradientDrawable();
        ab.setShape(GradientDrawable.OVAL);
        ab.setColor(0xFF2563EB);
        add.setBackground(ab);
        add.setOnClickListener(v -> editDialog(null));
        bar.addView(add, new LinearLayout.LayoutParams((int) (40 * d), (int) (40 * d)));
        root.addView(bar);
        ScrollView sv = new ScrollView(this);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        build();
    }
}
