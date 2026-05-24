package everlimetests.ru;

import android.text.TextUtils;

import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Scanner;

/**
 * HTTP-клиент для прокси-бэкенда EverLime.
 * Работает поверх BuildConfig.PROXY_BASE_URL и PROXY_API_SECRET.
 * <p>
 * Важно: для {@code /db/...} каждый запрос перебирает все базовые URL из {@code PROXY_BASE_URL}
 * (раньше использовался только первый — из‑за этого при VPN/маршрутизации «мертвый» IP ломал всё).
 * После успешного ответа база запоминается и проверяется первой; при смене сети вызывайте
 * {@link #onDefaultNetworkChanged()}.
 */
public class ProxyApi {
    private static volatile long proxyDisabledUntilMs = 0L;
    /** Короткий backoff только если все кандидаты недоступны. */
    private static final long PROXY_BACKOFF_MS = 4_000L;

    /** Последняя успешно ответившая база (без завершающего /). */
    private static volatile String preferredProxyBase;

    /** Таймауты для /db/* — с VPN соединение часто дольше. */
    private static final int DB_CONNECT_MS = 14_000;
    private static final int DB_READ_MS = 34_000;

    private static final int ENDPOINT_CONNECT_MS = 12_000;
    private static final int ENDPOINT_READ_MS = 28_000;

    private static void invalidateHealthIfBadHttp(int code) {
        if (code == 401 || code == 403 || code == 408 || (code >= 500 && code <= 599)) {
            invalidateHealth();
        }
    }

