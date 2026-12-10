package com.radio.geminifm;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageButton;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.documentfile.provider.DocumentFile;
import androidx.media3.common.AudioAttributes;
import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.MediaMetadata;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.ExoPlayer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Main fail MP3 dari folder pilihan pengguna (Storage Access Framework). */
public class OfflineActivity extends AppCompatActivity {

    private static final String PREFS = "offline_prefs";
    private static final String KEY_FOLDER = "folder_uri";

    private ListView trackList;
    private TextView folderText, nowPlaying, timeText;
    private SeekBar seekBar;
    private ImageButton btnPlay, btnPrev, btnNext;
    private ExoPlayer player;
    private TrackAdapter adapter;

    private final List<Uri> uris = new ArrayList<>();
    private final List<String> names = new ArrayList<>();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean dragging = false;
    private boolean destroyed = false;

    private final ActivityResultLauncher<Uri> folderPicker =
        registerForActivityResult(new ActivityResultContracts.OpenDocumentTree(), uri -> {
            if (uri == null) return;
            try {
                getContentResolver().takePersistableUriPermission(uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_FOLDER, uri.toString()).apply();
            loadFolder(uri);
        });

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (destroyed || player == null) return;
            long dur = player.getDuration();
            long pos = player.getCurrentPosition();
            if (dur > 0 && !dragging) {
                seekBar.setMax((int) dur);
                seekBar.setProgress((int) pos);
            }
            timeText.setText(fmt(pos) + " / " + (dur > 0 ? fmt(dur) : "00:00"));
            ui.postDelayed(this, 500);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_offline);

        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        trackList = findViewById(R.id.trackList);
        folderText = findViewById(R.id.folderText);
        nowPlaying = findViewById(R.id.nowPlaying);
        timeText = findViewById(R.id.timeText);
        seekBar = findViewById(R.id.seekBar);
        btnPlay = findViewById(R.id.btnPlay);
        btnPrev = findViewById(R.id.btnPrev);
        btnNext = findViewById(R.id.btnNext);

        adapter = new TrackAdapter(this, names);
        trackList.setAdapter(adapter);

        initPlayer();

        findViewById(R.id.btnPickFolder).setOnClickListener(v -> folderPicker.launch(null));

        trackList.setOnItemClickListener((p, v, pos, id) -> {
            if (player == null || pos >= uris.size()) return;
            stopRadioIfRunning();
            player.seekTo(pos, 0);
            player.play();
        });

        btnPlay.setOnClickListener(v -> {
            if (player == null) return;
            if (uris.isEmpty()) {
                Toast.makeText(this, "Pilih folder MP3 dahulu.", Toast.LENGTH_SHORT).show();
                return;
            }
            if (player.isPlaying()) {
                player.pause();
            } else {
                stopRadioIfRunning();
                if (player.getPlaybackState() == Player.STATE_ENDED) player.seekTo(0, 0);
                player.play();
            }
        });

