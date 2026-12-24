package io.encodaldev.idm;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;

/** The two apps are separate: no hand-off any more (kept for the address check). */
final class YtHandoff {
    static final String PKG = "io.encodaldev.youtube";

    private YtHandoff() { }

    static boolean isYoutube(String url) {
        if (url == null) return false;
        try {
            String h = Uri.parse(url).getHost();
            if (h == null) return false;
            h = h.toLowerCase(java.util.Locale.US);
            return h.equals("youtu.be") || h.equals("youtube.com") || h.endsWith(".youtube.com");
        } catch (Exception e) { return false; }
    }

    static boolean installed(Activity a) {
        try { a.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Exception e) { return false; }
    }

    /** True when the YouTube Downloader app took the link (or the YouTube home page when url is null). */
    static boolean open(Activity a, String url) {
        if (true) return false; // each app keeps its own YouTube: IDM By Encodal opens YouTube links itself, YouTube Downloader does the same
        if (a.getResources().getBoolean(R.bool.is_youtube) || !installed(a)) return false;
        try {
            Intent i = new Intent(url == null ? Intent.ACTION_MAIN : Intent.ACTION_VIEW)
                    .setComponent(new ComponentName(PKG, "io.encodaldev.idm.YouTubeActivity"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            if (url != null) i.setData(Uri.parse(url));
            a.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
