package everlimetests.ru;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * Пуш-уведомления (сообщения, звонки). Без VPN Supabase с телефона недоступен — шлём через прокси.
 */
public final class PushNotifyHelper {

    private static final String TAG = "PushNotify";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private PushNotifyHelper() {}

    public static void send(JSONObject body) {
        if (body == null) return;
        if (ProxyApi.shouldUseProxy()) {
            sendViaProxy(body);
        } else {
            sendDirect(body);
        }
    }

    private static void sendViaProxy(JSONObject body) {
        String base = ProxyApi.getBaseUrl();
        if (base == null || base.isEmpty()) return;
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(base + "/push/notify");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("Content-Type", "application/json");
                String secret = BuildConfig.PROXY_API_SECRET;
                if (secret != null && !secret.isEmpty()) {
                    conn.setRequestProperty("X-Api-Secret", secret);
                }
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(payload.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(payload);
                }
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    Log.w(TAG, "push via proxy failed: " + code);
                }
            } catch (Exception e) {
                Log.w(TAG, "push via proxy error", e);
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private static void sendDirect(JSONObject body) {
        final String supabaseUrl = BuildConfig.SUPABASE_URL;
        final String apiKey = BuildConfig.SUPABASE_ANON_KEY;
        if (supabaseUrl == null || supabaseUrl.isEmpty() || apiKey == null || apiKey.isEmpty()) {
            return;
        }
        final String urlStr = supabaseUrl.replaceAll("/$", "") + "/functions/v1/push-message";
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                URL url = new URL(urlStr);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(15000);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("Authorization", "Bearer " + apiKey);
                conn.setRequestProperty("apikey", apiKey);
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
                conn.getResponseCode();
            } catch (Exception e) {
                Log.w(TAG, "push direct error", e);
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }
}
