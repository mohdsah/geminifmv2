package com.radio.geminifm;

import android.app.Activity;
import android.content.Intent;

import androidx.appcompat.app.AlertDialog;

/** Pintu ciri yang memerlukan akaun (AI dan Equalizer). Radio sentiasa percuma tanpa akaun. */
public final class AuthGate {

    private AuthGate() {}

    /** Jalankan {@code action} jika sudah log masuk; jika tidak, tawarkan log masuk / daftar. */
    public static void require(Activity a, int featureNameRes, Runnable action) {
        if (Auth.isLoggedIn(a)) {
            action.run();
            return;
        }
        String feature = a.getString(featureNameRes);
        new AlertDialog.Builder(a)
                .setTitle(R.string.auth_required_title)
                .setMessage(a.getString(R.string.auth_required_msg, feature))
                .setPositiveButton(R.string.auth_login_register,
                        (d, w) -> a.startActivity(new Intent(a, LoginActivity.class)))
                .setNegativeButton(R.string.auth_cancel, null)
                .show();
    }
}
