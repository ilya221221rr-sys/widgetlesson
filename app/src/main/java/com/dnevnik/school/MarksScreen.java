package com.dnevnik.school;

import android.app.AlertDialog;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Экран оценок: список по предметам с средним баллом и детальный список. */
public final class MarksScreen implements Screen {

    private final Context ctx;
    private final SyncManager sync;
    private final Handler main = new Handler(Looper.getMainLooper());

    private View root;
    private TextView periodLabel;
    private TextView stats;
    private FrameLayout content;
    private ListView listView;
    private TextView emptyView;

    private String marksJson;
    private List<Models.Period> periods = new ArrayList<>();
    private Models.Period period;
    private Map<Long, String> subjects = new LinkedHashMap<>();
    private boolean loading;

    public MarksScreen(Context ctx) {
        this.ctx = ctx;
        this.sync = new SyncManager(ctx);
    }

    @Override
    public View create(Context context) {
        root = LayoutInflater.from(context).inflate(R.layout.screen_marks, null);
        periodLabel = root.findViewById(R.id.marks_period_label);
        stats = root.findViewById(R.id.marks_stats);
        content = root.findViewById(R.id.marks_content);
        listView = new ListView(context);
        content.addView(listView);
        emptyView = new TextView(context);
        emptyView.setTextColor(0xFF9AA0B5);
        emptyView.setTextSize(14);
        emptyView.setPadding(24, 24, 24, 24);
        emptyView.setVisibility(View.GONE);
        listView.addFooterView(emptyView);

        root.findViewById(R.id.btn_marks_period).setOnClickListener(v -> showPeriodPicker());
        return root;
    }

    @Override
    public void onShow() {
        loadPeriods();
        loadMarks();
    }

