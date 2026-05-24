package everlimetests.ru;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.ValueEventListener;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Создание групп и каналов, обновление превью в списке чатов у участников.
 */
public final class ConversationHelper {

    public static final String TYPE_DM = "dm";
    public static final String TYPE_GROUP = "group";
    public static final String TYPE_CHANNEL = "channel";

    private ConversationHelper() {}

    public static String newGroupChatId() {
        String key = FirebaseDb.getInstance().child("chats").push().getKey();
        return key != null ? "g_" + key : "g_" + System.currentTimeMillis();
    }

    public static String newChannelChatId() {
        String key = FirebaseDb.getInstance().child("chats").push().getKey();
        return key != null ? "c_" + key : "c_" + System.currentTimeMillis();
    }

    public static boolean isCommunity(String chatType) {
        return TYPE_GROUP.equals(chatType) || TYPE_CHANNEL.equals(chatType);
    }

    public interface JoinCallback {
        void onSuccess(String chatId, String chatType, String title);
        void onError(String reason);
    }

    public static String generateInviteCode() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 10).toUpperCase(Locale.ROOT);
    }

    private static void attachInviteToUpdates(Map<String, Object> updates, String chatId, String chatType, String code) {
        updates.put("chats/" + chatId + "/inviteCode", code);
        Map<String, Object> link = new HashMap<>();
        link.put("chatId", chatId);
        link.put("chatType", chatType);
        updates.put("inviteLinks/" + code, link);
    }

    /** Создать или вернуть invite-код для группы/канала. */
    public static void ensureInviteCode(String chatId, String chatType, Runnable onReady) {
        FirebaseDb.getInstance().child("chats").child(chatId).child("inviteCode")
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        String existing = snapshot.getValue(String.class);
                        if (existing != null && !existing.isEmpty()) {
                            if (onReady != null) onReady.run();
                            return;
                        }
                        String code = generateInviteCode();
                        Map<String, Object> updates = new HashMap<>();
                        attachInviteToUpdates(updates, chatId, chatType, code);
                        FirebaseDb.getInstance().updateChildren(updates)
                                .addOnSuccessListener(unused -> {
                                    if (onReady != null) onReady.run();
                                });
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        if (onReady != null) onReady.run();
                    }
                });
    }

    public static void joinByInviteCode(String code, String userId, JoinCallback callback) {
        if (code == null || code.isEmpty() || userId == null) {
            if (callback != null) callback.onError("invalid");
            return;
        }
        String normalized = code.trim().toUpperCase(Locale.ROOT);
        FirebaseDb.getInstance().child("inviteLinks").child(normalized)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        if (!snapshot.exists()) {
                            if (callback != null) callback.onError("invite_not_found");
                            return;
                        }
                        String chatId = snapshot.child("chatId").getValue(String.class);
                        String chatType = snapshot.child("chatType").getValue(String.class);
                        if (chatId == null || chatType == null) {
                            if (callback != null) callback.onError("invite_not_found");
                            return;
                        }
                        FirebaseDb.getInstance().child("chats").child(chatId)
                                .addListenerForSingleValueEvent(new ValueEventListener() {
                                    @Override
                                    public void onDataChange(DataSnapshot chatSnap) {
                                        if (!chatSnap.exists()) {
                                            if (callback != null) callback.onError("invite_not_found");
                                            return;
                                        }
                                        String rawTitle = chatSnap.child("title").getValue(String.class);
                                        final String chatTitle = rawTitle != null ? rawTitle : "";

                                        boolean isChannel = TYPE_CHANNEL.equals(chatType);
                                        String memberPath = isChannel ? "subscribers" : "members";
                                        if (chatSnap.child(memberPath).child(userId).exists()) {
                                            if (callback != null) callback.onSuccess(chatId, chatType, chatTitle);
                                            return;
                                        }

                                        long now = System.currentTimeMillis();
                                        Map<String, Object> updates = new HashMap<>();
                                        updates.put("chats/" + chatId + "/" + memberPath + "/" + userId, true);
                                        if (isChannel) {
                                            // подписчики канала не получают права админа
                                        }
                                        Map<String, Object> entry = new HashMap<>();
                                        entry.put("chatType", chatType);
                                        entry.put("title", chatTitle);
                                        entry.put("lastMessage", "");
                                        entry.put("lastTime", now);
                                        String av = chatSnap.child("avatarUrl").getValue(String.class);
                                        entry.put("avatarUrl", av != null ? av : "");
                                        updates.put("userChats/" + userId + "/" + chatId, entry);

                                        FirebaseDb.getInstance().updateChildren(updates)
                                                .addOnSuccessListener(unused -> {
                                                    if (callback != null) {
                                                        callback.onSuccess(chatId, chatType, chatTitle);
                                                    }
                                                })
                                                .addOnFailureListener(e -> {
                                                    if (callback != null) callback.onError("join_failed");
                                                });
                                    }

                                    @Override
                                    public void onCancelled(DatabaseError error) {
                                        if (callback != null) callback.onError("join_failed");
                                    }
                                });
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        if (callback != null) callback.onError("join_failed");
                    }
                });
    }

    public static void createGroupFirebase(String chatId, String ownerId, String title,
                                           List<String> memberIds, Runnable onDone, Runnable onError) {
        long now = System.currentTimeMillis();
        Set<String> allMembers = new HashSet<>();
        allMembers.add(ownerId);
        if (memberIds != null) {
            for (String uid : memberIds) {
                if (uid != null && !uid.isEmpty()) allMembers.add(uid);
            }
        }

        Map<String, Object> members = new HashMap<>();
        for (String uid : allMembers) members.put(uid, true);

        Map<String, Object> chat = new HashMap<>();
        chat.put("type", TYPE_GROUP);
        chat.put("title", title);
        chat.put("ownerId", ownerId);
        chat.put("createdAt", now);
        chat.put("wallpaperColor", ChatWallpaperHelper.PRESET_HEX[0]);
        chat.put("avatarUrl", "");
        chat.put("members", members);

        String inviteCode = generateInviteCode();
        chat.put("inviteCode", inviteCode);

        Map<String, Object> updates = new HashMap<>();
        updates.put("chats/" + chatId, chat);
        attachInviteToUpdates(updates, chatId, TYPE_GROUP, inviteCode);
        for (String uid : allMembers) {
            putUserChat(updates, uid, chatId, TYPE_GROUP, title, now);
        }

        FirebaseDb.getInstance().updateChildren(updates)
                .addOnSuccessListener(unused -> { if (onDone != null) onDone.run(); })
                .addOnFailureListener(e -> { if (onError != null) onError.run(); });
    }

    public static void createChannelFirebase(String chatId, String ownerId, String title,
                                             String description, List<String> subscriberIds,
                                             Runnable onDone, Runnable onError) {
        long now = System.currentTimeMillis();
        Set<String> allSubs = new HashSet<>();
        allSubs.add(ownerId);
        if (subscriberIds != null) {
            for (String uid : subscriberIds) {
                if (uid != null && !uid.isEmpty()) allSubs.add(uid);
            }
        }

        Map<String, Object> subscribers = new HashMap<>();
        Map<String, Object> admins = new HashMap<>();
        for (String uid : allSubs) {
            subscribers.put(uid, true);
            if (uid.equals(ownerId)) admins.put(uid, true);
        }

        Map<String, Object> chat = new HashMap<>();
        chat.put("type", TYPE_CHANNEL);
        chat.put("title", title);
        chat.put("ownerId", ownerId);
        chat.put("createdAt", now);
        chat.put("wallpaperColor", ChatWallpaperHelper.PRESET_HEX[0]);
        chat.put("avatarUrl", "");
        chat.put("subscribers", subscribers);
        chat.put("admins", admins);
        if (description != null && !description.isEmpty()) {
            chat.put("description", description);
        }

        String inviteCode = generateInviteCode();
        chat.put("inviteCode", inviteCode);

        Map<String, Object> updates = new HashMap<>();
        updates.put("chats/" + chatId, chat);
        attachInviteToUpdates(updates, chatId, TYPE_CHANNEL, inviteCode);
        for (String uid : allSubs) {
            putUserChat(updates, uid, chatId, TYPE_CHANNEL, title, now);
        }

        FirebaseDb.getInstance().updateChildren(updates)
                .addOnSuccessListener(unused -> { if (onDone != null) onDone.run(); })
                .addOnFailureListener(e -> { if (onError != null) onError.run(); });
    }

    /** Обновить lastMessage / lastTime у всех участников группы или канала. */
    public static void broadcastUserChatField(String chatId, String chatType, String field, Object value) {
        if (chatId == null || field == null) return;
        new Thread(() -> {
            try {
                String type = chatType;
                if (type == null || type.isEmpty() || TYPE_DM.equals(type)) {
                    if (ProxyApi.shouldUseProxy()) {
                        JSONObject chat = DbProxy.getChat(chatId);
                        if (chat != null) type = chat.optString("type", TYPE_GROUP);
                    }
                }
                if (!isCommunity(type) && !chatId.startsWith("group_") && !chatId.startsWith("channel_")) {
                    return;
                }
                String memberPath = TYPE_CHANNEL.equals(type) ? "subscribers" : "members";
                Map<String, Object> updates = new HashMap<>();
                if (ProxyApi.shouldUseProxy()) {
                    JSONObject chat = DbProxy.getChat(chatId);
                    JSONObject members = chat != null ? chat.optJSONObject(memberPath) : null;
                    if (members != null) {
                        java.util.Iterator<String> it = members.keys();
                        while (it.hasNext()) {
                            String uid = it.next();
                            updates.put("userChats/" + uid + "/" + chatId + "/" + field, value);
                        }
                    }
                    if (!updates.isEmpty()) DbProxy.applyUpdates(updates);
                } else {
                    CountDownLatch latch = new CountDownLatch(1);
                    FirebaseDb.getInstance().child("chats").child(chatId).child(memberPath)
                            .addListenerForSingleValueEvent(new ValueEventListener() {
                                @Override
                                public void onDataChange(DataSnapshot snapshot) {
                                    Map<String, Object> u = new HashMap<>();
                                    for (DataSnapshot child : snapshot.getChildren()) {
                                        String uid = child.getKey();
                                        if (uid == null) continue;
                                        u.put("userChats/" + uid + "/" + chatId + "/" + field, value);
                                    }
                                    if (!u.isEmpty()) FirebaseDb.getInstance().updateChildren(u);
                                    latch.countDown();
                                }

                                @Override
                                public void onCancelled(DatabaseError error) {
                                    latch.countDown();
                                }
                            });
                    latch.await(20, java.util.concurrent.TimeUnit.SECONDS);
                }
            } catch (Exception ignored) {
            }
        }).start();
    }

    public static void broadcastLastMessage(String chatId, String chatType, String preview, long time) {
        if (chatId == null) return;
        String path = TYPE_CHANNEL.equals(chatType) ? "subscribers" : "members";
        if (!isCommunity(chatType)) return;

        FirebaseDb.getInstance().child("chats").child(chatId).child(path)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        Map<String, Object> updates = new HashMap<>();
                        for (DataSnapshot child : snapshot.getChildren()) {
                            String uid = child.getKey();
                            if (uid == null) continue;
                            updates.put("userChats/" + uid + "/" + chatId + "/lastMessage", preview);
                            updates.put("userChats/" + uid + "/" + chatId + "/lastTime", time);
                        }
                        if (!updates.isEmpty()) {
                            FirebaseDb.getInstance().updateChildren(updates);
                        }
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {}
                });
    }

    public static void createGroupProxy(String chatId, String ownerId, String title,
                                        List<String> memberIds, Runnable onDone, Runnable onError) {
        new Thread(() -> {
            try {
                long now = System.currentTimeMillis();
                Set<String> allMembers = new HashSet<>();
                allMembers.add(ownerId);
                if (memberIds != null) {
                    for (String uid : memberIds) {
                        if (uid != null && !uid.isEmpty()) allMembers.add(uid);
                    }
                }
                JSONObject chat = new JSONObject();
                chat.put("type", TYPE_GROUP);
                chat.put("title", title);
                chat.put("ownerId", ownerId);
                chat.put("createdAt", now);
                chat.put("wallpaperColor", ChatWallpaperHelper.PRESET_HEX[0]);
                chat.put("avatarUrl", "");
                JSONObject members = new JSONObject();
                for (String uid : allMembers) members.put(uid, true);
                chat.put("members", members);
                String inviteCode = generateInviteCode();
                chat.put("inviteCode", inviteCode);
                DbProxy.setJson("chats/" + chatId, chat);
                JSONObject link = new JSONObject();
                link.put("chatId", chatId);
                link.put("chatType", TYPE_GROUP);
                DbProxy.setJson("inviteLinks/" + inviteCode, link);
                for (String uid : allMembers) {
                    JSONObject entry = userChatJson(TYPE_GROUP, title, now);
                    DbProxy.setJson("userChats/" + uid + "/" + chatId, entry);
                }
                if (onDone != null) onDone.run();
            } catch (Exception e) {
                if (onError != null) onError.run();
            }
        }).start();
    }

    public static void createChannelProxy(String chatId, String ownerId, String title, String description,
                                          List<String> subscriberIds, Runnable onDone, Runnable onError) {
        new Thread(() -> {
            try {
                long now = System.currentTimeMillis();
                Set<String> allSubs = new HashSet<>();
                allSubs.add(ownerId);
                if (subscriberIds != null) {
                    for (String uid : subscriberIds) {
                        if (uid != null && !uid.isEmpty()) allSubs.add(uid);
                    }
                }
                JSONObject chat = new JSONObject();
                chat.put("type", TYPE_CHANNEL);
                chat.put("title", title);
                chat.put("ownerId", ownerId);
                chat.put("createdAt", now);
                chat.put("wallpaperColor", ChatWallpaperHelper.PRESET_HEX[0]);
                chat.put("avatarUrl", "");
                if (description != null && !description.isEmpty()) {
                    chat.put("description", description);
                }
                JSONObject subscribers = new JSONObject();
                JSONObject admins = new JSONObject();
                for (String uid : allSubs) {
                    subscribers.put(uid, true);
                    if (uid.equals(ownerId)) admins.put(uid, true);
                }
                chat.put("subscribers", subscribers);
                chat.put("admins", admins);
                String inviteCode = generateInviteCode();
                chat.put("inviteCode", inviteCode);
                DbProxy.setJson("chats/" + chatId, chat);
                JSONObject link = new JSONObject();
                link.put("chatId", chatId);
                link.put("chatType", TYPE_CHANNEL);
                DbProxy.setJson("inviteLinks/" + inviteCode, link);
                for (String uid : allSubs) {
                    DbProxy.setJson("userChats/" + uid + "/" + chatId, userChatJson(TYPE_CHANNEL, title, now));
                }
                if (onDone != null) onDone.run();
            } catch (Exception e) {
                if (onError != null) onError.run();
            }
        }).start();
    }

    private static void putUserChat(Map<String, Object> updates, String uid, String chatId,
                                    String chatType, String title, long now) {
        Map<String, Object> entry = new HashMap<>();
        entry.put("chatType", chatType);
        entry.put("title", title);
        entry.put("lastMessage", "");
        entry.put("lastTime", now);
        entry.put("avatarUrl", "");
        updates.put("userChats/" + uid + "/" + chatId, entry);
    }

    private static JSONObject userChatJson(String chatType, String title, long now) throws org.json.JSONException {
        JSONObject entry = new JSONObject();
        entry.put("chatType", chatType);
        entry.put("title", title);
        entry.put("lastMessage", "");
        entry.put("lastTime", now);
        entry.put("avatarUrl", "");
        return entry;
    }
}
