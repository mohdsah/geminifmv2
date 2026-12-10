package com.radio.geminifm;

import android.Manifest;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Menu;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.core.view.GravityCompat;
import androidx.drawerlayout.widget.DrawerLayout;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.imageview.ShapeableImageView;
import com.google.android.material.navigation.NavigationView;

import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private DrawerLayout drawerLayout;
    private NavigationView navigationView;
    private ImageButton playBtn, stopBtn, sleepBtn;
    private ProgressBar bufferProgress;
    private ShapeableImageView logoImg;
    private TextView statusText, songText, artistText, sleepText, djStatusText;
    private SeekBar volumeSeek;
    private WaveformView waveformView;
    private AudioManager audioManager;
    private SleepTimerDialog sleepDialog;
    private UpdateChecker updateChecker;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private Bitmap shownArtwork = null;
    private long lastClickAt = 0L;
    private boolean draggingVolume = false;

    private final ActivityResultLauncher<String> notifPermission =
        registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {});

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            render();
            if ("sleep".equals(intent.getStringExtra(RadioService.EXTRA_REASON))) {
                Toast.makeText(MainActivity.this,
                    "Sleep timer tamat. Radio dihentikan.", Toast.LENGTH_LONG).show();
            }
        }
    };

    /** Kemas kini baki sleep timer dan bar kelantangan sambil skrin kelihatan. */
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            renderSleep();
            if (!draggingVolume) {
                volumeSeek.setProgress(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC));
            }
            ui.postDelayed(this, 500);
        }
    };

    // ------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        drawerLayout = findViewById(R.id.drawerLayout);
        navigationView = findViewById(R.id.navigationView);
        Toolbar toolbar = findViewById(R.id.toolbar);
        playBtn = findViewById(R.id.playBtn);
        stopBtn = findViewById(R.id.stopBtn);
        sleepBtn = findViewById(R.id.sleepBtn);
        bufferProgress = findViewById(R.id.bufferProgress);
        logoImg = findViewById(R.id.logoImg);
        statusText = findViewById(R.id.statusText);
        songText = findViewById(R.id.songText);
        artistText = findViewById(R.id.artistText);
        djStatusText = findViewById(R.id.djStatusText);
        findViewById(R.id.slidesButton).setOnClickListener(v -> startActivity(new Intent(this, SlideshowActivity.class)));
        sleepText = findViewById(R.id.sleepText);
        volumeSeek = findViewById(R.id.volumeSeek);
        waveformView = findViewById(R.id.waveformView);

        toolbar.setNavigationOnClickListener(v -> drawerLayout.openDrawer(GravityCompat.START));

        View navHeader = navigationView.getHeaderView(0);
        TextView navVersion = navHeader.findViewById(R.id.navVersionText);
        navVersion.setText("Versi " + Links.version(this));
        navHeader.findViewById(R.id.navAccountCard).setOnClickListener(v -> {
            drawerLayout.closeDrawer(GravityCompat.START);
            startActivity(new Intent(this, Auth.isLoggedIn(this) ? ProfileActivity.class : LoginActivity.class));
        });

        setupVolume();
        setupDrawer();
        setupButtons();
        setupBackPress();

        sleepDialog = new SleepTimerDialog(this, new SleepTimerDialog.Listener() {
            @Override
            public void onSelect(int minutes) {
                if (RadioService.ST_STOPPED.equals(RadioService.state)) {
                    Toast.makeText(MainActivity.this,
                        "Mulakan radio dahulu, kemudian tetapkan sleep timer.",
                        Toast.LENGTH_LONG).show();
                    return;
                }
                Intent i = new Intent(MainActivity.this, RadioService.class)
                    .setAction(RadioService.ACTION_SLEEP)
                    .putExtra(RadioService.EXTRA_MINUTES, minutes);
                startService(i);
                Toast.makeText(MainActivity.this,
                    "Radio akan berhenti dalam " + minutes + " minit.",
                    Toast.LENGTH_SHORT).show();
            }

            @Override
            public void onCancelTimer() {
                if (RadioService.sleepEndAt > 0) {
                    startService(new Intent(MainActivity.this, RadioService.class)
                        .setAction(RadioService.ACTION_SLEEP_CANCEL));
                    Toast.makeText(MainActivity.this,
                        "Sleep timer dibatalkan.", Toast.LENGTH_SHORT).show();
                }
            }
        });

        updateChecker = new UpdateChecker(this);
        requestNotifPermission();
    }

    /** Paparkan sama ada DJ sedang ON AIR, AutoDJ aktif, atau siaran luar talian. */
    private void renderDjStatus() {
        if (djStatusText == null) return;
        String t = OnAirWatcher.label();
        if (t.isEmpty()) { djStatusText.setVisibility(View.GONE); return; }
        djStatusText.setText(t);
        boolean live = "LIVE".equals(OnAirWatcher.status);
        djStatusText.setTextColor(ContextCompat.getColor(this,
            live ? R.color.danger : "AUTODJ".equals(OnAirWatcher.status) ? R.color.accent : R.color.text_secondary));
        djStatusText.setVisibility(View.VISIBLE);
    }

    @Override
    protected void onStart() {
        super.onStart();
        renderAccount();
        OnAirPushService.subscribe();
        ContextCompat.registerReceiver(this, statusReceiver,
            new IntentFilter(RadioService.BROADCAST_STATUS),
            ContextCompat.RECEIVER_NOT_EXPORTED);
        render();
        ui.post(ticker);
        OnAirWatcher.listener = this::renderDjStatus;
        renderDjStatus();
        OnAirWatcher.start(this);
    }

    @Override
    protected void onStop() {
        OnAirWatcher.listener = null;
        OnAirWatcher.stop();
        ui.removeCallbacks(ticker);
        try { unregisterReceiver(statusReceiver); } catch (IllegalArgumentException ignored) {}
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        waveformView.stopAnimation();
        super.onDestroy();
    }

    // ------------------------------------------------------------------
    // Persediaan
    // ------------------------------------------------------------------

    private void setupButtons() {
        playBtn.setOnClickListener(v -> {
            // Elak ketukan berganda yang memulakan strim dua kali
            long now = SystemClock.elapsedRealtime();
            if (now - lastClickAt < 500) return;
            lastClickAt = now;

            String st = RadioService.state;
            if (RadioService.isActiveState(st)) {
                sendToService(RadioService.ACTION_PAUSE);
            } else {
                sendToService(RadioService.ACTION_PLAY);
            }
        });

        stopBtn.setOnClickListener(v -> {
            if (!RadioService.ST_STOPPED.equals(RadioService.state)) {
                stopService(new Intent(this, RadioService.class));
                render();
            }
        });

        sleepBtn.setOnClickListener(v -> sleepDialog.show());

        findViewById(R.id.actionEq).setOnClickListener(v -> openEqualizer());
        findViewById(R.id.actionOffline).setOnClickListener(v ->
            startActivity(new Intent(this, OfflineActivity.class)));
        findViewById(R.id.actionAi).setOnClickListener(v -> openAi());
    }

    private void openAi() {
        AuthGate.require(this, R.string.auth_feature_ai,
            () -> startActivity(new Intent(this, AiChatActivity.class)));
    }

    private void openEqualizer() {
        AuthGate.require(this, R.string.auth_feature_eq,
            () -> startActivity(new Intent(this, EqualizerActivity.class)));
    }

    /** Papar nama pengguna (atau ajakan log masuk) pada pengepala laci. */
    private void renderAccount() {
        View header = navigationView.getHeaderView(0);
        TextView u = header.findViewById(R.id.navUserText);
        TextView hint = header.findViewById(R.id.navUserHint);
        boolean in = Auth.isLoggedIn(this);
        u.setText(in ? Auth.name(this) : getString(R.string.auth_login_register));
        hint.setText(in ? "Lihat profil saya" : "Percuma: AI Assistant & Equalizer");
        navigationView.getMenu().findItem(R.id.nav_account)
            .setTitle(in ? "Profil saya" : getString(R.string.auth_login_register));
    }

    private void setupDrawer() {
        Menu m = navigationView.getMenu();

        boolean hasPhone = !Links.empty(AppConfig.PHONE);
        boolean hasEmail = !Links.empty(AppConfig.EMAIL);
        boolean hasWeb = !Links.empty(AppConfig.WEBSITE);
        boolean hasFb = !Links.empty(AppConfig.FACEBOOK);
        boolean hasIg = !Links.empty(AppConfig.INSTAGRAM);

        m.findItem(R.id.nav_call).setVisible(hasPhone);
        m.findItem(R.id.nav_email).setVisible(hasEmail);
        m.findItem(R.id.nav_website).setVisible(hasWeb);
        m.findItem(R.id.nav_group_contact).setVisible(hasPhone || hasEmail || hasWeb);
        m.findItem(R.id.nav_facebook).setVisible(hasFb);
        m.findItem(R.id.nav_instagram).setVisible(hasIg);
        m.findItem(R.id.nav_group_social).setVisible(hasFb || hasIg);
        m.findItem(R.id.nav_rate).setVisible(AppConfig.SHOW_RATE);
        navigationView.setCheckedItem(R.id.nav_home);

        navigationView.setNavigationItemSelectedListener(item -> {
            int id = item.getItemId();
            drawerLayout.closeDrawer(GravityCompat.START);

            if (id == R.id.nav_home) {
                // Sudah di skrin utama
            } else if (id == R.id.nav_about) {
                startActivity(new Intent(this, AboutActivity.class));
            } else if (id == R.id.nav_account) {
                startActivity(new Intent(this, Auth.isLoggedIn(this) ? ProfileActivity.class : LoginActivity.class));
            } else if (id == R.id.nav_ai) {
                openAi();
            } else if (id == R.id.nav_equalizer) {
                openEqualizer();
            } else if (id == R.id.nav_offline) {
                startActivity(new Intent(this, OfflineActivity.class));
            } else if (id == R.id.nav_sleep) {
                sleepDialog.show();
            } else if (id == R.id.nav_update) {
                updateChecker.check(true);
            } else if (id == R.id.nav_call) {
                Links.phone(this);
            } else if (id == R.id.nav_email) {
                Links.email(this);
            } else if (id == R.id.nav_website) {
                Links.web(this, AppConfig.WEBSITE);
            } else if (id == R.id.nav_facebook) {
                Links.web(this, AppConfig.FACEBOOK);
            } else if (id == R.id.nav_instagram) {
                Links.web(this, AppConfig.INSTAGRAM);
            } else if (id == R.id.nav_share) {
                shareApp();
            } else if (id == R.id.nav_rate) {
                Links.rate(this);
            } else if (id == R.id.nav_exit) {
                confirmExit();
            }
            // Hanya "Utama" kekal diserlahkan: item lain membuka skrin atau dialog lain.
            return id == R.id.nav_home;
        });
    }

    private void setupVolume() {
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        volumeSeek.setMax(audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC));
        volumeSeek.setProgress(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC));
        volumeSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser) {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { draggingVolume = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) { draggingVolume = false; }
        });
    }

    /** Butang Back: tutup drawer dahulu, kemudian keluar seperti biasa. */
    private void setupBackPress() {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    drawerLayout.closeDrawer(GravityCompat.START);
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });
    }

    private void requestNotifPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
        }
    }

    // ------------------------------------------------------------------
    // Paparan
    // ------------------------------------------------------------------

    private void render() {
        String st = RadioService.state;
        boolean active = RadioService.isActiveState(st);
        boolean running = !RadioService.ST_STOPPED.equals(st);
        boolean busy = RadioService.ST_BUFFERING.equals(st)
            || RadioService.ST_RECONNECTING.equals(st);

        playBtn.setImageResource(active ? R.drawable.ic_pause : R.drawable.ic_play);
        playBtn.setContentDescription(active ? "Jeda" : "Main");
        bufferProgress.setVisibility(busy ? View.VISIBLE : View.GONE);

        stopBtn.setEnabled(running);
        stopBtn.setAlpha(running ? 1f : 0.35f);

        // Status
        int color;
        String label;
        switch (st) {
            case RadioService.ST_PLAYING:
                label = "● LIVE";
                color = R.color.accent;
                break;
            case RadioService.ST_BUFFERING:
                label = "MENYAMBUNG…";
                color = R.color.warning;
                break;
            case RadioService.ST_RECONNECTING:
                label = "MENYAMBUNG SEMULA…";
                color = R.color.warning;
                break;
            case RadioService.ST_PAUSED:
                label = "DIJEDA";
                color = R.color.text_secondary;
                break;
            case RadioService.ST_OFFLINE:
                label = "TIADA SAMBUNGAN";
                color = R.color.danger;
                break;
            default:
                label = "BERHENTI";
                color = R.color.text_secondary;
                break;
        }
        statusText.setText(label);
        statusText.setTextColor(ContextCompat.getColor(this, color));
        statusText.setCompoundDrawableTintList(ColorStateList.valueOf(ContextCompat.getColor(this, color)));

        // Tajuk dan artis
        String song = RadioService.song;
        String artist = RadioService.artist;
        if (!song.isEmpty() && !RadioService.ST_STOPPED.equals(st)) {
            songText.setText(song);
            artistText.setText(artist);
        } else if (RadioService.ST_PLAYING.equals(st)) {
            songText.setText("Siaran langsung");
            artistText.setText("GeMiniFm · Radio Online Borneo");
        } else if (RadioService.ST_OFFLINE.equals(st)) {
            songText.setText("Siaran tidak dapat dicapai");
            artistText.setText("Semak internet anda, kemudian tekan main.");
        } else if (running) {
            songText.setText("GeMiniFm");
            artistText.setText("Radio Online Borneo");
        } else {
            songText.setText("GeMiniFm");
            artistText.setText("Tekan butang main untuk mula mendengar");
        }

        // Seni album
        Bitmap art = RadioService.artwork;
        if (art != shownArtwork) {
            shownArtwork = art;
            if (art != null) logoImg.setImageBitmap(art);
            else logoImg.setImageResource(R.drawable.logo_geminifm);
        }

        if (RadioService.ST_PLAYING.equals(st)) waveformView.startAnimation();
        else waveformView.stopAnimation();

        renderSleep();
    }

    private void renderSleep() {
        long left = RadioService.sleepEndAt - System.currentTimeMillis();
        if (RadioService.sleepEndAt > 0 && left > 0) {
            long sec = left / 1000;
            sleepText.setText(String.format(Locale.getDefault(),
                "Berhenti dalam %02d:%02d", sec / 60, sec % 60));
            sleepText.setVisibility(View.VISIBLE);
        } else {
            sleepText.setVisibility(View.GONE);
        }
    }

    // ------------------------------------------------------------------
    // Tindakan
    // ------------------------------------------------------------------

    private void sendToService(String action) {
        Intent i = new Intent(this, RadioService.class).setAction(action);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i);
        else startService(i);
    }

    private void shareApp() {
        String song = RadioService.song;
        String text = !song.isEmpty() && RadioService.ST_PLAYING.equals(RadioService.state)
            ? "Saya sedang mendengar " + song + " di GeMiniFm! 🎵"
            : "Dengar GeMiniFm, Radio Online Borneo! 📻";
        if (!Links.empty(AppConfig.SHARE_URL)) text += "\n" + AppConfig.SHARE_URL;

        Intent share = new Intent(Intent.ACTION_SEND);
        share.setType("text/plain");
        share.putExtra(Intent.EXTRA_TEXT, text);
        startActivity(Intent.createChooser(share, "Kongsi melalui"));
    }

    private void confirmExit() {
        new MaterialAlertDialogBuilder(this)
            .setTitle("Keluar dari GeMiniFm?")
            .setMessage("Radio akan dihentikan.")
            .setPositiveButton("Keluar", (d, w) -> {
                stopService(new Intent(this, RadioService.class));
                finishAffinity();
            })
            .setNegativeButton("Batal", null)
            .show();
    }
}
