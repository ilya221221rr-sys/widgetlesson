package com.dnevnik.school;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;

/** Экран входа: токен вручную или авторизация через браузер (OAuth2). */
public class LoginActivity extends Activity {

    private DataStore store;
    private EditText tokenInput;
    private TextView errorView;
    private boolean starting;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new DataStore(this);
        setContentView(R.layout.activity_login);

        tokenInput = findViewById(R.id.token_input);
        errorView = findViewById(R.id.login_error);

        findViewById(R.id.btn_token).setOnClickListener(v -> loginWithToken());
        findViewById(R.id.btn_browser).setOnClickListener(v -> loginWithBrowser());
    }

    private void showError(String msg) {
        errorView.setText(msg);
        errorView.setVisibility(View.VISIBLE);
    }

    private void loginWithToken() {
        String token = tokenInput.getText().toString().trim();
        if (token.isEmpty()) {
            showError(getString(R.string.login_error));
            return;
        }
        String trimmed = extractToken(token);
        startLogin(trimmed);
    }

    private void loginWithBrowser() {
        Intent intent = new Intent(this, WebViewActivity.class);
        startActivityForResult(intent, 1);
    }

    /** Извлекает access_token из строки (может быть прямым токеном или URL с фрагментом). */
    static String extractToken(String raw) {
        String t = raw.trim();
        int hash = t.indexOf('#');
        if (hash >= 0) {
            String frag = t.substring(hash + 1);
            int eq = frag.indexOf("access_token=");
            if (eq >= 0) {
                String val = frag.substring(eq + "access_token=".length());
                int amp = val.indexOf('&');
                return amp >= 0 ? val.substring(0, amp) : val;
            }
        }
        int q = t.indexOf('?');
        if (q >= 0) {
            String query = t.substring(q + 1);
            int eq = query.indexOf("access_token=");
            if (eq >= 0) {
                String val = query.substring(eq + "access_token=".length());
                int amp = val.indexOf('&');
                return amp >= 0 ? val.substring(0, amp) : val;
            }
        }
        return t;
    }

    private void startLogin(String token) {
        if (starting) return;
        starting = true;
        errorView.setVisibility(View.GONE);
        new Thread(() -> {
            try {
                ApiClient api = new ApiClient(token);
                String body = api.get("users/me", null);
                new JSONObject(body); // валидность проверяем разбором
                store.setToken(token);
                Alarms.arm(LoginActivity.this);
                new SyncManager(LoginActivity.this).sync(new SyncManager.Listener() {
                    @Override
                    public void onProgress(String message) {
                    }

                    @Override
                    public void onDone(boolean ok, String error) {
                        if (!ok) {
                            store.saveSyncError(error != null ? error : "неизвестная ошибка");
                        }
                        WidgetProvider.updateAll(LoginActivity.this);
                    }
                });
                runOnUiThread(() -> {
                    startActivity(new Intent(LoginActivity.this, MainActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    finish();
                });
            } catch (ApiClient.ApiException e) {
                runOnUiThread(() -> {
                    starting = false;
                    showError(e.isAuth()
                            ? getString(R.string.login_token_invalid)
                            : getString(R.string.login_error));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    starting = false;
                    showError(getString(R.string.login_error));
                });
            }
        }, "login").start();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 1 && data != null) {
            String token = data.getStringExtra("token");
            if (token != null && !token.isEmpty()) {
                startLogin(token);
            } else {
                showError(getString(R.string.login_error));
            }
        }
    }
}
