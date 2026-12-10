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
        return !prefs(c).getString("token", "").isEmpty();
    }

    /** Token akses semasa. Untuk akaun Supabase, diperbaharui automatik jika hampir tamat (panggil di thread latar). */
    public static String token(Context c) {
        SharedPreferences p = prefs(c);
        String refresh = p.getString("refresh", "");
        if (!refresh.isEmpty() && System.currentTimeMillis() > p.getLong("exp", 0) - 60_000L) {
            refreshSession(c, refresh);
        }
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

    private static void refreshSession(Context c, String refresh) {
        try {
            JSONObject res = sb("POST", "/auth/v1/token?grant_type=refresh_token", body("refresh_token", refresh), null);
            if (res.optInt("_code") == 200) saveSb(c, res);
            else if (res.optInt("_code") == 400 || res.optInt("_code") == 401) clear(c);
        } catch (Exception ignored) {}
    }

    private static void saveSb(Context c, JSONObject res) {
        SharedPreferences.Editor e = prefs(c).edit();
        e.putString("token", res.optString("access_token", ""));
        e.putString("refresh", res.optString("refresh_token", ""));
        e.putLong("exp", System.currentTimeMillis() + res.optLong("expires_in", 3600) * 1000L);
        JSONObject u = res.optJSONObject("user");
        if (u != null) {
            JSONObject md = u.optJSONObject("user_metadata");
            String nm = md != null ? md.optString("name", "") : "";
            String em = u.optString("email", "");
            if (nm.isEmpty() && em.contains("@")) nm = em.substring(0, em.indexOf('@'));
            e.putString("name", nm);
            e.putString("email", em);
        }
        e.apply();
    }

    /** Panggilan REST Supabase. Pulangkan JSON dengan medan _code (status HTTP). */
    private static JSONObject sb(String method, String path, JSONObject body, String bearer) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(AppConfig.SUPABASE_URL + path).openConnection();
        try {
            conn.setRequestMethod(method);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("apikey", AppConfig.SUPABASE_KEY);
            conn.setRequestProperty("Authorization", "Bearer " + (bearer != null ? bearer : AppConfig.SUPABASE_KEY));
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            if (body != null) {
                conn.setDoOutput(true);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }
            }
            int code = conn.getResponseCode();
            String raw = readAll(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
            JSONObject j;
            try { j = raw.isEmpty() ? new JSONObject() : new JSONObject(raw); } catch (Exception e) { j = new JSONObject(); }
            j.put("_code", code);
            return j;
        } finally {
            conn.disconnect();
        }
    }

    private static String sbError(JSONObject j, int code) {
        String m = (j.optString("error_code", "") + " " + j.optString("msg", "") + " " + j.optString("error_description", "")).toLowerCase();
        if (m.contains("invalid_credentials") || m.contains("invalid login")) return "E-mel atau kata laluan salah.";
        if (m.contains("email_not_confirmed") || m.contains("not confirmed")) return "E-mel belum disahkan. Semak peti masuk anda.";
        if (m.contains("already") || m.contains("registered")) return "E-mel ini sudah didaftarkan. Sila log masuk.";
        if (m.contains("weak_password") || m.contains("password")) return "Kata laluan terlalu lemah (minimum 8 aksara).";
        if (m.contains("rate") || code == 429) return "Terlalu banyak percubaan. Cuba lagi sebentar.";
        return "Ralat pelayan (" + code + "). Cuba sebentar lagi.";
    }

    public static Result register(Context c, String name, String email, String password) {
        try {
            JSONObject md = body("name", name);
            JSONObject b = body("email", email, "password", password);
            b.put("data", md);
            JSONObject r = sb("POST", "/auth/v1/signup", b, null);
            int code = r.optInt("_code");
            if (code == 200 && r.has("access_token")) {
                saveSb(c, r);
                return new Result(true, "", code);
            }
            if (code == 200) {
                return new Result(false, "Akaun dicipta. Sila semak e-mel anda untuk pengesahan, kemudian log masuk.", code);
            }
            return new Result(false, sbError(r, code), code);
        } catch (Exception e) {
            return new Result(false, "Gagal menyambung. Semak sambungan internet anda.", -1);
        }
    }

    public static Result login(Context c, String email, String password) {
        try {
            JSONObject r = sb("POST", "/auth/v1/token?grant_type=password", body("email", email, "password", password), null);
            int code = r.optInt("_code");
            if (code == 200) {
                saveSb(c, r);
                return new Result(true, "", code);
            }
            // Akaun lama (didaftar sebelum akaun tunggal): cuba log masuk Worker.
            if (code == 400) {
                Result legacy = post(c, "/auth/login", body("email", email, "password", password), false);
                if (legacy.ok) {
                    prefs(c).edit().remove("refresh").remove("exp").apply();
                    return legacy;
                }
            }
            return new Result(false, sbError(r, code), code);
        } catch (Exception e) {
            return new Result(false, "Gagal menyambung. Semak sambungan internet anda.", -1);
        }
    }

    public static Result updateName(Context c, String name) {
        return post(c, "/auth/profile", body("name", name), true);
    }

    /** Log keluar: beritahu server, tetapi sesi tempatan sentiasa dibuang walaupun rangkaian gagal. */
    public static void logout(Context c) {
        try {
            String refresh = prefs(c).getString("refresh", "");
            if (!refresh.isEmpty()) sb("POST", "/auth/v1/logout", new JSONObject(), token(c));
            else post(c, "/auth/logout", new JSONObject(), true);
        } catch (Exception ignored) {
        } finally {
            clear(c);
        }
    }

    public static Result deleteAccount(Context c, String password) {
        if (!prefs(c).getString("refresh", "").isEmpty()) {
            try {
                JSONObject l = sb("POST", "/auth/v1/token?grant_type=password", body("email", email(c), "password", password), null);
                if (l.optInt("_code") != 200) return new Result(false, "Kata laluan salah.", 401);
                JSONObject d = sb("POST", "/rest/v1/rpc/delete_my_account", new JSONObject(), l.optString("access_token"));
                if (d.optInt("_code") >= 200 && d.optInt("_code") < 300) { clear(c); return new Result(true, "", 200); }
                return new Result(false, "Gagal memadam akaun. Cuba lagi.", d.optInt("_code"));
            } catch (Exception e) {
                return new Result(false, "Gagal menyambung. Semak sambungan internet anda.", -1);
            }
        }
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