        btnNext.setOnClickListener(v -> {
            if (player != null && !uris.isEmpty()) player.seekToNextMediaItem();
        });
        btnPrev.setOnClickListener(v -> {
            if (player == null || uris.isEmpty()) return;
            if (player.getCurrentPosition() > 3000) player.seekTo(0);
            else player.seekToPreviousMediaItem();
        });

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {}
            @Override public void onStartTrackingTouch(SeekBar sb) { dragging = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                dragging = false;
                if (player != null) player.seekTo(sb.getProgress());
            }
        });

        // Pulihkan folder terakhir
        String saved = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_FOLDER, null);
        if (saved != null) loadFolder(Uri.parse(saved));
    }

    private void initPlayer() {
        player = new ExoPlayer.Builder(this)
            .setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .build(), true)
            .setHandleAudioBecomingNoisy(true)
            .build();
        player.setRepeatMode(Player.REPEAT_MODE_ALL);

        player.addListener(new Player.Listener() {
            @Override
            public void onIsPlayingChanged(boolean isPlaying) {
                btnPlay.setImageResource(isPlaying ? R.drawable.ic_pause : R.drawable.ic_play);
            }

            @Override
            public void onMediaItemTransition(MediaItem item, int reason) {
                updateNowPlaying();
            }
        });

        ui.post(progressTick);
    }

    private void stopRadioIfRunning() {
        if (!RadioService.ST_STOPPED.equals(RadioService.state)) {
            stopService(new Intent(this, RadioService.class));
        }
    }

    // ------------------------------------------------------------------

    private void loadFolder(Uri treeUri) {
        folderText.setText("Memuatkan senarai lagu…");
        new Thread(() -> {
            List<Uri> foundUris = new ArrayList<>();
            List<String> foundNames = new ArrayList<>();
            boolean accessible = true;
            try {
                DocumentFile dir = DocumentFile.fromTreeUri(this, treeUri);
                if (dir == null || !dir.canRead()) {
                    accessible = false;
                } else {
                    DocumentFile[] files = dir.listFiles();
                    List<DocumentFile> mp3 = new ArrayList<>();
                    for (DocumentFile f : files) {
                        String n = f.getName();
                        if (f.isFile() && n != null && n.toLowerCase(Locale.ROOT).endsWith(".mp3")) {
                            mp3.add(f);
                        }
                    }
                    Collections.sort(mp3, (a, b) ->
                        String.valueOf(a.getName()).compareToIgnoreCase(String.valueOf(b.getName())));
                    for (DocumentFile f : mp3) {
                        foundUris.add(f.getUri());
                        String n = f.getName();
                        foundNames.add(n.substring(0, n.length() - 4));
                    }
                }
            } catch (Exception e) {
                accessible = false;
            }

            final boolean ok = accessible;
            runOnUiThread(() -> {
                if (destroyed || player == null) return;
                if (!ok) {
                    folderText.setText("Folder tidak dapat dibaca. Sila pilih semula.");
                    return;
                }
                applyTracks(foundUris, foundNames);
            });
        }).start();
    }

    private void applyTracks(List<Uri> newUris, List<String> newNames) {
        uris.clear();
        uris.addAll(newUris);
        names.clear();
        names.addAll(newNames);
        adapter.notifyDataSetChanged();

        player.setPlayWhenReady(false);
        List<MediaItem> items = new ArrayList<>();
        for (int i = 0; i < newUris.size(); i++) {
            items.add(new MediaItem.Builder()
                .setUri(newUris.get(i))
                .setMediaMetadata(new MediaMetadata.Builder().setTitle(newNames.get(i)).build())
                .build());
        }
        player.setMediaItems(items);
        player.prepare();

        folderText.setText(newUris.isEmpty()
            ? "Tiada fail MP3 dijumpai dalam folder ini."
            : newUris.size() + " lagu ditemui.");
        updateNowPlaying();
    }

    private void updateNowPlaying() {
        if (player == null) return;
        int idx = player.getCurrentMediaItemIndex();
        if (uris.isEmpty() || idx < 0 || idx >= names.size()) {
            nowPlaying.setText("Tiada lagu dimainkan");
        } else {
            nowPlaying.setText(names.get(idx));
        }
        adapter.notifyDataSetChanged();
    }

    private static String fmt(long ms) {
        long s = Math.max(0, ms) / 1000;
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        ui.removeCallbacksAndMessages(null);
        if (player != null) {
            player.release();
            player = null;
        }
        super.onDestroy();
    }

    /** Senarai lagu dengan lagu semasa ditonjolkan. */
    private class TrackAdapter extends ArrayAdapter<String> {
        TrackAdapter(Context c, List<String> data) {
            super(c, R.layout.item_track, data);
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            TextView v = (TextView) super.getView(position, convertView, parent);
            boolean current = player != null && !uris.isEmpty()
                && position == player.getCurrentMediaItemIndex();
            v.setTextColor(ContextCompat.getColor(getContext(),
                current ? R.color.accent : R.color.text_primary));
            v.setTypeface(null, current ? Typeface.BOLD : Typeface.NORMAL);
            return v;
        }
    }
}
