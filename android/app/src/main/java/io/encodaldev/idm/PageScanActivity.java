package io.encodaldev.idm;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Everything a page holds: images, videos and files, with thumbnails, tick boxes and one-tap batch download. */
public class PageScanActivity extends Activity {
    /** JSON from the page scan, set by the browser before this screen opens. */
    static String data = "", pageUrl = "", userAgent = "", cookies = "";

    static final String SCAN_JS = "(function(){try{"
            + "var IMG=/\\.(jpe?g|png|gif|webp|avif|svg|bmp|ico|tiff?|jfif|heic|heif|apng)(\\?|#|$)/i;"
            + "var VID=/\\.(mp4|m4v|mkv|webm|mov|avi|flv|3gp|ts|m3u8|mpd|wmv|mpg|mpeg)(\\?|#|$)/i;"
            + "var AUD=/\\.(mp3|m4a|aac|wav|flac|ogg|opus|wma)(\\?|#|$)/i;"
            + "var FIL=/\\.(pdf|docx?|xlsx?|pptx?|odt|ods|odp|rtf|txt|csv|epub|mobi|zip|rar|7z|tar|gz|tgz|bz2|xz|iso|exe|msi|dmg|apk|torrent|jar|bin|deb|rpm|psd|ai|eps|srt|vtt)(\\?|#|$)/i;"
            + "function abs(u){try{return u&&!/^(data|blob|javascript|about):/i.test(u)?new URL(String(u).trim(),location.href).href:''}catch(e){return ''}}"
            + "var im={},vd={},fl={},au={};"
            + "function ai(u,w,h,strict){u=abs(u);if(!/^https?:/i.test(u))return;if(strict&&!IMG.test(u))return;var o=im[u];if(!o)im[u]={u:u,w:w||0,h:h||0};else if(w&&!o.w){o.w=w;o.h=h}}"
            + "function sset(s,w){String(s||'').split(/,\\s+(?=\\S)|,$/).forEach(function(p){var u=p.trim().split(/\\s+/)[0];if(u)ai(u,0,0,false)})}"
            + "function urls(c){var o=[],t=String(c||''),re=/url\\(\\s*[\"']?([^\"')]+?)[\"']?\\s*\\)/g,m;while((m=re.exec(t)))o.push(m[1]);return o}"
            + "var els=document.querySelectorAll('*'),n=0;"
            + "for(var i=0;i<els.length&&i<20000;i++){var el=els[i],tg=el.tagName;"
            + "if(tg==='IMG'){ai(el.currentSrc,el.naturalWidth,el.naturalHeight,false);if(el.src!==el.currentSrc)ai(el.src,0,0,false);if(el.srcset)sset(el.srcset)}"
            + "else if(tg==='SOURCE'){if(el.srcset)sset(el.srcset);var p=el.parentElement&&el.parentElement.tagName;var s=abs(el.src);if(s){if(p==='AUDIO')au[s]=1;else if(p==='VIDEO')vd[s]=1}}"
            + "else if(tg==='VIDEO'){if(el.poster)ai(el.poster,0,0,false);var s2=abs(el.currentSrc||el.src);if(s2&&!/^blob:/i.test(s2))vd[s2]=1}"
            + "else if(tg==='AUDIO'){var s3=abs(el.currentSrc||el.src);if(s3)au[s3]=1}"
            + "else if(tg==='META'||tg==='LINK'){var v=el.content||el.href;if(/image|icon|thumbnail/i.test((el.getAttribute('property')||'')+(el.name||'')+(el.rel||'')+(el.getAttribute('itemprop')||'')))ai(v,0,0,false)}"
            + "for(var k=0;k<el.attributes.length;k++){var a=el.attributes[k],val=a.value;if(!val||val.length>2000||/^(class|id|style|d|points|viewbox|transform|aria-.*|role|type|rel|target|name|lang|dir|tabindex|width|height|alt|title)$/i.test(a.name)){if(a.name==='style')urls(val).forEach(function(u){ai(u,0,0,false)});continue}"
            + "if(/srcset/i.test(a.name)){sset(val);continue}"
            + "if(!/\\s/.test(val)&&/^data-(src|lazy|original|image|img|bg|background|full|large|thumb|poster)/i.test(a.name)&&/^(https?:)?\\/|^[\\w.-]+\\/[\\w.\\/%-]+/.test(val))ai(val,0,0,false);"
            + "else if(!/\\s/.test(val)&&IMG.test(val))ai(val,0,0,true)}"
            + "if(tg==='A'||tg==='AREA'){var hf=abs(el.href);if(hf){if(FIL.test(hf)||el.hasAttribute('download'))fl[hf]=(el.innerText||el.title||'').trim().replace(/\\s+/g,' ').slice(0,100);else if(VID.test(hf))vd[hf]=1;else if(AUD.test(hf))au[hf]=1}}"
            + "if(++n<=5000){try{var bg=getComputedStyle(el).backgroundImage;if(bg&&bg!=='none')urls(bg).forEach(function(u){ai(u,0,0,false)})}catch(e){}}}"
            + "try{performance.getEntriesByType('resource').forEach(function(e){var u=e.name;if(VID.test(u)&&!/\\.ts(\\?|$)/i.test(u))vd[u]=1;else if(AUD.test(u))au[u]=1;else if(IMG.test(u)||e.initiatorType==='img')ai(u,0,0,e.initiatorType!=='img')})}catch(e){}"
            + "try{var html=document.documentElement.innerHTML;if(html.length<3e6){var re2=/https?:(?:\\\\?\\/){2}[^\\s\"'<>\\\\)]+?\\.(?:jpe?g|png|gif|webp|avif|svg)(?:\\?[^\\s\"'<>\\\\)]*)?(?=[\"'<>\\s\\\\),]|$)/gi;var mm=html.replace(/\\\\u002F/gi,'/').replace(/\\\\u0026/gi,'&').replace(/\\\\\\//g,'/').match(re2)||[];mm.forEach(function(u){ai(u.replace(/&amp;/g,'&'),0,0,false)})}}catch(e){}"
            + "var out={title:document.title,url:location.href,images:Object.keys(im).map(function(k){return im[k]}),videos:Object.keys(vd),audios:Object.keys(au),files:Object.keys(fl).map(function(k){return {u:k,t:fl[k]}})};"
            + "return JSON.stringify(out)}catch(e){return JSON.stringify({error:String(e)})}})()";

