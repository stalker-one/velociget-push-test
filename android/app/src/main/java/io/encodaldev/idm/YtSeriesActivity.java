package io.encodaldev.idm;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One playlist (a drama or show) with its episodes: dark page with Download All and Play. */
public class YtSeriesActivity extends Activity {
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final List<Item> eps = new ArrayList<>();
    private final Map<Integer, long[]> spd = new java.util.HashMap<>();
    private String listName = "";
    private BaseAdapter adapter;
    private TextView meta, dlAll;
    private ImageView hero;
    private boolean heroSet;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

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

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        listName = getIntent().getStringExtra("list");
        if (listName == null) listName = "";
        getWindow().setStatusBarColor(0xFF121212);
        getWindow().setNavigationBarColor(0xFF121212);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF121212);

        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        FrameLayout heroBox = new FrameLayout(this);
        hero = new ImageView(this);
        hero.setScaleType(ImageView.ScaleType.CENTER_CROP);
        hero.setBackgroundColor(0xFF1E1E1E);
        heroBox.addView(hero, new FrameLayout.LayoutParams(-1, -1));
        View fade = new View(this);
        fade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0x00121212, 0xFF121212}));
        heroBox.addView(fade, new FrameLayout.LayoutParams(-1, dp(80), Gravity.BOTTOM));
        TextView back = text("←", 22, Color.WHITE, false);
        back.setGravity(Gravity.CENTER);
        back.setBackground(shape(0x66000000, 20));
        back.setOnClickListener(v -> finish());
        FrameLayout.LayoutParams bl = new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.TOP | Gravity.START);
        bl.setMargins(dp(12), dp(36), 0, 0);
        heroBox.addView(back, bl);
        head.addView(heroBox, new LinearLayout.LayoutParams(-1, getResources().getDisplayMetrics().widthPixels * 9 / 16));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(18), 0, dp(18), dp(8));
        TextView title = text(listName, 26, Color.WHITE, true);
        body.addView(title);
        meta = text("", 13, 0xFFB0B0B0, false);
        meta.setPadding(0, dp(6), 0, dp(14));
        body.addView(meta);
        LinearLayout btns = new LinearLayout(this);
        dlAll = text("↓  Download All", 16, Color.WHITE, true);
        dlAll.setGravity(Gravity.CENTER);
        dlAll.setBackground(shape(0xFF2E7D4F, 26));
        dlAll.setOnClickListener(v -> {
            for (Item it : eps) if (it.state != Item.DONE) YtDownloadsActivity.pauseOrResume(this, it);
        });
        TextView play = text("▶  Play", 16, 0xFF0F0F0F, true);
        play.setGravity(Gravity.CENTER);
        play.setBackground(shape(Color.WHITE, 26));
        play.setOnClickListener(v -> {
            int first = -1;
            for (int i = 0; i < eps.size(); i++) if (eps.get(i).state == Item.DONE) { first = i; break; }
            if (first >= 0) playFrom(first); else android.widget.Toast.makeText(this, "No episode is downloaded yet", android.widget.Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, dp(50), 1);
        l1.rightMargin = dp(6);
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(0, dp(50), 1);
        l2.leftMargin = dp(6);
        btns.addView(dlAll, l1);
        btns.addView(play, l2);
        body.addView(btns);
        TextView label = text("", 12, 0xFF9E9E9E, true);
        label.setTag("label");
        label.setPadding(0, dp(20), 0, dp(6));
        body.addView(label);
        head.addView(body);
        lv.addHeaderView(head, null, false);

        adapter = new BaseAdapter() {
            @Override public int getCount() { return eps.size(); }
            @Override public Object getItem(int i) { return eps.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int pos, View old, ViewGroup parent) { return row(pos); }
        };
        lv.setAdapter(adapter);
        root.addView(lv, new LinearLayout.LayoutParams(-1, -1));
        setContentView(root);
        this.label = label;
        reload();
    }

    private TextView label;

    @Override protected void onResume() { super.onResume(); ui.removeCallbacks(tick); ui.post(tick); }
    @Override protected void onPause() { ui.removeCallbacks(tick); super.onPause(); }
    @Override protected void onDestroy() { ui.removeCallbacks(tick); pool.shutdownNow(); super.onDestroy(); }

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            boolean busy = reload();
            if (busy) adapter.notifyDataSetChanged();
            ui.postDelayed(this, 900);
        }
    };

    private boolean reload() {
        Map<Integer, Item> m = new LinkedHashMap<>();
        for (Item it : Store.all(this)) m.put(it.id, it);
        for (Item it : DownloadService.ITEMS) m.put(it.id, it);
        List<Item> mine = new ArrayList<>();
        boolean busy = false;
        long now = System.currentTimeMillis();
        for (Item it : m.values()) {
            if (!it.priv || !listName.equals(it.list) || it.state == Item.CANCELED) continue;
            mine.add(it);
            if (it.active()) {
                busy = true;
                long d = it.done();
                long[] sp = spd.get(it.id);
                if (sp == null) spd.put(it.id, new long[]{d, now, 0});
                else if (now - sp[1] >= 800) {
                    long inst = (d - sp[0]) * 1000 / Math.max(1, now - sp[1]);
                    sp[2] = sp[2] == 0 ? inst : (sp[2] * 6 + inst * 4) / 10;
                    sp[0] = d;
                    sp[1] = now;
                }
            }
        }
        Collections.sort(mine, (a, b) -> Integer.compare(a.ep, b.ep));
        eps.clear();
        eps.addAll(mine);
        int done = 0;
        long size = 0;
        for (Item it : eps) if (it.state == Item.DONE) { done++; size += Math.max(0, it.total); }
        meta.setText(eps.size() + " episodes  ·  " + (done == eps.size() && done > 0 ? "All episodes downloaded" : done + " downloaded") + (size > 0 ? "  ·  " + MainActivity.sizeText(size) : ""));
        if (label != null) label.setText(eps.size() + " EPISODES  •  " + (done == eps.size() ? "DOWNLOADED" : "DOWNLOADING"));
        dlAll.setAlpha(done == eps.size() ? 0.45f : 1f);
        if (!heroSet) {
            for (Item it : eps) if (it.state == Item.DONE || (it.thumb != null && !it.thumb.isEmpty())) { YtDownloadsActivity.loadThumb(this, pool, it, hero, null); heroSet = true; break; }
        }
        adapter.notifyDataSetChanged();
        return busy;
    }

    private void playFrom(int index) {
        ArrayList<String> uris = new ArrayList<>(), names = new ArrayList<>(), mimes = new ArrayList<>();
        int at = 0;
        for (int i = 0; i < eps.size(); i++) {
            Item it = eps.get(i);
            if (it.state != Item.DONE) continue;
            if (i == index) at = uris.size();
            uris.add(it.uri);
            names.add(it.name);
            mimes.add(it.mime);
        }
        if (uris.isEmpty()) return;
        startActivity(new Intent(this, YtPlayerActivity.class).putStringArrayListExtra("uris", uris).putStringArrayListExtra("names", names)
                .putStringArrayListExtra("mimes", mimes).putExtra("index", at));
    }

    private View row(final int pos) {
        final Item it = eps.get(pos);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(18), dp(9), dp(18), dp(9));
        FrameLayout box = new FrameLayout(this);
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        img.setBackground(shape(0xFF262626, 8));
        img.setClipToOutline(true);
        box.addView(img, new FrameLayout.LayoutParams(-1, -1));
        TextView dur = text("", 10, Color.WHITE, true);
        dur.setPadding(dp(4), 0, dp(4), 0);
        dur.setBackground(shape(0xAA000000, 3));
        FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        dl.setMargins(0, 0, dp(4), dp(4));
        box.addView(dur, dl);
        YtDownloadsActivity.loadThumb(this, pool, it, img, dur);
        r.addView(box, new LinearLayout.LayoutParams(dp(130), dp(76)));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(dp(14), 0, 0, 0);
        String t = YtDownloadsActivity.title(it).replaceAll("\\s*\\(\\d{3,4}p\\d*\\)$", "");
        TextView title = text((it.ep > 0 ? "E" + it.ep + " · " : "") + t, 15, Color.WHITE, true);
        title.setMaxLines(2);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        info.addView(title);
        if (it.state == Item.DONE) {
            TextView badge = text("✓  Downloaded", 12, 0xFF6EE7A0, true);
            badge.setPadding(dp(8), dp(3), dp(10), dp(3));
            badge.setBackground(shape(0xFF1F3B2B, 12));
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(-2, -2);
            bl.topMargin = dp(6);
            info.addView(badge, bl);
            Long d = YtDownloadsActivity.DURS.get(it.uri);
            TextView sz = text(MainActivity.sizeText(Math.max(0, it.total)) + (d != null && d > 0 ? "  ·  " + YtDownloadsActivity.clock(d) : ""), 12, 0xFFB0B0B0, false);
            sz.setPadding(0, dp(5), 0, 0);
            info.addView(sz);
        } else {
            ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            pb.setMax(1000);
            pb.setProgress(it.total > 0 ? (int) (it.done() * 1000 / it.total) : 0);
            pb.setProgressTintList(android.content.res.ColorStateList.valueOf(0xFF3EA6FF));
            pb.setProgressBackgroundTintList(android.content.res.ColorStateList.valueOf(0xFF3A3A3A));
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, dp(4));
            pp.topMargin = dp(8);
            info.addView(pb, pp);
            String s;
            long[] sp = spd.get(it.id);
            switch (it.state) {
                case Item.DOWNLOADING:
                    s = (it.total > 0 ? MainActivity.sizeText(it.done()) + " of " + MainActivity.sizeText(it.total) : MainActivity.sizeText(it.done())) + (sp != null && sp[2] > 0 ? "  ·  " + MainActivity.sizeText(sp[2]) + "/s" : "");
                    break;
                case Item.QUEUED: s = "Waiting…"; break;
                case Item.ERROR: s = "Failed · tap to retry"; break;
                default: s = "Paused · tap to resume";
            }
            TextView st = text(s, 12, 0xFFB0B0B0, false);
            st.setPadding(0, dp(5), 0, 0);
            info.addView(st);
        }
        r.addView(info, new LinearLayout.LayoutParams(0, -2, 1));
        r.setOnClickListener(v -> { if (it.state == Item.DONE) playFrom(pos); else YtDownloadsActivity.pauseOrResume(this, it); });
        return r;
    }
}
