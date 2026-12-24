package io.encodaldev.idm;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.atomic.AtomicLong;

import org.json.JSONObject;

/**
 * Looks for a newer version when the app opens (once per run, or on demand) and offers it in a dialog that downloads and
 * installs right there, so the person never has to leave the app. The download runs in 4 parts at once to be quick.
 */
final class UpdateCheck {
    private UpdateCheck() { }
    private static boolean done;
    private static final String BASE = "https://github.com/stalker-one/velociget/releases/latest/download/";
    private static final String API = "https://api.github.com/repos/stalker-one/velociget/releases?per_page=10";

    static void run(Activity a) { run(a, false, false); }

    static void run(Activity a, boolean force) { run(a, force, false); }

    private static HttpURLConnection openFollow(String url, long from, long to, int connectMs, int readMs) throws Exception {
        String cur = url;
        for (int i = 0; i < 8; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(connectMs);
            c.setReadTimeout(readMs);
            c.setRequestProperty("User-Agent", "IDM-By-Encodal");
            if (from >= 0) c.setRequestProperty("Range", "bytes=" + from + "-" + (to >= 0 ? to : ""));
            int code = c.getResponseCode();
            if (code >= 300 && code < 400 && c.getHeaderField("Location") != null) {
                cur = new URL(new URL(cur), c.getHeaderField("Location")).toString();
                c.disconnect();
                continue;
            }
            return c;
        }
        throw new java.io.IOException("Too many redirects");
    }

