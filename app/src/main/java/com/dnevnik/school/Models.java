package com.dnevnik.school;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** Модели данных Дневника.ру с разбором JSON из ответов API. */
public final class Models {

    private Models() {}

    public static final class Profile {
        public long id;
        public long personId;
        public String login;
        public String fullName;
        public String shortName;
        public String firstName;
        public String lastName;
        public String middleName;
        public List<String> roles = new ArrayList<>();

        public String displayName() {
            if (fullName != null && !fullName.trim().isEmpty()) return fullName.trim();
            if (shortName != null && !shortName.trim().isEmpty()) return shortName.trim();
            if (login != null && !login.trim().isEmpty()) return login.trim();
            return "Пользователь " + id;
        }
    }

    public static final class School {
        public long id;
        public String name;
        public String type;
    }

    public static final class EduGroup {
        public long id;
        public long schoolId;
        public String name;
        public String fullName;
        public String type;
        public String status;
        public int studyYear;
        public List<Long> parentIds = new ArrayList<>();

        public String displayName() {
            if (fullName != null && !fullName.trim().isEmpty()) return fullName.trim();
            if (name != null && !name.trim().isEmpty()) return name.trim();
            return "Класс " + id;
        }
    }

    public static final class Subject {
        public long id;
        public String name;
    }

    public static final class Period {
        public long id;
        public String name;
        public int number;
        public String start;
        public String finish;

        public String displayName() {
            if (name != null && !name.trim().isEmpty()) return name.trim();
            return "Период " + (number + 1);
        }
    }

    public static final class Lesson {
        public long id;
        public int number;
        public String title;
        public String hours;
        public String status;
        public String building;
        public String place;
        public String floor;
        public long subjectId;
        public List<Long> teachers = new ArrayList<>();

        public boolean cancelled() {
            return status != null && status.equalsIgnoreCase("cancelled");
        }

        /** Кабинет: place (+ building / floor), если есть. */
        public String cabinet() {
            StringBuilder sb = new StringBuilder();
            if (place != null && !place.trim().isEmpty()) sb.append(place.trim());
            if (building != null && !building.trim().isEmpty()) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(building.trim());
            }
            if (floor != null && !floor.trim().isEmpty()) {
                if (sb.length() > 0) sb.append(", ");
                sb.append(floor.trim());
            }
            return sb.toString();
        }

        public String timeStart() {
            if (hours == null) return null;
            int i = hours.indexOf(" - ");
            if (i > 0) return hours.substring(0, i).trim();
            return hours.trim();
        }

        public String timeEnd() {
            if (hours == null) return null;
            int i = hours.indexOf(" - ");
            if (i > 0 && i + 3 < hours.length()) return hours.substring(i + 3).trim();
            return null;
        }
    }

    public static final class ScheduleDay {
        public String date;
        public List<Lesson> lessons = new ArrayList<>();
        public final java.util.Map<Long, String> subjects = new java.util.HashMap<>();
        public final java.util.Map<Long, String> teachers = new java.util.HashMap<>();
    }

    public static final class Mark {
        public long id;
        public String value;
        public String mood;
        public String date;
        public long lesson;
        public long work;
        public long subjectId;
        public String subject;
        public String theme;
        public String lessonDate;
    }

    public static final class Homework {
        public long id;
        public String text;
        public String type;
        public long subjectId;
        public String subject;
        public boolean important;
        public int files;
        public String targetDate;
        public String sentDate;
        public String status;
    }

    // ---------- разбор ----------

    public static Profile parseProfile(JSONObject o) {
        Profile p = new Profile();
        p.id = o.optLong("id");
        p.personId = o.optLong("personId");
        p.login = o.optString("login", null);
        p.fullName = o.optString("fullName", null);
        p.shortName = o.optString("shortName", null);
        p.firstName = o.optString("firstName", null);
        p.lastName = o.optString("lastName", null);
        p.middleName = o.optString("middleName", null);
        JSONArray roles = o.optJSONArray("roles");
        if (roles != null) {
            for (int i = 0; i < roles.length(); i++) {
                String r = roles.optString(i);
                if (r != null) p.roles.add(r);
            }
        }
        return p;
    }

    public static School parseSchool(JSONObject o) {
        School s = new School();
        s.id = o.optLong("id");
        s.name = o.optString("name", null);
        s.type = o.optString("type", null);
        return s;
    }

    public static EduGroup parseGroup(JSONObject o) {
        EduGroup g = new EduGroup();
        g.id = o.optLong("id");
        g.schoolId = o.optLong("schoolID", o.optLong("schoolId", 0));
        g.name = o.optString("name", null);
        g.fullName = o.optString("fullName", null);
        g.type = o.optString("type", null);
        g.status = o.optString("status", null);
        g.studyYear = o.optInt("studyYear", 0);
        JSONArray parents = o.optJSONArray("parentIds");
        if (parents != null) {
            for (int i = 0; i < parents.length(); i++) {
                long pid = parents.optLong(i, -1);
                if (pid > 0) g.parentIds.add(pid);
            }
        }
        return g;
    }

    public static Subject parseSubject(JSONObject o) {
        Subject s = new Subject();
        s.id = o.optLong("id");
        s.name = o.optString("name", null);
        return s;
    }

    public static Period parsePeriod(JSONObject o) {
        Period p = new Period();
        p.id = o.optLong("id");
        p.name = o.optString("name", null);
        p.number = o.optInt("number", 0);
        p.start = o.optString("start", null);
        p.finish = o.optString("finish", null);
        return p;
    }

    public static Lesson parseLesson(JSONObject o) {
        Lesson l = new Lesson();
        l.id = o.optLong("id");
        l.number = o.optInt("number", 0);
        l.title = o.optString("title", null);
        l.hours = o.optString("hours", null);
        l.status = o.optString("status", null);
        l.building = o.optString("building", null);
        l.place = o.optString("place", null);
        l.floor = o.optString("floor", null);
        l.subjectId = o.optLong("subjectId", 0);
        JSONArray teachers = o.optJSONArray("teachers");
        if (teachers != null) {
            for (int i = 0; i < teachers.length(); i++) {
                long t = teachers.optLong(i, -1);
                if (t > 0) l.teachers.add(t);
            }
        }
        return l;
    }

    public static Mark parseMark(JSONObject o) {
        Mark m = new Mark();
        m.id = o.optLong("id", o.optLong("id_str", 0));
        m.value = o.optString("value", null);
        m.mood = o.optString("mood", null);
        m.date = o.optString("date", null);
        m.lesson = o.optLong("lesson", 0);
        m.work = o.optLong("work", 0);
        return m;
    }

    public static Homework parseHomework(JSONObject o) {
        Homework h = new Homework();
        h.id = o.optLong("id");
        h.text = o.optString("text", null);
        h.type = o.optString("type", null);
        h.subjectId = o.optLong("subjectId", 0);
        h.important = o.optBoolean("isImportant", false);
        h.status = o.optString("status", null);
        h.targetDate = o.optString("targetDate", null);
        h.sentDate = o.optString("sentDate", null);
        JSONArray files = o.optJSONArray("files");
        h.files = files != null ? files.length() : 0;
        return h;
    }
}
