package com.radio.geminifm;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

public class AiChatActivity extends AppCompatActivity {

    // Tukar kepada URL proksi anda (lihat folder ai-proxy/README.md).
    // JANGAN letak API key Gemini di sini.
    static final String AI_PROXY_URL = AppConfig.WORKER_URL + "/chat";

    // Pilihan: jika anda tetapkan APP_TOKEN pada Worker, letak nilai sama di sini.
    static final String AI_APP_TOKEN = "";

    static final int MAX_HISTORY = 10;
    static final int MAX_CHARS = 500;

    private LinearLayout chatList;
    private EditText inputMsg;
    private ImageButton sendBtn;
    private ScrollView scrollView;
    private JSONArray history = new JSONArray();
    private boolean isLoading = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Auth.isLoggedIn(this)) {
            // AI hanya untuk pengguna berdaftar.
            startActivity(new android.content.Intent(this, LoginActivity.class));
            finish();
            return;
        }
        setContentView(R.layout.activity_ai_chat);

        Toolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        chatList = findViewById(R.id.chatList);
        inputMsg = findViewById(R.id.inputMsg);
        sendBtn = findViewById(R.id.sendBtn);
        scrollView = findViewById(R.id.scrollView);

        addBubble("Helo! Saya pembantu AI GeMiniFm. Tanya saya tentang stesen, "
            + "atau request lagu dan minta tukar lagu yang sedang dimainkan oleh AutoDJ. 📻", false);

        // Pulihkan perbualan selepas skrin diputar
        if (savedInstanceState != null) {
            try {
                JSONArray saved = new JSONArray(savedInstanceState.getString("history", "[]"));
                for (int i = 0; i < saved.length(); i++) {
                    JSONObject m = saved.getJSONObject(i);
                    history.put(m);
                    addBubble(m.getString("content"), "user".equals(m.getString("role")));
                }
            } catch (Exception ignored) {}
        }

        sendBtn.setOnClickListener(v -> submit(inputMsg.getText().toString().trim()));

        // Pintasan: satu ketukan untuk perkara yang paling kerap diminta pendengar
        findViewById(R.id.chipChange).setOnClickListener(v ->
            submit("Saya bosan dengan lagu ini, tolong tukar lagu."));
        findViewById(R.id.chipSuggest).setOnClickListener(v ->
            submit("Cadangkan satu lagu untuk saya."));
        findViewById(R.id.chipRequest).setOnClickListener(v -> {
            inputMsg.setText("Saya nak request lagu ");
            inputMsg.requestFocus();
            inputMsg.setSelection(inputMsg.getText().length());
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(inputMsg, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    private void submit(String msg) {
        if (msg.isEmpty() || isLoading) return;
        if (msg.length() > MAX_CHARS) msg = msg.substring(0, MAX_CHARS);
        inputMsg.setText("");
        addBubble(msg, true);
        sendToAI(msg);
    }

    /** ID rawak per pemasangan, supaya had request (cooldown) dikenakan bagi setiap pendengar. Bukan data peribadi. */
    private String deviceId() {
        SharedPreferences sp = getSharedPreferences("ai_prefs", MODE_PRIVATE);
        String id = sp.getString("device_id", "");
        if (id.isEmpty()) {
            id = UUID.randomUUID().toString().replace("-", "");
            sp.edit().putString("device_id", id).apply();
        }
        return id;
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("history", history.toString());
    }

    private void sendToAI(String userMessage) {
        if (AI_PROXY_URL.contains("YOUR-WORKER")) {
            addBubble("AI belum dikonfigurasi. Pentadbir perlu menetapkan AI_PROXY_URL.", false);
            return;
        }

        isLoading = true;
        sendBtn.setEnabled(false);
        sendBtn.setAlpha(0.5f);
        final TextView pending = addBubble("Sedang berfikir…", false);
        pending.setAlpha(0.7f);

        try {
            history.put(new JSONObject().put("role", "user").put("content", userMessage));
        } catch (Exception ignored) {}

        final JSONArray toSend = trimHistory(history);

        new Thread(() -> {
            String reply = null;
            String error = null;
            boolean requested = false;
            boolean sessionExpired = false;
            HttpURLConnection conn = null;
            try {
                JSONObject body = new JSONObject();
                body.put("messages", toSend);
                body.put("device", deviceId());
                // Lagu yang sedang didengar, supaya AI tahu lagu mana yang dimaksudkan "lagu ini"
                if (RadioService.ST_PLAYING.equals(RadioService.state) && !RadioService.song.isEmpty()) {
                    body.put("now", new JSONObject()
                        .put("title", RadioService.song)
                        .put("artist", RadioService.artist));
                }

                conn = (HttpURLConnection) new URL(AI_PROXY_URL).openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                if (!AI_APP_TOKEN.isEmpty()) conn.setRequestProperty("X-App-Token", AI_APP_TOKEN);
                conn.setRequestProperty("Authorization", "Bearer " + Auth.token(this));
                conn.setDoOutput(true);
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);

                try (OutputStream os = conn.getOutputStream()) {
                    os.write(body.toString().getBytes(StandardCharsets.UTF_8));
                }

                int code = conn.getResponseCode();
                InputStream stream = code >= 200 && code < 300
                    ? conn.getInputStream() : conn.getErrorStream();
                String raw = readAll(stream);

                if (code == 401) {
                    Auth.clear(this);
                    sessionExpired = true;
                    error = "Sesi tamat. Sila log masuk semula.";
                } else if (code == 429 && raw.contains("\"error\"")) {
                    error = new JSONObject(raw).optString("error", "Terlalu banyak permintaan. Cuba lagi nanti.");
                } else if (code != 200) {
                    error = "Ralat pelayan AI (" + code + "). Cuba sebentar lagi.";
                } else {
                    JSONObject json = new JSONObject(raw);
                    reply = json.optString("reply", "");
                    requested = json.optJSONObject("requested") != null;
                    if (reply.isEmpty()) error = "Tiada jawapan diterima. Cuba lagi.";
                }
            } catch (Exception e) {
                error = "Gagal menyambung. Semak sambungan internet anda.";
            } finally {
                if (conn != null) conn.disconnect();
            }

            final String finalReply = reply;
            final String finalError = error;
            final boolean finalRequested = requested;
            final boolean finalExpired = sessionExpired;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                pending.setAlpha(1f);
                if (finalReply != null) {
                    try {
                        history.put(new JSONObject()
                            .put("role", "assistant").put("content", finalReply));
                    } catch (Exception ignored) {}
                    pending.setText(finalReply);
                    if (finalRequested) {
                        Toast.makeText(this, "Request dihantar kepada AutoDJ", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    // Buang mesej pengguna yang gagal supaya boleh dihantar semula
                    if (history.length() > 0) history.remove(history.length() - 1);
                    pending.setText(finalError);
                    pending.setTextColor(ContextCompat.getColor(this, R.color.warning));
                }
                if (finalExpired) {
                    startActivity(new android.content.Intent(this, LoginActivity.class));
                    finish();
                    return;
                }
                isLoading = false;
                sendBtn.setEnabled(true);
                sendBtn.setAlpha(1f);
                scrollDown();
            });
        }).start();
    }

    /** Ambil mesej terkini sahaja, dan pastikan ia bermula dengan mesej pengguna. */
    private JSONArray trimHistory(JSONArray src) {
        int start = Math.max(0, src.length() - MAX_HISTORY);
        while (start < src.length()) {
            JSONObject m = src.optJSONObject(start);
            if (m != null && "user".equals(m.optString("role"))) break;
            start++;
        }
        JSONArray out = new JSONArray();
        for (int i = start; i < src.length(); i++) out.put(src.opt(i));
        return out;
    }

    private static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private TextView addBubble(String text, boolean user) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(15);
        tv.setLineSpacing(dp(2), 1f);
        tv.setTextIsSelectable(true);
        tv.setMaxWidth((int) (getResources().getDisplayMetrics().widthPixels * 0.82f));
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        tv.setBackgroundResource(user ? R.drawable.bg_bubble_user : R.drawable.bg_bubble_ai);
        tv.setTextColor(ContextCompat.getColor(this,
            user ? R.color.on_accent : R.color.text_primary));

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = user ? Gravity.END : Gravity.START;
        lp.topMargin = dp(10);
        tv.setLayoutParams(lp);

        chatList.addView(tv);
        scrollDown();
        return tv;
    }

    private void scrollDown() {
        scrollView.post(() -> scrollView.fullScroll(View.FOCUS_DOWN));
    }
}
