package com.radio.geminifm;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.util.Locale;

/** Dialog pilihan sleep timer. Pemasa sebenar dijalankan oleh RadioService. */
public class SleepTimerDialog {

    public interface Listener {
        void onSelect(int minutes);
        void onCancelTimer();
    }

    private final Context context;
    private final Listener listener;

    public SleepTimerDialog(Context context, Listener listener) {
        this.context = context;
        this.listener = listener;
    }

    public void show() {
        View view = LayoutInflater.from(context).inflate(R.layout.dialog_sleep_timer, null);
        AlertDialog dialog = new MaterialAlertDialogBuilder(context)
            .setView(view)
            .create();

        TextView timerText = view.findViewById(R.id.timerText);
        long left = RadioService.sleepEndAt - System.currentTimeMillis();
        if (RadioService.sleepEndAt > 0 && left > 0) {
            long sec = left / 1000;
            timerText.setText(String.format(Locale.getDefault(),
                "Radio akan berhenti dalam %02d:%02d", sec / 60, sec % 60));
        }

        bind(view, dialog, R.id.btn15, 15);
        bind(view, dialog, R.id.btn30, 30);
        bind(view, dialog, R.id.btn45, 45);
        bind(view, dialog, R.id.btn60, 60);

        view.findViewById(R.id.btnCancel).setOnClickListener(v -> {
            listener.onCancelTimer();
            dialog.dismiss();
        });

        dialog.show();
    }

    private void bind(View root, AlertDialog dialog, int id, int minutes) {
        root.findViewById(id).setOnClickListener(v -> {
            listener.onSelect(minutes);
            dialog.dismiss();
        });
    }
}
