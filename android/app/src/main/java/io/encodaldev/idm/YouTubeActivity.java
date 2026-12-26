package io.encodaldev.idm;

import android.app.Activity;
import android.app.PictureInPictureParams;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Rational;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.util.Locale;

/**
 * YouTube inside the app: ads and pop-ups removed, keeps playing in the background (screen off / other app),
 * mini player (picture-in-picture), and a Download button for the video that is open.
 */
public class YouTubeActivity extends Activity {
    private static final String MOBILE_UA = "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Mobile Safari/537.36";
    private static final String[] BLOCK_HOSTS = {"doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.", "google-analytics.com",
            "googletagmanager.com", "googletagservices.com", "2mdn.net", "imasdk.googleapis.com", "ads.youtube.com", "static.doubleclick.net"};
    private static final String[] BLOCK_PATHS = {"/pagead/", "/api/stats/ads", "/ptracking", "/get_midroll_info", "/youtubei/v1/player/ad_break", "ad_break", "/api/stats/atr",
            "/pagead/viewthroughconversion", "adformat=", "&ad_type=", "/ads/ga-audiences", "/pagead", "/api/stats/qoe?", "adunit", "/ad_data_204", "&adtype", "doubleclick"};

    /** Strips ads out of YouTube's own data before the player reads it: no ad is requested, queued or shown. */
    private static final String AD_STRIP = "(function(){if(window.__adstrip)return;window.__adstrip=1;"
            + "var ADK={adPlacements:1,playerAds:1,adSlots:1};"
            + "var ADI=/^(adSlotRenderer|promotedSparklesWebRenderer|promotedVideoRenderer|compactPromotedVideoRenderer|displayAdRenderer|inFeedAdLayoutRenderer|brandVideoSingletonRenderer|bannerPromoRenderer|statementBannerRenderer|companionAdRenderer|playerLegacyDesktopWatchAdsRenderer|promotedSparklesTextSearchRenderer|searchPyvRenderer|adBreakServiceRenderer|actionCompanionAdRenderer|videoMastheadAdV3Renderer|primetimePromoRenderer)$/;"
            + "function hasAd(o,d){if(!o||typeof o!=='object')return false;for(var k in o){if(ADI.test(k))return true;if(d>0&&o[k]&&typeof o[k]==='object'&&hasAd(o[k],d-1))return true}return false}"
            + "function clean(o,d){if(!o||typeof o!=='object'||d>16)return;"
            + "if(Array.isArray(o)){for(var i=o.length-1;i>=0;i--){var it=o[i];if(it&&typeof it==='object'){if(hasAd(it,3)){o.splice(i,1);continue}clean(it,d+1)}}return}"
            + "for(var k in o){if(ADK[k]){if(Array.isArray(o[k]))o[k]=[];else delete o[k];continue}var c=o[k];if(c&&typeof c==='object')clean(c,d+1)}}"
            + "var op=JSON.parse;JSON.parse=function(){var r=op.apply(this,arguments);if(r&&typeof r==='object'){try{clean(r,0)}catch(e){}}return r};"
            + "try{var oj=Response.prototype.json;Response.prototype.json=function(){return oj.call(this).then(function(r){try{clean(r,0)}catch(e){}return r})}}catch(e){}"
            + "['ytInitialPlayerResponse','ytInitialData'].forEach(function(n){var v;try{Object.defineProperty(window,n,{configurable:true,get:function(){return v},set:function(x){try{clean(x,0)}catch(e){}v=x}})}catch(e){}});"
            + "})();";

