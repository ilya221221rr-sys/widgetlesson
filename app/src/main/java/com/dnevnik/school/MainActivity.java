package com.dnevnik.school;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Главная активность: header, вкладки и контент. */
public class MainActivity extends android.app.Activity {

    private DataStore store;
    private SyncManager sync;

    private FrameLayout content;
    private TextView headerTitle;
    private TextView headerSubtitle;
    private TextView syncStatus;
    private Button btnRefresh;

    private Screen scheduleScreen;
    private Screen marksScreen;
    private Screen homeworkScreen;
    private Screen profileScreen;
    private Screen current;
    private boolean syncing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new DataStore(this);
        sync = new SyncManager(this);

        if (!store.hasToken()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        setContentView(R.layout.activity_main);
        content = findViewById(R.id.content);
        headerTitle = findViewById(R.id.header_title);
        headerSubtitle = findViewById(R.id.header_subtitle);
        syncStatus = findViewById(R.id.sync_status);
        btnRefresh = findViewById(R.id.btn_refresh);

        scheduleScreen = new ScheduleScreen(this);
        marksScreen = new MarksScreen(this);
        homeworkScreen = new HomeworkScreen(this);
        profileScreen = new ProfileScreen(this);

        btnRefresh.setOnClickListener(v -> refresh());

        Button tabSchedule = findViewById(R.id.tab_schedule);
        Button tabMarks = findViewById(R.id.tab_marks);
        Button tabHomework = findViewById(R.id.tab_homework);
        Button tabProfile = findViewById(R.id.tab_profile);
        tabSchedule.setOnClickListener(v -> switchScreen(scheduleScreen, tabSchedule, tabMarks, tabHomework, tabProfile));
        tabMarks.setOnClickListener(v -> switchScreen(marksScreen, tabMarks, tabSchedule, tabHomework, tabProfile));
        tabHomework.setOnClickListener(v -> switchScreen(homeworkScreen, tabHomework, tabSchedule, tabMarks, tabProfile));
        tabProfile.setOnClickListener(v -> switchScreen(profileScreen, tabProfile, tabSchedule, tabMarks, tabHomework));

        switchScreen(scheduleScreen, tabSchedule, tabMarks, tabHomework, tabProfile);
    }

    private void switchScreen(Screen screen, Button active, Button... others) {
        current = screen;
        View view = screen.create(this);
        content.removeAllViews();
        content.addView(view);
        for (Button b : others) setTabColor(b, false);
        setTabColor(active, true);
        screen.onShow();
    }

    private void setTabColor(Button b, boolean active) {
        b.setTextColor(getResources().getColor(active ? android.R.color.white : R.color.text_secondary));
        b.setBackgroundColor(getResources().getColor(active ? R.color.indigo_600 : android.R.color.transparent));
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!store.hasToken()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        updateHeader();
        if (current != null) current.onShow();
        // Пока не синхронизировано — запускаем автоматическую синхронизацию.
        if (store.getLastSync() == 0) {
            refresh();
        }
    }

    private void updateHeader() {
        try {
            String cj = store.getContextJson();
            if (cj != null) {
                JSONObject context = new JSONObject(cj);
                StringBuilder sb = new StringBuilder();
                JSONArray schools = context.optJSONArray("schools");
                if (schools != null) {
                    for (int i = 0; i < schools.length(); i++) {
                        JSONObject s = schools.getJSONObject(i);
                        if (s.optLong("id", 0) == store.getSchool()) {
                            sb.append(s.optString("name", ""));
                        }
                    }
                }
                JSONArray groups = context.optJSONArray("eduGroups");
                if (groups != null) {
                    for (int i = 0; i < groups.length(); i++) {
                        JSONObject g = groups.getJSONObject(i);
                        if (g.optLong("id", 0) == store.getGroup()) {
                            if (sb.length() > 0) sb.append(" · ");
                            sb.append(firstNonEmpty(g.optString("fullName"), g.optString("name", "Класс")));
                        }
                    }
                }
                headerSubtitle.setText(sb.toString());
            } else {
                headerSubtitle.setText("");
            }
        } catch (Exception ignored) {
        }
        long lastSync = store.getLastSync();
        if (lastSync > 0) {
            syncStatus.setText(getString(R.string.sync_ok,
                    new SimpleDateFormat("HH:mm, d MMM", Locale.getDefault()).format(new Date(lastSync))));
        } else {
            String syncError = store.getSyncError();
            syncStatus.setText(syncError != null
                    ? getString(R.string.sync_error, syncError)
                    : getString(R.string.no_data));
        }
    }

    private void refresh() {
        if (syncing) return;
        syncing = true;
        btnRefresh.setEnabled(false);
        syncStatus.setText(R.string.refreshing);
        sync.sync(new SyncManager.Listener() {
            @Override
            public void onProgress(String message) {
                syncStatus.setText(message);
            }

            @Override
            public void onDone(boolean ok, String error) {
                syncing = false;
                btnRefresh.setEnabled(true);
                if (ok) {
                    store.clearSyncError();
                    WidgetProvider.updateAll(MainActivity.this);
                    updateHeader();
                    if (current != null) current.onShow();
                    syncStatus.setText(getString(R.string.sync_ok,
                            new SimpleDateFormat("HH:mm, d MMM", Locale.getDefault())
                                    .format(new Date(store.getLastSync()))));
                } else {
                    syncStatus.setText(getString(R.string.sync_error, error != null ? error : "ошибка"));
                }
            }
        });
    }

    private static String firstNonEmpty(String a, String b) {
        if (a != null && !a.trim().isEmpty()) return a.trim();
        if (b != null && !b.trim().isEmpty()) return b.trim();
        return "";
    }
}
