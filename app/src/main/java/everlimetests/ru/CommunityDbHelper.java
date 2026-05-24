package everlimetests.ru;

import android.os.Handler;
import android.os.Looper;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.ValueEventListener;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Чтение/запись метаданных групп и каналов через прокси (без VPN).
 */
public final class CommunityDbHelper {

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public interface ChatCallback {
        void onResult(JSONObject chat);

        void onError(Exception e);
    }

    private CommunityDbHelper() {}

    public static void loadChat(String chatId, ChatCallback callback) {
        if (chatId == null) {
            if (callback != null) MAIN.post(() -> callback.onError(new IllegalArgumentException("no chat")));
            return;
        }
        new Thread(() -> {
            try {
                JSONObject chat = null;
                if (ProxyApi.shouldUseProxy()) {
                    chat = DbProxy.getChat(chatId);
                } else {
                    chat = loadChatFirebaseBlocking(chatId);
                }
                if (callback != null) {
                    JSONObject finalChat = chat != null ? chat : new JSONObject();
                    MAIN.post(() -> callback.onResult(finalChat));
                }
            } catch (Exception e) {
                if (callback != null) MAIN.post(() -> callback.onError(e));
            }
        }).start();
    }

    public static void patchChat(String chatId, JSONObject patch, Runnable onSuccess, Runnable onError) {
        if (chatId == null || patch == null) {
            if (onError != null) MAIN.post(onError);
            return;
        }
        new Thread(() -> {
            try {
                if (ProxyApi.shouldUseProxy()) {
                    DbProxy.updateJson("chats/" + chatId, patch);
                } else {
                    Map<String, Object> map = jsonToMap(patch);
                    FirebaseDb.getInstance().child("chats").child(chatId).updateChildren(map);
                }
                if (onSuccess != null) MAIN.post(onSuccess);
            } catch (Exception e) {
                if (onError != null) MAIN.post(onError);
            }
        }).start();
    }

    public static void applyUpdates(Map<String, Object> updates, Runnable onSuccess, Runnable onError) {
        new Thread(() -> {
            try {
                if (ProxyApi.shouldUseProxy()) {
                    DbProxy.applyUpdates(updates);
                } else {
                    FirebaseDb.getInstance().updateChildren(updates);
                }
                if (onSuccess != null) MAIN.post(onSuccess);
            } catch (Exception e) {
                if (onError != null) MAIN.post(onError);
            }
        }).start();
    }

    public static void setChatField(String chatId, String field, Object value, Runnable onSuccess, Runnable onError) {
        try {
            JSONObject patch = new JSONObject();
            patch.put(field, value);
            patchChat(chatId, patch, onSuccess, onError);
        } catch (Exception e) {
            if (onError != null) MAIN.post(onError);
        }
    }

    private static JSONObject loadChatFirebaseBlocking(String chatId) throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<JSONObject> ref = new AtomicReference<>();
        AtomicReference<Exception> err = new AtomicReference<>();
        FirebaseDb.getInstance().child("chats").child(chatId)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        try {
                            ref.set(snapshotToJson(snapshot));
                        } catch (Exception e) {
                            err.set(e);
                        }
                        latch.countDown();
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        err.set(new IllegalStateException(error.getMessage()));
                        latch.countDown();
                    }
                });
        latch.await(25, TimeUnit.SECONDS);
        if (err.get() != null) throw err.get();
        return ref.get();
    }

    private static JSONObject snapshotToJson(DataSnapshot snapshot) throws org.json.JSONException {
        JSONObject o = new JSONObject();
        if (!snapshot.exists()) return o;
        Object val = snapshot.getValue();
        if (val instanceof Map) {
            return new JSONObject((Map<?, ?>) val);
        }
        for (DataSnapshot child : snapshot.getChildren()) {
            String key = child.getKey();
            if (key == null) continue;
            if (child.hasChildren()) {
                o.put(key, snapshotToJson(child));
            } else {
                o.put(key, child.getValue());
            }
        }
        return o;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> jsonToMap(JSONObject json) throws org.json.JSONException {
        Map<String, Object> map = new HashMap<>();
        java.util.Iterator<String> keys = json.keys();
        while (keys.hasNext()) {
            String k = keys.next();
            Object v = json.get(k);
            if (v instanceof JSONObject) {
                map.put(k, jsonToMap((JSONObject) v));
            } else {
                map.put(k, v);
            }
        }
        return map;
    }
}
