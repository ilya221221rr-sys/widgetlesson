package com.dnevnik.school;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

/** Экран расписания: неделя + уроки выбранного дня. */
public final class ScheduleScreen implements Screen {

    private final Context ctx;
    private final SyncManager sync;
    private final Handler main = new Handler(Looper.getMainLooper());

    private View root;
    private LinearLayout dayStrip;
    private TextView rangeLabel;
    private ListView listView;
    private TextView emptyView;

    private String[] weekRange = SyncManager.weekRange(Calendar.getInstance());
    private JSONObject schedule;
    private String selectedDate;
    private boolean loading;

    public ScheduleScreen(Context ctx) {
        this.ctx = ctx;
        this.sync = new SyncManager(ctx);
    }

    @Override
    public View create(Context context) {
        root = LayoutInflater.from(context).inflate(R.layout.screen_schedule, null);
        dayStrip = root.findViewById(R.id.day_strip);
        rangeLabel = root.findViewById(R.id.day_range_label);
        listView = root.findViewById(R.id.schedule_content);
        buildDayStrip();

        root.findViewById(R.id.btn_prev_week).setOnClickListener(v -> shiftWeek(-7));
        root.findViewById(R.id.btn_next_week).setOnClickListener(v -> shiftWeek(7));
        return root;
    }

    @Override
    public void onShow() {
        if (schedule == null || selectedDate == null) {
            selectedDate = todayOrFirstDay();
            loadWeek();
        } else {
            renderDay();
        }
    }

    private void buildDayStrip() {
        dayStrip.removeAllViews();
        String[] names = {"Пн", "Вт", "Ср", "Чт", "Пт", "Сб", "Вс"};
        for (int i = 0; i < 7; i++) {
            final int idx = i;
            View cell = LayoutInflater.from(ctx).inflate(R.layout.item_day, dayStrip, false);
            TextView num = cell.findViewById(R.id.day_num);
            TextView name = cell.findViewById(R.id.day_name);
            final String date = dateAt(idx);
            num.setText(dayNumber(date));
            name.setText(names[i]);
            cell.setOnClickListener(v -> {
                selectedDate = date;
                renderDay();
                highlightDay(idx);
            });
            dayStrip.addView(cell);
        }
    }

    private void highlightDay(int idx) {
        for (int i = 0; i < dayStrip.getChildCount(); i++) {
            View cell = dayStrip.getChildAt(i);
            cell.setBackgroundResource(i == idx ? R.drawable.bg_day_selected : android.R.color.transparent);
            cell.setAlpha(i == idx ? 1f : 0.55f);
        }
    }

    private String dateAt(int dayOffset) {
        try {
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            Calendar c = Calendar.getInstance();
            c.setTime(fmt.parse(weekRange[0]));
            c.add(Calendar.DAY_OF_YEAR, dayOffset);
            return fmt.format(c.getTime());
        } catch (Exception e) {
            return weekRange[0];
        }
    }

    private String todayOrFirstDay() {
        String today = SyncManager.today();
        try {
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            java.util.Date t = fmt.parse(today);
            java.util.Date mon = fmt.parse(weekRange[0]);
            if (t.after(mon) || t.equals(mon)) {
                return today;
            }
        } catch (Exception ignored) {
        }
        return weekRange[0];
    }

    private String dayNumber(String date) {
        try {
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("dd", Locale.ROOT);
            return fmt.format(fmt.parse(date));
        } catch (Exception e) {
            return "";
        }
    }

    private void shiftWeek(int days) {
        try {
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
            java.util.Date d = fmt.parse(weekRange[0]);
            d.setTime(d.getTime() + days * 86400000L);
            weekRange = new String[]{fmt.format(d),
                    SyncManager.plusDays(fmt.format(d), 6)};
        } catch (Exception ignored) {
        }
        selectedDate = null;
        schedule = null;
        buildDayStrip();
        loadWeek();
    }

    private void loadWeek() {
        if (loading) return;
        loading = true;
        showLoading(true);
        new Thread(() -> {
            try {
                DataStore store = sync.store();
                String json = sync.fetchScheduleWeek(store.getPerson(), store.getGroup(),
                        weekRange[0], weekRange[1]);
                schedule = new JSONObject(json);
                main.post(() -> {
                    loading = false;
                    showLoading(false);
                    renderDay();
                });
            } catch (Exception e) {
                main.post(() -> {
                    loading = false;
                    showLoading(false);
                    listView.setAdapter(null);
                    showEmpty(ctx.getString(R.string.sync_error, msg(e)));
                });
            }
        }, "schedule-load").start();
    }

    private void renderDay() {
        if (schedule == null || selectedDate == null) return;
        try {
            JSONArray days = schedule.optJSONArray("days");
            JSONObject day = null;
            if (days != null) {
                for (int i = 0; i < days.length(); i++) {
                    JSONObject d = days.getJSONObject(i);
                    if (selectedDate.equals(d.optString("date", "").substring(0, 10))) {
                        day = d;
                        break;
                    }
                }
            }
            listView.setAdapter(null);
            if (day == null) {
                showEmpty(ctx.getString(R.string.schedule_empty));
            } else {
                List<Models.Lesson> lessons = parseLessons(day);
                if (lessons.isEmpty()) {
                    showEmpty(ctx.getString(R.string.schedule_empty));
                } else {
                    hideEmpty();
                    listView.setAdapter(new LessonAdapter(day, lessons));
                }
            }
            rangeLabel.setText(formatRange());
        } catch (Exception e) {
            showEmpty(ctx.getString(R.string.sync_error, msg(e)));
        }
    }

