package com.radio.geminifm;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.support.v4.media.MediaMetadataCompat;
import android.support.v4.media.session.MediaSessionCompat;
import android.support.v4.media.session.PlaybackStateCompat;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;
import androidx.core.app.ServiceCompat;
import androidx.core.content.ContextCompat;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;

/**
 * Perkhidmatan radio (foreground, mediaPlayback).
 *
 * Semua kawalan (butang app, notifikasi, widget, butang headset, sleep timer)
 * melalui perkhidmatan ini supaya keadaan sentiasa sepadan. Keadaan semasa
 * disimpan dalam medan static supaya skrin yang dibuka semula terus tahu
 * radio sedang berbuat apa.
 */
public class RadioService extends Service {

    // ---- Tindakan (intent action) ----
    public static final String ACTION_START = "com.radio.geminifm.action.START";
    public static final String ACTION_TOGGLE = "com.radio.geminifm.action.TOGGLE";
    public static final String ACTION_PLAY = "com.radio.geminifm.action.PLAY";
    public static final String ACTION_PAUSE = "com.radio.geminifm.action.PAUSE";
    public static final String ACTION_STOP = "com.radio.geminifm.action.STOP";
    public static final String ACTION_SLEEP = "com.radio.geminifm.action.SLEEP";
    public static final String ACTION_SLEEP_CANCEL = "com.radio.geminifm.action.SLEEP_CANCEL";
    public static final String EXTRA_MINUTES = "minutes";

    public static final String BROADCAST_STATUS = "com.radio.geminifm.RADIO_STATUS";
    public static final String EXTRA_REASON = "reason";

    // ---- Keadaan ----
    public static final String ST_STOPPED = "STOPPED";
    public static final String ST_BUFFERING = "BUFFERING";
    public static final String ST_PLAYING = "PLAYING";
    public static final String ST_PAUSED = "PAUSED";
    public static final String ST_RECONNECTING = "RECONNECTING";
    public static final String ST_OFFLINE = "OFFLINE";

    public static volatile String state = ST_STOPPED;
    public static volatile String song = "";
    public static volatile String artist = "";
    public static volatile Bitmap artwork = null;
    /** Masa (ms epoch) radio akan berhenti oleh sleep timer; 0 = tiada timer. */
    public static volatile long sleepEndAt = 0L;
    static volatile RadioService instance;
    private static volatile String lastStopReason = "";

    // ---- Sumber ----
    static final String RADIO_URL = "http://radio.geminifm.my.id:8002/;";
    static final String STATUS_URL = "http://radio.geminifm.my.id:8002/7.html";

    static final String CHANNEL_ID = "radio_playback";
    static final int NOTIF_ID = 1;
    static final int MAX_RETRY = 10;
    static final long META_INTERVAL_MS = 15000L;
    static final String EQ_PREFS = "eq_prefs";

    private ExoPlayer exoPlayer;
    private MediaSessionCompat mediaSession;
    private Handler handler;
    private Equalizer equalizer;
    private BassBoost bassBoost;
    private Bitmap logoBitmap;

    private boolean foregroundStarted = false;
    private boolean stopped = false;
    private boolean reconnecting = false;
    private boolean icyActive = false;
    private int retryCount = 0;
    private String trackKey = "";

    // ------------------------------------------------------------------
    // Kitar hayat
    // ------------------------------------------------------------------

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        handler = new Handler(Looper.getMainLooper());
        createChannel();
        initSession();
        initPlayer();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // Wajib sentiasa dipanggil dahulu (kontrak startForegroundService).
        ensureForeground();
        stopped = false;

        String action = intent != null ? intent.getAction() : null;
        if (action == null) action = ACTION_START;

