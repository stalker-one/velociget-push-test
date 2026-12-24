package io.encodaldev.idm;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Privacy policy, terms, disclaimer and the other legal pages, readable offline. Same text as the website. */
public class LegalActivity extends Activity {
    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    private TextView tv(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        int page = Math.max(0, Math.min(LegalText.KEYS.length - 1, getIntent().getIntExtra("page", 0)));
        boolean dk = Nav.dark(this);
        int bg = dk ? 0xFF0B1220 : 0xFFF1F5F9, txt = dk ? 0xFFE5EAF3 : 0xFF0F172A, sub = dk ? 0xFF93A0B8 : 0xFF64748B, card = dk ? 0xFF131C2E : 0xFFFFFFFF;
        getWindow().setStatusBarColor(0xFF020617);
        getWindow().setNavigationBarColor(bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(8), dp(10), dp(16), dp(12));
        head.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF020617, 0xFF0A2A6C, 0xFF1565FF}));
        Ico back = new Ico(this, Ico.BACK).color(Color.WHITE);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setOnClickListener(v -> finish());
        head.addView(back, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.addView(tv(LegalText.TITLES[page], 19, Color.WHITE, true));
        tt.addView(tv("IDM By Encodal · updated " + LegalText.DATE, 11, 0xCCFFFFFF, false));
        head.addView(tt);
        root.addView(head, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(14), dp(14), dp(14), dp(24));
        for (String[] sec : LegalText.BODY[page]) {
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setPadding(dp(16), dp(14), dp(16), dp(14));
            GradientDrawable g = new GradientDrawable();
            g.setColor(card);
            g.setCornerRadius(dp(16));
            g.setStroke(dp(1), dk ? 0xFF22304A : 0xFFE2E8F0);
            c.setBackground(g);
            c.addView(tv(sec[0], 15, dk ? 0xFF7DB4FF : 0xFF1D4ED8, true));
            TextView p = tv(sec[1], 14, txt, false);
            p.setLineSpacing(0, 1.25f);
            p.setPadding(0, dp(6), 0, 0);
            p.setAutoLinkMask(Linkify.WEB_URLS);
            p.setLinkTextColor(dk ? 0xFF7DB4FF : 0xFF1D4ED8);
            p.setMovementMethod(LinkMovementMethod.getInstance());
            c.addView(p);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.bottomMargin = dp(10);
            body.addView(c, lp);
        }
        TextView web = tv("Read this on the website", 13, dk ? 0xFF7DB4FF : 0xFF1D4ED8, true);
        web.setPadding(dp(4), dp(6), 0, 0);
        web.setOnClickListener(v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://idm-by-encodal.vercel.app/" + LegalText.KEYS[page]))));
        body.addView(web);
        ScrollView sv = new ScrollView(this);
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
    }
}
