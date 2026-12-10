package com.radio.geminifm;

import com.google.firebase.messaging.FirebaseMessaging;
import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

/** Menerima push "DJ ... ON AIR" daripada Worker walaupun app ditutup. */
public class OnAirPushService extends FirebaseMessagingService {
    static final String TOPIC = "onair";

    /** Langgan topik; dipanggil dari MainActivity. */
    static void subscribe() {
        try {
            FirebaseMessaging.getInstance().subscribeToTopic(TOPIC);
        } catch (Exception ignored) {
            // Firebase belum dikonfigurasi; app kekal berfungsi tanpa push.
        }
    }

    @Override
    public void onMessageReceived(RemoteMessage msg) {
        Map<String, String> d = msg.getData();
        if (!"onair".equals(d.get("type"))) return;
        String dj = d.get("dj");
        OnAirWatcher.notifyOnAir(getApplicationContext(), dj == null || dj.isEmpty() ? "GeMiniFm" : dj);
    }
}
