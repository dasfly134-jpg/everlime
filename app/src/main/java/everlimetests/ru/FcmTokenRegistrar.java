package everlimetests.ru;

import android.content.Context;
import android.util.Log;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.messaging.FirebaseMessaging;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/**
 * Сохраняет FCM-токен в Supabase (для пушей о сообщениях и звонках).
 * Без VPN прямой REST к Supabase недоступен — регистрируем через прокси.
 */
public final class FcmTokenRegistrar {

    private static final String TAG = "FcmTokenRegistrar";

    private FcmTokenRegistrar() {}

    public static void registerCurrentToken(Context context) {
        String userId = SessionManager.getCurrentUserId(context);
        if (userId == null || userId.isEmpty()) return;
        try {
            String token = Tasks.await(FirebaseMessaging.getInstance().getToken(), 15, TimeUnit.SECONDS);
            if (token != null && !token.isEmpty()) {
                registerToken(context, userId, token);
            }
        } catch (Exception e) {
            Log.w(TAG, "getToken failed", e);
        }
    }

    public static void registerToken(Context context, String userId, String token) {
        if (userId == null || userId.isEmpty() || token == null || token.isEmpty()) return;

        if (ProxyApi.shouldUseProxy()) {
            registerViaProxy(userId, token);
        } else {
            registerDirectSupabase(userId, token);
        }

        if (!ProxyApi.shouldUseProxy()) {
            try {
                FirebaseDb.users().child(userId).child("fcmTokens").child(token).setValue(true);
            } catch (Exception ignored) {}
        }
    }

    private static void registerViaProxy(String userId, String token) {
        String base = ProxyApi.getBaseUrl();
        if (base == null || base.isEmpty()) return;
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                JSONObject body = new JSONObject();
                body.put("userId", userId);
                body.put("token", token);
                URL url = new URL(base + "/fcm/register");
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
                    Log.w(TAG, "fcm register via proxy: HTTP " + code);
                }
            } catch (Exception e) {
                Log.w(TAG, "fcm register via proxy error", e);
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private static void registerDirectSupabase(String userId, String token) {
        final String supabaseUrl = BuildConfig.SUPABASE_URL;
        final String apiKey = BuildConfig.SUPABASE_ANON_KEY;
        if (supabaseUrl == null || supabaseUrl.isEmpty() || apiKey == null || apiKey.isEmpty()) {
            return;
        }
        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                JSONObject body = new JSONObject();
                body.put("user_id", userId);
                body.put("token", token);
                URL url = new URL(supabaseUrl.replaceAll("/$", "") + "/rest/v1/fcm_tokens");
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("Authorization", "Bearer " + apiKey);
                conn.setRequestProperty("apikey", apiKey);
                conn.setRequestProperty("Prefer", "resolution=merge-duplicates");
                byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(bytes);
                }
                conn.getResponseCode();
            } catch (Exception e) {
                Log.w(TAG, "fcm register direct error", e);
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }
}