    private static String baseUrl() {
        String b = BuildConfig.PROXY_BASE_URL;
        if (b == null) b = "";
        if (b.contains(",") || b.contains(";") || b.contains(" ")) {
            String[] parts = b.split("[,;\\s]+");
            if (parts.length > 0) b = parts[0];
        }
        if (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        return b;
    }

    /**
     * Список базовых URL для попыток:
     * 1) что задано в PROXY_BASE_URL (можно перечислять через запятую/пробел)
     * 2) если задан только :3000, автоматически добавляем :3001 как резерв.
     * 3) если известна рабочая база — она в начале списка.
     */
    private static List<String> candidateBaseUrls() {
        String raw = BuildConfig.PROXY_BASE_URL;
        if (raw == null) raw = "";
        raw = raw.trim();
        LinkedHashSet<String> urls = new LinkedHashSet<>();
        if (!raw.isEmpty()) {
            String[] parts = raw.split("[,;\\s]+");
            for (String p : parts) {
                if (p == null) continue;
                String u = p.trim();
                if (u.isEmpty()) continue;
                if (u.endsWith("/")) u = u.substring(0, u.length() - 1);
                if (!u.isEmpty()) urls.add(u);
            }
        }

        List<String> snapshot = new ArrayList<>(urls);
        for (String u : snapshot) {
            try {
                URI uri = URI.create(u);
                String scheme = uri.getScheme();
                String host = uri.getHost();
                int port = uri.getPort();
                if ((scheme == null || host == null) && u.startsWith("http")) continue;
                if (port == 3000 && host != null && scheme != null) {
                    urls.add(scheme + "://" + host + ":3001");
                }
            } catch (Exception ignored) {
            }
        }

        List<String> list = new ArrayList<>(urls);
        String pref = preferredProxyBase;
        if (pref != null && !pref.isEmpty()) {
            String p = pref.endsWith("/") ? pref.substring(0, pref.length() - 1) : pref;
            if (list.remove(p)) {
                list.add(0, p);
            }
        }
        return list;
    }

    private static void markSuccessfulBase(String baseUsed) {
        proxyDisabledUntilMs = 0L;
        if (baseUsed == null) return;
        String n = baseUsed.endsWith("/") ? baseUsed.substring(0, baseUsed.length() - 1) : baseUsed;
        preferredProxyBase = n;
    }

    /**
     * Вызов при смене default network (VPN вкл/выкл, Wi‑Fi ↔ мобильный), чтобы снова перебрать все базы.
     */
    public static void onDefaultNetworkChanged() {
        preferredProxyBase = null;
        invalidateHealth();
        proxyDisabledUntilMs = 0L;
    }

    public static String getBaseUrl() {
        String p = preferredProxyBase;
        if (p != null && !p.isEmpty()) return p;
        return baseUrl();
    }

    /** Проверка: настроен ли прокси (можно пытаться ходить через него). */
    public static boolean isProxyConfigured() {
        String b = baseUrl();
        return b != null && !b.isEmpty();
    }

    /**
     * Использовать ли прокси для обхода блокировок RTDB (РФ и т.п.).
     * Раньше здесь был backoff после ошибок — из‑за него приложение на несколько секунд
     * переключалось на прямой Firebase, который без VPN часто не открывается. Теперь:
     * если {@code PROXY_BASE_URL} задан — всегда предпочитаем прокси; отдельные запросы
     * сами перебирают базы и обрабатывают сбои.
     */
    public static boolean shouldUseProxy() {
        return isProxyConfigured();
    }

    /**
     * Прямое подключение к Firebase RTDB / Supabase с телефона.
     * В РФ при заданном {@code PROXY_BASE_URL} — false: данные идут через VPS.
     */
    public static boolean useDirectFirebaseRtdb() {
        return !shouldUseProxy();
    }

    /** Сохранён для совместимости вызовов; «липкая» база сбрасывается в {@link #onDefaultNetworkChanged()}. */
    public static void invalidateHealth() {
    }

    /** Фоновая проверка при старте приложения (не блокирует UI). */
    public static void warmupAsync() {
        if (!isProxyConfigured()) return;
    }

    private static String apiSecret() {
        String s = BuildConfig.PROXY_API_SECRET;
        return s != null ? s.trim() : "";
    }

    private static HttpURLConnection newDbConnection(String method, String relativeDbPath, String base) throws Exception {
        String normalized = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
        String urlStr = normalized + "/db/" + relativeDbPath;
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod(method);
        conn.setConnectTimeout(DB_CONNECT_MS);
        conn.setReadTimeout(DB_READ_MS);
        conn.setRequestProperty("Accept", "application/json");
        String secret = apiSecret();
        if (!TextUtils.isEmpty(secret)) {
            conn.setRequestProperty("X-Api-Secret", secret);
        }
        return conn;
    }

    private static Object parseBody(InputStream is) throws Exception {
        if (is == null) return null;
        Scanner s = new Scanner(is, StandardCharsets.UTF_8.name()).useDelimiter("\\A");
        String text = s.hasNext() ? s.next() : "";
        if (text.isEmpty() || "null".equals(text)) return null;
        return new JSONTokener(text).nextValue();
    }

    public static Object getValue(String path) throws Exception {
        List<String> bases = candidateBaseUrls();
        if (bases.isEmpty()) {
            throw new IllegalStateException("PROXY_BASE_URL не настроен");
        }
        Exception last = null;
        for (String base : bases) {
            HttpURLConnection conn = null;
            try {
                conn = newDbConnection("GET", path, base);
                int code = conn.getResponseCode();
                InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                Object v = parseBody(is);
                if (code >= 200 && code < 300) {
                    markSuccessfulBase(base);
                    return v;
                }
                invalidateHealthIfBadHttp(code);
                last = new IllegalStateException("GET " + path + " failed: HTTP " + code);
            } catch (Exception e) {
                last = e;
            } finally {
                if (conn != null) {
                    try {
                        conn.disconnect();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        invalidateHealth();
        proxyDisabledUntilMs = System.currentTimeMillis() + PROXY_BACKOFF_MS;
        throw last != null ? last : new IllegalStateException("Proxy GET failed");
    }

    public static JSONObject getJson(String path) throws Exception {
        Object v = getValue(path);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }

    public static void setJson(String path, JSONObject body) throws Exception {
        setValue(path, body);
    }

    public static void setValue(String path, Object body) throws Exception {
        String payload;
        if (body == null) {
            payload = "null";
        } else if (body instanceof JSONObject) {
            payload = ((JSONObject) body).toString();
        } else if (body instanceof Boolean || body instanceof Number) {
            payload = String.valueOf(body);
        } else {
            payload = JSONObject.quote(String.valueOf(body));
        }
        final byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);

        List<String> bases = candidateBaseUrls();
        if (bases.isEmpty()) {
            throw new IllegalStateException("PROXY_BASE_URL не настроен");
        }
        Exception last = null;
        for (String base : bases) {
            HttpURLConnection conn = null;
            try {
                conn = newDbConnection("POST", path, base);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
                int code = conn.getResponseCode();
                InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                parseBody(is);
                if (code < 200 || code >= 300) {
                    invalidateHealthIfBadHttp(code);
                    last = new IllegalStateException("POST " + path + " failed: HTTP " + code);
                    continue;
                }
                markSuccessfulBase(base);
                return;
            } catch (Exception e) {
                last = e;
            } finally {
                if (conn != null) {
                    try {
                        conn.disconnect();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        invalidateHealth();
        proxyDisabledUntilMs = System.currentTimeMillis() + PROXY_BACKOFF_MS;
        throw last != null ? last : new IllegalStateException("Proxy POST failed");
    }

    /** DELETE /db/:path — удалить узел (как в Firebase remove). */
    public static void deleteDbPath(String path) throws Exception {
        List<String> bases = candidateBaseUrls();
        if (bases.isEmpty()) {
            throw new IllegalStateException("PROXY_BASE_URL не настроен");
        }
        Exception last = null;
        for (String base : bases) {
            HttpURLConnection conn = null;
            try {
                conn = newDbConnection("DELETE", path, base);
                int code = conn.getResponseCode();
                InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                parseBody(is);
                if (code < 200 || code >= 300) {
                    invalidateHealthIfBadHttp(code);
                    last = new IllegalStateException("DELETE " + path + " failed: HTTP " + code);
                    continue;
                }
                markSuccessfulBase(base);
                return;
            } catch (Exception e) {
                last = e;
            } finally {
                if (conn != null) {
                    try {
                        conn.disconnect();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        invalidateHealth();
        proxyDisabledUntilMs = System.currentTimeMillis() + PROXY_BACKOFF_MS;
        throw last != null ? last : new IllegalStateException("Proxy DELETE failed");
    }

    public static void updateJson(String path, JSONObject body) throws Exception {
        final byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        List<String> bases = candidateBaseUrls();
        if (bases.isEmpty()) {
            throw new IllegalStateException("PROXY_BASE_URL не настроен");
        }
        Exception last = null;
        for (String base : bases) {
            HttpURLConnection conn = null;
            try {
                conn = newDbConnection("PATCH", path, base);
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
                int code = conn.getResponseCode();
                InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                parseBody(is);
                if (code < 200 || code >= 300) {
                    invalidateHealthIfBadHttp(code);
                    last = new IllegalStateException("PATCH " + path + " failed: HTTP " + code);
                    continue;
                }
                markSuccessfulBase(base);
                return;
            } catch (Exception e) {
                last = e;
            } finally {
                if (conn != null) {
                    try {
                        conn.disconnect();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        invalidateHealth();
        proxyDisabledUntilMs = System.currentTimeMillis() + PROXY_BACKOFF_MS;
        throw last != null ? last : new IllegalStateException("Proxy PATCH failed");
    }

    /** Сообщение исключения для 4xx/5xx JSON с полем {@code error}. */
    private static String endpointErrorMessage(Object parsed, int code) {
        if (parsed instanceof JSONObject) {
            JSONObject jo = (JSONObject) parsed;
            String ek = jo.optString("error", "");
            if (!ek.isEmpty()) {
                return ek;
            }
        }
        return parsed != null ? String.valueOf(parsed) : ("HTTP " + code);
    }

    /**
     * GET на корень прокси (не /db/), например {@code /cosmetics/avatar-rings/catalog?uid=...}.
     */
    public static JSONObject getJsonEndpoint(String endpoint) throws Exception {
        List<String> bases = candidateBaseUrls();
        if (bases.isEmpty()) {
            throw new IllegalStateException("PROXY_BASE_URL не настроен");
        }
        String path = endpoint.startsWith("/") ? endpoint : "/" + endpoint;
        Exception last = null;
        for (String base : bases) {
            try {
                String normalized = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
                String urlStr = normalized + path;
                URL url = new URL(urlStr);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setDoInput(true);
                conn.setConnectTimeout(ENDPOINT_CONNECT_MS);
                conn.setReadTimeout(ENDPOINT_READ_MS);
                conn.setRequestProperty("Accept", "application/json");
                String secret = apiSecret();
                if (!TextUtils.isEmpty(secret)) {
                    conn.setRequestProperty("X-Api-Secret", secret);
                }
                int code = conn.getResponseCode();
                InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                Object parsed = parseBody(is);
                conn.disconnect();
                if (code >= 200 && code < 300 && parsed instanceof JSONObject) {
                    markSuccessfulBase(base);
                    return (JSONObject) parsed;
                }
                invalidateHealthIfBadHttp(code);
                last = new IllegalStateException(endpointErrorMessage(parsed, code));
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new IllegalStateException("Proxy GET endpoint failed");
    }

    public static JSONObject postJsonEndpoint(String endpoint, JSONObject body) throws Exception {
        return postJsonEndpoint(endpoint, body, 10000, 22000);
    }

    /**
     * POST на корень прокси с настраиваемыми таймаутами (для /auth/ — короткие, чтобы быстрее перейти на fallback).
     */
    public static JSONObject postJsonEndpoint(String endpoint, JSONObject body, int connectTimeoutMs, int readTimeoutMs) throws Exception {
        List<String> bases = candidateBaseUrls();
        if (bases.isEmpty()) {
            throw new IllegalStateException("PROXY_BASE_URL не настроен");
        }
        String path = endpoint.startsWith("/") ? endpoint : "/" + endpoint;
        byte[] bytes = body != null ? body.toString().getBytes(StandardCharsets.UTF_8) : "{}".getBytes(StandardCharsets.UTF_8);
        Exception last = null;
        for (String base : bases) {
            try {
                String normalized = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
                String urlStr = normalized + path;
                URL url = new URL(urlStr);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setDoInput(true);
                conn.setDoOutput(true);
                conn.setConnectTimeout(connectTimeoutMs);
                conn.setReadTimeout(readTimeoutMs);
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conn.setRequestProperty("Accept", "application/json");
                String secret = apiSecret();
                if (!TextUtils.isEmpty(secret)) {
                    conn.setRequestProperty("X-Api-Secret", secret);
                }
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
                int code = conn.getResponseCode();
                InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                Object parsed = parseBody(is);
                conn.disconnect();
                if (code >= 200 && code < 300) {
                    markSuccessfulBase(base);
                    if (parsed instanceof JSONObject) {
                        return (JSONObject) parsed;
                    }
                    JSONObject fallback = new JSONObject();
                    fallback.put("ok", true);
                    return fallback;
                }
                invalidateHealthIfBadHttp(code);
                last = new IllegalStateException(endpointErrorMessage(parsed, code));
            } catch (Exception e) {
                last = e;
            }
        }
        throw last != null ? last : new IllegalStateException("Proxy POST endpoint failed");
    }

    public static String getPushKey(String parentPath) throws Exception {
        List<String> bases = candidateBaseUrls();
        if (bases.isEmpty()) {
            throw new IllegalStateException("PROXY_BASE_URL не настроен");
        }
        Exception last = null;
        for (String base : bases) {
            HttpURLConnection conn = null;
            try {
                String normalized = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
                String urlStr = normalized + "/db-push-key/" + parentPath;
                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(DB_CONNECT_MS);
                conn.setReadTimeout(DB_READ_MS);
                String secret = apiSecret();
                if (!TextUtils.isEmpty(secret)) {
                    conn.setRequestProperty("X-Api-Secret", secret);
                }
                int code = conn.getResponseCode();
                InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                Object v = parseBody(is);
                if (code >= 200 && code < 300 && v instanceof JSONObject) {
                    markSuccessfulBase(base);
                    return ((JSONObject) v).optString("key", null);
                }
                invalidateHealthIfBadHttp(code);
                last = new IllegalStateException("GET db-push-key/" + parentPath + " failed: HTTP " + code);
            } catch (Exception e) {
                last = e;
            } finally {
                if (conn != null) {
                    try {
                        conn.disconnect();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
        invalidateHealth();
        proxyDisabledUntilMs = System.currentTimeMillis() + PROXY_BACKOFF_MS;
        throw last != null ? last : new IllegalStateException("GET db-push-key failed");
    }
}