    private static String readText(String url) throws Exception {
        HttpURLConnection c = openFollow(url, -1, -1, 10000, 12000);
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new java.io.IOException("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                byte[] b = new byte[8192];
                int n;
                while ((n = in.read(b)) > 0) bo.write(b, 0, n);
                return bo.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    /** manual = the person asked ("Check for updates"): also say so when there is nothing new. */
    static void run(final Activity a, boolean force, final boolean manual) {
        if (done && !force && !manual) return;
        done = true;
        final String json = a.getString(R.string.update_json), apk = a.getString(R.string.update_apk);
        new Thread(() -> {
            long remote = 0, size = 0;
            String name = "", notes = "", url = BASE + apk;
            try {
                try {
                    JSONObject v = new JSONObject(readText(BASE + json));
                    remote = v.optLong("versionCode");
                    name = v.optString("versionName");
                    notes = v.optString("notes").trim();
                    size = v.optLong("size");
                } catch (Throwable first) {
                    org.json.JSONArray rels = new org.json.JSONArray(readText(API));
                    boolean found = false;
                    for (int i = 0; i < rels.length() && !found; i++) {
                        JSONObject r = rels.getJSONObject(i);
                        org.json.JSONArray as = r.optJSONArray("assets");
                        if (as == null) continue;
                        String apkFound = "", verFound = "";
                        long sz = 0;
                        for (int k = 0; k < as.length(); k++) {
                            JSONObject asset = as.getJSONObject(k);
                            String an = asset.optString("name");
                            if (an.equals(apk)) { apkFound = asset.optString("browser_download_url"); sz = asset.optLong("size"); }
                            if (an.equals(json)) verFound = asset.optString("browser_download_url");
                        }
                        if (apkFound.isEmpty()) continue;
                        url = apkFound;
                        size = sz;
                        notes = r.optString("body").trim();
                        if (!verFound.isEmpty()) {
                            try {
                                JSONObject v = new JSONObject(readText(verFound));
                                remote = v.optLong("versionCode");
                                name = v.optString("versionName");
                                if (v.has("notes")) notes = v.optString("notes").trim();
                            } catch (Throwable ignored) { }
                        }
                        found = true;
                    }
                    if (!found) throw first;
                }
                long mine = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).getLongVersionCode();
                if (remote > 0 && remote <= mine) {
                    if (manual) a.runOnUiThread(() -> Toast.makeText(a, "You're up to date", Toast.LENGTH_SHORT).show());
                    return;
                }
                final String fname = name, fnotes = notes, furl = url;
                final long fsize = size;
                a.runOnUiThread(() -> { if (!a.isFinishing() && !a.isDestroyed()) show(a, fname, fnotes, fsize, furl); });
            } catch (Throwable e) {
                if (manual) a.runOnUiThread(() -> Toast.makeText(a, "Could not check for updates", Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private static int dp(Context c, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    private static TextView text(Context c, String s, int sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        return t;
    }

    private static void show(final Activity a, String name, String notes, final long size, final String url) {
        boolean dk = Nav.dark(a);
        int txtColor = dk ? 0xFFE5EAF3 : 0xFF0F172A;
        int subColor = dk ? 0xFF93A0B8 : 0xFF64748B;
        int theme = dk ? android.R.style.Theme_DeviceDefault_Dialog_Alert : android.R.style.Theme_DeviceDefault_Light_Dialog_Alert;

        LinearLayout outer = new LinearLayout(a);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setPadding(dp(a, 22), dp(a, 8), dp(a, 22), 0);

        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        final TextView msg = text(a,
                (name.isEmpty() ? "Latest build" : "Version " + name)
                        + (size > 0 ? " · " + MainActivity.sizeText(size) : "")
                        + (notes.isEmpty() ? "" : "\n\n" + notes),
                14, txtColor, false);
        sv.addView(msg);
        outer.addView(sv, new LinearLayout.LayoutParams(-1, -2, 1f));

        final ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setVisibility(View.GONE);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, dp(a, 6));
        bp.topMargin = dp(a, 14);
        outer.addView(bar, bp);
        final TextView status = text(a, "", 12, subColor, false);
        status.setPadding(0, dp(a, 6), 0, 0);
        outer.addView(status);

        final AlertDialog d = new AlertDialog.Builder(a, theme)
                .setTitle("Update available").setView(outer)
                .setPositiveButton("Update now", null).setNegativeButton("Later", null).show();
        final boolean[] busy = {false};
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (busy[0]) return;
            if (Build.VERSION.SDK_INT >= 26 && !a.getPackageManager().canRequestPackageInstalls()) {
                status.setText("Allow \"Install unknown apps\" for " + a.getString(R.string.app_name) + ", then come back and tap Update now again.");
                try { a.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + a.getPackageName()))); } catch (Exception ignored) { }
                return;
            }
            busy[0] = true;
            d.setCancelable(false);
            d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(false);
            d.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
            bar.setVisibility(View.VISIBLE);
            msg.setText("Downloading the update…");
            download(a, url, size, bar, status, msg, d, busy);
        });
    }

    private static void failed(final Activity a, final AlertDialog d, final TextView msg, final TextView status, final boolean[] busy, final String why) {
        a.runOnUiThread(() -> {
            busy[0] = false;
            d.setCancelable(true);
            msg.setText("Download failed");
            status.setText(why);
            d.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(true);
            d.getButton(AlertDialog.BUTTON_POSITIVE).setText("Try again");
            d.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
        });
    }

    private static void download(final Activity a, final String url, final long hint, final ProgressBar bar, final TextView status, final TextView msg,
                                 final AlertDialog d, final boolean[] busy) {
        new Thread(() -> {
            try {
                final File f = new File(a.getCacheDir(), "update.apk");
                // first ask how big it is and whether the server accepts ranges
                HttpURLConnection p = openFollow(url, 0, 0, 15000, 30000);
                long total = -1;
                boolean ranges = false;
                int code = p.getResponseCode();
                String cr = p.getHeaderField("Content-Range");
                if (code == 206 && cr != null && cr.contains("/")) {
                    try { total = Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim()); ranges = true; } catch (Exception ignored) { }
                } else if (code == 200 && p.getContentLengthLong() > 0) total = p.getContentLengthLong();
                try { p.getInputStream().close(); } catch (Exception ignored) { }
                p.disconnect();
                if (total <= 0) total = hint;
                final long all = total;
                final AtomicLong got = new AtomicLong();
                final long t0 = System.currentTimeMillis();
                final Thread[] ui = new Thread[1];
                final boolean[] stop = {false};
                ui[0] = new Thread(() -> {
                    while (!stop[0]) {
                        final long g = got.get();
                        final long secs = Math.max(1, (System.currentTimeMillis() - t0) / 1000);
                        a.runOnUiThread(() -> {
                            if (all > 0) bar.setProgress((int) (g * 1000 / all));
                            status.setText(MainActivity.sizeText(g) + (all > 0 ? " of " + MainActivity.sizeText(all) : "") + " · " + MainActivity.sizeText(g / secs) + "/s");
                        });
                        try { Thread.sleep(300); } catch (InterruptedException e) { return; }
                    }
                });
                ui[0].start();
                try {
                    if (ranges && total > 3_000_000L) {
                        try (RandomAccessFile raf = new RandomAccessFile(f, "rw")) { raf.setLength(total); }
                        final int parts = 4;
                        final long step = (total + parts - 1) / parts;
                        final Exception[] err = new Exception[1];
                        Thread[] ts = new Thread[parts];
                        for (int i = 0; i < parts; i++) {
                            final long from = i * step, to = Math.min(total - 1, from + step - 1);
                            ts[i] = new Thread(() -> {
                                for (int attempt = 0; attempt < 5; attempt++) {
                                    long pos = from;
                                    HttpURLConnection c = null;
                                    try {
                                        c = openFollow(url, from, to, 15000, 30000);
                                        if (c.getResponseCode() != 206) throw new java.io.IOException("HTTP " + c.getResponseCode());
                                        try (InputStream in = c.getInputStream(); RandomAccessFile raf = new RandomAccessFile(f, "rw")) {
                                            raf.seek(from);
                                            byte[] b = new byte[131072];
                                            int n;
                                            while ((n = in.read(b)) > 0) { raf.write(b, 0, n); got.addAndGet(n); pos += n; }
                                        }
                                        if (pos > to) return;
                                        throw new java.io.IOException("short part");
                                    } catch (Exception e) {
                                        got.addAndGet(-(pos - from));
                                        err[0] = e;
                                    } finally {
                                        if (c != null) try { c.disconnect(); } catch (Exception ignored) { }
                                    }
                                }
                            });
                            ts[i].start();
                        }
                        for (Thread t : ts) t.join();
                        if (got.get() < total) throw err[0] != null ? err[0] : new java.io.IOException("Download incomplete");
                    } else {
                        HttpURLConnection c = openFollow(url, -1, -1, 15000, 30000);
                        try {
                            if (c.getResponseCode() != 200) throw new java.io.IOException("HTTP " + c.getResponseCode());
                            try (InputStream in = c.getInputStream(); OutputStream out = new java.io.FileOutputStream(f)) {
                                byte[] b = new byte[131072];
                                int n;
                                while ((n = in.read(b)) > 0) { out.write(b, 0, n); got.addAndGet(n); }
                            }
                        } finally {
                            c.disconnect();
                        }
                    }
                } finally {
                    stop[0] = true;
                    ui[0].interrupt();
                }
                a.runOnUiThread(() -> { bar.setProgress(1000); msg.setText("Installing…"); status.setText("Confirm the install when Android asks."); });
                install(a, f, d, msg, status, busy);
            } catch (Exception e) {
                failed(a, d, msg, status, busy, String.valueOf(e.getMessage()));
            }
        }).start();
    }

    private static void install(final Activity a, File f, final AlertDialog d, final TextView msg, final TextView status, final boolean[] busy) throws Exception {
        final BroadcastReceiver[] rx = new BroadcastReceiver[1];
        rx[0] = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
                if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) a.startActivity(confirm);
                } else if (st == PackageInstaller.STATUS_SUCCESS) {
                    try { a.unregisterReceiver(rx[0]); } catch (Exception ignored) { }
                    msg.setText("Updated");
                } else if (st != -1) {
                    try { a.unregisterReceiver(rx[0]); } catch (Exception ignored) { }
                    failed(a, d, msg, status, busy, "Install did not finish: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                }
            }
        };
        final IntentFilter flt = new IntentFilter("io.encodaldev.idm.INSTALL_DONE");
        final java.util.concurrent.CountDownLatch regLatch = new java.util.concurrent.CountDownLatch(1);
        a.runOnUiThread(() -> {
            try {
                if (Build.VERSION.SDK_INT >= 33) a.registerReceiver(rx[0], flt, Context.RECEIVER_NOT_EXPORTED);
                else a.registerReceiver(rx[0], flt);
            } finally {
                regLatch.countDown();
            }
        });
        try { regLatch.await(3, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException ignored) { }
        PackageInstaller pi = a.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        int id = pi.createSession(sp);
        try (PackageInstaller.Session s = pi.openSession(id)) {
            try (InputStream in = new FileInputStream(f); OutputStream out = s.openWrite("update.apk", 0, f.length())) {
                byte[] b = new byte[131072];
                int n;
                while ((n = in.read(b)) > 0) out.write(b, 0, n);
                s.fsync(out);
            }
            Intent cb = new Intent("io.encodaldev.idm.INSTALL_DONE").setPackage(a.getPackageName());
            PendingIntent pend = PendingIntent.getBroadcast(a, id, cb, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
            s.commit(pend.getIntentSender());
        }
    }
}
