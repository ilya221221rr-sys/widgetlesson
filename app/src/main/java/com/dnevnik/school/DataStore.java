package com.dnevnik.school;

import android.content.Context;
import android.content.SharedPreferences;

/** Хранилище настроек и кэшированных снапшотов данных Дневника.ру. */
public final class DataStore {

    private static final String PREF = "dnevnik_school";

    private final SharedPreferences prefs;

    public DataStore(Context ctx) {
        prefs = ctx.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public boolean hasToken() {
        return prefs.getString("token", null) != null;
    }

    public String getToken() {
        return prefs.getString("token", null);
    }

    public void setToken(String token) {
        prefs.edit().putString("token", token).apply();
    }

    public void clearToken() {
        prefs.edit().remove("token").apply();
    }

    // --- профиль / контекст ---

    public void saveProfile(String json) { prefs.edit().putString("profile", json).apply(); }
    public String getProfileJson() { return prefs.getString("profile", null); }

    public void saveContext(String json) { prefs.edit().putString("context", json).apply(); }
    public String getContextJson() { return prefs.getString("context", null); }

    // --- выбранный объект ---

    public void savePerson(long personId) { prefs.edit().putLong("person", personId).apply(); }
    public long getPerson() { return prefs.getLong("person", -1); }

    public void saveGroup(long groupId) { prefs.edit().putLong("group", groupId).apply(); }
    public long getGroup() { return prefs.getLong("group", -1); }

    public void saveSchool(long schoolId) { prefs.edit().putLong("school", schoolId).apply(); }
    public long getSchool() { return prefs.getLong("school", -1); }

    public void savePeriod(long periodId) { prefs.edit().putLong("period", periodId).apply(); }
    public long getPeriod() { return prefs.getLong("period", -1); }

    // --- снапшоты ---

    public void saveSnapshot(String key, String json) {
        prefs.edit().putString("snap_" + key, json).apply();
    }

    public String getSnapshot(String key) {
        return prefs.getString("snap_" + key, null);
    }

    public void saveWidgetSummary(String json) {
        prefs.edit().putString("widget_summary", json).apply();
    }

    public String getWidgetSummary() {
        return prefs.getString("widget_summary", null);
    }

    // --- время синхронизации ---

    public void saveLastSync(long epochMillis) {
        prefs.edit().putLong("last_sync", epochMillis).apply();
    }

    public long getLastSync() {
        return prefs.getLong("last_sync", 0);
    }

    public void saveSyncError(String error) { prefs.edit().putString("sync_error", error).apply(); }
    public String getSyncError() { return prefs.getString("sync_error", null); }
    public void clearSyncError() { prefs.edit().remove("sync_error").apply(); }

    /** Полная очистка данных аккаунта (выход). */
    public void clearAll() {
        prefs.edit().clear().apply();
    }
}
