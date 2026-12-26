package io.encodaldev.idm;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;

/** Downloads settings of the YouTube shortcut: quality, Wi-Fi only, storage and deleting everything. */
public class YtDownloadSettingsActivity extends Activity {
    private static final String[] QN = {"Ask each time", "8K Ultra HD (4320p)", "4K Ultra HD (2160p)", "2K Quad HD (1440p)", "Full HD (1080p)", "HD (720p)", "SD (480p)", "Low (360p)"};
    private static final String[] QV = {"0", "4320", "2160", "1440", "1080", "720", "480", "360"};
    private LinearLayout page;
    private TextView qualitySub;

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private String qualityName() {
        String v = Prefs.getStr(this, "yt_quality", "0");
        for (int i = 0; i < QV.length; i++) if (QV[i].equals(v)) return i == 0 ? "Ask each time (720p preselected)" : "Preselect " + QN[i];
        return QN[0];
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        YtDownloadsActivity.applyTheme(this);
        YtDownloadsActivity.bars(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(YtDownloadsActivity.BG);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout back = new FrameLayout(this);
        back.addView(new YtDownloadsActivity.Icon(this, YtDownloadsActivity.Icon.BACK, YtDownloadsActivity.WHITE), new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(dp(52), dp(56)));
        bar.addView(text("Downloads settings", 22, YtDownloadsActivity.WHITE, false));
        root.addView(bar);
        ScrollView sv = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        sv.addView(page);
        root.addView(sv, new LinearLayout.LayoutParams(-1, -1));
        setContentView(root);
        build();
        UpdateCheck.run(this, true);
    }

    @Override protected void onResume() { super.onResume(); build(); }

    private void section(String s) {
        TextView t = text(s, 13, YtDownloadsActivity.GREYT, true);
        t.setPadding(dp(16), dp(20), dp(16), dp(6));
        page.addView(t);
    }

    private LinearLayout row(String title, String sub, int titleColor) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(dp(16), dp(12), dp(16), dp(12));
        r.addView(text(title, 17, titleColor, false));
        if (sub != null) {
            TextView s = text(sub, 13, YtDownloadsActivity.GREYT, false);
            s.setPadding(0, dp(2), 0, 0);
            r.addView(s);
        }
        page.addView(r);
        return r;
    }