    private static final String JS = "(function(){if(window.__idm)return;window.__idm=1;"
            + "var st=document.createElement('style');st.textContent="
            + "'ytm-promoted-sparkles-web-renderer,ytm-promoted-video-renderer,ytm-companion-ad-renderer,ytm-ad-slot-renderer,ytm-banner-promo-renderer,"
            + "ytm-statement-banner-renderer,ytm-mealbar-promo-renderer,ytm-upsell-dialog-renderer,ytm-display-ad-renderer,ytm-in-feed-ad-layout-renderer,"
            + "ytm-brand-video-singleton-renderer,ytm-rich-item-renderer:has(ytm-ad-slot-renderer),.ytp-ad-overlay-container,.ytp-ad-module,.video-ads,#player-ads,"
            + "ytm-pivot-bar-item-renderer:has(a[href*=\"/premium\"]),.ytm-open-app-banner,.open-app-banner,ytm-app-banner-renderer,ytm-consent-bump-v2-renderer{display:none!important}"
            + "html.idm-pip video{position:fixed!important;top:0!important;left:0!important;width:100vw!important;height:100vh!important;z-index:2147483647!important;background:#000!important;object-fit:contain!important}"
            + "html.idm-pip #player,html.idm-pip #player-container-id,html.idm-pip .player-container,html.idm-pip .player-size,html.idm-pip .html5-video-player,html.idm-pip .html5-video-container,html.idm-pip ytm-custom-control,html.idm-pip ytm-watch,html.idm-pip .watch-page-content,html.idm-pip ytm-single-column-watch-next-results-renderer,html.idm-pip #app,html.idm-pip ytm-app,html.idm-pip .page-container{contain:none!important;transform:none!important;filter:none!important;overflow:visible!important}"
            + "html.idm-pip body{overflow:hidden!important}"
            + "html.idm-pip .ytp-chrome-top,html.idm-pip .ytp-chrome-bottom,html.idm-pip .ytp-gradient-top,html.idm-pip .ytp-gradient-bottom,html.idm-pip .ytp-pause-overlay,html.idm-pip .ytp-ce-element,html.idm-pip .ytp-cued-thumbnail-overlay,html.idm-pip .player-controls-background-container,html.idm-pip .player-controls-content,html.idm-pip .ytp-overlays-container,html.idm-pip .ytp-spinner,html.idm-pip .ytp-bezel,html.idm-pip .ytp-autonav-endscreen,html.idm-pip .ytp-endscreen-content,html.idm-pip [class*=player-controls]{display:none!important}"
            + "html.idm-pip body>*:not(:has(video)){visibility:hidden!important}html.idm-pip video{visibility:visible!important}"
            + "@media (max-height:320px) and (max-width:600px){html video{position:fixed!important;top:0!important;left:0!important;width:100vw!important;height:100vh!important;z-index:2147483647!important;background:#000!important;object-fit:contain!important}"
            + "html #player,html #player-container-id,html .player-container,html .player-size,html .html5-video-player,html .html5-video-container,html ytm-custom-control,html ytm-watch,html .watch-page-content,html ytm-single-column-watch-next-results-renderer,html #app,html ytm-app,html .page-container{contain:none!important;transform:none!important;filter:none!important}"
            + "html body{overflow:hidden!important}"
            + "html .ytp-chrome-top,html .ytp-chrome-bottom,html .ytp-gradient-top,html .ytp-gradient-bottom,html .ytp-pause-overlay,html .ytp-ce-element,html .ytp-cued-thumbnail-overlay,html .player-controls-background-container,html .player-controls-content,html .ytp-overlays-container,html .ytp-spinner,html .ytp-bezel,html .ytp-autonav-endscreen,html .ytp-endscreen-content,html [class*=player-controls]{display:none!important}"
            + "html body>*{visibility:hidden!important}html video{visibility:visible!important}}';"
            + "document.documentElement.appendChild(st);"
            // the page believes it is always visible, so it never pauses in the background
            + "try{Object.defineProperty(document,'hidden',{get:function(){return false}});Object.defineProperty(document,'visibilityState',{get:function(){return 'visible'}});}catch(e){}"
            + "try{Object.defineProperty(document,'webkitHidden',{get:function(){return false}});Object.defineProperty(document,'webkitVisibilityState',{get:function(){return 'visible'}});document.hasFocus=function(){return true};}catch(e){}"
            + "['visibilitychange','webkitvisibilitychange','blur','freeze','pause'].forEach(function(n){document.addEventListener(n,function(e){if(n==='pause'&&e.target&&e.target.tagName==='VIDEO'){if((Date.now()-(window.__lt||0))<1500){window.__userPause=1;return}if((window.__bg||window.__pip)&&!window.__userPause&&window.__wasPlaying){try{e.target.play()}catch(x){}}return}if(n==='blur'&&e.target!==document&&e.target!==window)return;e.stopImmediatePropagation()},true)});"
            + "window.addEventListener('blur',function(e){if(e.target===window)e.stopImmediatePropagation()},true);"
            + "window.addEventListener('pagehide',function(e){e.stopImmediatePropagation()},true);"
            + "['touchstart','mousedown','click'].forEach(function(n){window.addEventListener(n,function(){window.__lt=Date.now()},true)});"
            + "document.addEventListener('play',function(e){if(e.target&&e.target.tagName==='VIDEO')window.__userPause=0},true);"
            + "function q(s){return document.querySelector(s)}"
            + "function tick(){try{var p=q('.html5-video-player'),v=q('video.html5-main-video')||q('video');"
            + "var ad=p&&(p.classList.contains('ad-showing')||p.classList.contains('ad-interrupting')||q('.ytp-ad-player-overlay,.ytp-ad-text'));"
            + "if(ad&&v){v.muted=true;if(isFinite(v.duration)&&v.duration>0){v.currentTime=v.duration}v.playbackRate=16;window.__adSeen=1}"
            + "else if(v&&window.__adSeen){v.muted=false;v.playbackRate=1;window.__adSeen=0}"
            + "var sk=q('.ytp-skip-ad-button,.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad button,button[class*=skip-ad]');if(sk)sk.click();"
            + "var cl=q('.ytp-ad-overlay-close-button,.ytp-ad-overlay-close-container');if(cl)cl.click();"
            + "var dd=q('ytm-upsell-dialog-renderer button,ytm-mealbar-promo-renderer button[aria-label*=\"ismiss\"],ytm-mealbar-promo-renderer .mealbar-promo-renderer-dismiss-button button,tp-yt-paper-dialog #dismiss-button button,.ytm-confirm-dialog-renderer button');"
            + "if(dd&&!/Sign in|Subscribe/i.test(dd.textContent||''))dd.click();"
            + "if(v){if(!v.paused)window.__wasPlaying=1;if((window.__bg||window.__pip)&&v.paused&&window.__wasPlaying&&!window.__userPause&&!v.ended)v.play()}"
            + "if(window.IDMYT&&v){IDMYT.state(!v.paused&&!v.ended,v.videoWidth||0,v.videoHeight||0);IDMYT.pos(v.currentTime||0);if(!window.__pip){var r=v.getBoundingClientRect();IDMYT.rect(r.left,r.top,r.width,r.height,window.innerWidth||1)}}}catch(e){}}"
            + "setInterval(tick,600);})();";

    private WebView wv;
    private TextView titleView;
    private ProgressBar bar;
    private volatile boolean playing;
    private volatile int vw = 16, vh = 9;
    private LinearLayout top;
    private String pageTitle = "YouTube";
    private BroadcastReceiver rx;

