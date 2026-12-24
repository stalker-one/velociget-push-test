package io.encodaldev.idm;

import android.app.Activity;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Bottom navigation bar shared by the main screens. */
final class Nav {
    private Nav() { }

    static final int HOME = 0, FILES = 1, BROWSER = 2, YOUTUBE = 3, MORE = 4;
    private static final int[] ICON = {Ico.DOWNLOAD, Ico.FOLDER, Ico.GLOBE, Ico.YT, Ico.COG};
    private static final String[] NAME = {"Downloads", "Files", "Browser", "YouTube", "More"};

    static boolean dark(Activity a) {
        int t = Prefs.theme(a);
        return t == 2 || (t == 0 && (a.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES);
    }

    private static int dp(Activity a, int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, a.getResources().getDisplayMetrics());
    }

    /** Floating pill bar: the open section is a brand-gradient pill with icon + name, the others are quiet icons. */
    static View bar(final Activity a, final int active) {
        boolean dk = dark(a);
        int page = dk ? 0xFF0B1220 : 0xFFF1F5F9;
        int bg = dk ? 0xFF111A2E : 0xFFFFFFFF, line = dk ? 0xFF22304A : 0xFFE2E8F0, off = dk ? 0xFF8EA0BF : 0xFF64748B;
        LinearLayout wrap = new LinearLayout(a);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackgroundColor(page);
        wrap.setPadding(dp(a, 12), dp(a, 6), dp(a, 12), dp(a, 10));
        LinearLayout row = new LinearLayout(a);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(a, 6), dp(a, 6), dp(a, 6), dp(a, 6));
        GradientDrawable rb = new GradientDrawable();
        rb.setColor(bg);
        rb.setCornerRadius(dp(a, 28));
        rb.setStroke(dp(a, 1), line);
        row.setBackground(rb);
        row.setElevation(dp(a, 8));
        for (int i = 0; i < 5; i++) {
            final int idx = i;
            boolean on = i == active;
            LinearLayout tab = new LinearLayout(a);
            tab.setOrientation(LinearLayout.HORIZONTAL);
            tab.setGravity(Gravity.CENTER);
            if (on) {
                GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF4F46E5, 0xFF1D8CF8, 0xFF22D3EE});
                g.setCornerRadius(dp(a, 22));
                tab.setBackground(g);
            }
            Ico ic = new Ico(a, ICON[i]);
            ic.color(on ? Color.WHITE : (i == YOUTUBE ? 0xFFEF4444 : off));
            tab.addView(ic, new LinearLayout.LayoutParams(dp(a, 24), dp(a, 24)));
            if (on) {
                TextView lb = new TextView(a);
                lb.setText(NAME[i]);
                lb.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
                lb.setSingleLine(true);
                lb.setTextColor(Color.WHITE);
                lb.setTypeface(Typeface.DEFAULT_BOLD);
                lb.setPadding(dp(a, 6), 0, 0, 0);
                tab.addView(lb);
            }
            tab.setOnClickListener(v -> go(a, active, idx));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(a, 44), on ? 2.3f : 1f);
            row.addView(tab, lp);
        }
        wrap.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return wrap;
    }

    static void go(Activity a, int active, int to) {
        if (to == active) return;
        Intent i;
        switch (to) {
            case HOME: i = new Intent(a, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP); break;
            case FILES: i = new Intent(a, DeviceFilesActivity.class); break;
            case BROWSER: i = new Intent(a, BrowserActivity.class).putExtra("url", "https://www.google.com"); break;
            case YOUTUBE: if (YtHandoff.open(a, null)) return; i = new Intent(a, YouTubeActivity.class); break;
            default: i = new Intent(a, SettingsActivity.class); break;
        }
        a.startActivity(i);
        a.overridePendingTransition(0, 0);
        if (active != HOME && to != BROWSER && to != YOUTUBE) a.finish();
    }
}