    private void build() {
        page.removeAllViews();
        section("Download preferences");
        LinearLayout q = row("Download quality", qualityName(), YtDownloadsActivity.WHITE);
        q.setOnClickListener(v -> {
            String cur = Prefs.getStr(this, "yt_quality", "0");
            int at = 0;
            for (int i = 0; i < QV.length; i++) if (QV[i].equals(cur)) at = i;
            new AlertDialog.Builder(this, YtDownloadsActivity.dlg()).setTitle("Download quality")
                    .setSingleChoiceItems(QN, at, (d, w) -> { Prefs.putStr(this, "yt_quality", QV[w]); d.dismiss(); build(); })
                    .setNegativeButton("Cancel", null).show();
        });

        LinearLayout wifi = new LinearLayout(this);
        wifi.setGravity(Gravity.CENTER_VERTICAL);
        wifi.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.addView(text("Download over Wi-Fi only", 17, YtDownloadsActivity.WHITE, false));
        TextView ws = text("Only download when connected to Wi-Fi", 13, YtDownloadsActivity.GREYT, false);
        ws.setPadding(0, dp(2), 0, 0);
        tx.addView(ws);
        wifi.addView(tx, new LinearLayout.LayoutParams(0, -2, 1));
        final Switch sw = new Switch(this);
        sw.setChecked(Prefs.getBool(this, "wifi", false));
        sw.setOnCheckedChangeListener((v, on) -> Prefs.putBool(this, "wifi", on));
        wifi.addView(sw);
        wifi.setOnClickListener(v -> sw.toggle());
        page.addView(wifi);

        section("Appearance");
        String tm = Prefs.getStr(this, "yt_theme", "system");
        LinearLayout th = row("Theme", "system".equals(tm) ? "Same as the phone" : "light".equals(tm) ? "Light" : "Dark", YtDownloadsActivity.WHITE);
        th.setOnClickListener(v -> {
            final String[] val = {"system", "light", "dark"};
            String cur = Prefs.getStr(this, "yt_theme", "system");
            int at = 0;
            for (int i = 0; i < val.length; i++) if (val[i].equals(cur)) at = i;
            new AlertDialog.Builder(this, YtDownloadsActivity.dlg()).setTitle("Theme")
                    .setSingleChoiceItems(new String[]{"Same as the phone", "Light", "Dark"}, at, (d, w) -> { Prefs.putStr(this, "yt_theme", val[w]); d.dismiss(); recreate(); })
                    .setNegativeButton("Cancel", null).show();
        });

        section("Playback");
        LinearLayout bgRow = new LinearLayout(this);
        bgRow.setGravity(Gravity.CENTER_VERTICAL);
        bgRow.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout bt = new LinearLayout(this);
        bt.setOrientation(LinearLayout.VERTICAL);
        bt.addView(text("Keep playing in the background", 17, YtDownloadsActivity.WHITE, false));
        TextView bs = text("Sound continues with the screen off or in another app, with a notification", 13, YtDownloadsActivity.GREYT, false);
        bs.setPadding(0, dp(2), 0, 0);
        bt.addView(bs);
        bgRow.addView(bt, new LinearLayout.LayoutParams(0, -2, 1));
        final Switch bsw = new Switch(this);
        bsw.setChecked(Prefs.getBool(this, "yt_bg_play", true));
        bsw.setOnCheckedChangeListener((v, on) -> Prefs.putBool(this, "yt_bg_play", on));
        bgRow.addView(bsw);
        bgRow.setOnClickListener(v -> bsw.toggle());
        page.addView(bgRow);

        LinearLayout gal = new LinearLayout(this);
        gal.setGravity(Gravity.CENTER_VERTICAL);
        gal.setPadding(dp(16), dp(12), dp(16), dp(12));
        LinearLayout gt = new LinearLayout(this);
        gt.setOrientation(LinearLayout.VERTICAL);
        gt.addView(text("Show downloads in Gallery", 17, YtDownloadsActivity.WHITE, false));
        TextView gs = text("On: downloaded videos also appear in your phone's Gallery and music apps. Off: they show only in this app", 13, YtDownloadsActivity.GREYT, false);
        gs.setPadding(0, dp(2), 0, 0);
        gt.addView(gs);
        gal.addView(gt, new LinearLayout.LayoutParams(0, -2, 1));
        final Switch gsw = new Switch(this);
        gsw.setChecked(Gallery.on(this));
        gsw.setOnCheckedChangeListener((v, on) -> { Prefs.putBool(this, Gallery.KEY, on); Gallery.apply(this); });
        gal.addView(gsw);
        gal.setOnClickListener(v -> gsw.toggle());
        page.addView(gal);

        section("App updates");
        String ver = "";
        try { ver = "Version " + getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception ignored) { }
        LinearLayout up = row("Check for updates", ver, YtDownloadsActivity.WHITE);
        up.setOnClickListener(v -> UpdateCheck.run(this, true, true));

        section("Storage & deletion");
        long ours = 0;
        for (Item it : Store.all(this)) if (it.priv && it.state == Item.DONE) ours += Math.max(0, it.total);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(-1, -2);
        cl.setMargins(dp(16), dp(4), dp(16), dp(8));
        page.addView(YtDownloadsActivity.storageCard(this, true, ours, null), cl);
        LinearLayout del = row("Delete all downloads", "Remove all downloaded videos and playlists from this app", 0xFFFF6B6B);
        del.setOnClickListener(v -> new AlertDialog.Builder(this, YtDownloadsActivity.dlg()).setTitle("Delete all downloads?")
                .setMessage("Every video and playlist saved by the YouTube shortcut is removed from this app.")
                .setPositiveButton("Delete", (d, w) -> {
                    for (Item it : new ArrayList<>(Store.all(this))) if (it.priv) YtDownloadsActivity.remove(this, it);
                    build();
                }).setNegativeButton("Cancel", null).show());

        section("About downloads");
        LinearLayout help = row("Download help", "Answers to downloading questions", YtDownloadsActivity.WHITE);
        help.setOnClickListener(v -> new AlertDialog.Builder(this, YtDownloadsActivity.dlg()).setTitle("Download help")
                .setMessage("• Open a video in YouTube and tap the download button.\n• On a playlist, pick one quality and every video is queued.\n• Tap a video to play it, hold to select several.\n• These downloads stay inside this app and do not appear in your gallery.\n• Wi-Fi only pauses new downloads on mobile data.")
                .setPositiveButton("Close", null).show());
    }
}
