package everlimetests.ru;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Сохранение медиа по URL в галерею или в папку «Загрузки».
 */
public class MediaViewerHelper {

    public static void saveToDevice(Context context, String mediaUrl, String mediaType, String fileName) {
        new Thread(() -> {
            try {
                URL url = new URL(mediaUrl);
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(15000);
                conn.connect();

                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    runOnMain(context, () -> Toast.makeText(context, R.string.error_network, Toast.LENGTH_SHORT).show());
                    return;
                }

                String ext = getExtensionFromUrl(mediaUrl, mediaType);
                String baseName = (fileName != null && !fileName.isEmpty()) ? fileName : "attachment";
                if (baseName.contains(".")) baseName = baseName.substring(0, baseName.lastIndexOf('.'));

                if ("image".equals(mediaType) || "video".equals(mediaType)) {
                    saveToMediaStore(context, conn.getInputStream(), mediaType, baseName, ext);
                } else {
                    saveToDownloads(context, conn.getInputStream(), baseName, ext);
                }
                runOnMain(context, () -> Toast.makeText(context, R.string.saved, Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                runOnMain(context, () -> Toast.makeText(context, R.string.error_network, Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private static void runOnMain(Context context, Runnable r) {
        if (context instanceof android.app.Activity) {
            ((android.app.Activity) context).runOnUiThread(r);
        } else {
            new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
        }
    }

    private static String getExtensionFromUrl(String url, String type) {
        if (url != null && url.contains(".")) {
            String part = url.substring(url.lastIndexOf('.'));
            int q = part.indexOf('?');
            if (q > 0) part = part.substring(0, q);
            if (part.length() <= 5 && part.length() > 1) return part.replace(".", "");
        }
        if ("image".equals(type)) return "jpg";
        if ("video".equals(type)) return "mp4";
        return "bin";
    }

    private static void saveToMediaStore(Context context, InputStream in, String mediaType, String baseName, String ext) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, baseName + "." + ext);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    "image".equals(mediaType) ? Environment.DIRECTORY_PICTURES + "/EverLime" : Environment.DIRECTORY_MOVIES + "/EverLime");
        }

        Uri collection = "image".equals(mediaType)
                ? MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri item = context.getContentResolver().insert(collection, values);
        if (item == null) {
            saveToDownloads(context, in, baseName, ext);
            return;
        }
        try (OutputStream out = context.getContentResolver().openOutputStream(item)) {
            if (out != null) copyStream(in, out);
        }
    }

    private static void saveToDownloads(Context context, InputStream in, String baseName, String ext) throws Exception {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, baseName + "." + ext);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/EverLime");
            Uri collection = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            Uri item = context.getContentResolver().insert(collection, values);
            if (item != null) {
                try (OutputStream out = context.getContentResolver().openOutputStream(item)) {
                    if (out != null) copyStream(in, out);
                }
                return;
            }
        }
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        File everlime = new File(dir, "EverLime");
        if (!everlime.exists()) everlime.mkdirs();
        File file = new File(everlime, baseName + "." + ext);
        try (FileOutputStream out = new FileOutputStream(file)) {
            copyStream(in, out);
        }
    }

    private static void copyStream(InputStream in, OutputStream out) throws Exception {
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
    }
}
