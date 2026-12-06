package com.dnevnik.school;

import android.content.Context;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Экран профиля: ученик, школа, класс, статус синхронизации, выход. */
public final class ProfileScreen implements Screen {

    private final Context ctx;
    private final SyncManager sync;
    private View root;

    public ProfileScreen(Context ctx) {
        this.ctx = ctx;
        this.sync = new SyncManager(ctx);
    }

    @Override
    public View create(Context context) {
        root = LayoutInflater.from(context).inflate(R.layout.screen_profile, null);
        Button logout = root.findViewById(R.id.btn_logout);
        logout.setOnClickListener(v -> doLogout());
        return root;
    }

    @Override
    public void onShow() {
        render();
    }

    private void render() {
        DataStore store = sync.store();

        Models.Profile profile = null;
        try {
            String pj = store.getProfileJson();
            if (pj != null) profile = Models.parseProfile(new JSONObject(pj));
        } catch (Exception ignored) {
        }

        JSONObject context = null;
        try {
            String cj = store.getContextJson();
            if (cj != null) context = new JSONObject(cj);
        } catch (Exception ignored) {
        }

        // Имя и роль
        TextView name = root.findViewById(R.id.pf_name);
        TextView role = root.findViewById(R.id.pf_role);
        if (profile != null) {
            name.setText(profile.displayName());
            role.setText(roleText(profile));
        } else if (context != null) {
            name.setText(displayName(context));
            role.setText(roleText(context));
        }

        // Ребёнок (если несколько)
        LinearLayout childRow = root.findViewById(R.id.pf_child_row);
        TextView childName = root.findViewById(R.id.pf_child_name);
        List<JSONObject> children = children(context);
        if (children.size() > 1) {
            childRow.setVisibility(View.VISIBLE);
            long saved = store.getPerson();
            String selected = "";
            for (JSONObject c : children) {
                if (c.optLong("personId", 0) == saved) {
                    selected = displayName(c);
                }
            }
            childName.setText(selected.isEmpty() ? children.get(0).optString("shortName", "") : selected);
            childRow.setOnClickListener(v -> pickChild(children));
        } else {
            childRow.setVisibility(View.GONE);
        }

        // Школа и класс
        TextView school = root.findViewById(R.id.pf_school);
        TextView cls = root.findViewById(R.id.pf_class);
        String schoolName = "—";
        String groupName = "—";
        if (context != null) {
            try {
                JSONArray schools = context.optJSONArray("schools");
                if (schools != null) {
                    for (int i = 0; i < schools.length(); i++) {
                        JSONObject s = schools.getJSONObject(i);
                        if (s.optLong("id", 0) == store.getSchool()) {
                            schoolName = s.optString("name", schoolName);
                        }
                    }
                }
                JSONArray groups = context.optJSONArray("eduGroups");
                if (groups != null) {
                    for (int i = 0; i < groups.length(); i++) {
                        JSONObject g = groups.getJSONObject(i);
                        if (g.optLong("id", 0) == store.getGroup()) {
                            groupName = firstNonEmpty(g.optString("fullName"), g.optString("name"));
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
        school.setText(schoolName);
        cls.setText(groupName);

        // Статус синхронизации
        TextView status = root.findViewById(R.id.pf_sync_status);
        long lastSync = store.getLastSync();
        if (lastSync > 0) {
            status.setText(ctx.getString(R.string.sync_ok, formatTime(lastSync)));
        } else {
            status.setText(R.string.no_data);
        }
    }

    private void pickChild(List<JSONObject> children) {
        String[] names = new String[children.size()];
        for (int i = 0; i < children.size(); i++) names[i] = displayName(children.get(i));
        new android.app.AlertDialog.Builder(ctx)
                .setTitle(R.string.profile_select_child)
                .setItems(names, (d, which) -> {
                    long pid = children.get(which).optLong("personId", 0);
                    sync.store().savePerson(pid);
                    sync.sync(new SyncManager.Listener() {
                        @Override
                        public void onProgress(String message) {
                        }

                        @Override
                        public void onDone(boolean ok, String error) {
                            render();
                        }
                    });
                })
                .show();
    }

    private void doLogout() {
        Alarms.disarm(ctx);
        sync.store().clearAll();
        ctx.startActivity(new Intent(ctx, LoginActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
    }

    private static String roleText(Models.Profile p) {
        if (p.roles == null || p.roles.isEmpty()) return "";
        return String.join(", ", p.roles);
    }

    private static String roleText(JSONObject context) {
        try {
            JSONArray roles = context.optJSONArray("roles");
            if (roles == null || roles.length() == 0) return "";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < roles.length(); i++) {
                if (i > 0) sb.append(", ");
                sb.append(roles.optString(i));
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String displayName(JSONObject o) {
        try {
            StringBuilder sb = new StringBuilder();
            for (String key : new String[]{"lastName", "firstName", "middleName"}) {
                String v = o.optString(key, null);
                if (v != null && !v.trim().isEmpty()) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(v.trim());
                }
            }
            if (sb.length() == 0) {
                String s = o.optString("shortName", null);
                if (s != null && !s.trim().isEmpty()) return s.trim();
            }
            return sb.length() > 0 ? sb.toString() : "Ученик";
        } catch (Exception e) {
            return "Ученик";
        }
    }

    private static List<JSONObject> children(JSONObject context) {
        List<JSONObject> out = new ArrayList<>();
        if (context == null) return out;
        try {
            JSONArray arr = context.optJSONArray("children");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) out.add(arr.getJSONObject(i));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static String firstNonEmpty(String a, String b) {
        if (a != null && !a.trim().isEmpty()) return a.trim();
        if (b != null && !b.trim().isEmpty()) return b.trim();
        return "—";
    }

    private static String formatTime(long millis) {
        return new SimpleDateFormat("HH:mm, d MMM", Locale.getDefault()).format(new Date(millis));
    }
}