        switch (action) {
            case ACTION_START:
                startFresh();
                break;

            case ACTION_TOGGLE:
                if (ST_PLAYING.equals(state) || ST_BUFFERING.equals(state)
                        || ST_RECONNECTING.equals(state)) {
                    pauseRadio();
                } else {
                    startFresh();
                }
                break;

            case ACTION_PLAY:
                startFresh();
                break;

            case ACTION_PAUSE:
                pauseRadio();
                break;

            case ACTION_STOP:
                lastStopReason = "user";
                stopRadio();
                break;

            case ACTION_SLEEP: {
                int minutes = intent != null ? intent.getIntExtra(EXTRA_MINUTES, 0) : 0;
                if (minutes > 0) scheduleSleep(minutes * 60_000L);
                break;
            }

            case ACTION_SLEEP_CANCEL:
                cancelSleep();
                publish("");
                break;

            default:
                break;
        }
        // Tidak dimulakan semula secara automatik oleh sistem selepas dimatikan.
        return START_NOT_STICKY;
    }

    @Override
    public void onDestroy() {
        stopped = true;
        if (handler != null) handler.removeCallbacksAndMessages(null);

        state = ST_STOPPED;
        song = "";
        artist = "";
        artwork = null;
        trackKey = "";
        sleepEndAt = 0L;
        foregroundStarted = false;

        releaseEffects();
        if (exoPlayer != null) {
            exoPlayer.release();
            exoPlayer = null;
        }
        if (mediaSession != null) {
            mediaSession.setActive(false);
            mediaSession.release();
            mediaSession = null;
        }
        instance = null;

        Intent i = new Intent(BROADCAST_STATUS).setPackage(getPackageName());
        i.putExtra(EXTRA_REASON, lastStopReason);
        lastStopReason = "";
        sendBroadcast(i);
        RadioWidget.updateAll(this);

        super.onDestroy();
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    // ------------------------------------------------------------------
    // Pemain
    // ------------------------------------------------------------------

    private void initPlayer() {
        // Strim langsung: penimbal lalai ExoPlayer (min 50 s) menambah kelewatan. Penimbal lebih pendek = lagu
        // lebih dekat dengan siaran; naikkan nilai ini jika audio tersangkut-sangkut pada rangkaian lemah.
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
            .setBufferDurationsMs(6000, 15000, 1000, 2500) // min, maks, mula main, selepas rebuffer
            .setPrioritizeTimeOverSizeThresholds(true)
            .build();
        exoPlayer = new ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(), true)               // urus audio focus (panggilan, apl lain)
            .setHandleAudioBecomingNoisy(true) // jeda bila headphone dicabut
            .setWakeMode(C.WAKE_MODE_NETWORK)  // kekal berjalan semasa skrin mati
            .build();

        exoPlayer.addListener(new Player.Listener() {
            @Override
            public void onPlaybackStateChanged(int playbackState) {
                syncState();
            }

            @Override
            public void onPlayWhenReadyChanged(boolean playWhenReady, int reason) {
                syncState();
            }

            @Override
            public void onPlayerError(PlaybackException error) {
                scheduleRetry();
            }

            @Override
            public void onAudioSessionIdChanged(int audioSessionId) {
                setupEffects(audioSessionId);
            }

            @Override
            public void onMediaMetadataChanged(MediaMetadata md) {
                // Tajuk lagu terus dari strim (ICY), lebih pantas daripada polling.
                CharSequence t = md.title;
                if (t == null || t.toString().trim().isEmpty()) return;
                icyActive = true;
                String[] parts = MetadataFetcher.split(t.toString());
                onTrack(parts[0], parts[1]);
            }
        });

        setupEffects(exoPlayer.getAudioSessionId());
    }

    /** Samakan keadaan app dengan keadaan sebenar pemain. */
    private void syncState() {
        if (stopped || exoPlayer == null || ST_OFFLINE.equals(state)) return;

        int ps = exoPlayer.getPlaybackState();
        boolean wantPlay = exoPlayer.getPlayWhenReady();

        if (reconnecting && !(ps == Player.STATE_READY && wantPlay)) return;

        if (!wantPlay) {
            stopMetaUpdates();
            setState(ST_PAUSED);
            return;
        }

        switch (ps) {
            case Player.STATE_READY:
                reconnecting = false;
                retryCount = 0;
                if (!ST_PLAYING.equals(state)) {
                    setState(ST_PLAYING);
                    startMetaUpdates();
                }
                break;
            case Player.STATE_ENDED:
                scheduleRetry();
                break;
            default:
                setState(ST_BUFFERING);
                break;
        }
    }

    /** Mulakan strim dari awal (sentiasa siaran langsung terkini). */
    private void startFresh() {
        if (exoPlayer == null) return;
        handler.removeCallbacks(retryRunnable);
        reconnecting = false;
        retryCount = 0;
        icyActive = false;
        setState(ST_BUFFERING);

        exoPlayer.setMediaItem(MediaItem.fromUri(RADIO_URL));
        exoPlayer.prepare();
        exoPlayer.setPlayWhenReady(true);
    }

    private void pauseRadio() {
        if (exoPlayer == null) return;
        handler.removeCallbacks(retryRunnable);
        reconnecting = false;
        stopMetaUpdates();
        setState(ST_PAUSED);
        // Radio langsung: putuskan strim semasa jeda, sambung semula bila main.
        exoPlayer.stop();
        exoPlayer.setPlayWhenReady(false);
    }

    private void stopRadio() {
        stopped = true;
        handler.removeCallbacksAndMessages(null);
        sleepEndAt = 0L;
        if (exoPlayer != null) exoPlayer.stop();
        foregroundStarted = false;
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE);
        stopSelf();
    }

    private final Runnable retryRunnable = new Runnable() {
        @Override
        public void run() {
            if (stopped || exoPlayer == null) return;
            exoPlayer.setMediaItem(MediaItem.fromUri(RADIO_URL));
            exoPlayer.prepare();
            exoPlayer.setPlayWhenReady(true);
        }
    };

    private void scheduleRetry() {
        if (stopped || exoPlayer == null) return;
        stopMetaUpdates();
        handler.removeCallbacks(retryRunnable);

        if (retryCount >= MAX_RETRY) {
            reconnecting = false;
            setState(ST_OFFLINE);          // ditetapkan dahulu supaya syncState tidak menimpanya
            exoPlayer.stop();
            exoPlayer.setPlayWhenReady(false);
            return;
        }

        retryCount++;
        reconnecting = true;
        setState(ST_RECONNECTING);
        handler.postDelayed(retryRunnable, Math.min(3000L * retryCount, 30000L));
    }

    // ------------------------------------------------------------------
    // Sleep timer
    // ------------------------------------------------------------------

    private final Runnable sleepRunnable = new Runnable() {
        @Override
        public void run() {
            lastStopReason = "sleep";
            stopRadio();
        }
    };

    private void scheduleSleep(long ms) {
        handler.removeCallbacks(sleepRunnable);
        sleepEndAt = System.currentTimeMillis() + ms;
        handler.postDelayed(sleepRunnable, ms);
        publish("");
    }

    private void cancelSleep() {
        handler.removeCallbacks(sleepRunnable);
        sleepEndAt = 0L;
    }

    // ------------------------------------------------------------------
    // Metadata lagu
    // ------------------------------------------------------------------

    private final Runnable metaRunnable = new Runnable() {
        @Override
        public void run() {
            if (stopped || !ST_PLAYING.equals(state)) return;
            if (!icyActive) {
                MetadataFetcher.fetchStatus(STATUS_URL, (a, t) -> {
                    if (!stopped && !icyActive) onTrack(a, t);
                });
            }
            handler.postDelayed(this, META_INTERVAL_MS);
        }
    };

    private void startMetaUpdates() {
        handler.removeCallbacks(metaRunnable);
        handler.post(metaRunnable);
    }

    private void stopMetaUpdates() {
        handler.removeCallbacks(metaRunnable);
    }

    private void onTrack(String artistIn, String titleIn) {
        String a = artistIn == null ? "" : artistIn.trim();
        String t = titleIn == null ? "" : titleIn.trim();
        if (t.isEmpty()) { t = a; a = ""; }
        if (t.isEmpty()) return;

        final String key = a + "|" + t;
        if (key.equals(trackKey)) return;
        trackKey = key;

        song = t;
        artist = a;
        artwork = null;
        updateSessionMetadata();
        publish("");

        MetadataFetcher.fetchArtwork(a, t, bmp -> {
            if (bmp != null && !stopped && key.equals(trackKey)) {
                artwork = bmp;
                updateSessionMetadata();
                publish("");
            }
        });
    }

    // ------------------------------------------------------------------
    // Keadaan, siaran dan notifikasi
    // ------------------------------------------------------------------

    private void setState(String s) {
        if (s.equals(state)) return;
        state = s;
        publish("");
    }

    /** Kemas kini sesi media, notifikasi, widget dan skrin yang terbuka. */
    private void publish(String reason) {
        updateSessionState();
        if (foregroundStarted && !stopped) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.notify(NOTIF_ID, buildNotification());
        }
        Intent i = new Intent(BROADCAST_STATUS).setPackage(getPackageName());
        i.putExtra(EXTRA_REASON, reason);
        sendBroadcast(i);
        RadioWidget.updateAll(this);
    }

    private void ensureForeground() {
        if (foregroundStarted) return;
        ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK);
        foregroundStarted = true;
    }

    static boolean isActiveState(String s) {
        return ST_PLAYING.equals(s) || ST_BUFFERING.equals(s) || ST_RECONNECTING.equals(s);
    }

    static String statusLabel(String s) {
        switch (s) {
            case ST_PLAYING:      return "Siaran langsung";
            case ST_BUFFERING:    return "Menyambung…";
            case ST_RECONNECTING: return "Menyambung semula…";
            case ST_PAUSED:       return "Dijeda";
            case ST_OFFLINE:      return "Tiada sambungan";
            default:              return "Berhenti";
        }
    }

    private PendingIntent servicePending(String action, int requestCode) {
        Intent i = new Intent(this, RadioService.class).setAction(action);
        return PendingIntent.getService(this, requestCode, i,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private Notification buildNotification() {
        boolean active = isActiveState(state);
        String title = !song.isEmpty() ? song : "GeMiniFm";
        String text = !artist.isEmpty() ? artist : statusLabel(state);

        Intent open = new Intent(this, MainActivity.class)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPending = PendingIntent.getActivity(this, 0, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Bitmap large = artwork != null ? artwork : logo();

        NotificationCompat.Builder b = new NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_radio)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText(OnAirWatcher.label().isEmpty() ? "GeMiniFm · Radio Online Borneo" : "GeMiniFm · " + OnAirWatcher.label())
            .setLargeIcon(large)
            .setContentIntent(openPending)
            .setDeleteIntent(servicePending(ACTION_STOP, 3))
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(active)
            .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setColor(ContextCompat.getColor(this, R.color.accent))
            .addAction(active ? R.drawable.ic_pause : R.drawable.ic_play,
                active ? "Jeda" : "Main",
                servicePending(active ? ACTION_PAUSE : ACTION_PLAY, 1))
            .addAction(R.drawable.ic_stop, "Henti", servicePending(ACTION_STOP, 2));

        androidx.media.app.NotificationCompat.MediaStyle style =
            new androidx.media.app.NotificationCompat.MediaStyle()
                .setShowActionsInCompactView(0, 1);
        if (mediaSession != null) style.setMediaSession(mediaSession.getSessionToken());
        b.setStyle(style);

        return b.build();
    }

    private Bitmap logo() {
        if (logoBitmap == null) {
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inSampleSize = 2;
                logoBitmap = BitmapFactory.decodeResource(getResources(),
                    R.drawable.logo_geminifm, o);
            } catch (Exception ignored) {}
        }
        return logoBitmap;
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID,
                "Pemain radio", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Kawalan dan maklumat siaran GeMiniFm");
            ch.setShowBadge(false);
            ch.setSound(null, null);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(ch);
        }
    }

    // ------------------------------------------------------------------
    // Sesi media (butang headset/Bluetooth, skrin kunci)
    // ------------------------------------------------------------------

    private void initSession() {
        mediaSession = new MediaSessionCompat(this, "GeMiniFm");
        mediaSession.setCallback(new MediaSessionCompat.Callback() {
            @Override public void onPlay() { startFresh(); }
            @Override public void onPause() { pauseRadio(); }
            @Override public void onStop() { lastStopReason = "user"; stopRadio(); }
        });

        Intent open = new Intent(this, MainActivity.class);
        mediaSession.setSessionActivity(PendingIntent.getActivity(this, 5, open,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        mediaSession.setActive(true);
        updateSessionMetadata();
        updateSessionState();
    }

    private void updateSessionState() {
        if (mediaSession == null) return;
        int st;
        switch (state) {
            case ST_PLAYING:      st = PlaybackStateCompat.STATE_PLAYING; break;
            case ST_BUFFERING:
            case ST_RECONNECTING: st = PlaybackStateCompat.STATE_BUFFERING; break;
            case ST_PAUSED:       st = PlaybackStateCompat.STATE_PAUSED; break;
            default:              st = PlaybackStateCompat.STATE_STOPPED; break;
        }
        long actions = PlaybackStateCompat.ACTION_PLAY
            | PlaybackStateCompat.ACTION_PAUSE
            | PlaybackStateCompat.ACTION_PLAY_PAUSE
            | PlaybackStateCompat.ACTION_STOP;
        mediaSession.setPlaybackState(new PlaybackStateCompat.Builder()
            .setActions(actions)
            .setState(st, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
            .build());
    }

    private void updateSessionMetadata() {
        if (mediaSession == null) return;
        MediaMetadataCompat.Builder mb = new MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, !song.isEmpty() ? song : "GeMiniFm")
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, !artist.isEmpty() ? artist : "Radio Online Borneo")
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, "GeMiniFm");
        Bitmap art = artwork != null ? artwork : logo();
        if (art != null) mb.putBitmap(MediaMetadataCompat.METADATA_KEY_ALBUM_ART, art);
        mediaSession.setMetadata(mb.build());
    }

    // ------------------------------------------------------------------
    // Equalizer / Bass boost (disimpan dan dipulihkan)
    // ------------------------------------------------------------------

    private void setupEffects(int sessionId) {
        releaseEffects();
        if (sessionId == C.AUDIO_SESSION_ID_UNSET) return;
        // Equalizer dan bass boost hanya untuk pengguna berdaftar; tetamu mendengar bunyi asal.
        if (!Auth.isLoggedIn(this)) return;
        SharedPreferences sp = getSharedPreferences(EQ_PREFS, MODE_PRIVATE);
        try {
            equalizer = new Equalizer(0, sessionId);
            equalizer.setEnabled(true);
            short[] range = equalizer.getBandLevelRange();
            for (short i = 0; i < equalizer.getNumberOfBands(); i++) {
                int saved = sp.getInt("band" + i, Integer.MIN_VALUE);
                if (saved != Integer.MIN_VALUE) {
                    int lvl = Math.max(range[0], Math.min(range[1], saved));
                    equalizer.setBandLevel(i, (short) lvl);
                }
            }
        } catch (Throwable t) {
            equalizer = null;
        }
        try {
            bassBoost = new BassBoost(0, sessionId);
            bassBoost.setEnabled(true);
            int saved = sp.getInt("bass", -1);
            if (saved >= 0 && bassBoost.getStrengthSupported()) {
                bassBoost.setStrength((short) Math.min(1000, saved));
            }
        } catch (Throwable t) {
            bassBoost = null;
        }
    }

    private void releaseEffects() {
        try { if (equalizer != null) equalizer.release(); } catch (Throwable ignored) {}
        try { if (bassBoost != null) bassBoost.release(); } catch (Throwable ignored) {}
        equalizer = null;
        bassBoost = null;
    }

    Equalizer getEqualizer() { return equalizer; }

    BassBoost getBassBoost() { return bassBoost; }

    void setBandLevel(short band, short level) {
        try {
            if (equalizer != null) equalizer.setBandLevel(band, level);
            getSharedPreferences(EQ_PREFS, MODE_PRIVATE).edit()
                .putInt("band" + band, level).apply();
        } catch (Throwable ignored) {}
    }

    void setBassStrength(short strength) {
        try {
            if (bassBoost != null) bassBoost.setStrength(strength);
            getSharedPreferences(EQ_PREFS, MODE_PRIVATE).edit()
                .putInt("bass", strength).apply();
        } catch (Throwable ignored) {}
    }

    void resetEffects() {
        getSharedPreferences(EQ_PREFS, MODE_PRIVATE).edit().clear().apply();
        try {
            if (equalizer != null) {
                for (short i = 0; i < equalizer.getNumberOfBands(); i++) {
                    equalizer.setBandLevel(i, (short) 0);
                }
            }
            if (bassBoost != null && bassBoost.getStrengthSupported()) {
                bassBoost.setStrength((short) 0);
            }
        } catch (Throwable ignored) {}
    }
}
