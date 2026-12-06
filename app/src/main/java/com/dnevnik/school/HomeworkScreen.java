package com.dnevnik.school;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Экран домашних заданий: разбивка по дням. */
public final class HomeworkScreen implements Screen {

    private final Context ctx;
    private final SyncManager sync;
    private final Handler main = new Handler(Looper.getMainLooper());

    private View root;
    private TextView rangeLabel;
    private FrameLayout content;
    private ListView listView;
    private TextView emptyView;

    private String homeworksJson;
    private boolean loading;

    public HomeworkScreen(Context ctx) {
        this.ctx = ctx;
        this.sync = new SyncManager(ctx);
    }

    @Override
    public View create(Context context) {
        root = LayoutInflater.from(context).inflate(R.layout.screen_homework, null);
        rangeLabel = root.findViewById(R.id.homework_range_label);
        content = root.findViewById(R.id.homework_content);
        listView = new ListView(context);
        content.addView(listView);
        emptyView = new TextView(context);
        emptyView.setTextColor(0xFF9AA0B5);
        emptyView.setTextSize(14);
        emptyView.setPadding(24, 24, 24, 24);
        emptyView.setVisibility(View.GONE);
        listView.addFooterView(emptyView);
        return root;
    }

    @Override
    public void onShow() {
        homeworksJson = sync.store().getSnapshot("homeworks");
        if (homeworksJson == null) {
            load();
        } else {
            render();
        }
    }

    private void load() {
        if (loading) return;
        loading = true;
        emptyView.setVisibility(View.VISIBLE);
        emptyView.setText(R.string.loading);
        new Thread(() -> {
            try {
                DataStore store = sync.store();
                String from = SyncManager.today();
                String to = SyncManager.plusDays(from, 7);
                String json = sync.fetchHomeworks(store.getPerson(), store.getSchool(), from, to);
                homeworksJson = json;
                main.post(() -> {
                    loading = false;
                    render();
                });
            } catch (Exception e) {
                main.post(() -> {
                    loading = false;
                    emptyView.setVisibility(View.VISIBLE);
                    emptyView.setText(ctx.getString(R.string.sync_error, msg(e)));
                });
            }
        }, "homework-load").start();
    }

    private void render() {
        rangeLabel.setText(SyncManager.today() + " – " + SyncManager.plusDays(SyncManager.today(), 7));

        List<Models.Homework> works = new ArrayList<>();
        Map<Long, String> subjects = new LinkedHashMap<>();
        try {
            JSONObject data = new JSONObject(homeworksJson == null ? "{}" : homeworksJson);
            JSONArray subjectArr = data.optJSONArray("subjects");
            if (subjectArr != null) {
                for (int i = 0; i < subjectArr.length(); i++) {
                    Models.Subject s = Models.parseSubject(subjectArr.getJSONObject(i));
                    if (s.id > 0) subjects.put(s.id, s.name != null ? s.name : "Предмет");
                }
            }
            JSONArray worksArr = data.optJSONArray("works");
            if (worksArr != null) {
                for (int i = 0; i < worksArr.length(); i++) {
                    Models.Homework h = Models.parseHomework(worksArr.getJSONObject(i));
                    h.subject = subjects.getOrDefault(h.subjectId, "Предмет");
                    works.add(h);
                }
            }
        } catch (Exception ignored) {
        }

        if (works.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            emptyView.setText(R.string.empty);
            listView.setAdapter(null);
            return;
        }
        emptyView.setVisibility(View.GONE);

        // Разбивка по дате выполнения (targetDate); пустые — в «Ближайшие».
        Map<String, List<Models.Homework>> byDay = new LinkedHashMap<>();
        String tomorrow = SyncManager.plusDays(SyncManager.today(), 1);
        for (Models.Homework h : works) {
            String key = h.targetDate != null && !h.targetDate.isEmpty()
                    ? SyncManager.localDateOf(h.targetDate) : "";
            byDay.computeIfAbsent(key, k -> new ArrayList<>()).add(h);
        }
        // Сначала завтра, затем по возрастанию дат.
        List<String> order = new ArrayList<>(byDay.keySet());
        order.sort((a, b) -> {
            if (tomorrow.equals(a)) return -1;
            if (tomorrow.equals(b)) return 1;
            if (a.isEmpty()) return 1;
            if (b.isEmpty()) return -1;
            return a.compareTo(b);
        });
        listView.setAdapter(new HomeworkAdapter(byDay, order, tomorrow));
    }

    private static String msg(Exception e) {
        return e.getMessage() != null ? e.getMessage() : "ошибка";
    }

    // ---------- адаптер ----------

    private final class HomeworkAdapter extends BaseAdapter {
        private final Map<String, List<Models.Homework>> byDay;
        private final List<String> order;
        private final String tomorrow;
        private final List<Object> items = new ArrayList<>();

        HomeworkAdapter(Map<String, List<Models.Homework>> byDay, List<String> order, String tomorrow) {
            this.byDay = byDay;
            this.order = order;
            this.tomorrow = tomorrow;
            for (String day : order) {
                items.add(new Header(dayLabel(day)));
                items.addAll(byDay.get(day));
            }
        }

        private String dayLabel(String day) {
            if (day.isEmpty()) return "Ближайшее";
            if (tomorrow.equals(day)) return ctx.getString(R.string.homework_tomorrow);
            try {
                SimpleDateFormat fmt = new SimpleDateFormat("d MMM EEEE", Locale.getDefault());
                return fmt.format(fmt.parse(day));
            } catch (Exception e) {
                return day;
            }
        }

        @Override
        public int getCount() {
            return items.size();
        }

        @Override
        public Object getItem(int position) {
            return items.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public int getViewTypeCount() {
            return 2;
        }

        @Override
        public int getItemViewType(int position) {
            return items.get(position) instanceof Header ? 0 : 1;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Object item = items.get(position);
            if (item instanceof Header) {
                View row = convertView != null ? convertView
                        : LayoutInflater.from(ctx).inflate(R.layout.item_homework_header, parent, false);
                ((TextView) row.findViewById(R.id.hw_day_label)).setText(((Header) item).label);
                return row;
            }
            Models.Homework h = (Models.Homework) item;
            View row = convertView != null ? convertView
                    : LayoutInflater.from(ctx).inflate(R.layout.item_homework, parent, false);

            TextView subject = row.findViewById(R.id.hw_subject);
            TextView text = row.findViewById(R.id.hw_text);
            TextView meta = row.findViewById(R.id.hw_meta);
            ImageView important = row.findViewById(R.id.hw_important);

            subject.setText(h.subject != null ? h.subject : "Предмет");
            important.setVisibility(h.important ? View.VISIBLE : View.GONE);
            String t = h.text != null ? h.text.trim() : "";
            if (t.isEmpty() || t.equals("-") || t.equals("_")) t = "(нет описания)";
            text.setText(t);

            StringBuilder sb = new StringBuilder();
            if (h.targetDate != null && !h.targetDate.isEmpty()) {
                sb.append("До ").append(SyncManager.localDateOf(h.targetDate));
            }
            if (h.files > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(ctx.getString(R.string.homework_files, h.files));
            }
            if (h.type != null && !h.type.isEmpty()) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(h.type);
            }
            meta.setText(sb.toString());
            return row;
        }
    }

    private static final class Header {
        final String label;

        Header(String label) {
            this.label = label;
        }
    }
}
