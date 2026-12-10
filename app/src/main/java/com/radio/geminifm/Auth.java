package com.radio.geminifm;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Akaun pendengar: sesi tempatan + panggilan ke Worker (/auth/*).
 * Kata laluan tidak pernah disimpan dalam app; hanya token sesi, nama dan e-mel.
 * Panggilan rangkaian MESTI dibuat di thread latar.
 */
public final class Auth {

    private static final String PREFS = "auth_session";

    /** Hasil panggilan: ok, atau mesej ralat yang boleh dipaparkan. */
    public static final class Result {
        public final boolean ok;
        public final String error;
        public final int status;

        Result(boolean ok, String error, int status) {
            this.ok = ok;
            this.error = error;
            this.status = status;
        }
    }

    private Auth() {}

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean isLoggedIn(Context c) {
        return !token(c).isEmpty();
    }

    public static String token(Context c) {
        return prefs(c).getString("token", "");
    }

    public static String name(Context c) {
        return prefs(c).getString("name", "");
    }

    public static String email(Context c) {
        return prefs(c).getString("email", "");
    }

    /** Buang sesi tempatan sahaja (tanpa rangkaian). */
    public static void clear(Context c) {
        prefs(c).edit().clear().apply();
    }

    private static void saveSession(Context c, JSONObject res) {
        JSONObject u = res.optJSONObject("user");
        SharedPreferences.Editor e = prefs(c).edit();
        String t = res.optString("token", "");
        if (!t.isEmpty()) e.putString("token", t);
        if (u != null) {
            e.putString("name", u.optString("name", ""));
            e.putString("email", u.optString("email", ""));
        }
        e.apply();
    }

    public static Result register(Context c, String name, String email, String password) {
        return post(c, "/auth/register", body("name", name, "email", email, "password", password), false);
    }

    public static Result login(Context c, String email, String password) {
        return post(c, "/auth/login", body("email", email, "password", password), false);
    }

    public static Result updateName(Context c, String name) {
        return post(c, "/auth/profile", body("name", name), true);
    }

    /** Log keluar: beritahu server, tetapi sesi tempatan sentiasa dibuang walaupun rangkaian gagal. */
    public static void logout(Context c) {
        try {
            post(c, "/auth/logout", new JSONObject(), true);
        } finally {
            clear(c);
        }
    }

    public static Result deleteAccount(Context c, String password) {
        Result r = post(c, "/auth/delete", body("password", password), true);
        if (r.ok) clear(c);
        return r;
    }

    private static JSONObject body(String... kv) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i + 1 < kv.length; i += 2) o.put(kv[i], kv[i + 1]);
        } catch (Exception ignored) {}
        return o;
    }

    private static Result post(Context c, String path, JSONObject body, boolean authed) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(AppConfig.WORKER_URL + path).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            if (authed) conn.setRequestProperty("Authorization", "Bearer " + token(c));
            conn.setDoOutput(true);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            String raw = readAll(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            JSONObject json;
            try {
                json = raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
            } catch (Exception e) {
                json = new JSONObject();
            }
            if (code == 200) {
                if (json.has("token") || json.has("user")) saveSession(c, json);
                return new Result(true, "", code);
            }
            if (code == 401 && authed) {
                // Sesi sudah tamat di server.
                clear(c);
            }
            String msg = json.optString("error", "");
            if (msg.isEmpty()) msg = "Ralat pelayan (" + code + "). Cuba sebentar lagi.";
            return new Result(false, msg, code);
        } catch (Exception e) {
            return new Result(false, "Gagal menyambung. Semak sambungan internet anda.", -1);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }
}