    private static final class Row {
        String url, name, sub;
        int kind; // 0 image, 1 video, 2 file
        int w, h;
        boolean on;
    }

    private final List<Row> all = new ArrayList<>(), shown = new ArrayList<>();
    private int tab;
    private boolean hideSmall = true;
    private TextView[] tabs;
    private TextView dlBtn, selBtn, countTxt;
    private BaseAdapter adapter;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final LruCache<String, Bitmap> cache = new LruCache<>(60);
    private final int CARD, LINE, TXT, SUB, BG;
    private final boolean dark;

    public PageScanActivity() {
        dark = false;
        CARD = Color.WHITE; LINE = 0xFFE2E8F0; TXT = 0xFF0F172A; SUB = 0xFF64748B; BG = 0xFFF1F5F9;
    }

    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable rect(int fill, int r, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(r));
        if (stroke != 0) g.setStroke(dp(1), stroke);
        return g;
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(0xFF1E1B4B);
        parse();
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPadding(dp(16), dp(12), dp(16), dp(14));
        GradientDrawable hg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{0xFF1E1B4B, 0xFF4F46E5, 0xFF0EA5E9});
        hg.setCornerRadii(new float[]{0, 0, 0, 0, dp(22), dp(22), dp(22), dp(22)});
        head.setBackground(hg);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Ico back = new Ico(this, Ico.BACK);
        back.setPadding(dp(9), dp(9), dp(9), dp(9));
        GradientDrawable bb = new GradientDrawable();
        bb.setShape(GradientDrawable.OVAL);
        bb.setColor(0x33FFFFFF);
        back.setBackground(bb);
        back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(38), dp(38));
        blp.rightMargin = dp(12);
        top.addView(back, blp);
        LinearLayout tt = new LinearLayout(this);
        tt.setOrientation(LinearLayout.VERTICAL);
        tt.addView(text("Page contents", 19, Color.WHITE, true));
        String host = "";
        try { host = Uri.parse(pageUrl).getHost(); } catch (Exception ignored) { }
        tt.addView(text(host == null ? "" : host, 12, 0xCCFFFFFF, false));
        top.addView(tt, new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(top);
        root.addView(head, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setPadding(dp(12), dp(12), dp(12), dp(4));
        tabs = new TextView[3];
        for (int i = 0; i < 3; i++) {
            final int ti = i;
            TextView c = text("", 13, SUB, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(dp(14), dp(7), dp(14), dp(7));
            c.setOnClickListener(v -> { tab = ti; refilter(); });
            LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, -2, 1);
            l.rightMargin = dp(8);
            tabRow.addView(c, l);
            tabs[i] = c;
        }
        root.addView(tabRow);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(16), dp(4), dp(16), dp(4));
        countTxt = text("", 12.5f > 0 ? 13 : 13, SUB, false);
        bar.addView(countTxt, new LinearLayout.LayoutParams(0, -2, 1));
        final TextView small = text("Hide tiny images", 13, 0xFF4F46E5, true);
        small.setOnClickListener(v -> { hideSmall = !hideSmall; small.setText(hideSmall ? "Hide tiny images" : "Show tiny images"); refilter(); });
        small.setPadding(dp(8), dp(6), dp(8), dp(6));
        bar.addView(small);
        selBtn = text("Select all", 13, 0xFF4F46E5, true);
        selBtn.setPadding(dp(8), dp(6), dp(8), dp(6));
        selBtn.setOnClickListener(v -> {
            boolean any = false;
            for (Row r : shown) if (!r.on) any = true;
            for (Row r : shown) r.on = any;
            adapter.notifyDataSetChanged();
            counts();
        });
        bar.addView(selBtn);
        root.addView(bar);

        ListView lv = new ListView(this);
        lv.setDivider(null);
        lv.setClipToPadding(false);
        lv.setPadding(dp(12), dp(4), dp(12), dp(84));
        adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View cv, ViewGroup parent) { return rowView(shown.get(i)); }
        };
        lv.setAdapter(adapter);
        lv.setOnItemClickListener((p, v, i, id) -> { shown.get(i).on = !shown.get(i).on; adapter.notifyDataSetChanged(); counts(); });
        android.widget.FrameLayout fr = new android.widget.FrameLayout(this);
        fr.addView(lv, new android.widget.FrameLayout.LayoutParams(-1, -1));
        dlBtn = text("Download", 16, Color.WHITE, true);
        dlBtn.setGravity(Gravity.CENTER);
        GradientDrawable dg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{0xFF4F46E5, 0xFF0EA5E9});
        dg.setCornerRadius(dp(16));
        dlBtn.setBackground(dg);
        dlBtn.setOnClickListener(v -> download());
        android.widget.FrameLayout.LayoutParams dlp = new android.widget.FrameLayout.LayoutParams(-1, dp(52), Gravity.BOTTOM);
        dlp.setMargins(dp(16), 0, dp(16), dp(16));
        fr.addView(dlBtn, dlp);
        root.addView(fr, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        refilter();
    }

    private void parse() {
        try {
            JSONObject o = new JSONObject(data);
            Set<String> seen = new HashSet<>();
            JSONArray im = o.optJSONArray("images");
            for (int i = 0; im != null && i < im.length(); i++) {
                JSONObject x = im.getJSONObject(i);
                String u = x.optString("u");
                if (!seen.add(u)) continue;
                Row r = new Row();
                r.url = u; r.kind = 0; r.w = x.optInt("w"); r.h = x.optInt("h");
                r.name = name(u, "image.jpg");
                r.sub = (r.w > 0 ? r.w + " × " + r.h + " · " : "") + hostOf(u);
                all.add(r);
            }
            JSONArray vd = o.optJSONArray("videos");
            for (int i = 0; vd != null && i < vd.length(); i++) {
                String u = vd.getString(i);
                if (!seen.add(u)) continue;
                Row r = new Row();
                r.url = u; r.kind = 1; r.name = name(u, "video.mp4");
                r.sub = (u.toLowerCase(Locale.US).contains(".m3u8") ? "HLS stream · saved as MP4 · " : "Video · ") + hostOf(u);
                all.add(r);
            }
            JSONArray au = o.optJSONArray("audios");
            for (int i = 0; au != null && i < au.length(); i++) {
                String u = au.getString(i);
                if (!seen.add(u)) continue;
                Row r = new Row();
                r.url = u; r.kind = 1; r.name = name(u, "audio.mp3");
                r.sub = "Audio · " + hostOf(u);
                all.add(r);
            }
            JSONArray fl = o.optJSONArray("files");
            for (int i = 0; fl != null && i < fl.length(); i++) {
                JSONObject x = fl.getJSONObject(i);
                String u = x.optString("u");
                if (!seen.add(u)) continue;
                Row r = new Row();
                r.url = u; r.kind = 2; r.name = name(u, "file");
                String t = x.optString("t");
                r.sub = (t.isEmpty() ? "" : t + " · ") + hostOf(u);
                all.add(r);
            }
        } catch (Exception ignored) { }
    }

    private static String hostOf(String u) {
        try { String h = Uri.parse(u).getHost(); return h == null ? "" : h; } catch (Exception e) { return ""; }
    }

    private static String name(String u, String def) {
        try {
            String p = Uri.parse(u).getPath();
            if (p != null) {
                String n = p.substring(p.lastIndexOf('/') + 1);
                n = URLDecoder.decode(n, "UTF-8");
                if (!n.isEmpty() && n.length() < 120) return n.contains(".") ? n : n + (def.contains(".") ? def.substring(def.lastIndexOf('.')) : "");
            }
        } catch (Exception ignored) { }
        return def;
    }

    private void refilter() {
        shown.clear();
        for (Row r : all) {
            if (r.kind != tab) continue;
            if (r.kind == 0 && hideSmall && r.w > 0 && (r.w < 90 || r.h < 90)) continue;
            shown.add(r);
        }
        int[] n = new int[3];
        for (Row r : all) if (!(r.kind == 0 && hideSmall && r.w > 0 && (r.w < 90 || r.h < 90))) n[r.kind]++;
        String[] nm = {"Images", "Videos", "Files"};
        for (int i = 0; i < 3; i++) {
            boolean on = i == tab;
            tabs[i].setText(nm[i] + " " + n[i]);
            tabs[i].setBackground(rect(on ? 0xFF4F46E5 : CARD, 16, on ? 0xFF4F46E5 : LINE));
            tabs[i].setTextColor(on ? Color.WHITE : SUB);
        }
        adapter.notifyDataSetChanged();
        counts();
    }

    private void counts() {
        int sel = 0;
        for (Row r : all) if (r.on) sel++;
        countTxt.setText(shown.size() + " here · " + sel + " selected");
        dlBtn.setText(sel == 0 ? "Select items to download" : "Download " + sel + " selected");
        dlBtn.setAlpha(sel == 0 ? 0.55f : 1f);
    }

    private View rowView(final Row r) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(10), dp(8), dp(12), dp(8));
        row.setBackground(rect(r.on ? 0xFFEEF2FF : CARD, 14, r.on ? 0xFF4F46E5 : LINE));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackground(rect(0xFFE2E8F0, 10, 0));
        iv.setClipToOutline(true);
        iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View v, android.graphics.Outline o) { o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), dp(10)); }
        });
        row.addView(iv, new LinearLayout.LayoutParams(dp(60), dp(60)));
        if (r.kind == 0) thumb(r.url, iv);
        else {
            Ico ic = new Ico(this, r.kind == 1 ? Ico.MOVIE : Ico.FOLDER);
            ic.color(r.kind == 1 ? 0xFF8B5CF6 : 0xFFF59E0B);
            ic.setPadding(dp(16), dp(16), dp(16), dp(16));
            row.removeView(iv);
            ic.setBackground(rect(0xFFF1F5F9, 10, 0));
            row.addView(ic, 0, new LinearLayout.LayoutParams(dp(60), dp(60)));
        }
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(12), 0, dp(8), 0);
        TextView nm = text(r.name, 14, TXT, true);
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        col.addView(nm);
        TextView sb = text(r.sub, 12, SUB, false);
        sb.setSingleLine(true);
        sb.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(sb);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        Ico ck = new Ico(this, r.on ? Ico.CHECK : Ico.SELECT);
        ck.color(r.on ? 0xFF4F46E5 : 0xFF94A3B8);
        row.addView(ck, new LinearLayout.LayoutParams(dp(30), dp(30)));
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(0, dp(4), 0, dp(4));
        wrap.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return wrap;
    }

    private void thumb(final String url, final ImageView iv) {
        Bitmap c = cache.get(url);
        iv.setTag(url);
        if (c != null) { iv.setImageBitmap(c); return; }
        iv.setImageDrawable(null);
        pool.execute(() -> {
            try {
                HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
                h.setConnectTimeout(8000);
                h.setReadTimeout(8000);
                h.setRequestProperty("User-Agent", userAgent);
                h.setRequestProperty("Referer", pageUrl);
                if (!cookies.isEmpty()) h.setRequestProperty("Cookie", cookies);
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = 4;
                final Bitmap bm;
                try (java.io.InputStream in = h.getInputStream()) {
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n, total = 0;
                    while ((n = in.read(buf)) > 0 && total < 6_000_000) { bo.write(buf, 0, n); total += n; }
                    byte[] raw = bo.toByteArray();
                    BitmapFactory.Options probe = new BitmapFactory.Options();
                    probe.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(raw, 0, raw.length, probe);
                    int s = 1;
                    while (probe.outWidth / s > 400) s *= 2;
                    o.inSampleSize = s;
                    bm = BitmapFactory.decodeByteArray(raw, 0, raw.length, o);
                }
                if (bm == null) return;
                cache.put(url, bm);
                ui.post(() -> { if (url.equals(iv.getTag())) iv.setImageBitmap(bm); });
            } catch (Exception ignored) { }
        });
    }

    private void download() {
        int started = 0;
        String hdr = "Referer: " + pageUrl + "\nUser-Agent: " + userAgent + (cookies.isEmpty() ? "" : "\nCookie: " + cookies);
        for (Row r : all) {
            if (!r.on) continue;
            Intent s = new Intent(this, DownloadService.class).setAction(DownloadService.ADD)
                    .putExtra("url", r.url).putExtra("connections", Prefs.conns(this))
                    .putExtra("headers", hdr).putExtra("name", r.name)
                    .putExtra("hls", r.url.toLowerCase(Locale.US).contains(".m3u8"));
            startForegroundService(s);
            started++;
        }
        if (started == 0) { Toast.makeText(this, "Tick the items you want first", Toast.LENGTH_SHORT).show(); return; }
        Toast.makeText(this, started + " download" + (started == 1 ? "" : "s") + " started", Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override
    protected void onDestroy() {
        pool.shutdownNow();
        super.onDestroy();
    }
}
