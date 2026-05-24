package everlimetests.ru;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Scanner;

/**
 * Вызов Supabase Edge Functions для отправки/проверки OTP.
 *
 * - SMS OTP (SMS.ru): send-otp / verify-otp
 * - Email OTP (через провайдера в Edge Functions): send-email-otp / verify-email-otp
 *
 * Требует: SUPABASE_URL, SUPABASE_ANON_KEY в BuildConfig.
 */
public class SmsOtpHelper {

    private static final String TAG = "SmsOtp";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static void sendCode(String phone, OnResult onResult) {
        String base = BuildConfig.SUPABASE_URL;
        String key = BuildConfig.SUPABASE_ANON_KEY;
        if (base == null || base.isEmpty() || key == null || key.isEmpty()) {
            fail(onResult, "Supabase не настроен");
            return;
        }
        String url = base.replaceAll("/$", "") + "/functions/v1/send-otp";
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("phone", phone);
                JSONObject resp = postJson(url, key, body.toString());
                if (resp != null && resp.optBoolean("ok", false)) {
                    success(onResult, null);
                } else {
                    String err = resp != null ? resp.optString("error", "unknown") : "no response";
                    fail(onResult, err);
                }
            } catch (Exception e) {
                Log.e(TAG, "sendCode error", e);
                fail(onResult, e.getMessage() != null ? e.getMessage() : "Ошибка сети");
            }
        }).start();
    }

    public static void verifyCode(String phone, String code, OnVerifyResult onResult) {
        String base = BuildConfig.SUPABASE_URL;
        String key = BuildConfig.SUPABASE_ANON_KEY;
        if (base == null || base.isEmpty() || key == null || key.isEmpty()) {
            failVerify(onResult, "Supabase не настроен", null);
            return;
        }
        String url = base.replaceAll("/$", "") + "/functions/v1/verify-otp";
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("phone", phone);
                body.put("code", code);
                JSONObject resp = postJson(url, key, body.toString());
                if (resp != null && resp.optBoolean("ok", false)) {
                    String token = resp.optString("firebaseToken", null);
                    String uid = resp.optString("uid", null);
                    successVerify(onResult, token, uid);
                } else {
                    String err = resp != null ? resp.optString("error", "invalid_code") : "unknown";
                    failVerify(onResult, err, null);
                }
            } catch (Exception e) {
                Log.e(TAG, "verifyCode error", e);
                failVerify(onResult, e.getMessage() != null ? e.getMessage() : "Ошибка сети", null);
            }
        }).start();
    }

    public static void sendEmailCode(String email, String uidOrNull, OnResult onResult) {
        String base = BuildConfig.SUPABASE_URL;
        String key = BuildConfig.SUPABASE_ANON_KEY;
        if (base == null || base.isEmpty() || key == null || key.isEmpty()) {
            fail(onResult, "Supabase не настроен");
            return;
        }
        String url = base.replaceAll("/$", "") + "/functions/v1/send-email-otp";
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("email", email);
                if (uidOrNull != null) body.put("uid", uidOrNull);
                JSONObject resp = postJson(url, key, body.toString());
                if (resp != null && resp.optBoolean("ok", false)) {
                    success(onResult, null);
                } else {
                    String err = resp != null ? resp.optString("error", "unknown") : "no response";
                    fail(onResult, err);
                }
            } catch (Exception e) {
                Log.e(TAG, "sendEmailCode error", e);
                fail(onResult, e.getMessage() != null ? e.getMessage() : "Ошибка сети");
            }
        }).start();
    }

    public static void verifyEmailCode(String email, String code, OnVerifyResult onResult) {
        String base = BuildConfig.SUPABASE_URL;
        String key = BuildConfig.SUPABASE_ANON_KEY;
        if (base == null || base.isEmpty() || key == null || key.isEmpty()) {
            failVerify(onResult, "Supabase не настроен", null);
            return;
        }
        String url = base.replaceAll("/$", "") + "/functions/v1/verify-email-otp";
        new Thread(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("email", email);
                body.put("code", code);
                JSONObject resp = postJson(url, key, body.toString());
                if (resp != null && resp.optBoolean("ok", false)) {
                    String token = resp.optString("firebaseToken", null);
                    String uid = resp.optString("uid", null);
                    successVerify(onResult, token, uid);
                } else {
                    String err = resp != null ? resp.optString("error", "invalid_code") : "unknown";
                    failVerify(onResult, err, null);
                }
            } catch (Exception e) {
                Log.e(TAG, "verifyEmailCode error", e);
                failVerify(onResult, e.getMessage() != null ? e.getMessage() : "Ошибка сети", null);
            }
        }).start();
    }

    private static JSONObject postJson(String urlStr, String apiKey, String body) throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Authorization", "Bearer " + apiKey);
        conn.setRequestProperty("apikey", apiKey);
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        conn.setFixedLengthStreamingMode(bytes.length);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bytes);
        }
        int code = conn.getResponseCode();
        InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
        if (is == null) return null;
        Scanner s = new Scanner(is, StandardCharsets.UTF_8.name()).useDelimiter("\\A");
        String text = s.hasNext() ? s.next() : "";
        conn.disconnect();
        return text.isEmpty() ? null : new JSONObject(text);
    }

    private static void success(OnResult onResult, String data) {
        if (onResult != null) {
            MAIN.post(() -> onResult.onSuccess());
        }
    }

    private static void fail(OnResult onResult, String error) {
        if (onResult != null) {
            MAIN.post(() -> onResult.onError(error));
        }
    }

    private static void successVerify(OnVerifyResult onResult, String firebaseToken, String uid) {
        if (onResult != null) {
            MAIN.post(() -> onResult.onSuccess(firebaseToken, uid));
        }
    }

    private static void failVerify(OnVerifyResult onResult, String error, String uid) {
        if (onResult != null) {
            MAIN.post(() -> onResult.onError(error));
        }
    }

    public interface OnResult {
        void onSuccess();
        void onError(String message);
    }

    public interface OnVerifyResult {
        void onSuccess(String firebaseToken, String uid);
        void onError(String message);
    }
}
