package com.radio.geminifm;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.content.pm.PackageInfoCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;

/**
 * Semak kemas kini dari version.json di GitHub, muat turun APK ke folder
 * khusus app (tiada kebenaran storan diperlukan) dan pasang.
 */
public class UpdateChecker {

    static final String VERSION_URL =
        "https://github.com/mohdsah/geminifmv2/releases/latest/download/version.json";

    private final Activity activity;
    private final Context appContext;
    private final Handler main = new Handler(Looper.getMainLooper());

    public UpdateChecker(Activity activity) {
        this.activity = activity;
        this.appContext = activity.getApplicationContext();
    }

    /** Semakan senyap semasa app dibuka. onDone dipanggil sebaik sahaja selesai. */
    public void checkOnStartup(Runnable onDone) {
        fetch(false, onDone);
    }

    /** Semakan manual: sentiasa beri maklum balas kepada pengguna. */
    public void check(boolean manual) {
        if (manual) toast("Menyemak kemas kini…");
        fetch(manual, null);
    }

    // ------------------------------------------------------------------

    private void fetch(boolean manual, Runnable onDone) {
        new Thread(() -> {
            JSONObject info = null;
            long current = 0;
            try {
                current = PackageInfoCompat.getLongVersionCode(
                    activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0));

                HttpURLConnection conn = (HttpURLConnection) new URL(VERSION_URL).openConnection();
                conn.setConnectTimeout(4000);
                conn.setReadTimeout(4000);
                conn.setUseCaches(false);
                try {
                    if (conn.getResponseCode() == 200) {
                        try (InputStream in = conn.getInputStream()) {
                            info = new JSONObject(new String(readAll(in), StandardCharsets.UTF_8));
                        }
                    }
                } finally {
                    conn.disconnect();
                }
            } catch (Exception ignored) {
                // Tiada internet atau fail tidak ditemui: teruskan tanpa kemas kini.
            }

            final JSONObject result = info;
            final long cur = current;
            main.post(() -> {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    if (onDone != null) onDone.run();
                    return;
                }
                if (result == null) {
                    if (manual) toast("Tidak dapat menyemak kemas kini. Semak internet anda.");
                    if (onDone != null) onDone.run();
                    return;
                }
                if (result.optLong("versionCode", 0) > cur) {
                    showUpdateDialog(result, onDone);
                } else {
                    if (manual) toast("Anda sudah menggunakan versi terkini.");
                    if (onDone != null) onDone.run();
                }
            });
        }).start();
    }

    private void showUpdateDialog(JSONObject info, Runnable onDone) {
        String name = info.optString("versionName", "baharu");
        String log = info.optString("changelog", "");

        new MaterialAlertDialogBuilder(activity)
            .setTitle("Kemas kini tersedia (v" + name + ")")
            .setMessage(log.isEmpty() ? "Versi baharu GeMiniFm sudah sedia." : log)
            .setCancelable(false)
            .setPositiveButton("Muat turun", (d, w) -> {
                startDownload(info);
                if (onDone != null) onDone.run();
            })
            .setNegativeButton("Nanti", (d, w) -> {
                if (onDone != null) onDone.run();
            })
            .show();
    }

    // ------------------------------------------------------------------

    private void startDownload(JSONObject info) {
        final String apkUrl = info.optString("apkUrl", "");
        final String sha256 = info.optString("sha256", "").trim().toLowerCase(Locale.ROOT);

        if (!apkUrl.startsWith("https://")) {
            toast("Pautan kemas kini tidak selamat. Muat turun dibatalkan.");
            return;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !appContext.getPackageManager().canRequestPackageInstalls()) {
            askInstallPermission();
            return;
        }

        File dir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) {
            toast("Storan tidak tersedia.");
            return;
        }
        final String fileName = "GeMiniFm-update.apk";
        final File target = new File(dir, fileName);
        if (target.exists()) //noinspection ResultOfMethodCallIgnored
            target.delete();

        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle("GeMiniFm - kemas kini")
            .setDescription("Memuat turun versi baharu")
            .setMimeType("application/vnd.android.package-archive")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(appContext, Environment.DIRECTORY_DOWNLOADS, fileName);

        final DownloadManager dm = (DownloadManager) appContext.getSystemService(Context.DOWNLOAD_SERVICE);
        final long id = dm.enqueue(req);
        toast("Memuat turun kemas kini…");

        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                long done = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (done != id) return;
                try { appContext.unregisterReceiver(this); } catch (Exception ignored) {}
                onDownloadFinished(dm, id, target, sha256);
            }
        };
        ContextCompat.registerReceiver(appContext, receiver,
            new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    private void onDownloadFinished(DownloadManager dm, long id, File file, String sha256) {
        boolean ok = false;
        try (Cursor c = dm.query(new DownloadManager.Query().setFilterById(id))) {
            if (c != null && c.moveToFirst()) {
                int st = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                ok = st == DownloadManager.STATUS_SUCCESSFUL;
            }
        } catch (Exception ignored) {}

        if (!ok || !file.exists()) {
            toast("Muat turun gagal. Cuba lagi.");
            return;
        }

        new Thread(() -> {
            if (!sha256.isEmpty()) {
                String actual = sha256(file);
                if (!sha256.equals(actual)) {
                    //noinspection ResultOfMethodCallIgnored
                    file.delete();
                    main.post(() -> toast("Fail kemas kini tidak sah (semakan SHA-256 gagal)."));
                    return;
                }
            }
            main.post(() -> install(file));
        }).start();
    }

    private void install(File file) {
        try {
            Uri uri = FileProvider.getUriForFile(appContext,
                appContext.getPackageName() + ".provider", file);
            Intent i = new Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            appContext.startActivity(i);
        } catch (Exception e) {
            toast("Muat turun selesai. Ketik notifikasi muat turun untuk memasang.");
        }
    }

    private void askInstallPermission() {
        if (activity.isFinishing()) return;
        new MaterialAlertDialogBuilder(activity)
            .setTitle("Benarkan pemasangan")
            .setMessage("Untuk memasang kemas kini, benarkan GeMiniFm memasang aplikasi, "
                + "kemudian kembali dan tekan Semak Kemas Kini sekali lagi.")
            .setPositiveButton("Buka tetapan", (d, w) -> {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + appContext.getPackageName()));
                try { activity.startActivity(i); } catch (Exception ignored) {}
            })
            .setNegativeButton("Batal", null)
            .show();
    }

    // ------------------------------------------------------------------

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        return out.toByteArray();
    }

    private static String sha256(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) md.update(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private void toast(String msg) {
        main.post(() -> Toast.makeText(appContext, msg, Toast.LENGTH_LONG).show());
    }
}
