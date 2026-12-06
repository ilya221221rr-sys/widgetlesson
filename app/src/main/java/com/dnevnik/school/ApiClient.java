package com.dnevnik.school;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Минимальный HTTP-клиент для api.dnevnik.ru (заголовок Access-Token). */
public final class ApiClient {

    public static final String BASE = "https://api.dnevnik.ru/v2.0";

    public static final class ApiException extends Exception {
        public final int status;

        public ApiException(String message, int status) {
            super(message);
            this.status = status;
        }

        public boolean isAuth() { return status == 401; }
    }

    private final String token;

    public ApiClient(String token) {
        this.token = token;
    }

    /** GET с параметрами; бросает ApiException при ошибке HTTP. */
    public String get(String path, Map<String, String> params) throws ApiException {
        String url = BASE + path;
        if (params != null && !params.isEmpty()) {
            StringBuilder sb = new StringBuilder(url).append('?');
            boolean first = true;
            for (Map.Entry<String, String> e : params.entrySet()) {
                if (!first) sb.append('&');
                first = false;
                sb.append(enc(e.getKey())).append('=').append(enc(e.getValue()));
            }
            url = sb.toString();
        }

        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(20000);
            conn.setRequestProperty("Access-Token", token);
            conn.setRequestProperty("Accept", "application/json");
            conn.setUseCaches(false);

            int code = conn.getResponseCode();
            InputStream in = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            String body = readAll(in);

            if (code < 200 || code >= 300) {
                if (code == 401) {
                    throw new ApiException("Токен недействителен или отозван", 401);
                }
                if (code == 429) {
                    throw new ApiException("Слишком много запросов (429)", 429);
                }
                throw new ApiException("Ошибка API (" + code + "): " + truncate(body), code);
            }
            return body;
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            throw new ApiException("Сетевая ошибка: " + e.getMessage(), -1);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readAll(InputStream in) {
        if (in == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) sb.append(line).append('\n');
        } catch (Exception ignored) {
        }
        return sb.toString();
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    private static String truncate(String s) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() > 200 ? t.substring(0, 200) + "…" : t;
    }
}
