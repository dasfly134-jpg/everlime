package everlimetests.ru;

import android.util.Base64;
import android.widget.ImageView;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import com.bumptech.glide.request.RequestOptions;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import com.google.android.material.card.MaterialCardView;

import org.json.JSONObject;

/**
 * Утилита для загрузки аватара пользователя.
 * Если настроен прокси, читаем данные через DbProxy/ProxyApi (HTTP),
 * иначе — напрямую через Firebase SDK.
 */
public class AvatarHelper {

    public static void loadAvatar(ImageView iv, DatabaseReference usersRef, String userId) {
        if (userId == null) return;

        // Если прокси настроен — пробуем загрузить аватар через него
        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    JSONObject user = DbProxy.getUser(userId);
                    if (user == null) {
                        loadAvatarViaFirebase(iv, usersRef, userId);
                        return;
                    }
                    String base64 = user.optString("avatarBase64", null);
                    if (base64 == null || base64.isEmpty()) {
                        iv.post(() -> applyRing(iv, user));
                        return;
                    }
                    byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                    iv.post(() -> {
                        Glide.with(iv.getContext())
                                .load(bytes)
                                .apply(RequestOptions.bitmapTransform(new CircleCrop()))
                                .into(iv);
                        applyRing(iv, user);
                    });
                } catch (Exception ignored) {
                    // Если через прокси не получилось, тихо падаем обратно на Firebase
                    loadAvatarViaFirebase(iv, usersRef, userId);
                }
            }).start();
        } else {
            // Прямой Firebase (как было раньше)
            loadAvatarViaFirebase(iv, usersRef, userId);
        }
    }

    private static void loadAvatarViaFirebase(ImageView iv, DatabaseReference usersRef, String userId) {
        if (usersRef == null) return;
        usersRef.child(userId).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot ds) {
                final JSONObject user = userSnapshotToJson(ds);
                usersRef.getRoot().child("publicProfile").child(userId)
                        .addListenerForSingleValueEvent(new ValueEventListener() {
                            @Override
                            public void onDataChange(DataSnapshot pubSnap) {
                                JSONObject pub = publicProfileSnapshotToJson(pubSnap);
                                DbProxy.mergePublicProfileRing(user, pub);
                                String base64 = ds.child("avatarBase64").getValue(String.class);
                                if (base64 != null && !base64.isEmpty()) {
                                    try {
                                        byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                                        Glide.with(iv.getContext())
                                                .load(bytes)
                                                .apply(RequestOptions.bitmapTransform(new CircleCrop()))
                                                .into(iv);
                                    } catch (Exception ignored) {
                                    }
                                }
                                applyRing(iv, user);
                            }

                            @Override
                            public void onCancelled(DatabaseError e) {
                                String base64 = ds.child("avatarBase64").getValue(String.class);
                                if (base64 != null && !base64.isEmpty()) {
                                    try {
                                        byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
                                        Glide.with(iv.getContext())
                                                .load(bytes)
                                                .apply(RequestOptions.bitmapTransform(new CircleCrop()))
                                                .into(iv);
                                    } catch (Exception ignored) {
                                    }
                                }
                                applyRing(iv, user);
                            }
                        });
            }

            @Override
            public void onCancelled(DatabaseError e) {
            }
        });
    }

    private static JSONObject publicProfileSnapshotToJson(DataSnapshot pub) {
        JSONObject o = new JSONObject();
        if (pub == null || !pub.exists()) return o;
        try {
            String hex = pub.child("avatarRingColorHex").getValue(String.class);
            String id = pub.child("avatarRingColorId").getValue(String.class);
            if (hex != null && !hex.isEmpty()) o.put("avatarRingColorHex", hex);
            if (id != null && !id.isEmpty()) o.put("avatarRingColorId", id);
        } catch (Exception ignored) {
        }
        return o;
    }

    private static JSONObject userSnapshotToJson(DataSnapshot ds) {
        JSONObject o = new JSONObject();
        if (ds == null || !ds.exists()) return o;
        try {
            String hex = ds.child("avatarRingColorHex").getValue(String.class);
            String id = ds.child("avatarRingColorId").getValue(String.class);
            if (hex != null && !hex.isEmpty()) o.put("avatarRingColorHex", hex);
            if (id != null && !id.isEmpty()) o.put("avatarRingColorId", id);
        } catch (Exception ignored) {
        }
        return o;
    }

    private static void applyRing(ImageView iv, JSONObject user) {
        if (iv == null) return;
        MaterialCardView card = AvatarRingUi.findRingCard(iv);
        if (card == null) return;
        AvatarRingUi.applyToCard(card, user);
    }
}