    @Override
    protected void onCreate(Bundle b) {
        SitesActivity.warmLogos(this);
        super.onCreate(b);
        Gallery.apply(this);
        if (getClass() == YouTubeActivity.class) UpdateCheck.run(this);
        getWindow().setStatusBarColor(0xFF0F0F0F);
        getWindow().setNavigationBarColor(0xFF0F0F0F);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(0xFF0F0F0F);

        top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(6), dp(6), dp(8), dp(6));
        top.setBackgroundColor(0xFF0F0F0F);
        top.addView(ibtn(Ico.BACK, 0xFFFFFFFF, v -> onBackPressed()));
        Ico logo = new Ico(this, Ico.YT);
        logo.color(0xFFFF2D2D);
        top.addView(logo, new LinearLayout.LayoutParams(dp(36), dp(32)));
        titleView = new TextView(this);
        titleView.setText("YouTube · no ads");
        titleView.setTextColor(Color.WHITE);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleView.setPadding(dp(10), 0, dp(6), 0);
        top.addView(titleView, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(ibtn(Ico.DOWNLOAD, 0xFF60A5FA, v -> download()));
        headBtn = ibtn(Ico.HEADSET, bgWanted() ? 0xFF34D399 : 0xFF9CA3AF, v -> goBackgroundAudio());
        top.addView(headBtn);
        top.addView(ibtn(Ico.PIP, 0xFFFFFFFF, v -> enterPip()));
        PyEngine.warm(this);
        PoToken.warm(this);
        shortcutMode = getIntent().getBooleanExtra("shortcut", false);
        top.addView(ibtn(Ico.DLIST, 0xFFFBBF24, v -> showDownloaded()));
        top.addView(ibtn(Ico.HOME, 0xFFFFFFFF, v -> wv.loadUrl("https://m.youtube.com/")));
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));

        bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(100);
        root.addView(bar, new LinearLayout.LayoutParams(-1, dp(2)));

        // a WebView that never believes it is hidden: that is what keeps YouTube playing with the screen off
        wv = new WebView(this) {
            @Override protected void onWindowVisibilityChanged(int v) { super.onWindowVisibilityChanged(View.VISIBLE); }

            @Override protected void onVisibilityChanged(View changed, int v) { super.onVisibilityChanged(changed, View.VISIBLE); }
        };
        wvHost = new FrameLayout(this);
        wvHost.setClipChildren(true);
        wvHost.setBackgroundColor(Color.BLACK);
        wvHost.addView(wv, new FrameLayout.LayoutParams(-1, -1));
        wvHost.addOnLayoutChangeListener((hv, hl, ht, hr, hb, ol, ot, orr, ob) -> {
            if (!pipOn && !isInPictureInPictureMode()) { fullW = hr - hl; fullH = hb - ht; }
            else applyPipTransform();
        });
        buildOffline();
        root.addView(wvHost, new LinearLayout.LayoutParams(-1, 0, 1));
        if (!shortcutMode) {
            navBar = Nav.bar(this, Nav.YOUTUBE);
            root.addView(navBar);
        }
        setContentView(root);

        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(MOBILE_UA);
        // Google refuses sign-in when the app's package name is sent as X-Requested-With; send nothing
        try {
            if (androidx.webkit.WebViewFeature.isFeatureSupported(androidx.webkit.WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST))
                androidx.webkit.WebSettingsCompat.setRequestedWithHeaderOriginAllowList(s, java.util.Collections.<String>emptySet());
        } catch (Throwable ignored) { }
        s.setLoadWithOverviewMode(true);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true);
        if (Build.VERSION.SDK_INT >= 26) wv.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);
        wv.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void pos(double t) { lastPos = t; }

            @JavascriptInterface
            public void rect(double l, double t, double w, double h, double iw) {
                if (pipOn || w < 40 || h < 40 || iw <= 0) return;
                double k = fullW > 0 ? fullW / iw : getResources().getDisplayMetrics().density;
                pvx = (float) (l * k); pvy = (float) (t * k); pvw = (float) (w * k); pvh = (float) (h * k);
            }

            @JavascriptInterface
            public void state(boolean p, int w, int h) {
                boolean changed = p != playing;
                playing = p;
                if (w > 0 && h > 0) { vw = w; vh = h; }
                if (changed) runOnUiThread(() -> {
                    BgPlayService.refresh(YouTubeActivity.this, pageTitle, playing);
                    pipParams();
                    if (playing) prefetchAudio();
                });
            }
        }, "IDMYT");
        // The page this screen shows is signed in and trusted by YouTube. When YouTube refuses the app's own look-ups, the same
        // question is asked from inside this page, with its cookies and visitor identity.
        wv.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public void done(String key, String text) {
                java.util.concurrent.CountDownLatch l = PAGE_WAIT.get(key);
                if (l != null) { PAGE_ANS.put(key, text == null ? "" : text); l.countDown(); }
            }
        }, "IDMASK");
        Extractor.pageAsk = (url, clientName, clientVersion, body) -> {
            final String key = Long.toString(System.nanoTime());
            final java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
            PAGE_WAIT.put(key, l);
            final String js = "(function(){try{var b=JSON.parse(" + org.json.JSONObject.quote(body) + ");"
                    + "try{var vd=window.ytcfg&&ytcfg.get&&ytcfg.get('VISITOR_DATA');if(vd)b.context.client.visitorData=vd}catch(e){}"
                    + "fetch(" + org.json.JSONObject.quote(url) + ",{method:'POST',credentials:'include',headers:{'Content-Type':'application/json','X-YouTube-Client-Name':" + org.json.JSONObject.quote(clientName)
                    + ",'X-YouTube-Client-Version':" + org.json.JSONObject.quote(clientVersion) + "},body:JSON.stringify(b)}).then(function(r){return r.text()}).then(function(t){IDMASK.done('" + key + "',t)}).catch(function(e){IDMASK.done('" + key + "','')})}catch(e){IDMASK.done('" + key + "','')}})()";
            runOnUiThread(() -> { try { wv.evaluateJavascript(js, null); } catch (Throwable t) { l.countDown(); } });
            try { l.await(9, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
            PAGE_WAIT.remove(key);
            return PAGE_ANS.remove(key);
        };
        wv.postDelayed(pfLoop, 1500);
        wv.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onCreateWindow(WebView view, boolean dialog, boolean userGesture, android.os.Message resultMsg) {
                // links that ask for a new window open in this same screen
                WebView tmp = new WebView(YouTubeActivity.this);
                tmp.setWebViewClient(new WebViewClient() {
                    @Override public boolean shouldOverrideUrlLoading(WebView v2, WebResourceRequest rq) { wv.loadUrl(rq.getUrl().toString()); v2.destroy(); return true; }
                });
                ((WebView.WebViewTransport) resultMsg.obj).setWebView(tmp);
                resultMsg.sendToTarget();
                return true;
            }

            private View custom;
            private CustomViewCallback cb;

            @Override public void onProgressChanged(WebView v, int p) {
                bar.setProgress(p);
                bar.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override public void onReceivedTitle(WebView v, String t) {
                if (t != null && !t.isEmpty()) {
                    pageTitle = t.replace(" - YouTube", "");
                    titleView.setText(pageTitle);
                    BgPlayService.refresh(YouTubeActivity.this, pageTitle, playing);
                }
            }

            @Override public void onShowCustomView(View v, CustomViewCallback c) {
                custom = v;
                cb = c;
                ((ViewGroup) getWindow().getDecorView()).addView(v, new FrameLayout.LayoutParams(-1, -1));
                top.setVisibility(View.GONE);
                getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
                setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            }

            @Override public void onHideCustomView() {
                if (custom != null) ((ViewGroup) getWindow().getDecorView()).removeView(custom);
                custom = null;
                if (cb != null) cb.onCustomViewHidden();
                top.setVisibility(View.VISIBLE);
                getWindow().getDecorView().setSystemUiVisibility(0);
                setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            }
        });
        wv.setWebViewClient(new WebViewClient() {
            @Override public void onReceivedError(WebView v, WebResourceRequest r, android.webkit.WebResourceError e) {
                if (r.isForMainFrame() && !online()) showOffline(true);
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String raw = r.getUrl().toString();
                String u = raw.toLowerCase(Locale.US);
                if (u.startsWith("http://") || u.startsWith("https://")) return false;   // every page and video stays inside this screen
                // app links (vnd.youtube:ID, intent://...) are turned into normal pages so nothing opens the YouTube app
                try {
                    if (u.startsWith("vnd.youtube:") || u.startsWith("vnd.youtube.launch:")) {
                        String id = raw.substring(raw.indexOf(':') + 1).replace("//", "");
                        int q = id.indexOf('?'); if (q > 0) id = id.substring(0, q);
                        v.loadUrl("https://m.youtube.com/watch?v=" + id);
                    } else if (u.startsWith("intent:")) {
                        String fb = null;
                        int k = raw.indexOf("S.browser_fallback_url=");
                        if (k > 0) { fb = raw.substring(k + 23); int e = fb.indexOf(';'); if (e > 0) fb = fb.substring(0, e); fb = java.net.URLDecoder.decode(fb, "UTF-8"); }
                        if (fb != null && fb.startsWith("http")) v.loadUrl(fb);
                        else if (raw.contains("youtube.com") || raw.contains("youtu.be")) v.loadUrl("https://" + raw.substring(9, raw.indexOf('#') > 0 ? raw.indexOf('#') : raw.length()));
                    }
                } catch (Exception ignored) { }
                return true;
            }

            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                String u = r.getUrl().toString().toLowerCase(Locale.US);
                String host = r.getUrl().getHost() == null ? "" : r.getUrl().getHost().toLowerCase(Locale.US);
                boolean block = false;
                for (String h : BLOCK_HOSTS) if (host.contains(h)) { block = true; break; }
                if (!block && (host.contains("youtube.com") || host.contains("googlevideo.com"))) {
                    for (String p : BLOCK_PATHS) if (u.contains(p)) { block = true; break; }
                }
                return block ? new WebResourceResponse("text/plain", "utf-8", new ByteArrayInputStream(new byte[0])) : null;
            }

            @Override public void doUpdateVisitedHistory(WebView v, String u, boolean reload) {
                super.doUpdateVisitedHistory(v, u, reload);
                // start reading the quality list while the video plays, so the download sheet opens instantly
                if (u != null && (u.contains("/watch") || u.contains("/shorts/"))) Resolver.prefetch(YouTubeActivity.this, u);
            }

            @Override public void onPageStarted(WebView v, String u, Bitmap f) {
                v.evaluateJavascript(AD_STRIP, null);
                v.evaluateJavascript(JS, null);
            }

            @Override public void onPageFinished(WebView v, String u) {
                v.evaluateJavascript(AD_STRIP, null);
                v.evaluateJavascript(JS, null);
            }
        });

        rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if (BgPlayService.CLOSE.equals(a)) { finish(); return; }
                if (BgPlayService.NEXT.equals(a)) {
                    wv.evaluateJavascript("(function(){var b=document.querySelector('.ytp-next-button,button[aria-label*=Next],.player-controls-middle button[aria-label*=Next]');if(b&&b.offsetParent!==null){b.click();return}var v=document.querySelector('video');if(v&&v.duration)v.currentTime=v.duration-0.2})()", null);
                    return;
                }
                if (BgPlayService.MUTE.equals(a)) {
                    ytMuted = !ytMuted;
                    try { if (bgMp != null) bgMp.setVolume(ytMuted ? 0f : 1f); } catch (Exception ignored) { }
                    wv.evaluateJavascript("var v=document.querySelector('video');if(v)v.muted=" + ytMuted, null);
                    pushState();
                    return;
                }
                if (BgPlayService.LOOP.equals(a)) {
                    ytLoop = !ytLoop;
                    wv.evaluateJavascript("var v=document.querySelector('video');if(v)v.loop=" + ytLoop, null);
                    pushState();
                    return;
                }
                if (nativeOn && bgMp != null) {
                    try { if (bgMp.isPlaying()) bgMp.pause(); else bgMp.start(); } catch (Exception ignored) { }
                    playing = bgMp.isPlaying();
                    BgPlayService.refresh(YouTubeActivity.this, pageTitle, playing);
                    return;
                }
                wv.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){if(v.paused){window.__userPause=0;v.play()}else{window.__userPause=1;v.pause()}}})()", null);
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction(BgPlayService.TOGGLE);
        f.addAction(BgPlayService.CLOSE);
        f.addAction(BgPlayService.NEXT);
        f.addAction(BgPlayService.MUTE);
        f.addAction(BgPlayService.LOOP);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(rx, f, Context.RECEIVER_NOT_EXPORTED); else registerReceiver(rx, f);

        BgPlayService.target = YouTubeActivity.class;
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, 7);
        String start = linkOf(getIntent());
        if (start == null) start = getIntent().getStringExtra("url");
        wv.loadUrl(start == null || start.isEmpty() ? "https://m.youtube.com/" : start);
    }

    /** A youtube.com / youtu.be link opened from another app, as an address the page can load. */
    private static String linkOf(Intent in) {
        try {
            if (in == null) return null;
            Uri u;
            if (Intent.ACTION_SEND.equals(in.getAction())) {
                // a link shared from another app: take the YouTube address out of the text
                CharSequence t = in.getCharSequenceExtra(Intent.EXTRA_TEXT);
                if (t == null) return null;
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("https?://[^\\s]+").matcher(t);
                if (!m.find()) return null;
                u = Uri.parse(m.group());
            } else if (Intent.ACTION_VIEW.equals(in.getAction()) && in.getData() != null) {
                u = in.getData();
            } else return null;
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.US);
            if (host.equals("youtu.be")) {
                String id = u.getLastPathSegment();
                return id == null ? null : "https://m.youtube.com/watch?v=" + id + (u.getQuery() != null ? "&" + u.getQuery() : "");
            }
            if (host.endsWith("youtube.com")) return u.buildUpon().authority("m.youtube.com").build().toString();
        } catch (Exception ignored) { }
        return null;
    }

    private Ico headBtn;
    private boolean ytMuted, ytLoop;
    private FrameLayout wvHost;
    private View navBar;
    private boolean shortcutMode;

    /** Shortcut mode: the videos downloaded so far, playable right here without opening the main app. */
    private void showDownloaded() {
        startActivity(new Intent(this, YtDownloadsActivity.class).putExtra("all", !shortcutMode));
    }    private boolean pipOn;
    private int fullW, fullH;
    private float pvx, pvy, pvw, pvh;

    /** The mini window shows the YouTube page itself with only the video visible: pure CSS (class idm-pip), the page simply gets the small window as its viewport. No scaling tricks. */
    private void prepPip() { pipOn = true; }

    private void applyPipTransform() { }

    private void leavePip() {
        pipOn = false;
        if (wv == null) return;
        wv.setScaleX(1f); wv.setScaleY(1f); wv.setTranslationX(0f); wv.setTranslationY(0f);
        wv.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
    }

    private Rational pipRatio() {
        if (pvw > 0 && pvh > 0) {
            float r = Math.max(0.42f, Math.min(2.39f, pvw / pvh));
            return new Rational(Math.round(r * 1000), 1000);
        }
        return new Rational(Math.max(1, Math.min(vw, vh * 2)), Math.max(1, vh));
    }
    private String ytMode = "audio";
    private void pushState() { BgPlayService.state(this, ytMode, ytMuted, ytLoop); }

    @Override
    protected void onNewIntent(Intent in) {
        super.onNewIntent(in);
        setIntent(in);
        String lk = linkOf(in);
        if (lk != null && wv != null) wv.loadUrl(lk);
        if (in.getBooleanExtra("pipnow", false)) { in.removeExtra("pipnow"); enterPip(); }
    }

    /** Background AUDIO mode: leave the app now, sound only. */
    private void goBackgroundAudio() {
        ytMode = "audio";
        Prefs.putBool(this, "bgplay", true);
        headBtn.color(0xFF34D399);
        pushState();
        Toast.makeText(this, "Background audio — keeps playing with the screen off", Toast.LENGTH_SHORT).show();
        moveTaskToBack(true);
    }

    private Ico ibtn(int kind, int color, View.OnClickListener l) {
        Ico i = new Ico(this, kind);
        i.color(color);
        i.setPadding(dp(9), dp(9), dp(9), dp(9));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(0x26FFFFFF);
        g.setStroke(dp(1), 0x22FFFFFF);
        i.setBackground(g);
        i.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
        lp.leftMargin = dp(6);
        i.setLayoutParams(lp);
        return i;
    }

    private boolean bgWanted() { return Prefs.getBool(this, "bgplay", true); }

    private void toggleBg() {
        boolean on = !bgWanted();
        Prefs.putBool(this, "bgplay", on);
        headBtn.color(on ? 0xFF34D399 : 0xFF9CA3AF);
        Toast.makeText(this, on ? "Background play ON — keeps playing when you leave the app" : "Background play OFF", Toast.LENGTH_SHORT).show();
    }

    private TextView btn(String t, int color, View.OnClickListener l) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 21);
        v.setGravity(Gravity.CENTER);
        v.setPadding(dp(12), dp(4), dp(12), dp(4));
        v.setOnClickListener(l);
        return v;
    }

    private void download() {
        String u = wv.getUrl();
        if (u != null && u.contains("list=") && u.contains("/playlist")) {
            startActivity(new Intent(this, YtSheetActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.parse(u)).putExtra("details", true).putExtra("playlist", true).putExtra("priv", shortcutMode));
            overridePendingTransition(0, 0);
            return;
        }
        if (u == null || !(u.contains("watch") || u.contains("shorts") || u.contains("youtu.be"))) {
            Toast.makeText(this, "Open a video first, then tap ⬇", Toast.LENGTH_SHORT).show();
            return;
        }
        startActivity(new Intent(this, YtSheetActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.parse(u)).putExtra("details", true).putExtra("priv", shortcutMode));
        overridePendingTransition(0, 0);
    }

    private void pipParams() {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            PictureInPictureParams.Builder pb = new PictureInPictureParams.Builder().setAspectRatio(pipRatio());
            java.util.ArrayList<android.app.RemoteAction> acts = new java.util.ArrayList<>();
            acts.add(new android.app.RemoteAction(android.graphics.drawable.Icon.createWithResource(this, playing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play),
                    playing ? "Pause" : "Play", "Play / pause",
                    android.app.PendingIntent.getBroadcast(this, 5, new Intent(BgPlayService.TOGGLE).setPackage(getPackageName()), android.app.PendingIntent.FLAG_IMMUTABLE | android.app.PendingIntent.FLAG_UPDATE_CURRENT)));
            pb.setActions(acts);
            if (Build.VERSION.SDK_INT >= 31) pb.setAutoEnterEnabled(false);
            setPictureInPictureParams(pb.build());
        } catch (Exception ignored) { }
    }

    /** Mini window: the video opens in the app's own player (a real video surface, never black) and shrinks into picture-in-picture. */
    private void enterPip() {
        if (Build.VERSION.SDK_INT < 26) { Toast.makeText(this, "Mini player needs Android 8 or newer", Toast.LENGTH_SHORT).show(); return; }
        enterPagePip();
    }

    private void openMini() {
        try {
            wv.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){window.__userPause=1;v.pause()}})()", null);
            java.util.ArrayList<String> u1 = new java.util.ArrayList<>(), n1 = new java.util.ArrayList<>();
            u1.add(vidUrl); n1.add(pageTitle == null ? "YouTube" : pageTitle);
            Intent in = new Intent(this, YtPlayerActivity.class)
                    .putStringArrayListExtra("uris", u1).putStringArrayListExtra("names", n1)
                    .putExtra("headers", vidHdr).putExtra("pipnow", true);
            if (!vidAudio.isEmpty()) in.putExtra("audio_uri", vidAudio);
            startActivity(in);
        } catch (Exception e) {
            enterPagePip();
        }
    }

    /** Fallback: show the page's own player in the mini window. */
    private void enterPagePip() {
        try {
            ytMode = "pip";
            pushState();
            // style the page for the small window BEFORE it shrinks: no flash of YouTube controls, no waiting for the callback
            wv.evaluateJavascript("window.__pip=1;window.__userPause=0;document.documentElement.classList.add('idm-pip');var v=document.querySelector('video');if(v&&v.paused)v.play()", null);
            pipParams();
            prepPip();
            enterPictureInPictureMode(new PictureInPictureParams.Builder().setAspectRatio(pipRatio()).build());
        } catch (Exception e) {
            leavePip();
            Toast.makeText(this, "Allow picture-in-picture for this app in Android settings", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onUserLeaveHint() {
        // Home press: the sound keeps going natively (background audio); the mini window is opened with the PiP button

    }

    // ---- background playback: the page's own player is unreliable with the screen off, so the sound moves to a native player ----
    private AudioEngine bgMp;
    private volatile boolean nativeOn, stopped, resolving;
    private volatile double lastPos;
    private String audioFor = "", audioUrl = "", audioHdr = "";

    @Override
    protected void onStop() {
        super.onStop();
        stopped = true;
        if (wv != null) {
            wv.evaluateJavascript("window.__bg=1", null);
            wv.onResume();
            wv.resumeTimers();
        }
        if (bgWanted() && playing) {
            // the notification must start now, while the app is still allowed to start it
            BgPlayService.target = YouTubeActivity.class;
            BgPlayService.start(this);
            BgPlayService.refresh(this, pageTitle, true);
        }
        if (bgWanted() && playing && !nativeOn && !resolving) startNative();
    }

    @Override
    protected void onStart() {
        super.onStart();
        stopped = false;
        if (wv != null) wv.evaluateJavascript("window.__bg=0", null);
        if (nativeOn) stopNative(true);
        BgPlayService.stop(this);
    }

    /** Keeps the stream links of the current video ready, so the mini window opens instantly when asked. */
    private final Runnable pfLoop = new Runnable() {
        @Override public void run() {
            if (isFinishing() || wv == null) return;
            try {
                String u = wv.getUrl();
                if (u != null && !prefetching && !u.equals(audioFor) && !u.equals(vidFor) && (u.contains("watch") || u.contains("youtu.be") || u.contains("shorts"))) prefetchAudio();
            } catch (Throwable ignored) { }
            wv.postDelayed(this, 2500);
        }
    };

    private static final java.util.Map<String, java.util.concurrent.CountDownLatch> PAGE_WAIT = new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<String, String> PAGE_ANS = new java.util.concurrent.ConcurrentHashMap<>();
    private volatile boolean prefetching;
    private volatile String vidUrl = "", vidHdr = "", vidFor = "", vidAudio = "";

    /** Finds the audio stream of the current video in the background so that going to the background is instant. */
    private void prefetchAudio() {
        final String page = wv == null ? null : wv.getUrl();
        if (page == null || page.equals(audioFor) || prefetching || !(page.contains("watch") || page.contains("youtu.be") || page.contains("shorts"))) return;
        prefetching = true;
        new Thread(() -> {
            try {
                Extractor.Info in = Resolver.get(this, page, false);
                Extractor.Fmt best = null;
                for (Extractor.Fmt f : in.fmts) {
                    if (!f.audio || f.hls || f.url.isEmpty()) continue;
                    boolean m4a = f.ext.equals("m4a") || f.ext.equals("mp4");
                    boolean bm = best != null && (best.ext.equals("m4a") || best.ext.equals("mp4"));
                    if (best == null || (m4a && !bm) || (m4a == bm && f.size > best.size)) best = f;
                }
                Extractor.Fmt bv = null;
                for (Extractor.Fmt f : in.fmts) {
                    if (!f.video || !f.audio || f.url.isEmpty() || !f.audioUrl.isEmpty()) continue;
                    if (bv == null || (bv.hls && !f.hls) || (bv.hls == f.hls && f.size > bv.size)) bv = f;
                }
                vidAudio = "";
                if (bv != null) { vidUrl = bv.url; vidHdr = bv.headers; vidFor = page; }
                else if (best != null) {
                    // no ready-made video+sound file: pair a video-only stream with the audio stream (the player joins them)
                    Extractor.Fmt vo = null;
                    for (Extractor.Fmt f : in.fmts) {
                        if (!f.video || f.audio || f.hls || f.url.isEmpty()) continue;
                        boolean mp = f.ext.equals("mp4");
                        boolean pref = f.label.contains("720") || f.label.contains("480");
                        boolean vp = vo != null && vo.ext.equals("mp4");
                        boolean vpref = vo != null && (vo.label.contains("720") || vo.label.contains("480"));
                        if (vo == null || (mp && !vp) || (mp == vp && pref && !vpref) || (mp == vp && pref == vpref && f.size > vo.size)) vo = f;
                    }
                    if (vo != null) { vidUrl = vo.url; vidHdr = vo.headers; vidFor = page; vidAudio = best.url; }
                }
                if (best == null) { lastErr = "no audio stream found"; }
                else { audioUrl = best.url; audioHdr = best.headers; audioFor = page; lastErr = ""; }
            } catch (Throwable e) {
                lastErr = String.valueOf(e.getMessage());
            }
            prefetching = false;
        }).start();
    }

    private volatile String lastErr = "";

    private void startNative() {
        final String page = wv == null ? null : wv.getUrl();
        if (page == null || !(page.contains("watch") || page.contains("youtu.be") || page.contains("shorts"))) return;
        resolving = true;
        final double at0 = lastPos;
        new Thread(() -> {
            long t0 = System.currentTimeMillis();
            while (!page.equals(audioFor) && System.currentTimeMillis() - t0 < 25000) {
                if (!prefetching) prefetchAudio();
                try { Thread.sleep(400); } catch (InterruptedException ignored) { }
                if (!prefetching && !page.equals(audioFor) && !lastErr.isEmpty()) break;
            }
            if (!page.equals(audioFor)) {
                resolving = false;
                final String why = lastErr;
                runOnUiThread(() -> Toast.makeText(this, "Background audio could not start (" + why + ") — the video keeps playing in the page instead", Toast.LENGTH_LONG).show());
                return;
            }
            runOnUiThread(() -> beginNative(Math.max(lastPos, at0)));
        }).start();
    }

    private void beginNative(double pos) {
        resolving = false;
        if (!stopped || nativeOn || isInPictureInPictureMode()) return; // user came back / mini window is showing the video
        try {
            java.util.Map<String, String> hm = new java.util.HashMap<>();
            for (String line : audioHdr.split("\n")) {
                int i = line.indexOf(':');
                if (i > 0) hm.put(line.substring(0, i).trim(), line.substring(i + 1).trim());
            }
            bgMp = new AudioEngine(this, Uri.parse(audioUrl), hm, pos, () -> runOnUiThread(() -> {
                if (!stopped) { if (bgMp != null) bgMp.release(); bgMp = null; return; }
                nativeOn = true;
                playing = true;
                if (wv != null) wv.evaluateJavascript("(function(){var v=document.querySelector('video');if(v){window.__userPause=1;v.pause()}})()", null);
                BgPlayService.start(this);
                BgPlayService.refresh(this, pageTitle, true);
            }), () -> runOnUiThread(() -> { nativeOn = false; playing = false; BgPlayService.refresh(this, pageTitle, false); }),
               () -> runOnUiThread(() -> stopNative(false)));
        } catch (Exception e) {
            stopNative(false);
        }
    }

    /** Back in the app (or the native player failed): hand playback back to the page at the same second. */
    private void stopNative(boolean resume) {
        double pos = lastPos;
        boolean was = nativeOn && bgMp != null && bgMp.isPlaying();
        try { if (bgMp != null) { pos = bgMp.getCurrentPosition() / 1000.0; bgMp.release(); } } catch (Exception ignored) { }
        bgMp = null;
        nativeOn = false;
        if (wv != null) {
            final String js = "(function(){var v=document.querySelector('video');if(v){" + (resume ? "v.currentTime=" + pos + ";" : "") + "window.__userPause=" + (was || !resume ? 0 : 1) + ";" + (was || !resume ? "v.play();" : "") + "}})()";
            wv.evaluateJavascript(js, null);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        pipParams();
        if (wv != null) { wv.onResume(); wv.resumeTimers(); } // never pause the page
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, android.content.res.Configuration c) {
        super.onPictureInPictureModeChanged(inPip, c);
        top.setVisibility(inPip ? View.GONE : View.VISIBLE);
        if (navBar != null) navBar.setVisibility(inPip ? View.GONE : View.VISIBLE);
        bar.setVisibility(View.GONE);
        if (wv != null) { wv.onResume(); wv.resumeTimers(); }
        if (inPip) prepPip(); else leavePip();
        if (!inPip) { ytMode = "audio"; pushState(); }
        final String js = "window.__pip=" + (inPip ? 1 : 0) + ";window.__userPause=0;document.documentElement.classList." + (inPip ? "add" : "remove") + "('idm-pip');var v=document.querySelector('video');if(v&&" + inPip + "&&v.paused&&!window.__userPause)v.play()";
        wv.evaluateJavascript(js, null);
        wv.postDelayed(() -> { if (wv != null) wv.evaluateJavascript(js, null); }, 400);
        wv.postDelayed(() -> { if (wv != null) wv.evaluateJavascript(js, null); }, 1200);
    }

    @Override
    public void onBackPressed() {
        if (wv != null && wv.canGoBack()) wv.goBack(); else super.onBackPressed();
    }

    // no onPause on the web view: that is what keeps the sound going when the screen turns off

    // ------------------------------------------------------------------ no internet

    private LinearLayout offline;
    private android.net.ConnectivityManager.NetworkCallback netCb;

    private boolean online() {
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            android.net.Network n = cm.getActiveNetwork();
            android.net.NetworkCapabilities c = n == null ? null : cm.getNetworkCapabilities(n);
            return c != null && c.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) { return true; }
    }

    private void buildOffline() {
        offline = new LinearLayout(this);
        offline.setOrientation(LinearLayout.VERTICAL);
        offline.setGravity(Gravity.CENTER);
        offline.setBackgroundColor(0xFF0F0F0F);
        offline.setPadding(dp(28), dp(20), dp(28), dp(20));
        offline.setVisibility(View.GONE);
        offline.setClickable(true);
        Ico ic = new Ico(this, Ico.DLIST);
        ic.setBackground(roundBg(0xFF272727, 40));
        offline.addView(ic, new LinearLayout.LayoutParams(dp(80), dp(80)));
        TextView t1 = text("No internet connection", 19, Color.WHITE, true);
        t1.setGravity(Gravity.CENTER);
        t1.setPadding(0, dp(18), 0, dp(6));
        offline.addView(t1);
        TextView t2 = text("You can still watch the videos you already downloaded.", 14, 0xFFAAAAAA, false);
        t2.setGravity(Gravity.CENTER);
        offline.addView(t2);
        TextView go = text("Go to downloads", 15, Color.BLACK, true);
        go.setGravity(Gravity.CENTER);
        go.setBackground(roundBg(0xFF3EA6FF, 24));
        go.setOnClickListener(v -> showDownloaded());
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(dp(220), dp(46));
        gp.topMargin = dp(22);
        offline.addView(go, gp);
        TextView retry = text("Try again", 15, Color.WHITE, true);
        retry.setGravity(Gravity.CENTER);
        retry.setBackground(roundBg(0xFF272727, 24));
        retry.setOnClickListener(v -> { if (online()) { showOffline(false); if (wv != null) wv.reload(); } else Toast.makeText(this, "Still offline", Toast.LENGTH_SHORT).show(); });
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(dp(220), dp(46));
        rp.topMargin = dp(10);
        offline.addView(retry, rp);
        wvHost.addView(offline, new FrameLayout.LayoutParams(-1, -1));
        if (!online()) offline.setVisibility(View.VISIBLE);
        try {
            android.net.ConnectivityManager cm = (android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
            netCb = new android.net.ConnectivityManager.NetworkCallback() {
                @Override public void onAvailable(android.net.Network n) { runOnUiThread(() -> { if (offline != null && offline.getVisibility() == View.VISIBLE && online()) { showOffline(false); if (wv != null) wv.reload(); } }); }
                @Override public void onLost(android.net.Network n) { runOnUiThread(() -> { if (!online()) showOffline(true); }); }
            };
            cm.registerDefaultNetworkCallback(netCb);
        } catch (Exception ignored) { }
    }

    private void showOffline(boolean on) {
        if (offline != null) offline.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private TextView text(String t, int sp, int color, boolean bold) {
        TextView v = new TextView(this);
        v.setText(t);
        v.setTextSize(sp);
        v.setTextColor(color);
        if (bold) v.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return v;
    }

    private android.graphics.drawable.GradientDrawable roundBg(int color, int r) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(r));
        return g;
    }

    @Override
    protected void onDestroy() {
        Extractor.pageAsk = null;
        try { if (netCb != null) ((android.net.ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE)).unregisterNetworkCallback(netCb); } catch (Exception ignored) { }
        try { unregisterReceiver(rx); } catch (Exception ignored) { }
        try { if (bgMp != null) bgMp.release(); } catch (Exception ignored) { }
        nativeOn = false;
        BgPlayService.stop(this);
        if (wv != null) { ((ViewGroup) wv.getParent()).removeView(wv); wv.destroy(); wv = null; }
        super.onDestroy();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }
}
