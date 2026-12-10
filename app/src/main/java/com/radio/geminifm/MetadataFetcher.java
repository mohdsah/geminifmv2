package com.radio.geminifm;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Ambil tajuk lagu (JSON status Shoutcast) dan seni album (iTunes). */
public final class MetadataFetcher {

    public interface StatusCallback {
        void onStatus(String artist, String title);
    }

    public interface ArtworkCallback {
        void onArtwork(Bitmap bitmap);
    }

    private static final ExecutorService EXEC = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final Object CACHE_LOCK = new Object();
    private static String cachedKey = "";
    private static Bitmap cachedBitmap = null;

    private MetadataFetcher() {}

    // ------------------------------------------------------------------

    /** Tajuk lagu daripada Shoutcast v1 /7.html (medan ke-7 dan seterusnya; tajuk boleh mengandungi koma). */
    static String parseSevenHtmlTitle(String html) {
        if (html == null) return "";
        String t = html.replaceAll("(?is)<[^>]*>", "").trim();
        String[] f = t.split(",", 7);
        return f.length >= 7 ? f[6].trim() : "";
    }

    public static void fetchStatus(String url, StatusCallback cb) {
        EXEC.execute(() -> {
            String artist = "";
            String title = "";
            try {
                String body = httpGet(url, 5000);
                String raw;
                String artistField;
                if (url.contains("/7.html")) {
                    // Shoutcast v1: <body>semasa,status,puncak,maks,unik,bitrate,lagu</body>
                    raw = parseSevenHtmlTitle(body);
                    artistField = "";
                } else {
                    Object root = new JSONTokener(body).nextValue();
                    raw = firstNonEmpty(root, "songtitle", "title", "song");
                    artistField = firstNonEmpty(root, "artist");
                }

                if (artistField.isEmpty() && raw.contains(" - ")) {
                    String[] p = split(raw);
                    artist = p[0];
                    title = p[1];
                } else {
                    artist = clean(artistField);
                    title = clean(raw);
                }
            } catch (Exception ignored) {
                // Status tidak tersedia buat masa ini; cuba lagi pada pusingan seterusnya.
            }
            final String a = artist;
            final String t = title;
            if (!t.isEmpty()) MAIN.post(() -> cb.onStatus(a, t));
        });
    }

    public static void fetchArtwork(String artist, String title, ArtworkCallback cb) {
        final String key = artist + "|" + title;
        EXEC.execute(() -> {
            Bitmap bmp = null;
            synchronized (CACHE_LOCK) {
                if (key.equals(cachedKey)) bmp = cachedBitmap;
            }
            if (bmp == null) {
                bmp = downloadArtwork(artist, title);
                if (bmp != null) {
                    synchronized (CACHE_LOCK) {
                        cachedKey = key;
                        cachedBitmap = bmp;
                    }
                }
            }
            final Bitmap result = bmp;
            MAIN.post(() -> cb.onArtwork(result));
        });
    }

    // ------------------------------------------------------------------

    /** Pecah "Artis - Lagu" kepada {artis, lagu}. Jika tiada pemisah, artis kosong. */
    public static String[] split(String raw) {
        String s = clean(raw);
        int i = s.indexOf(" - ");
        if (i > 0) {
            return new String[]{ s.substring(0, i).trim(), s.substring(i + 3).trim() };
        }
        return new String[]{ "", s };
    }

    static String clean(String s) {
        if (s == null) return "";
        return s.replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .trim();
    }

    private static String firstNonEmpty(Object root, String... keys) {
        for (String k : keys) {
            String v = findString(root, k);
            if (v != null && !v.trim().isEmpty()) return v;
        }
        return "";
    }

    private static String findString(Object node, String key) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            Object direct = o.opt(key);
            if (direct instanceof String && !((String) direct).trim().isEmpty()) {
                return (String) direct;
            }
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String r = findString(o.opt(it.next()), key);
                if (r != null) return r;
            }
        } else if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length(); i++) {
                String r = findString(arr.opt(i), key);
                if (r != null) return r;
            }
        }
        return null;
    }

    private static Bitmap downloadArtwork(String artist, String title) {
        try {
            String term = (artist + " " + title).trim();
            String api = "https://itunes.apple.com/search?term="
                + URLEncoder.encode(term, "UTF-8")
                + "&media=music&entity=song&limit=1";

            JSONObject json = new JSONObject(httpGet(api, 5000));
            JSONArray results = json.optJSONArray("results");
            if (results == null || results.length() == 0) return null;

            String artUrl = results.getJSONObject(0).optString("artworkUrl100", "");
            if (artUrl.isEmpty()) return null;
            artUrl = artUrl.replace("100x100bb", "600x600bb");

            HttpURLConnection conn = (HttpURLConnection) new URL(artUrl).openConnection();
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(8000);
            try {
                if (conn.getResponseCode() != 200) return null;
                try (InputStream is = conn.getInputStream()) {
                    return BitmapFactory.decodeStream(is);
                }
            } finally {
                conn.disconnect();
            }
        } catch (Exception e) {
            return null;
        }
    }

    private static String httpGet(String urlStr, int timeoutMs) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlStr).openConnection();
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        try {
            if (conn.getResponseCode() != 200) throw new Exception("HTTP " + conn.getResponseCode());
            StringBuilder sb = new StringBuilder();
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                char[] buf = new char[2048];
                int n;
                while ((n = r.read(buf)) != -1 && sb.length() < 65536) sb.append(buf, 0, n);
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }
}
