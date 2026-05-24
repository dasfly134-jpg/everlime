package everlimetests.ru;

import org.json.JSONObject;

import java.util.Iterator;
import java.util.Map;

/**
 * Упрощённый слой доступа к данным поверх ProxyApi.
 * Ходит не в Firebase напрямую, а в твой Node-прокси.
 */
public class DbProxy {

    public static JSONObject getUserChats(String userId) throws Exception {
        return ProxyApi.getJson("userChats/" + userId);
    }

    public static JSONObject getUser(String userId) throws Exception {
        JSONObject user = ProxyApi.getJson("users/" + userId);
        if (user == null) return null;
        JSONObject pub = ProxyApi.getJson("publicProfile/" + userId);
        mergePublicProfileRing(user, pub);
        return user;
    }

    /** Активный цвет рамки хранится в {@code publicProfile/<uid>} (запись только с сервера). */
    static void mergePublicProfileRing(JSONObject user, JSONObject publicProfile) {
        if (user == null || publicProfile == null) return;
        try {
        String id = publicProfile.optString("avatarRingColorId", "");
        String hex = publicProfile.optString("avatarRingColorHex", "");
        if (!id.isEmpty()) user.put("avatarRingColorId", id);
        if (!hex.isEmpty()) user.put("avatarRingColorHex", hex);
        String nickHex = publicProfile.optString("nicknameColorHex", "");
        String nickId = publicProfile.optString("nicknameColorId", "");
        if (!nickId.isEmpty()) user.put("nicknameColorId", nickId);
        if (!nickHex.isEmpty()) user.put("nicknameColorHex", nickHex);
        } catch (Exception ignored) {
        }
    }

    /**
     * Баланс Emerald в «кошельке» {@code emeralds/<userId>} (число). Как Stars в Telegram: клиент только читает.
     *
     * @return {@code null} если узла нет в БД (тогда можно показать 0 или legacy из {@code users}).
     */
    public static Long getEmeraldWalletBalance(String userId) throws Exception {
        Object v = ProxyApi.getValue("emeralds/" + userId);
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v;
            if (o.has("balance")) return o.optLong("balance", 0);
        }
        return 0L;
    }

    public static JSONObject getChat(String chatId) throws Exception {
        return ProxyApi.getJson("chats/" + chatId);
    }

    public static JSONObject getChatMessages(String chatId) throws Exception {
        return ProxyApi.getJson("messages/" + chatId);
    }

    /** Несколько путей RTDB одним проходом (для updateChildren). */
    public static void applyUpdates(Map<String, Object> updates) throws Exception {
        if (updates == null || updates.isEmpty()) return;
        for (Map.Entry<String, Object> e : updates.entrySet()) {
            String path = e.getKey();
            Object val = e.getValue();
            if (val == null) {
                ProxyApi.deleteDbPath(path);
            } else if (val instanceof JSONObject) {
                ProxyApi.updateJson(path, (JSONObject) val);
            } else if (val instanceof Map) {
                ProxyApi.updateJson(path, new JSONObject((Map<?, ?>) val));
            } else {
                ProxyApi.setValue(path, val);
            }
        }
    }

    public static String pushMessage(String chatId, JSONObject message) throws Exception {
        String key = ProxyApi.getPushKey("messages/" + chatId);
        if (key == null || key.isEmpty()) {
            throw new IllegalStateException("pushMessage: empty key");
        }
        ProxyApi.setJson("messages/" + chatId + "/" + key, message);
        return key;
    }

    public static void setJson(String path, JSONObject body) throws Exception {
        ProxyApi.setJson(path, body);
    }

    public static void setValue(String path, Object value) throws Exception {
        ProxyApi.setValue(path, value);
    }

    public static void updateJson(String path, JSONObject body) throws Exception {
        ProxyApi.updateJson(path, body);
    }

    public static void deletePath(String path) throws Exception {
        ProxyApi.deleteDbPath(path);
    }

    /**
     * Утилита для слияния нескольких JSON-объектов в один (для update).
     */
    public static JSONObject merge(JSONObject target, Map<String, Object> map) {
        if (target == null) {
            target = new JSONObject();
        }
        if (map == null) return target;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            try {
                target.put(e.getKey(), e.getValue());
            } catch (Exception ignored) {
            }
        }
        return target;
    }

    /**
     * Получить child-объект по ключу (или null).
     */
    public static JSONObject childObject(JSONObject root, String key) {
        if (root == null || key == null) return null;
        Object v = root.opt(key);
        return v instanceof JSONObject ? (JSONObject) v : null;
    }

    /**
     * Итератор по ключам JSON-объекта с защитой от null.
     */
    public static Iterator<String> keys(JSONObject obj) {
        return obj != null ? obj.keys() : null;
    }
}

