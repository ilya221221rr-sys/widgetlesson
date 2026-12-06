package com.dnevnik.school;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

/** Виджет: сегодняшние уроки, оценки и ДЗ на завтра. */
public class WidgetProvider extends AppWidgetProvider {

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        for (int id : appWidgetIds) {
            updateOne(context, appWidgetManager, id);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (intent != null && AppWidgetManager.ACTION_APPWIDGET_UPDATE.equals(intent.getAction())) {
            final Context ctx = context;
            final AppWidgetManager mgr = AppWidgetManager.getInstance(ctx);
            final int[] ids = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS);
            if (ids != null && ids.length > 0) {
                // Синхронизация из таймера уже обновила снапшот; виджет перерисовываем сразу.
                for (int id : ids) updateOne(ctx, mgr, id);
            }
        }
    }

    private void updateOne(Context context, AppWidgetManager mgr, int id) {
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget);

        DataStore store = new DataStore(context);
        String summaryJson = store.getWidgetSummary();

        if (summaryJson == null) {
            views.setTextViewText(R.id.widget_date, "—");
            views.setTextViewText(R.id.widget_lessons, "");
            views.setTextViewText(R.id.widget_marks, "—");
            views.setTextViewText(R.id.widget_homework, "—");
            views.setTextViewText(R.id.widget_sync, "нет данных");
            mgr.updateAppWidget(id, views);
            return;
        }

        try {
            JSONObject s = new JSONObject(summaryJson);
            views.setTextViewText(R.id.widget_date, s.optString("date", ""));

            JSONArray lessons = s.optJSONArray("lessons");
            views.removeAllViews(R.id.widget_lessons);
            if (lessons == null || lessons.length() == 0) {
                views.setTextViewText(R.id.widget_lessons, context.getString(R.string.widget_no_lessons));
            } else {
                for (int i = 0; i < lessons.length(); i++) {
                    JSONObject l = lessons.getJSONObject(i);
                    RemoteViews item = new RemoteViews(context.getPackageName(), R.layout.widget_item_lesson);
                    String time = l.optString("time", "");
                    int dash = time.indexOf(" - ");
                    item.setTextViewText(R.id.w_lesson_time, dash > 0 ? time.substring(0, dash) : time);
                    item.setTextViewText(R.id.w_lesson_subject, l.optString("subject", ""));
                    item.setTextViewText(R.id.w_lesson_cabinet, l.optString("cabinet", ""));
                    if (l.optBoolean("cancelled", false)) {
                        item.setTextColor(R.id.w_lesson_subject, 0xFF9AA0B5);
                        item.setTextViewText(R.id.w_lesson_cabinet, context.getString(R.string.schedule_cancelled));
                    }
                    views.addView(R.id.widget_lessons, item);
                }
            }

            JSONObject marks = s.optJSONObject("marks");
            views.setTextViewText(R.id.widget_marks, context.getString(R.string.widget_marks_today,
                    marks != null ? marks.optInt("count", 0) : 0));
            views.setTextViewText(R.id.widget_homework, context.getString(R.string.widget_homework_tomorrow,
                    s.optInt("homeworkCount", 0)));

            long lastSync = store.getLastSync();
            if (lastSync > 0) {
                views.setTextViewText(R.id.widget_sync, "");
            } else {
                views.setTextViewText(R.id.widget_sync, "ожидание синхронизации");
            }
        } catch (Exception e) {
            views.setTextViewText(R.id.widget_sync, context.getString(R.string.widget_sync_failed));
        }

        // Клик по виджету — открыть приложение
        Intent open = new Intent(context, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(context, id, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.widget_lessons, pi);

        mgr.updateAppWidget(id, views);
    }

    /** Обновить все виджеты (вызывается после синхронизации). */
    public static void updateAll(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        int[] ids = mgr.getAppWidgetIds(new ComponentName(context, WidgetProvider.class));
        for (int id : ids) {
            new WidgetProvider().onUpdate(context, mgr, new int[]{id});
        }
    }
}
