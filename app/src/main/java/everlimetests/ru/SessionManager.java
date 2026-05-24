package everlimetests.ru;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Простой менеджер сессии.
 * Хранит текущий userId в SharedPreferences, чтобы не зависеть от FirebaseAuth.
 */
public class SessionManager {

    private static final String PREFS_NAME = "session_prefs";
    private static final String KEY_USER_ID = "current_user_id";

    public static void setCurrentUserId(Context context, String userId) {
        if (context == null) return;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        if (userId == null || userId.isEmpty()) {
            prefs.edit().remove(KEY_USER_ID).apply();
        } else {
            prefs.edit().putString(KEY_USER_ID, userId).apply();
        }
    }

    public static String getCurrentUserId(Context context) {
        if (context == null) return null;
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String id = prefs.getString(KEY_USER_ID, null);
        return (id == null || id.isEmpty()) ? null : id;
    }

    public static void clearSession(Context context) {
        setCurrentUserId(context, null);
    }

    public static boolean isLoggedIn(Context context) {
        return getCurrentUserId(context) != null;
    }
}

