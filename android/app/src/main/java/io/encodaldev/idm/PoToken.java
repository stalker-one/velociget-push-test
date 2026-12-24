package io.encodaldev.idm;

import android.annotation.SuppressLint;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.InputStream;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * YouTube now refuses (HTTP 403) the stream links of its app-style players unless the request carries a "proof of origin" token that only
 * YouTube's own check script can make. This runs that script in a hidden page (the way NewPipe does) and hands out tokens for the links.
 */
final class PoToken {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Context app;
    private static WebView wv;
    private static volatile CountDownLatch ready = new CountDownLatch(1);
    private static volatile boolean ok;
    private static volatile String status = "not started";
    private static volatile long startedAt;
    private static final ConcurrentHashMap<String, String[]> out = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, CountDownLatch> waits = new ConcurrentHashMap<>();
    private static int seq;

    static String status() { return status; }

    /** Starts the hidden page (once; again when it failed a minute ago or is three hours old). Cheap to call often. */
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    static synchronized void warm(Context c) {
        if (c == null) return;
        long now = System.currentTimeMillis();
        if (app != null && startedAt > 0) {
            boolean stale = now - startedAt > 3 * 3600_000L;
            boolean failed = !ok && ready.getCount() == 0 && now - startedAt > 60_000L;
            boolean stuck = !ok && ready.getCount() > 0 && now - startedAt > 40_000L;
            if (!stale && !failed && !stuck) return;
        }
        app = c.getApplicationContext();
        startedAt = now;
        ok = false;
        status = "starting";
        ready = new CountDownLatch(1);
        MAIN.post(() -> {
            try {
                if (wv != null) { try { wv.destroy(); } catch (Throwable ignored) { } }
                wv = new WebView(app);
                WebSettings s = wv.getSettings();
                s.setJavaScriptEnabled(true);
                s.setDomStorageEnabled(true);
                s.setUserAgentString("Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36");
                try {
                    if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST))
                        androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, java.util.Collections.<String>emptySet());
                } catch (Throwable ignored) { }
                wv.addJavascriptInterface(new Bridge(), "IDMPO");
                wv.setWebViewClient(new WebViewClient() {
                    @Override public void onPageFinished(WebView v, String u) { v.evaluateJavascript("window.__init()", null); }
                });
                String html;
                try (InputStream in = app.getAssets().open("potoken.html")) {
                    java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
                    html = b.toString("UTF-8");
                }
                wv.loadDataWithBaseURL("https://www.youtube.com/", html, "text/html", "utf-8", null);
            } catch (Throwable e) {
                status = "page: " + e;
                ready.countDown();
            }
        });
    }

    private static final class Bridge {
        @JavascriptInterface public void ready(String s) { ok = true; status = "ready"; ready.countDown(); }
        @JavascriptInterface public void fail(String s) { ok = false; status = s; ready.countDown(); }
        @JavascriptInterface public void res(String key, String token, String err) {
            out.put(key, new String[]{token, err});
            CountDownLatch l = waits.get(key);
            if (l != null) l.countDown();
        }
    }

    /** A token for this identifier (visitor identity or video id), or "" when none could be made within the time. */
    static String get(String identifier, int waitMs) {
        if (identifier == null || identifier.isEmpty() || app == null) return "";
        try {
            long t0 = System.currentTimeMillis();
            if (!ready.await(waitMs, TimeUnit.MILLISECONDS) || !ok) return "";
            long left = Math.max(500, waitMs - (System.currentTimeMillis() - t0));
            final String key;
            synchronized (PoToken.class) { key = "k" + (++seq); }
            CountDownLatch l = new CountDownLatch(1);
            waits.put(key, l);
            final String js = "window.__mint(" + org.json.JSONObject.quote(key) + "," + org.json.JSONObject.quote(identifier) + ")";
            MAIN.post(() -> { try { if (wv != null) wv.evaluateJavascript(js, null); } catch (Throwable ignored) { } });
            boolean got = l.await(left, TimeUnit.MILLISECONDS);
            waits.remove(key);
            String[] r = out.remove(key);
            if (!got || r == null) { status = "mint timeout"; return ""; }
            if (r[0] == null || r[0].isEmpty()) { status = "mint: " + r[1]; return ""; }
            status = "ready";
            return r[0];
        } catch (Throwable e) {
            return "";
        }
    }
}
