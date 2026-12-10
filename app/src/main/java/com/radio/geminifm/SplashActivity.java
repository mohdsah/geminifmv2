package com.radio.geminifm;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.splashscreen.SplashScreen;

/**
 * Loading screen: setiap kali app dibuka, semak kemas kini dahulu,
 * kemudian masuk ke MainActivity.
 */
public class SplashActivity extends AppCompatActivity {

    private static final long MIN_SHOW_MS = 1500;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView statusText;
    private long startTime;
    private boolean proceeded = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        // Wajib panggil SEBELUM super.onCreate
        SplashScreen.installSplashScreen(this);
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_splash);

        statusText = findViewById(R.id.splashStatus);
        startTime = System.currentTimeMillis();

        new UpdateChecker(this).checkOnStartup(this::onCheckDone);
    }

    private void onCheckDone() {
        if (isFinishing()) return;
        statusText.setText("Sedia!");
        long elapsed = System.currentTimeMillis() - startTime;
        long wait = Math.max(0, MIN_SHOW_MS - elapsed);
        handler.postDelayed(this::goToMain, wait);
    }

    private void goToMain() {
        if (proceeded) return;
        proceeded = true;
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