    private void loadPeriods() {
        try {
            String json = sync.store().getSnapshot("periods");
            periods.clear();
            if (json != null) {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    periods.add(Models.parsePeriod(arr.getJSONObject(i)));
                }
            }
            long saved = sync.store().getPeriod();
            period = null;
            for (Models.Period p : periods) {
                if (p.id == saved) period = p;
            }
            if (period == null && !periods.isEmpty()) period = periods.get(0);
        } catch (Exception ignored) {
        }
    }

    private void showPeriodPicker() {
        if (periods.isEmpty()) {
            loadPeriods();
        }
        if (periods.isEmpty()) return;
        String[] names = new String[periods.size()];
        for (int i = 0; i < periods.size(); i++) names[i] = periods.get(i).displayName();
        new AlertDialog.Builder(ctx)
                .setTitle(R.string.marks_title)
                .setItems(names, (d, which) -> {
                    period = periods.get(which);
                    sync.store().savePeriod(period.id);
                    loadMarks();
                })
                .show();
    }

    private void loadMarks() {
        if (loading) return;
        loading = true;
        emptyView.setVisibility(View.VISIBLE);
        emptyView.setText(R.string.loading);
        final Models.Period p = period;
        new Thread(() -> {
            try {
                DataStore store = sync.store();
                String from = p != null && p.start != null ? SyncManager.dateOnly(p.start) : SyncManager.today();
                String to = p != null && p.finish != null ? SyncManager.dateOnly(p.finish) : SyncManager.today();
                String json = sync.fetchMarks(store.getPerson(), store.getGroup(), from, to);
                marksJson = json;
                parseSubjects();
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
        }, "marks-load").start();
    }

    private void parseSubjects() {
        subjects.clear();
        try {
            String json = sync.store().getSnapshot("subjects");
            if (json != null) {
                JSONArray arr = new JSONArray(json);
                for (int i = 0; i < arr.length(); i++) {
                    Models.Subject s = Models.parseSubject(arr.getJSONObject(i));
                    if (s.id > 0) subjects.put(s.id, s.name != null ? s.name : "Предмет");
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void render() {
        if (period != null) {
            periodLabel.setText(period.displayName());
        } else {
            periodLabel.setText(R.string.marks_title);
        }

        List<Models.Mark> marks = parseMarks();
        stats.setText(ctx.getString(R.string.marks_count, marks.size())
                + " · " + ctx.getString(R.string.marks_avg, avg(marks)));

        if (marks.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            emptyView.setText(R.string.empty);
            listView.setAdapter(null);
            return;
        }
        emptyView.setVisibility(View.GONE);
        listView.setAdapter(new SubjectAdapter(marks));
    }

    private List<Models.Mark> parseMarks() {
        List<Models.Mark> out = new ArrayList<>();
        if (marksJson == null) return out;
        try {
            JSONArray arr = new JSONArray(marksJson);
            JSONObject map = new JSONObject(sync.store().getSnapshot("mark_map") == null
                    ? "{}" : sync.store().getSnapshot("mark_map"));
            JSONObject lessonMap = map.optJSONObject("lessons");
            JSONObject workMap = map.optJSONObject("works");
            for (int i = 0; i < arr.length(); i++) {
                Models.Mark m = Models.parseMark(arr.getJSONObject(i));
                long subj = 0;
                if (lessonMap != null && m.lesson > 0) {
                    subj = lessonMap.optLong(String.valueOf(m.lesson), 0);
                }
                if (subj == 0 && workMap != null && m.work > 0) {
                    subj = workMap.optLong(String.valueOf(m.work), 0);
                }
                m.subjectId = subj;
                out.add(m);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static String avg(List<Models.Mark> marks) {
        double sum = 0;
        int n = 0;
        for (Models.Mark m : marks) {
            try {
                sum += Double.parseDouble(m.value.trim());
                n++;
            } catch (Exception ignored) {
            }
        }
        return n > 0 ? String.format(java.util.Locale.ROOT, "%.2f", sum / n) : "—";
    }

    private static String msg(Exception e) {
        return e.getMessage() != null ? e.getMessage() : "ошибка";
    }

    // ---------- адаптер: предметы ----------

    private final class SubjectAdapter extends BaseAdapter {
        private final List<Models.Mark> marks;
        private final List<Group> groups = new ArrayList<>();

        SubjectAdapter(List<Models.Mark> marks) {
            this.marks = marks;
            Map<Long, List<Models.Mark>> bySubject = new LinkedHashMap<>();
            for (Models.Mark m : marks) {
                bySubject.computeIfAbsent(m.subjectId, k -> new ArrayList<>()).add(m);
            }
            List<Long> order = new ArrayList<>(bySubject.keySet());
            order.sort((a, b) -> {
                String na = subjects.getOrDefault(a, "Предмет");
                String nb = subjects.getOrDefault(b, "Предмет");
                return na.compareTo(nb);
            });
            for (Long id : order) {
                List<Models.Mark> ms = bySubject.get(id);
                double sum = 0;
                int n = 0;
                for (Models.Mark m : ms) {
                    try {
                        sum += Double.parseDouble(m.value.trim());
                        n++;
                    } catch (Exception ignored) {
                    }
                }
                groups.add(new Group(id, subjects.getOrDefault(id, "Предмет"), ms.size(),
                        n > 0 ? Math.round(sum / n * 100) / 100.0 : 0, ms));
            }
        }

        @Override
        public int getCount() {
            return groups.size();
        }

        @Override
        public Object getItem(int position) {
            return groups.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Group g = groups.get(position);
            View row = convertView != null ? convertView
                    : LayoutInflater.from(ctx).inflate(R.layout.item_mark_subject, parent, false);
            ((TextView) row.findViewById(R.id.subject_name)).setText(g.name);
            ((TextView) row.findViewById(R.id.subject_avg)).setText(String.format(java.util.Locale.ROOT, "%.2f", g.avg));
            ((TextView) row.findViewById(R.id.subject_count))
                    .setText(ctx.getString(R.string.marks_count, g.count));
            row.setOnClickListener(v -> showMarksOf(g));
            return row;
        }
    }

    private static final class Group {
        final long subjectId;
        final String name;
        final int count;
        final double avg;
        final List<Models.Mark> marks;

        Group(long subjectId, String name, int count, double avg, List<Models.Mark> marks) {
            this.subjectId = subjectId;
            this.name = name;
            this.count = count;
            this.avg = avg;
            this.marks = marks;
        }
    }

    private void showMarksOf(Group g) {
        List<Models.Mark> sorted = new ArrayList<>(g.marks);
        sorted.sort((a, b) -> {
            String da = a.date != null ? a.date : "";
            String db = b.date != null ? b.date : "";
            return db.compareTo(da);
        });
        listView.setAdapter(new MarkAdapter(sorted));
    }

    // ---------- адаптер: отдельные оценки ----------

    private final class MarkAdapter extends BaseAdapter {
        private final List<Models.Mark> marks;

        MarkAdapter(List<Models.Mark> marks) {
            this.marks = marks;
        }

        @Override
        public int getCount() {
            return marks.size();
        }

        @Override
        public Object getItem(int position) {
            return marks.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            Models.Mark m = marks.get(position);
            View row = convertView != null ? convertView
                    : LayoutInflater.from(ctx).inflate(R.layout.item_mark, parent, false);
            TextView value = row.findViewById(R.id.mark_value);
            TextView subject = row.findViewById(R.id.mark_subject);
            TextView theme = row.findViewById(R.id.mark_theme);
            TextView date = row.findViewById(R.id.mark_date);

            value.setText(m.value != null ? m.value : "—");
            value.setBackgroundResource(markColor(m.value));
            subject.setText(m.subject != null && !m.subject.isEmpty()
                    ? m.subject : subjects.getOrDefault(m.subjectId, "Предмет"));
            theme.setText(m.theme != null ? m.theme : "");
            String d = m.date != null ? SyncManager.localDateOf(m.date) : "";
            date.setText(d.isEmpty() ? "" : d);
            return row;
        }
    }

    private static int markColor(String value) {
        try {
            int v = (int) Double.parseDouble(value.trim());
            if (v >= 5) return R.color.mark_5;
            if (v == 4) return R.color.mark_4;
            if (v == 3) return R.color.mark_3;
            return R.color.mark_2;
        } catch (Exception e) {
            return R.color.text_secondary;
        }
    }
}
