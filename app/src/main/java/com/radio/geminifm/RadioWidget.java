package com.radio.geminifm;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.widget.RemoteViews;

/** Widget skrin utama. Semua butang terus menghantar arahan ke RadioService. */
public class RadioWidget extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            manager.updateAppWidget(id, build(context));
        }
    }

    public static void updateAll(Context context) {
        try {
            AppWidgetManager manager = AppWidgetManager.getInstance(context);
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, RadioWidget.class));
            if (ids == null || ids.length == 0) return;
            RemoteViews views = build(context);
            for (int id : ids) manager.updateAppWidget(id, views);
        } catch (Exception ignored) {}
    }

    private static RemoteViews build(Context context) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_radio);

        String state = RadioService.state;
        boolean active = RadioService.isActiveState(state);
        boolean running = !RadioService.ST_STOPPED.equals(state);

        // Teks: tajuk lagu jika sedang main, jika tidak status semasa
        String text = (RadioService.ST_PLAYING.equals(state) && !RadioService.song.isEmpty())
            ? (RadioService.artist.isEmpty()
                ? RadioService.song
                : RadioService.artist + " – " + RadioService.song)
            : RadioService.statusLabel(state);
        views.setTextViewText(R.id.widgetStatus, text);

        views.setImageViewResource(R.id.widgetPlayBtn,
            active ? R.drawable.ic_pause : R.drawable.ic_play);
        views.setContentDescription(R.id.widgetPlayBtn, active ? "Jeda" : "Main");
        views.setViewVisibility(R.id.widgetStopBtn,
            running ? android.view.View.VISIBLE : android.view.View.GONE);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;

        Intent toggle = new Intent(context, RadioService.class)
            .setAction(RadioService.ACTION_TOGGLE);
        PendingIntent togglePending = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            ? PendingIntent.getForegroundService(context, 10, toggle, flags)
            : PendingIntent.getService(context, 10, toggle, flags);
        views.setOnClickPendingIntent(R.id.widgetPlayBtn, togglePending);

        Intent stop = new Intent(context, RadioService.class)
            .setAction(RadioService.ACTION_STOP);
        views.setOnClickPendingIntent(R.id.widgetStopBtn,
            PendingIntent.getService(context, 11, stop, flags));

        Intent open = new Intent(context, MainActivity.class)
            .setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        views.setOnClickPendingIntent(R.id.widgetLogo,
            PendingIntent.getActivity(context, 12, open, flags));

        return views;
    }
}
