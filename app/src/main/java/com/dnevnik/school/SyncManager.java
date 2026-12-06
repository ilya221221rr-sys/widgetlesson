package com.dnevnik.school;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/** Запускает полную синхронизацию с Дневником.ру и кэширует снапшоты. */
public final class SyncManager {

    public interface Listener {
        void onProgress(String message);

        void onDone(boolean ok, String error);
    }

    private final Context ctx;
    private final DataStore store;
    private final Handler main = new Handler(Looper.getMainLooper());

    public SyncManager(Context ctx) {
        this.ctx = ctx.getApplicationContext();
        this.store = new DataStore(ctx);
    }

    public DataStore store() {
        return store;
    }

    /** Полный прогон синхронизации в текущем потоке. */
    public void sync(Listener listener) {
        new Thread(() -> {
            try {
                doSync(listener);
            } catch (ApiClient.ApiException e) {
                post(listener, false, e.getMessage());
            } catch (Exception e) {
                post(listener, false, e.getMessage() != null ? e.getMessage() : "Неизвестная ошибка");
            }
        }, "dnevnik-sync").start();
    }

    private void doSync(Listener listener) throws ApiClient.ApiException, org.json.JSONException {
        String token = store.getToken();
        if (token == null) {
            post(listener, false, "Не выполнен вход");
            return;
        }
        ApiClient api = new ApiClient(token);

        report(listener, "Профиль…");
        JSONObject profileJson = new JSONObject(api.get("users/me", null));
        Models.Profile profile = Models.parseProfile(profileJson);
        store.saveProfile(profileJson.toString());

        report(listener, "Контекст…");
        JSONObject contextJson = new JSONObject(api.get("users/me/context", null));
        store.saveContext(contextJson.toString());

        // --- выбор персоны (ребёнка) ---
        long personId = resolvePerson(contextJson, api);
        if (personId <= 0) {
            post(listener, false, "В аккаунте нет ученика (ребёнка)");
            return;
        }

        // --- учебные группы (классы) ребёнка ---
        report(listener, "Класс…");
        JSONArray childGroups = groupsOfPerson(api, personId);
        Models.EduGroup group = pickClassGroup(childGroups);
        if (group == null) {
            post(listener, false, "Для ученика не найден активный класс");
            return;
        }
        store.savePerson(personId);
        store.saveGroup(group.id);
        store.saveSchool(group.schoolId);

        // --- периоды (четверти) ---
        report(listener, "Четверти…");
        JSONArray periods = new JSONArray(api.get("edu-groups/" + group.id + "/reporting-periods", null));
        Models.Period period = resolvePeriod(periods);
        if (period != null) store.savePeriod(period.id);

        // --- предметы ---
        report(listener, "Предметы…");
        JSONArray subjects = new JSONArray(api.get("edu-groups/" + group.id + "/subjects", null));
        store.saveSnapshot("periods", periods.toString());
        store.saveSnapshot("subjects", subjects.toString());
        Map<Long, String> subjectNames = new HashMap<>();
        for (int i = 0; i < subjects.length(); i++) {
            Models.Subject s = Models.parseSubject(subjects.getJSONObject(i));
            if (s.id > 0) subjectNames.put(s.id, s.name != null ? s.name : "Предмет");
        }

        // --- расписание текущей недели ---
        report(listener, "Расписание…");
        Calendar cal = Calendar.getInstance();
        String[] week = weekRange(cal);
        String scheduleJson = api.get(
                "persons/" + personId + "/groups/" + group.id + "/schedules",
                params("startDate", week[0], "endDate", week[1]));
        store.saveSnapshot("schedule_week", scheduleJson);

        // --- оценки за период ---
        report(listener, "Оценки…");
        String from = dateOnly(period != null ? period.start : week[0]);
        String to = dateOnly(period != null ? period.finish : week[1]);
        String marksJson = api.get(
                "persons/" + personId + "/edu-groups/" + group.id + "/marks/" + from + "/" + to,
                null);
        store.saveSnapshot("marks", marksJson);

        // Карта урок/работа → предмет (расписание за тот же период).
        report(listener, "Карта предметов…");
        try {
            String rangeSchedule = api.get(
                    "persons/" + personId + "/groups/" + group.id + "/schedules",
                    params("startDate", from, "endDate", to));
            store.saveSnapshot("mark_map", buildMarkMap(rangeSchedule));
        } catch (ApiClient.ApiException ignored) {
            // Карта не критична: предмет покажется как «?».
        }

        // --- домашние задания на следующую неделю ---
        report(listener, "Домашнее задание…");
        String hwFrom = today();
        String hwTo = plusDays(hwFrom, 7);
        String hwJson = api.get(
                "persons/" + personId + "/school/" + group.schoolId + "/homeworks",
                params("startDate", hwFrom, "endDate", hwTo));
        store.saveSnapshot("homeworks", hwJson);

        // --- сводка для виджета ---
        store.saveWidgetSummary(buildWidgetSummary(scheduleJson, marksJson, hwJson));
        store.saveLastSync(System.currentTimeMillis());

        post(listener, true, null);
    }

