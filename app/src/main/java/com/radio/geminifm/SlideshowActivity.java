package com.radio.geminifm;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Slideshow gambar GeMiniFm. Senarai dibaca dari {BASE}/slides/slides.json. */
public class SlideshowActivity extends AppCompatActivity {
    private static final String BASE = "https://geminifm-web.geminifmr.workers.dev/slides/";
    private static final long INTERVAL_MS = 5000;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final List<String> names = new ArrayList<>();
    private ImageView image;
    private TextView counter, message;
    private int index = 0;
    private int token = 0;

    private final Runnable next = new Runnable() {
        @Override public void run() { move(1); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        image = new ImageView(this);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        root.addView(image, new FrameLayout.LayoutParams(-1, -1));
        counter = new TextView(this);
        counter.setTextColor(Color.WHITE);
        counter.setTextSize(13);
        counter.setPadding(24, 16, 24, 16);
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        cp.bottomMargin = 24;
        root.addView(counter, cp);
        message = new TextView(this);
        message.setTextColor(Color.WHITE);
        message.setTextSize(15);
        message.setGravity(Gravity.CENTER);
        root.addView(message, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        setContentView(root);

        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onFling(MotionEvent a, MotionEvent c, float vx, float vy) {
                if (Math.abs(vx) > 600) { move(vx < 0 ? 1 : -1); return true; }
                return false;
            }
            @Override public boolean onSingleTapUp(MotionEvent e) { finish(); return true; }
        });
        root.setOnTouchListener((v, ev) -> gd.onTouchEvent(ev));
        message.setText("Memuatkan slaid…");
        load();
    }

    private void load() {
        io.execute(() -> {
            List<String> got = new ArrayList<>();
            try {
                JSONObject o = new JSONObject(fetch(BASE + "slides.json"));
                JSONArray a = o.getJSONArray("slides");
                for (int i = 0; i < a.length(); i++) {
                    String n = a.getString(i);
                    if (n.matches("[A-Za-z0-9._-]{1,60}")) got.add(n);
                }
            } catch (Exception ignored) { }
            ui.post(() -> {
                if (got.isEmpty()) { message.setText("Slaid belum tersedia.\nCuba lagi nanti."); return; }
                names.addAll(got);
                message.setText("");
                show();
            });
        });
    }

    private static String fetch(String u) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(u).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        try (InputStream in = c.getInputStream()) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } finally { c.disconnect(); }
    }

    private void move(int d) {
        if (names.isEmpty()) return;
        index = (index + d + names.size()) % names.size();
        show();
    }

    private void show() {
        ui.removeCallbacks(next);
        final int my = ++token;
        final String n = names.get(index);
        counter.setText((index + 1) + " / " + names.size());
        io.execute(() -> {
            Bitmap bmp = null;
            try {
                HttpURLConnection c = (HttpURLConnection) new URL(BASE + n).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(15000);
                try (InputStream in = c.getInputStream()) { bmp = BitmapFactory.decodeStream(in); }
                finally { c.disconnect(); }
            } catch (Exception ignored) { }
            final Bitmap res = bmp;
            ui.post(() -> {
                if (my != token) return;
                if (res != null) image.setImageBitmap(res);
                ui.postDelayed(next, INTERVAL_MS);
            });
        });
    }

    @Override protected void onPause() { super.onPause(); ui.removeCallbacks(next); }
    @Override protected void onResume() { super.onResume(); if (!names.isEmpty()) ui.postDelayed(next, INTERVAL_MS); }
    @Override protected void onDestroy() { super.onDestroy(); ui.removeCallbacksAndMessages(null); io.shutdownNow(); }
}
