package everlimetests.ru;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * Загрузка голосовых сообщений в Supabase Storage.
 * URL и ключ берутся из BuildConfig (gradle.properties).
 */
public class SupabaseStorageHelper {

    private static final String BUCKET_VOICES = "voices";
    private static final String BUCKET_ATTACHMENTS = "attachments";
    private static final String TAG = "SupabaseStorage";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /**
     * Загружает файл в Supabase Storage и возвращает публичный URL.
     *
     * @param file      аудиофайл
     * @param chatId    ID чата (для пути)
     * @param onSuccess callback с URL при успехе
     * @param onFailure callback при ошибке
     */
    public static void uploadVoice(File file, String chatId,
                                  OnSuccess onSuccess, OnFailure onFailure) {
        if (ProxyApi.shouldUseProxy()) {
            uploadVoiceViaProxy(file, chatId, onSuccess, onFailure);
            return;
        }
        String supabaseUrl = BuildConfig.SUPABASE_URL;
        String anonKey = BuildConfig.SUPABASE_ANON_KEY;

        if (supabaseUrl == null || supabaseUrl.isEmpty() || anonKey == null || anonKey.isEmpty()) {
            if (onFailure != null) {
                MAIN.post(() -> onFailure.onError("Supabase не настроен. Добавьте SUPABASE_URL и SUPABASE_ANON_KEY в gradle.properties"));
            }
            return;
        }

        String path = "chats/" + chatId + "/" + UUID.randomUUID() + ".m4a";
        String uploadUrl = supabaseUrl.replaceAll("/$", "") + "/storage/v1/object/" + BUCKET_VOICES + "/" + path;
        String publicUrl = supabaseUrl.replaceAll("/$", "") + "/storage/v1/object/public/" + BUCKET_VOICES + "/" + path;

        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(uploadUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setRequestProperty("apikey", anonKey);
                conn.setRequestProperty("Authorization", "Bearer " + anonKey);
                conn.setRequestProperty("Content-Type", "application/octet-stream");
                conn.setRequestProperty("x-upsert", "true");

                try (FileInputStream fis = new FileInputStream(file);
                     OutputStream os = conn.getOutputStream()) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = fis.read(buf)) > 0) {
                        os.write(buf, 0, n);
                    }
                }

                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    if (onSuccess != null) {
                        String finalUrl = publicUrl;
                        MAIN.post(() -> onSuccess.onSuccess(finalUrl));
                    }
                } else {
                    String err = readError(conn);
                    Log.e(TAG, "Upload failed: " + code + " " + err);
                    if (onFailure != null) {
                        String errMsg = (err != null && !err.isEmpty()) ? err : ("Ошибка загрузки: " + code);
                        MAIN.post(() -> onFailure.onError(errMsg));
                    }
                }
            } catch (IOException e) {
                Log.e(TAG, "Upload error", e);
                if (onFailure != null) {
                    String msg = e.getMessage();
                    MAIN.post(() -> onFailure.onError(msg != null ? msg : "Ошибка сети"));
                }
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private static void uploadVoiceViaProxy(File file, String chatId, OnSuccess onSuccess, OnFailure onFailure) {
        uploadFileViaProxy(file, chatId, "m4a", "voices", onSuccess, onFailure);
    }

    /**
     * Загружает вложение (фото, видео, файл) в Supabase Storage.
     * Нужен bucket "attachments" в Supabase Storage с публичным чтением.
     *
     * @param file      файл для загрузки
     * @param chatId   ID чата
     * @param fileExt  расширение (например "jpg", "mp4", "pdf")
     * @param onSuccess callback с публичным URL
     * @param onFailure callback при ошибке
     */
    public static void uploadAttachment(File file, String chatId, String fileExt,
                                       OnSuccess onSuccess, OnFailure onFailure) {
        if (ProxyApi.shouldUseProxy()) {
            uploadAttachmentViaProxy(file, chatId, fileExt, onSuccess, onFailure);
            return;
        }
        String supabaseUrl = BuildConfig.SUPABASE_URL;
        String anonKey = BuildConfig.SUPABASE_ANON_KEY;

        if (supabaseUrl == null || supabaseUrl.isEmpty() || anonKey == null || anonKey.isEmpty()) {
            if (onFailure != null) {
                MAIN.post(() -> onFailure.onError("Supabase не настроен"));
            }
            return;
        }

        String ext = (fileExt == null || fileExt.isEmpty()) ? "bin" : fileExt.replaceAll("[^a-zA-Z0-9]", "");
        String path = "chats/" + chatId + "/" + UUID.randomUUID() + "." + ext;
        String uploadUrl = supabaseUrl.replaceAll("/$", "") + "/storage/v1/object/" + BUCKET_ATTACHMENTS + "/" + path;
        String publicUrl = supabaseUrl.replaceAll("/$", "") + "/storage/v1/object/public/" + BUCKET_ATTACHMENTS + "/" + path;

        new Thread(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(uploadUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setRequestProperty("apikey", anonKey);
                conn.setRequestProperty("Authorization", "Bearer " + anonKey);
                conn.setRequestProperty("Content-Type", "application/octet-stream");
                conn.setRequestProperty("x-upsert", "true");

                try (FileInputStream fis = new FileInputStream(file);
                     OutputStream os = conn.getOutputStream()) {
                    byte[] buf = new byte[4096];
                    int n;
                    while ((n = fis.read(buf)) > 0) {
                        os.write(buf, 0, n);
                    }
                }

                int code = conn.getResponseCode();
                if (code >= 200 && code < 300) {
                    if (onSuccess != null) {
                        String finalUrl = publicUrl;
                        MAIN.post(() -> onSuccess.onSuccess(finalUrl));
                    }
                } else {
                    String err = readError(conn);
                    Log.e(TAG, "Attachment upload failed: " + code + " " + err);
                    if (onFailure != null) {
                        String errMsg = (err != null && !err.isEmpty()) ? err : ("Ошибка загрузки: " + code);
                        MAIN.post(() -> onFailure.onError(errMsg));
                    }
                }
            } catch (IOException e) {
                Log.e(TAG, "Attachment upload error", e);
                if (onFailure != null) {
                    String msg = e.getMessage();
                    MAIN.post(() -> onFailure.onError(msg != null ? msg : "Ошибка сети"));
                }
            } finally {
                if (conn != null) conn.disconnect();
            }
        }).start();
    }

    private static void uploadAttachmentViaProxy(File file, String chatId, String fileExt,
                                                 OnSuccess onSuccess, OnFailure onFailure) {
        String ext = (fileExt == null || fileExt.isEmpty()) ? "bin" : fileExt.replaceAll("[^a-zA-Z0-9]", "");
        uploadFileViaProxy(file, chatId, ext, "attachments", onSuccess, onFailure);
    }

    /**
     * Загрузка через прокси. Пробует /upload/attachment и /upload/voice (старый VPS без attachment).
     */
    private static void uploadFileViaProxy(File file, String chatId, String ext, String bucket,
                                           OnSuccess onSuccess, OnFailure onFailure) {
        String base = ProxyApi.getBaseUrl();
        if (base == null || base.isEmpty()) {
            if (onFailure != null) MAIN.post(() -> onFailure.onError("Прокси не настроен"));
            return;
        }
        final String[] endpoints = {"/upload/attachment", "/upload/voice"};
        new Thread(() -> {
            try {
                byte[] bytes;
                try (FileInputStream fis = new FileInputStream(file);
                     java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = fis.read(buf)) > 0) bos.write(buf, 0, n);
                    bytes = bos.toByteArray();
                }
                String b64 = android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP);
                org.json.JSONObject body = new org.json.JSONObject();
                body.put("chatId", chatId);
                body.put("ext", ext);
                body.put("contentBase64", b64);
                body.put("bucket", bucket);

                String lastErr = null;
                for (String endpoint : endpoints) {
                    HttpURLConnection conn = null;
                    try {
                        URL url = new URL(base + endpoint);
                        conn = (HttpURLConnection) url.openConnection();
                        conn.setRequestMethod("POST");
                        conn.setDoOutput(true);
                        conn.setConnectTimeout(12_000);
                        conn.setReadTimeout(120_000);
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
                        String resp;
                        try (java.io.InputStream is = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                             java.util.Scanner s = new java.util.Scanner(is, StandardCharsets.UTF_8.name()).useDelimiter("\\A")) {
                            resp = s.hasNext() ? s.next() : "";
                        }
                        if (code == 404) {
                            lastErr = "404";
                            continue;
                        }
                        if (code >= 200 && code < 300) {
                            org.json.JSONObject obj = new org.json.JSONObject(resp);
                            String publicUrl = obj.optString("publicUrl", "");
                            if (!publicUrl.isEmpty()) {
                                if (onSuccess != null) MAIN.post(() -> onSuccess.onSuccess(publicUrl));
                                return;
                            }
                            lastErr = "no_url";
                        } else {
                            lastErr = friendlyUploadError(resp, code);
                        }
                    } finally {
                        if (conn != null) conn.disconnect();
                    }
                }
                if (onFailure != null) {
                    final String err;
                    if ("404".equals(lastErr)) {
                        err = "Обновите прокси на сервере (upload/attachment). Сейчас: 404";
                    } else {
                        err = lastErr != null ? lastErr : "Ошибка загрузки";
                    }
                    MAIN.post(() -> onFailure.onError(err));
                }
            } catch (Exception e) {
                Log.e(TAG, "Proxy upload error", e);
                if (onFailure != null) {
                    String msg = e.getMessage();
                    MAIN.post(() -> onFailure.onError(msg != null ? msg : "Ошибка загрузки через сервер"));
                }
            }
        }).start();
    }

    private static String friendlyUploadError(String raw, int code) {
        if (raw != null && raw.contains("Supabase")) {
            return "Не удалось загрузить файл через сервер. Проверьте прокси на VPS.";
        }
        if (raw == null || raw.isEmpty()) return "Ошибка загрузки: " + code;
        if (raw.length() > 120) return "Ошибка загрузки: " + code;
        return raw;
    }

    private static String readError(HttpURLConnection conn) {
        try {
            java.io.InputStream is = conn.getErrorStream();
            if (is == null) return "";
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[1024];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toString(StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return "";
        }
    }

    public interface OnSuccess {
        void onSuccess(String publicUrl);
    }

    public interface OnFailure {
        void onError(String message);
    }
}
