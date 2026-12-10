package com.radio.geminifm;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

public final class Links {
    private Links() {}

    static boolean empty(String s) {
        return s == null || s.trim().isEmpty();
    }

    static void start(Context c, Intent i) {
        try {
            c.startActivity(i);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(c, "Tiada aplikasi untuk membuka ini",
                Toast.LENGTH_SHORT).show();
        }
    }

    public static void phone(Context c) {
        if (empty(AppConfig.PHONE)) return;
        start(c, new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + AppConfig.PHONE)));
    }

    public static void email(Context c) {
        if (empty(AppConfig.EMAIL)) return;
        start(c, new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:" + AppConfig.EMAIL)));
    }

    public static void web(Context c, String url) {
        if (empty(url)) return;
        start(c, new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    }

    public static void whatsapp(Context c) {
        String n = AppConfig.WHATSAPP.replaceAll("[^0-9]", "");
        if (n.length() < 10) return;
        web(c, "https://wa.me/" + n);
    }

    public static void rate(Context c) {
        try {
            c.startActivity(new Intent(Intent.ACTION_VIEW,
                Uri.parse("market://details?id=" + c.getPackageName())));
        } catch (ActivityNotFoundException e) {
            web(c, "https://play.google.com/store/apps/details?id=" + c.getPackageName());
        }
    }

    public static String version(Context c) {
        try {
            return c.getPackageManager()
                .getPackageInfo(c.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "-";
        }
    }
}
