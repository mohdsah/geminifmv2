package com.radio.geminifm;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Semak /web/onair setiap 30 saat semasa app dibuka. Jika seorang DJ baharu ON AIR dan pengguna belum
 * mendengar, paparkan notifikasi "jom dengar". Tanpa Firebase: tiada notifikasi apabila app ditutup sepenuhnya.
 */
public final class OnAirWatcher {

    private static final String CHANNEL_ID = "dj_on_air_v2";
    private static final int NOTIF_ID = 4201;
    private static final long INTERVAL_MS = 30_000L;
    private static final String PREFS = "onair_watcher";
    private static final String K_LAST_SINCE = "last_since";

    private static final ExecutorService EXEC = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Context appCtx;
    private static boolean running = false;

    /** Status terkini daripada pelayan: LIVE (DJ ON AIR), AUTODJ, atau OFF (luar talian / tidak diketahui). */
    public static volatile String status = "";
    public static volatile String djName = "";
    /** Dipanggil pada thread utama setiap kali status disegarkan. */
    public static volatile Runnable listener;

    /** Teks ringkas untuk dipaparkan; kosong jika belum ada data. */
    public static String label() {
        if ("LIVE".equals(status)) return "\u25CF ON AIR \u00B7 " + (djName.isEmpty() ? "DJ" : djName);
        if ("AUTODJ".equals(status)) return "AutoDJ aktif";
        if ("OFF".equals(status)) return "Siaran luar talian";
        return "";
    }

    private static final Runnable TICK = new Runnable() {
        @Override
        public void run() {
            if (!running || appCtx == null) return;
            final Context c = appCtx;
            EXEC.execute(() -> check(c));
            MAIN.postDelayed(this, INTERVAL_MS);
        }
    };

    private OnAirWatcher() {}

    public static void start(Context context) {
        appCtx = context.getApplicationContext();
        if (running) return;
        running = true;
        MAIN.removeCallbacks(TICK);
        MAIN.post(TICK);
    }

    public static void stop() {
        running = false;
        MAIN.removeCallbacks(TICK);
    }

    private static void check(Context c) {
        try {
            HttpURLConnection conn = (HttpURLConnection) new URL(AppConfig.WORKER_URL + "/web/onair").openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(8000);
            conn.setUseCaches(false);
            try {
                if (conn.getResponseCode() != 200) return;
                StringBuilder sb = new StringBuilder();
                try (BufferedReader r = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    char[] buf = new char[1024];
                    int n;
                    while ((n = r.read(buf)) != -1 && sb.length() < 20_000) sb.append(buf, 0, n);
                }
                JSONObject o = new JSONObject(sb.toString());
                JSONObject dj = o.optJSONObject("dj");
                JSONObject ad = o.optJSONObject("autodj");
                if (o.optBoolean("live", false) && dj != null) {
                    status = "LIVE";
                    djName = dj.optString("name", "DJ");
                } else if (ad != null && ad.optBoolean("online", false) && ad.optBoolean("active", false)) {
                    status = "AUTODJ";
                    djName = "";
                } else {
                    status = "OFF";
                    djName = "";
                }
                final Runnable l = listener;
                if (l != null) MAIN.post(l);
                if (!o.optBoolean("live", false) || dj == null) {
                    NotificationManagerCompat.from(c).cancel(NOTIF_ID);
                    return;
                }
                long since = dj.optLong("since", 0L);
                String name = dj.optString("name", "DJ");
                SharedPreferences sp = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                if (since != 0L && since == sp.getLong(K_LAST_SINCE, -1L)) return;
                sp.edit().putLong(K_LAST_SINCE, since).apply();
                if (RadioService.state != null && (RadioService.state.equals(RadioService.ST_PLAYING)
                        || RadioService.state.equals(RadioService.ST_BUFFERING))) {
                    return; // sudah mendengar
                }
                notifyOnAir(c, name);
            } finally {
                conn.disconnect();
            }
        } catch (Exception ignored) {
            // Rangkaian tidak tersedia; cuba lagi pusingan seterusnya.
        }
    }

    static void notifyOnAir(Context c, String name) {
        if (Build.VERSION.SDK_INT >= 33
                && ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "DJ ON AIR", NotificationManager.IMPORTANCE_HIGH);
            ch.enableVibration(true);
            ch.setSound(android.provider.Settings.System.DEFAULT_NOTIFICATION_URI,
                    new android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            ch.setDescription("Makluman apabila seorang DJ sedang ON AIR");
            nm.createNotificationChannel(ch);
        }
        Intent open = new Intent(c, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        NotificationCompat.Builder b = new NotificationCompat.Builder(c, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_radio)
                .setContentTitle("DJ " + name + " Tengah On Air")
                .setContentText("Jom dengar siaran langsung GeMiniFm sekarang!")
                .setAutoCancel(true)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setContentIntent(pi);
        NotificationManagerCompat.from(c).notify(NOTIF_ID, b.build());
    }
}
