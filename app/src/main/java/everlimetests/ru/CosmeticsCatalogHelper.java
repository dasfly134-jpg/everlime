package everlimetests.ru;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseReference;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Каталог косметики совпадает с {@code proxy-backend/index.js} (AVATAR_RING_CATALOG).
 * Если прокси недоступен, каталог для UI можно собрать из RTDB (только чтение; покупка всё равно через прокси).
 */
public final class CosmeticsCatalogHelper {

    public static final int PRICE_EMERALDS = 5;

    private CosmeticsCatalogHelper() {}

    public static JSONArray colorCatalogJson() throws JSONException {
        JSONArray a = new JSONArray();
        add(a, "lime", "#75BF3B", "Lime");
        add(a, "white", "#FFFFFF", "White");
        add(a, "gold", "#F4C430", "Gold");
        add(a, "purple", "#8B5CF6", "Purple");
        add(a, "blue", "#2481CC", "Blue");
        add(a, "red", "#EF5350", "Red");
        add(a, "black", "#212121", "Black");
        return a;
    }

    private static void add(JSONArray a, String id, String hex, String name) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("hex", hex);
        o.put("name", name);
        a.put(o);
    }

    /** Как на сервере: владение цветом из рамки, ника или legacy users/.../ownedAvatarRingColors. */
    public static Set<String> collectOwnedColorIds(
            DataSnapshot nicknameOwnership,
            DataSnapshot ringOwnership,
            DataSnapshot legacyRingOwnership) {
        Set<String> out = new HashSet<>();
        addTrueKeys(nicknameOwnership, out);
        addTrueKeys(ringOwnership, out);
        addTrueKeys(legacyRingOwnership, out);
        return out;
    }

    private static void addTrueKeys(DataSnapshot snap, Set<String> out) {
        if (snap == null || !snap.exists()) return;
        for (DataSnapshot c : snap.getChildren()) {
            Object v = c.getValue();
            if (Boolean.TRUE.equals(v)) {
                String k = c.getKey();
                if (k != null) out.add(k);
            }
        }
    }

    public static long readEmeraldBalance(DataSnapshot emeraldsSnap) {
        if (emeraldsSnap == null || !emeraldsSnap.exists()) return 0L;
        Object v = emeraldsSnap.getValue();
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof Map) {
            Object b = ((Map<?, ?>) v).get("balance");
            if (b instanceof Number) return ((Number) b).longValue();
        }
        return 0L;
    }

    public static JSONObject buildAvatarRingCatalogFirebase(DatabaseReference root, String uid) throws Exception {
        DataSnapshot pub = Tasks.await(root.child("publicProfile").child(uid).get());
        DataSnapshot em = Tasks.await(root.child("emeralds").child(uid).get());
        DataSnapshot ringOwn = Tasks.await(root.child("avatarRingOwnership").child(uid).get());
        DataSnapshot nickOwn = Tasks.await(root.child("nicknameColorOwnership").child(uid).get());
        DataSnapshot legacyRing = Tasks.await(root.child("users").child(uid).child("ownedAvatarRingColors").get());
        DataSnapshot userSnap = Tasks.await(root.child("users").child(uid).get());

        JSONObject out = new JSONObject();
        out.put("priceEmeralds", PRICE_EMERALDS);
        out.put("colors", colorCatalogJson());

        Set<String> owned = collectOwnedColorIds(nickOwn, ringOwn, legacyRing);
        JSONArray oa = new JSONArray();
        for (String id : owned) oa.put(id);
        out.put("ownedColorIds", oa);

        String activeId = "";
        String activeHex = "";
        if (pub.exists()) {
            String id = pub.child("avatarRingColorId").getValue(String.class);
            String hex = pub.child("avatarRingColorHex").getValue(String.class);
            if (id != null) activeId = id;
            if (hex != null) activeHex = hex;
        }
        if (activeId.isEmpty() && activeHex.isEmpty() && userSnap.exists()) {
            String lid = userSnap.child("avatarRingColorId").getValue(String.class);
            String lhex = userSnap.child("avatarRingColorHex").getValue(String.class);
            if (lid != null) activeId = lid;
            if (lhex != null) activeHex = lhex;
        }
        out.put("activeColorId", activeId);
        out.put("activeColorHex", activeHex);
        out.put("emeraldBalance", readEmeraldBalance(em));
        return out;
    }

    public static JSONObject buildNicknameColorCatalogFirebase(DatabaseReference root, String uid) throws Exception {
        DataSnapshot pub = Tasks.await(root.child("publicProfile").child(uid).get());
        DataSnapshot em = Tasks.await(root.child("emeralds").child(uid).get());
        DataSnapshot ringOwn = Tasks.await(root.child("avatarRingOwnership").child(uid).get());
        DataSnapshot nickOwn = Tasks.await(root.child("nicknameColorOwnership").child(uid).get());
        DataSnapshot legacyRing = Tasks.await(root.child("users").child(uid).child("ownedAvatarRingColors").get());

        JSONObject out = new JSONObject();
        out.put("priceEmeralds", PRICE_EMERALDS);
        out.put("colors", colorCatalogJson());

        Set<String> owned = collectOwnedColorIds(nickOwn, ringOwn, legacyRing);
        JSONArray oa = new JSONArray();
        for (String id : owned) oa.put(id);
        out.put("ownedColorIds", oa);

        String activeId = "";
        String activeHex = "";
        if (pub.exists()) {
            String id = pub.child("nicknameColorId").getValue(String.class);
            String hex = pub.child("nicknameColorHex").getValue(String.class);
            if (id != null) activeId = id;
            if (hex != null) activeHex = hex;
        }
        out.put("activeColorId", activeId);
        out.put("activeColorHex", activeHex);
        out.put("emeraldBalance", readEmeraldBalance(em));
        return out;
    }
}
