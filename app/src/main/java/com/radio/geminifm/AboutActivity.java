package com.radio.geminifm;

import android.os.Bundle;
import android.view.View;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;

import android.widget.TextView;

public class AboutActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);

        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        TextView version = findViewById(R.id.aboutVersionText);
        version.setText("Versi " + Links.version(this));

        findViewById(R.id.btnCheckUpdate).setOnClickListener(v ->
            new UpdateChecker(this).check(true));

        boolean any = false;
        any |= bind(R.id.btnCall, !Links.empty(AppConfig.PHONE), () -> Links.phone(this));
        any |= bind(R.id.btnEmail, !Links.empty(AppConfig.EMAIL), () -> Links.email(this));
        any |= bind(R.id.btnWebsite, !Links.empty(AppConfig.WEBSITE),
            () -> Links.web(this, AppConfig.WEBSITE));
        any |= bind(R.id.btnFacebook, !Links.empty(AppConfig.FACEBOOK),
            () -> Links.web(this, AppConfig.FACEBOOK));
        any |= bind(R.id.btnTiktok, !Links.empty(AppConfig.TIKTOK),
            () -> Links.web(this, AppConfig.TIKTOK));
        any |= bind(R.id.btnWhatsapp, AppConfig.WHATSAPP.replaceAll("[^0-9]", "").length() >= 10,
            () -> Links.whatsapp(this));
        any |= bind(R.id.btnInstagram, !Links.empty(AppConfig.INSTAGRAM),
            () -> Links.web(this, AppConfig.INSTAGRAM));
        any |= bind(R.id.btnRate, AppConfig.SHOW_RATE, () -> Links.rate(this));

        // Tiada maklumat hubungan ditetapkan: sembunyikan keseluruhan kad
        findViewById(R.id.contactCard).setVisibility(any ? View.VISIBLE : View.GONE);
    }

    /** Papar butang hanya jika ia berfungsi; kembalikan sama ada ia dipaparkan. */
    private boolean bind(int id, boolean available, Runnable action) {
        View v = findViewById(id);
        v.setVisibility(available ? View.VISIBLE : View.GONE);
        if (available) v.setOnClickListener(x -> action.run());
        return available;
    }
}