    /** Параллельный запрос расписания для произвольной недели (для переключения). */
    public String fetchScheduleWeek(long personId, long groupId, String from, String to)
            throws ApiClient.ApiException {
        return new ApiClient(store.getToken()).get(
                "persons/" + personId + "/groups/" + groupId + "/schedules",
                params("startDate", from, "endDate", to));
    }

    /** Параллельный запрос оценок за произвольный диапазон. */
    public String fetchMarks(long personId, long groupId, String from, String to)
            throws ApiClient.ApiException {
        return new ApiClient(store.getToken()).get(
                "persons/" + personId + "/edu-groups/" + groupId + "/marks/" + from + "/" + to,
                null);
    }

    /** Параллельный запрос ДЗ за диапазон. */
    public String fetchHomeworks(long personId, long schoolId, String from, String to)
            throws ApiClient.ApiException {
        return new ApiClient(store.getToken()).get(
                "persons/" + personId + "/school/" + schoolId + "/homeworks",
                params("startDate", from, "endDate", to));
    }

    // ---------- выбор объектов ----------

    /** Разрешает personId ребёнка: сохранённый, единый ребёнок, context.personId,
     *  а если аккаунт родительский без детей в контексте — через /users/me/children. */
    private long resolvePerson(JSONObject context, ApiClient api) throws ApiClient.ApiException, org.json.JSONException {
        JSONArray children = context.optJSONArray("children");
        List<Long> childIds = new ArrayList<>();
        if (children != null) {
            for (int i = 0; i < children.length(); i++) {
                long id = children.optJSONObject(i).optLong("personId", 0);
                if (id > 0) childIds.add(id);
            }
        }
        long saved = store.getPerson();
        if (saved > 0 && childIds.contains(saved)) return saved;
        if (childIds.size() == 1) return childIds.get(0);
        if (childIds.size() > 1) return childIds.get(0);

        // Альтернатива: аккаунт сам ученик.
        long ctxPerson = context.optLong("personId", -1);
        if (ctxPerson > 0) return ctxPerson;

        // Резерв: список детей через /users/me/children (родительский аккаунт).
        JSONArray ids = new JSONArray(api.get("users/me/children", null));
        if (ids.length() > 0) return ids.optLong(0);

        return childIds.isEmpty() ? 0 : childIds.get(0);
    }

    /** Получает полные данные групп ребёнка: /persons/{id}/edu-groups. */
    private JSONArray groupsOfPerson(ApiClient api, long personId) throws ApiClient.ApiException, org.json.JSONException {
        JSONArray arr = new JSONArray(api.get("persons/" + personId + "/edu-groups", null));
        return arr;
    }

    /** Выбирает класс (type Group/Class, без родителя, самый свежий год). */
    static Models.EduGroup pickClassGroup(JSONArray groups) throws org.json.JSONException {
        if (groups == null) return null;
        List<Models.EduGroup> all = new ArrayList<>();
        for (int i = 0; i < groups.length(); i++) {
            all.add(Models.parseGroup(groups.getJSONObject(i)));
        }
        Models.EduGroup best = null;
        for (Models.EduGroup g : all) {
            if (!isClassGroup(g)) continue;
            if (best == null || g.studyYear > best.studyYear) best = g;
        }
        return best != null ? best : (all.isEmpty() ? null : all.get(0));
    }

