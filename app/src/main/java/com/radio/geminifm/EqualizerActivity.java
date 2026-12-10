package com.radio.geminifm;

import android.content.res.ColorStateList;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Equalizer;
import android.os.Bundle;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;

import java.util.Locale;

/**
 * Equalizer terikat kepada sesi audio RadioService sebenar, jadi ia benar-benar
 * mengubah bunyi radio. Tetapan disimpan dan dipulihkan pada sesi seterusnya.
 */
public class EqualizerActivity extends AppCompatActivity {

    private LinearLayout eqContainer;
    private View eqCard, bassCard, btnReset;
    private TextView eqInfo, bassLabel;
    private SeekBar bassSeek;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Auth.isLoggedIn(this)) {
            // Equalizer hanya untuk pengguna berdaftar.
            startActivity(new android.content.Intent(this, LoginActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_equalizer);

        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        eqContainer = findViewById(R.id.eqContainer);
        eqCard = findViewById(R.id.eqCard);
        bassCard = findViewById(R.id.bassCard);
        btnReset = findViewById(R.id.btnReset);
        eqInfo = findViewById(R.id.eqInfo);
        bassLabel = findViewById(R.id.bassLabel);
        bassSeek = findViewById(R.id.bassSeek);

        btnReset.setOnClickListener(v -> {
            RadioService s = RadioService.instance;
            if (s != null) {
                s.resetEffects();
                bind();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        bind();
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private void bind() {
        eqContainer.removeAllViews();
        final RadioService service = RadioService.instance;
        final Equalizer eq = service != null ? service.getEqualizer() : null;

        if (service == null || eq == null) {
            eqInfo.setVisibility(View.VISIBLE);
            eqCard.setVisibility(View.GONE);
            bassCard.setVisibility(View.GONE);
            btnReset.setVisibility(View.GONE);
            return;
        }

        eqInfo.setVisibility(View.GONE);
        eqCard.setVisibility(View.VISIBLE);
        btnReset.setVisibility(View.VISIBLE);

        final short minLevel = eq.getBandLevelRange()[0];
        final short maxLevel = eq.getBandLevelRange()[1];
        int accent = ContextCompat.getColor(this, R.color.accent);
        int stroke = ContextCompat.getColor(this, R.color.stroke);

        for (short b = 0; b < eq.getNumberOfBands(); b++) {
            final short band = b;

            LinearLayout header = new LinearLayout(this);
            header.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            hp.topMargin = dp(14);
            header.setLayoutParams(hp);

            int hz = eq.getCenterFreq(band) / 1000;
            String freq = hz >= 1000
                ? String.format(Locale.US, "%.1f kHz", hz / 1000f)
                : hz + " Hz";

            TextView freqText = new TextView(this);
            freqText.setText(freq);
            freqText.setTextColor(ContextCompat.getColor(this, R.color.text_primary));
            freqText.setTextSize(14);
            freqText.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            final TextView dbText = new TextView(this);
            dbText.setTextColor(accent);
            dbText.setTextSize(13);

            header.addView(freqText);
            header.addView(dbText);

            SeekBar seek = new SeekBar(this);
            seek.setMax(maxLevel - minLevel);
            seek.setProgress(eq.getBandLevel(band) - minLevel);
            seek.setProgressTintList(ColorStateList.valueOf(accent));
            seek.setThumbTintList(ColorStateList.valueOf(accent));
            seek.setProgressBackgroundTintList(ColorStateList.valueOf(stroke));
            dbText.setText(formatDb(eq.getBandLevel(band)));

            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    if (!fromUser) return;
                    short level = (short) (progress + minLevel);
                    service.setBandLevel(band, level);
                    dbText.setText(formatDb(level));
                }
                @Override public void onStartTrackingTouch(SeekBar sb) {}
                @Override public void onStopTrackingTouch(SeekBar sb) {}
            });

            eqContainer.addView(header);
            eqContainer.addView(seek);
        }

        // Bass boost
        final BassBoost bass = service.getBassBoost();
        if (bass != null && bass.getStrengthSupported()) {
            bassCard.setVisibility(View.VISIBLE);
            bassSeek.setMax(1000);
            bassSeek.setProgress(bass.getRoundedStrength());
            bassLabel.setText((bassSeek.getProgress() / 10) + "%");
            bassSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                    bassLabel.setText((progress / 10) + "%");
                    if (fromUser) service.setBassStrength((short) progress);
                }
                @Override public void onStartTrackingTouch(SeekBar sb) {}
                @Override public void onStopTrackingTouch(SeekBar sb) {}
            });
        } else {
            bassCard.setVisibility(View.GONE);
        }
    }

    private static String formatDb(int millibel) {
        return String.format(Locale.US, "%+.0f dB", millibel / 100f);
    }
}
