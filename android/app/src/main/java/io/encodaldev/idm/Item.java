package io.encodaldev.idm;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.atomic.AtomicLongArray;

/** One download and everything needed to pause, resume and show it. */
final class Item {
    static final int QUEUED = 0, DOWNLOADING = 1, PAUSED = 2, DONE = 3, ERROR = 4, CANCELED = 5;

    final int id;
    volatile String url;
    volatile String name = "";
    volatile String mime = "application/octet-stream";
    volatile long total = -1;
    volatile int state = QUEUED;
    volatile String error = "";
    volatile int connections = 8;
    volatile boolean resumable;
    volatile boolean hls;
    volatile boolean gallery = true; // YouTube Downloader: save into the phone's Gallery folders
    volatile String uri = "";
    volatile String audioUrl = "";
    volatile String audioHeaders = "";
    volatile String phase = "";
    volatile String list = "", listThumb = ""; // playlist (series) this download belongs to
    volatile int ep;
    volatile String thumb = ""; // picture address shown before the file exists
    volatile String diag = ""; // result of the check after converting a stream to MP4
    volatile String chan = ""; // channel / uploader
    volatile boolean priv;        // saved inside the app only (YouTube shortcut)
    volatile long auxDone, auxTotal; // sound track fetched next to the picture track
    volatile boolean audioReady;
    volatile String page = "";    // the web page this came from; used to fetch fresh stream links when YouTube's links expire
    volatile String client = "";  // YouTube player client that issued the current link pair
    volatile long refreshedAt;
    volatile String headers = ""; // extra request headers (cookies, referer) needed by some sites
    final Object linkLock = new Object();

    static final class LinkSnap {
        final String url, headers, audioUrl, audioHeaders, client;
        LinkSnap(String url, String headers, String audioUrl, String audioHeaders, String client) {
            this.url = url == null ? "" : url;
            this.headers = headers == null ? "" : headers;
            this.audioUrl = audioUrl == null ? "" : audioUrl;
            this.audioHeaders = audioHeaders == null ? "" : audioHeaders;
            this.client = client == null ? "" : client;
        }
    }

    LinkSnap linkSnap() {
        synchronized (linkLock) {
            return new LinkSnap(url, headers, audioUrl, audioHeaders, client);
        }
    }
    volatile long[] segStart;
    volatile long[] segEnd;
    volatile AtomicLongArray segPos;
    long created = System.currentTimeMillis();
    long finishedAt;
    volatile boolean stop;
    volatile boolean cancel;
    volatile long singleDone; // used when the server does not allow ranges

    // screen-only values
    long lastDone;
    long lastTime;
    double speed;

    Item(int id, String url) {
        this.id = id;
        this.url = url;
    }

    long done() {
        AtomicLongArray p = segPos;
        long[] s = segStart;
        if (p == null || s == null) return auxDone;
        if (!resumable) return singleDone + auxDone;
        long d = 0;
        for (int i = 0; i < s.length; i++) d += Math.max(0, p.get(i) - s[i]);
        return d + auxDone;
    }

    boolean active() { return state == DOWNLOADING || state == QUEUED; }

    JSONObject toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("id", id).put("url", url).put("name", name).put("mime", mime).put("total", total)
                    .put("state", state).put("error", error).put("conns", connections).put("resumable", resumable).put("hls", hls)
                    .put("uri", uri).put("headers", headers).put("audioUrl", audioUrl).put("audioHeaders", audioHeaders).put("created", created).put("finished", finishedAt).put("list", list).put("lthumb", listThumb).put("ep", ep).put("thumb", thumb).put("priv", priv).put("gal", gallery).put("chan", chan).put("diag", diag).put("page", page).put("client", client);
            if (segStart != null && segPos != null) {
                JSONArray a = new JSONArray(), b = new JSONArray(), c = new JSONArray();
                for (int i = 0; i < segStart.length; i++) { a.put(segStart[i]); b.put(segEnd[i]); c.put(segPos.get(i)); }
                o.put("ss", a).put("se", b).put("sp", c);
            }
            return o;
        } catch (Exception e) {
            return null;
        }
    }

    static Item fromJson(JSONObject o) {
        try {
            Item it = new Item(o.getInt("id"), o.getString("url"));
            it.name = o.optString("name");
            it.mime = o.optString("mime", "application/octet-stream");
            it.total = o.optLong("total", -1);
            it.state = o.optInt("state");
            it.error = o.optString("error");
            it.connections = o.optInt("conns", 8);
            it.resumable = o.optBoolean("resumable");
            it.hls = o.optBoolean("hls");
            it.gallery = o.optBoolean("gal", true);
            it.uri = o.optString("uri");
            it.headers = o.optString("headers");
            it.audioUrl = o.optString("audioUrl");
            it.audioHeaders = o.optString("audioHeaders");
            it.created = o.optLong("created");
            it.finishedAt = o.optLong("finished");
            it.list = o.optString("list");
            it.listThumb = o.optString("lthumb");
            it.ep = o.optInt("ep");
            it.thumb = o.optString("thumb");
            it.priv = o.optBoolean("priv");
            it.chan = o.optString("chan");
            it.diag = o.optString("diag");
            it.page = o.optString("page");
            it.client = o.optString("client");
            if (o.has("ss")) {
                JSONArray a = o.getJSONArray("ss"), b = o.getJSONArray("se"), c = o.getJSONArray("sp");
                int n = a.length();
                it.segStart = new long[n];
                it.segEnd = new long[n];
                it.segPos = new AtomicLongArray(n);
                for (int i = 0; i < n; i++) { it.segStart[i] = a.getLong(i); it.segEnd[i] = b.getLong(i); it.segPos.set(i, c.getLong(i)); }
            }
            // a download that was running when the app was closed can be continued
            if (it.state == DOWNLOADING || it.state == QUEUED) it.state = PAUSED;
            return it;
        } catch (Exception e) {
            return null;
        }
    }
}