    private List<Models.Lesson> parseLessons(JSONObject day) throws org.json.JSONException {
        List<Models.Lesson> out = new ArrayList<>();
        JSONArray lessons = day.optJSONArray("lessons");
        if (lessons == null) return out;
        for (int i = 0; i < lessons.length(); i++) {
            out.add(Models.parseLesson(lessons.getJSONObject(i)));
        }
        out.sort((a, b) -> Integer.compare(a.number, b.number));
        return out;
    }

    private String formatRange() {
        try {
            java.text.SimpleDateFormat fmt = new java.text.SimpleDateFormat("d MMM", Locale.getDefault());
            return fmt.format(fmt.parse(weekRange[0])) + " – " + fmt.format(fmt.parse(weekRange[1]));
        } catch (Exception e) {
            return weekRange[0] + " – " + weekRange[1];
        }
    }

    private void showLoading(boolean on) {
        if (emptyView == null) {
            emptyView = new TextView(ctx);
            emptyView.setTextColor(0xFF9AA0B5);
            emptyView.setTextSize(14);
            emptyView.setPadding(24, 24, 24, 24);
            listView.addFooterView(emptyView);
        }
        emptyView.setText(on ? ctx.getString(R.string.loading) : "");
        emptyView.setVisibility(on ? View.VISIBLE : View.GONE);
    }

    private void showEmpty(String text) {
        if (emptyView == null) {
            emptyView = new TextView(ctx);
            emptyView.setTextColor(0xFF9AA0B5);
            emptyView.setTextSize(14);
            emptyView.setPadding(24, 24, 24, 24);
            listView.addFooterView(emptyView);
        }
        emptyView.setText(text);
        emptyView.setVisibility(View.VISIBLE);
    }

    private void hideEmpty() {
        if (emptyView != null) emptyView.setVisibility(View.GONE);
    }

    private static String msg(Exception e) {
        return e.getMessage() != null ? e.getMessage() : "ошибка";
    }

    // ---------- адаптер уроков ----------

    private final class LessonAdapter extends BaseAdapter {
        private final JSONObject day;
        private final List<Models.Lesson> lessons;
        private final java.util.Map<Long, String> subjects = new java.util.HashMap<>();
        private final java.util.Map<Long, String> teachers = new java.util.HashMap<>();

        LessonAdapter(JSONObject day, List<Models.Lesson> lessons) {
            this.day = day;
            this.lessons = lessons;
            parseRefs();
        }

        private void parseRefs() {
            try {
                JSONArray s = day.optJSONArray("subjects");
                if (s != null) {
                    for (int i = 0; i < s.length(); i++) {
                        JSONObject o = s.getJSONObject(i);
                        subjects.put(o.optLong("id"), o.optString("name", "Предмет"));
                    }
                }
                JSONArray t = day.optJSONArray("teachers");
                if (t != null) {
                    for (int i = 0; i < t.length(); i++) {
                        JSONObject o = t.getJSONObject(i);
                    JSONObject person = o.optJSONObject("person");
                    if (person != null) {
                        teachers.put(person.optLong("id"),
                                firstNonEmpty(person.optString("shortName"), person.optString("name")));
                    } else {
                        teachers.put(o.optLong("id"), firstNonEmpty(o.optString("shortName"), o.optString("name")));
                    }
                }
            }
            } catch (Exception ignored) {
            }
        }

        @Override
        public int getCount() {
            return lessons.size();
        }

        @Override
        public Object getItem(int position) {
            return lessons.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Models.Lesson lesson = lessons.get(position);
            View row = convertView != null ? convertView
                    : LayoutInflater.from(ctx).inflate(R.layout.item_lesson, parent, false);

            TextView time = row.findViewById(R.id.lesson_time);
            TextView number = row.findViewById(R.id.lesson_number);
            TextView subject = row.findViewById(R.id.lesson_subject);
            TextView theme = row.findViewById(R.id.lesson_theme);
            TextView cabinet = row.findViewById(R.id.lesson_cabinet);
            TextView teacher = row.findViewById(R.id.lesson_teacher);

            time.setText(lesson.hours != null ? lesson.hours : "—");
            number.setText(lesson.number > 0 ? "Урок " + lesson.number : "");
            String subjName = subjects.getOrDefault(lesson.subjectId, "Предмет");
            subject.setText(subjName);
            theme.setText(lesson.title != null ? lesson.title : "");
            String cab = lesson.cabinet();
            if (cab.isEmpty()) {
                cabinet.setVisibility(View.GONE);
            } else {
                cabinet.setVisibility(View.VISIBLE);
                cabinet.setText(ctx.getString(R.string.lesson_cabinet, cab));
            }
            List<String> tn = new ArrayList<>();
            for (Long id : lesson.teachers) {
                String name = teachers.get(id);
                if (name != null && !name.isEmpty() && !name.equals("?")) tn.add(name);
            }
            if (tn.isEmpty()) {
                teacher.setVisibility(View.GONE);
            } else {
                teacher.setVisibility(View.VISIBLE);
                teacher.setText(String.join(", ", tn));
            }

            if (lesson.cancelled()) {
                row.setAlpha(0.55f);
                subject.setText(subjName + " · " + ctx.getString(R.string.schedule_cancelled));
            } else {
                row.setAlpha(1f);
            }
            return row;
        }

        private String firstNonEmpty(String a, String b) {
            if (a != null && !a.trim().isEmpty()) return a.trim();
            if (b != null && !b.trim().isEmpty()) return b.trim();
            return "?";
        }
    }
}
