package everlimetests.ru;

import android.content.Context;

import org.json.JSONObject;

/**
 * Кошелёк Emerald (как Stars): создание {@code emeralds/&lt;uid&gt;=0} на сервере через прокси.
 */
public final class EmeraldWalletHelper {

    private EmeraldWalletHelper() {}

    /**
     * Идемпотентно: если пользователь есть в {@code users/}, а {@code emeralds/uid} ещё нет — создаётся 0.
     */
    public static void bootstrapIfNeeded(Context context, String uid) {
        if (!ProxyApi.shouldUseProxy() || uid == null || uid.isEmpty()) {
            return;
        }
        try {
            JSONObject b = new JSONObject();
            b.put("uid", uid);
            ProxyApi.postJsonEndpoint("/emeralds/bootstrap", b);
        } catch (Exception ignored) {
        }
    }
}