    static boolean isClassGroup(Models.EduGroup g) {
        String type = g.type == null ? "" : g.type.toLowerCase(Locale.ROOT);
        if (type.equals("subgroup")) return false;
        if (g.parentIds != null && !g.parentIds.isEmpty()) return false;
        return type.equals("group") || type.equals("class") || type.isEmpty();
    }

    private Models.Period resolvePeriod(JSONArray periods) throws org.json.JSONException {
        if (periods == null || periods.length() == 0) return null;
        long saved = store.getPeriod();
        String today = today();
        Models.Period current = null;
        for (int i = 0; i < periods.length(); i++) {
            Models.Period p = Models.parsePeriod(periods.getJSONObject(i));
            if (p.id == saved) return p;
            if (containsDate(p, today) && (current == null || p.number > current.number)) {
                current = p;
            }
        }
        return current != null ? current : Models.parsePeriod(periods.getJSONObject(0));
    }

    private static boolean containsDate(Models.Period p, String date) {
        try {
            if (p.start != null && dateOnly(p.start).compareTo(date) > 0) return false;
            if (p.finish != null && dateOnly(p.finish).compareTo(date) < 0) return false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ---------- сводка виджета ----------

    private String buildWidgetSummary(String scheduleJson, String marksJson, String hwJson) {
        JSONObject summary = new JSONObject();
        try {
            summary.put("date", prettyToday());

            // сегодняшние уроки
            List<JSONObject> lessons = new ArrayList<>();
            JSONObject sched = new JSONObject(scheduleJson);
            JSONArray days = sched.optJSONArray("days");
            String today = today();
            if (days != null) {
                for (int i = 0; i < days.length(); i++) {
                    JSONObject day = days.getJSONObject(i);
                    String dayDate = day.optString("date", "");
                    if (!today.equals(dayDate.substring(0, Math.min(10, dayDate.length())))) continue;
                    Map<Long, String> subj = new HashMap<>();
                    JSONArray daySubjects = day.optJSONArray("subjects");
                    if (daySubjects != null) {
                        for (int j = 0; j < daySubjects.length(); j++) {
                            JSONObject s = daySubjects.getJSONObject(j);
                            subj.put(s.optLong("id"), s.optString("name", "?"));
                        }
                    }
                    JSONArray dayLessons = day.optJSONArray("lessons");
                    if (dayLessons == null) continue;
                    for (int j = 0; j < dayLessons.length() && lessons.size() < 4; j++) {
                        JSONObject l = dayLessons.getJSONObject(j);
                        JSONObject item = new JSONObject();
                        item.put("time", l.optString("hours", ""));
                        item.put("subject", subj.getOrDefault(l.optLong("subjectId"), "Предмет"));
                        String cab = l.optString("place", "");
                        if (cab == null || cab.trim().isEmpty()) cab = l.optString("building", "");
                        item.put("cabinet", cab);
                        item.put("cancelled", "cancelled".equalsIgnoreCase(l.optString("status", "")));
                        lessons.add(item);
                    }
                    break;
                }
            }
            summary.put("lessons", new JSONArray(lessons));

            // оценки за сегодня (по локальному времени)
            int marksCount = 0;
            double sum = 0;
            JSONArray marks = new JSONArray(marksJson);
            for (int i = 0; i < marks.length(); i++) {
                JSONObject m = marks.getJSONObject(i);
                String d = m.optString("date", "");
                if (localDateOf(d).equals(today)) {
                    marksCount++;
                    sum += parseMarkValue(m.optString("value", ""));
                }
            }
            JSONObject marksObj = new JSONObject();
            marksObj.put("count", marksCount);
            marksObj.put("avg", marksCount > 0 ? Math.round(sum / marksCount * 10) / 10.0 : 0);
            summary.put("marks", marksObj);

            // ДЗ на завтра
            int hwCount = 0;
            JSONObject hw = new JSONObject(hwJson);
            JSONArray works = hw.optJSONArray("works");
            if (works != null) {
                String tomorrow = plusDays(today, 1);
                for (int i = 0; i < works.length(); i++) {
                    JSONObject w = works.getJSONObject(i);
                    String target = w.optString("targetDate", "");
                    if (target.isEmpty() || targetDateOf(target).equals(tomorrow)) hwCount++;
                }
            }
            summary.put("homeworkCount", hwCount);
        } catch (Exception e) {
            try {
                summary = new JSONObject();
                summary.put("date", prettyToday());
            } catch (Exception ignored) {
                summary = new JSONObject();
            }
        }
        return summary.toString();
    }

    /** Карта разрешает предмет для оценки: lesson id → subjectId, work id → subjectId. */
    static String buildMarkMap(String scheduleJson) {
        JSONObject map = new JSONObject();
        JSONObject lessons = new JSONObject();
        JSONObject works = new JSONObject();
        try {
            JSONObject sched = new JSONObject(scheduleJson);
            JSONArray days = sched.optJSONArray("days");
            if (days != null) {
                for (int i = 0; i < days.length(); i++) {
                    JSONObject day = days.getJSONObject(i);
                    JSONArray ls = day.optJSONArray("lessons");
                    if (ls != null) {
                        for (int j = 0; j < ls.length(); j++) {
                            JSONObject l = ls.getJSONObject(j);
                            long lid = l.optLong("id");
                            if (lid > 0 && l.optLong("subjectId", 0) > 0) {
                                lessons.put(String.valueOf(lid), l.optLong("subjectId"));
                            }
                        }
                    }
                    for (String key : new String[]{"works", "homeworks"}) {
                        JSONArray ws = day.optJSONArray(key);
                        if (ws != null) {
                            for (int j = 0; j < ws.length(); j++) {
                                JSONObject w = ws.getJSONObject(j);
                                long wid = w.optLong("id");
                                if (wid > 0 && w.optLong("subjectId", 0) > 0) {
                                    works.put(String.valueOf(wid), w.optLong("subjectId"));
                                }
                            }
                        }
                    }
                }
            }
            map.put("lessons", lessons);
            map.put("works", works);
        } catch (Exception ignored) {
        }
        return map.toString();
    }

    static double parseMarkValue(String v) {
        try {
            return Double.parseDouble(v.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    /** Локальная дата (YYYY-MM-DD) из ISO-строки API (UTC). */
    static String localDateOf(String iso) {
        if (iso == null || iso.length() < 10) return "";
        try {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT);
            fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = fmt.parse(iso.length() > 19 ? iso.substring(0, 19) : iso);
            SimpleDateFormat out = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            return out.format(d);
        } catch (Exception e) {
            return iso.substring(0, Math.min(10, iso.length()));
        }
    }

    /** Локальная дата из даты задания (может быть без времени). */
    private static String targetDateOf(String iso) {
        return localDateOf(iso);
    }

    // ---------- дата/время ----------

    static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
    }

    static String prettyToday() {
        return new SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(new Date());
    }

    static String plusDays(String date, int days) {
        try {
            SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            Calendar c = Calendar.getInstance();
            c.setTime(fmt.parse(date));
            c.add(Calendar.DAY_OF_YEAR, days);
            return fmt.format(c.getTime());
        } catch (Exception e) {
            return date;
        }
    }

    static String dateOnly(String iso) {
        if (iso == null) return "";
        return iso.length() >= 10 ? iso.substring(0, 10) : iso;
    }

    /** [понедельник, воскресенье] текущей недели. */
    static String[] weekRange(Calendar cal) {
        Calendar c = (Calendar) cal.clone();
        c.set(Calendar.DAY_OF_WEEK, Calendar.MONDAY);
        c.set(Calendar.HOUR_OF_DAY, 0);
        c.set(Calendar.MINUTE, 0);
        c.set(Calendar.SECOND, 0);
        c.set(Calendar.MILLISECOND, 0);
        String mon = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(c.getTime());
        c.add(Calendar.DAY_OF_YEAR, 6);
        String sun = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(c.getTime());
        return new String[]{mon, sun};
    }

    private static Map<String, String> params(String... kv) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(kv[i], kv[i + 1]);
        return m;
    }

    private void report(Listener l, String msg) {
        if (l != null) main.post(() -> l.onProgress(msg));
    }

    private void post(Listener l, boolean ok, String error) {
        if (l != null) main.post(() -> l.onDone(ok, error));
    }
}
