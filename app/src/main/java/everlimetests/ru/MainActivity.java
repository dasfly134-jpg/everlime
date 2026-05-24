package everlimetests.ru;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.os.Build;
import android.os.Bundle;
import android.app.PendingIntent;
import android.text.TextUtils;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.LinearLayout;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import android.os.Handler;
import android.os.Looper;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import java.util.HashSet;
import java.util.Set;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Iterator;

import org.json.JSONObject;

public class MainActivity extends BaseActivity {

    private DatabaseReference mDatabase;
    private String currentUserId;
    private RecyclerView recyclerChats;
    private TextView emptyChats;
    private ChatAdapter chatAdapter;
    private List<ChatItem> chatList = new ArrayList<>();
    private ValueEventListener chatsListener;
    private com.google.firebase.database.ChildEventListener chatsEventsListener;
    private java.util.Map<String, Long> lastNotifiedTimes = new java.util.HashMap<>();
    private java.util.Map<String, ValueEventListener> nicknameListeners = new java.util.HashMap<>();
    private boolean retriedAfterFirebaseDenied;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable unreadCountRunnable;
    private boolean fabMenuOpen;
    private View fabScrim;
    private LinearLayout fabMenuActions;
    private FloatingActionButton fabCompose;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Получаем текущего пользователя из SessionManager.
        currentUserId = SessionManager.getCurrentUserId(this);
        if (currentUserId == null || currentUserId.isEmpty()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        mDatabase = FirebaseDb.getInstance();

        setContentView(R.layout.activity_main);
        recyclerChats = findViewById(R.id.recycler_chats);
        emptyChats = findViewById(R.id.empty_chats);
        EditText searchInput = findViewById(R.id.search_input);
        ImageView avatarProfile = findViewById(R.id.avatar_profile);
        View avatarCard = findViewById(R.id.avatar_card);
        TextView appTitle = findViewById(R.id.app_title);

        // Apply gradient to EverLime text after layout
        appTitle.post(() -> applyGradientToText(appTitle));

        recyclerChats.setLayoutManager(new LinearLayoutManager(this));
        chatAdapter = new ChatAdapter(chatList, currentUserId, mDatabase.child("users"), new ChatAdapter.OnChatClick() {
            @Override
            public void onClick(MainActivity.ChatItem chat) {
                Intent i = new Intent(MainActivity.this, ChatActivity.class);
                i.putExtra("chatId", chat.chatId);
                i.putExtra("chatType", chat.chatType);
                if (ConversationHelper.isCommunity(chat.chatType)) {
                    i.putExtra("chatTitle", chat.displayTitle);
                    i.putExtra("otherUserId", "");
                    i.putExtra("otherUsername", chat.displayTitle);
                } else {
                    i.putExtra("otherUserId", chat.otherUserId);
                    i.putExtra("otherUsername", chat.otherUsername);
                }
                startActivity(i);
            }
            @Override
            public void onLongClick(MainActivity.ChatItem chat) {
                showChatOptionsMenu(chat);
            }
        });
        recyclerChats.setAdapter(chatAdapter);

        setupFabMenu();

        findViewById(R.id.btn_search).setOnClickListener(v -> performSearch(searchInput));

        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                performSearch(searchInput);
                return true;
            }
            return false;
        });

        avatarCard.setOnClickListener(v -> startActivity(new Intent(this, MyProfileActivity.class)));

        requestNotificationPermission();

        // Сначала вход в Firebase по custom token (правила RTDB: auth.uid == session uid), потом аватар и чаты.
        FirebaseAuthBridge.syncSessionUid(this, currentUserId, () -> {
            ImageView ap = findViewById(R.id.avatar_profile);
            if (ap != null) {
                AvatarHelper.loadAvatar(ap, mDatabase.child("users"), currentUserId);
            }
            FcmTokenRegistrar.registerCurrentToken(MainActivity.this);
            loadChats();
        });
    }

    private void requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1001);
            }
        }
    }

    private void setupFabMenu() {
        fabScrim = findViewById(R.id.fab_scrim);
        fabMenuActions = findViewById(R.id.fab_menu_actions);
        fabCompose = findViewById(R.id.fab_compose);
        View btnGroup = findViewById(R.id.btn_menu_create_group);
        View btnChannel = findViewById(R.id.btn_menu_create_channel);
        View btnJoin = findViewById(R.id.btn_menu_join_invite);

        fabCompose.setOnClickListener(v -> toggleFabMenu());
        fabScrim.setOnClickListener(v -> closeFabMenu(true));

        btnJoin.setOnClickListener(v -> {
            closeFabMenu(true);
            startActivity(new Intent(this, JoinByInviteActivity.class));
        });
        btnGroup.setOnClickListener(v -> {
            closeFabMenu(true);
            startActivity(new Intent(this, CreateCommunityActivity.class)
                    .putExtra(CreateCommunityActivity.EXTRA_KIND, CreateCommunityActivity.KIND_GROUP));
        });
        btnChannel.setOnClickListener(v -> {
            closeFabMenu(true);
            startActivity(new Intent(this, CreateCommunityActivity.class)
                    .putExtra(CreateCommunityActivity.EXTRA_KIND, CreateCommunityActivity.KIND_CHANNEL));
        });
    }

    private void toggleFabMenu() {
        if (fabMenuOpen) {
            closeFabMenu(true);
        } else {
            openFabMenu();
        }
    }

    private void openFabMenu() {
        fabMenuOpen = true;
        fabScrim.setVisibility(View.VISIBLE);
        fabMenuActions.setVisibility(View.VISIBLE);
        fabScrim.animate().alpha(1f).setDuration(200).start();
        fabCompose.animate().rotation(45f).setDuration(220).start();

        View btnChannel = findViewById(R.id.btn_menu_create_channel);
        View btnGroup = findViewById(R.id.btn_menu_create_group);
        View btnJoin = findViewById(R.id.btn_menu_join_invite);
        btnChannel.setAlpha(0f);
        btnChannel.setTranslationY(24f);
        btnGroup.setAlpha(0f);
        btnGroup.setTranslationY(24f);
        btnJoin.setAlpha(0f);
        btnJoin.setTranslationY(24f);
        btnChannel.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(new DecelerateInterpolator()).setStartDelay(40).start();
        btnGroup.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(new DecelerateInterpolator()).setStartDelay(80).start();
        btnJoin.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(new DecelerateInterpolator()).setStartDelay(120).start();
    }

    private void closeFabMenu(boolean animate) {
        fabMenuOpen = false;
        if (animate) {
            fabScrim.animate().alpha(0f).setDuration(160).withEndAction(() -> fabScrim.setVisibility(View.GONE)).start();
            fabCompose.animate().rotation(0f).setDuration(180).start();
            fabMenuActions.animate().alpha(0f).setDuration(120).withEndAction(() -> {
                fabMenuActions.setVisibility(View.GONE);
                fabMenuActions.setAlpha(1f);
            }).start();
        } else {
            fabScrim.setVisibility(View.GONE);
            fabScrim.setAlpha(0f);
            fabMenuActions.setVisibility(View.GONE);
            fabCompose.setRotation(0f);
        }
    }

    @Override
    public void onBackPressed() {
        if (fabMenuOpen) {
            closeFabMenu(true);
            return;
        }
        super.onBackPressed();
    }

    private void performSearch(EditText searchInput) {
        String q = searchInput.getText().toString().trim();
        if (q.isEmpty()) {
            Toast.makeText(this, getString(R.string.search_hint), Toast.LENGTH_SHORT).show();
            return;
        }
        Intent i = new Intent(this, SearchUsersActivity.class);
        i.putExtra("query", q);
        startActivity(i);
    }

    private void applyGradientToText(TextView textView) {
        Shader textShader = new LinearGradient(0, 0, 0, textView.getTextSize(),
                getResources().getColor(R.color.lime_accent),
                getResources().getColor(R.color.lime_button),
                Shader.TileMode.CLAMP);
        textView.getPaint().setShader(textShader);
    }

    @Override
    protected void onResume() {
        super.onResume();
        retriedAfterFirebaseDenied = false;
        FirebaseAuthBridge.syncSessionUid(this, currentUserId, () -> {
            ImageView avatarProfile = findViewById(R.id.avatar_profile);
            if (avatarProfile != null) {
                AvatarHelper.loadAvatar(avatarProfile, mDatabase.child("users"), currentUserId);
            }
            FcmTokenRegistrar.registerCurrentToken(MainActivity.this);
            loadChats();
        });
    }

    private void loadChats() {
        // В РФ прямой Firebase без VPN недоступен — список чатов только через прокси.
        if (ProxyApi.shouldUseProxy()) {
            FirebaseAuthBridge.syncSessionUid(this, currentUserId, this::loadChatsViaProxy);
            return;
        }
        if (FirebaseAuth.getInstance().getCurrentUser() != null) {
            loadChatsViaFirebase();
            return;
        }
        FirebaseAuthBridge.syncSessionUid(this, currentUserId, () -> {
            if (FirebaseAuth.getInstance().getCurrentUser() != null) {
                loadChatsViaFirebase();
            } else {
                loadChatsViaProxy();
            }
        });
    }

    private void loadChatsViaProxy() {
        if (!ProxyApi.isProxyConfigured()) {
            loadChatsViaFirebase();
            return;
        }
        new Thread(() -> {
            try {
                JSONObject rootRaw = DbProxy.getUserChats(currentUserId);
                // null от прокси = в БД нет узла userChats/uid (нет чатов), не ходим в прямой Firebase
                // (из РФ он часто недоступен → onCancelled и тост «Не удалось загрузить чаты»).
                final JSONObject root = rootRaw == null ? new JSONObject() : rootRaw;
                List<ChatItem> tempList = new ArrayList<>();
                Iterator<String> it = root.keys();
                while (it.hasNext()) {
                    String chatId = it.next();
                    JSONObject obj = root.optJSONObject(chatId);
                    if (obj == null) continue;
                    String lastMsg = obj.optString("lastMessage", "");
                    long time = obj.optLong("lastTime", 0L);
                    String otherUserId = obj.optString("otherUserId", null);
                    String chatType = obj.optString("chatType", ConversationHelper.TYPE_DM);
                    String title = obj.optString("title", "");
                    String avatarUrl = obj.optString("avatarUrl", "");
                    boolean pinned = obj.optBoolean("pinned", false);
                    if (chatId != null && (otherUserId != null || ConversationHelper.isCommunity(chatType))) {
                        ChatItem item = new ChatItem(chatId, otherUserId, title, lastMsg, time, pinned, chatType, title);
                        item.communityAvatarUrl = avatarUrl;
                        tempList.add(item);
                    }
                }

                java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(
                        Math.min(8, Math.max(2, tempList.size())));
                java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(tempList.size());
                for (ChatItem item : tempList) {
                    if (ConversationHelper.isCommunity(item.chatType)) {
                        item.otherUsername = item.displayTitle;
                        if (item.communityAvatarUrl == null || item.communityAvatarUrl.isEmpty()) {
                            pool.execute(() -> {
                                try {
                                    org.json.JSONObject c = DbProxy.getChat(item.chatId);
                                    if (c != null) item.communityAvatarUrl = c.optString("avatarUrl", "");
                                } catch (Exception ignored) {
                                } finally {
                                    latch.countDown();
                                }
                            });
                        } else {
                            latch.countDown();
                        }
                        continue;
                    }
                    if (item.otherUserId == null) {
                        latch.countDown();
                        continue;
                    }
                    pool.execute(() -> {
                        try {
                            JSONObject user = DbProxy.getUser(item.otherUserId);
                            if (user != null) {
                                String nickname = user.optString("nickname", null);
                                String username = user.optString("username", null);
                                item.otherUsername = UsernameUtils.getDisplayName(nickname, username, item.otherUserId);
                                item.otherUserDeleted = user.optBoolean("deleted", false);
                                String nickHex = user.optString("nicknameColorHex", "");
                                if (!nickHex.isEmpty()) item.otherNicknameColorHex = nickHex;
                            }
                        } catch (Exception ignored) {
                        } finally {
                            latch.countDown();
                        }
                    });
                }
                try {
                    latch.await();
                } catch (InterruptedException ignored) {
                }
                pool.shutdown();

                Collections.sort(tempList, (a, b) -> {
                    if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
                    return Long.compare(b.lastTime, a.lastTime);
                });

                final List<ChatItem> result = tempList;
                runOnUiThread(() -> {
                    // Пустой список — норма (нет чатов); не уходим в прямой Firebase (без VPN он часто мёртв).
                    chatList.clear();
                    chatList.addAll(result);
                    chatAdapter.notifyDataSetChanged();
                    emptyChats.setVisibility(chatList.isEmpty() ? View.VISIBLE : View.GONE);

                    // Анимация появления элементов списка
                    if (!chatList.isEmpty()) {
                        AnimationUtils.animateRecyclerViewItems(recyclerChats, 250, 40);
                    }

                    refreshDeletedStatusForChatList();
                    setupNicknameListenersForChatList();
                    updateUnreadCounts();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (ProxyApi.shouldUseProxy()) {
                        Toast.makeText(MainActivity.this, R.string.error_loading_chats, Toast.LENGTH_SHORT).show();
                    } else {
                        loadChatsViaFirebase();
                    }
                });
            }
        }).start();
    }

    /** Загрузка списка чатов напрямую через Firebase (работает в регионах без блокировок). */
    private void loadChatsViaFirebase() {
        if (chatsListener != null) {
            mDatabase.child("userChats").child(currentUserId).removeEventListener(chatsListener);
        }
        chatsListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                chatList.clear();
                List<ChatItem> tempList = new ArrayList<>();
                for (DataSnapshot ds : snapshot.getChildren()) {
                    String chatId = ds.getKey();
                    String lastMsg = ds.child("lastMessage").getValue(String.class);
                    long time = ds.child("lastTime").getValue(Long.class) != null ? ds.child("lastTime").getValue(Long.class) : 0;
                    String otherUserId = ds.child("otherUserId").getValue(String.class);
                    String chatType = ds.child("chatType").getValue(String.class);
                    if (chatType == null) chatType = ConversationHelper.TYPE_DM;
                    String title = ds.child("title").getValue(String.class);
                    if (title == null) title = "";
                    boolean pinned = Boolean.TRUE.equals(ds.child("pinned").getValue(Boolean.class));
                    if (chatId != null && (otherUserId != null || ConversationHelper.isCommunity(chatType))) {
                        tempList.add(new ChatItem(chatId, otherUserId, title, lastMsg != null ? lastMsg : "", time, pinned, chatType, title));
                    }
                }
                if (tempList.isEmpty()) {
                    chatAdapter.notifyDataSetChanged();
                    emptyChats.setVisibility(View.VISIBLE);
                    return;
                }
                final int[] loadedCount = {0};
                final int totalCount = tempList.size();
                for (ChatItem item : tempList) {
                    if (ConversationHelper.isCommunity(item.chatType)) {
                        item.otherUsername = item.displayTitle;
                        loadedCount[0]++;
                        if (loadedCount[0] >= totalCount) {
                            chatList.clear();
                            chatList.addAll(tempList);
                            Collections.sort(chatList, (a, b) -> {
                                if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
                                return Long.compare(b.lastTime, a.lastTime);
                            });
                            chatAdapter.notifyDataSetChanged();
                            emptyChats.setVisibility(chatList.isEmpty() ? View.VISIBLE : View.GONE);
                            refreshDeletedStatusForChatList();
                            setupNicknameListenersForChatList();
                            updateUnreadCounts();
                        }
                        continue;
                    }
                    final String uid = item.otherUserId;
                    if (uid == null) {
                        loadedCount[0]++;
                        continue;
                    }
                    mDatabase.child("users").child(uid).child("nickname")
                            .addListenerForSingleValueEvent(new ValueEventListener() {
                                private void finishPeerLoad() {
                                    synchronized (MainActivity.this) {
                                        loadedCount[0]++;
                                        if (loadedCount[0] < totalCount) {
                                            return;
                                        }
                                    }
                                    chatList.clear();
                                    chatList.addAll(tempList);
                                    Collections.sort(chatList, (a, b) -> {
                                        if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
                                        return Long.compare(b.lastTime, a.lastTime);
                                    });
                                    chatAdapter.notifyDataSetChanged();
                                    emptyChats.setVisibility(chatList.isEmpty() ? View.VISIBLE : View.GONE);
                                    refreshDeletedStatusForChatList();
                                    setupNicknameListenersForChatList();
                                    updateUnreadCounts();
                                }

                                @Override
                                public void onDataChange(DataSnapshot nicknameSnapshot) {
                                    String nickname = nicknameSnapshot.getValue(String.class);
                                    for (ChatItem ci : tempList) {
                                        if (ci.otherUserId.equals(uid)) {
                                            ci.otherUsername = nickname != null ? nickname : uid;
                                            break;
                                        }
                                    }
                                    mDatabase.child("publicProfile").child(uid).child("nicknameColorHex")
                                            .addListenerForSingleValueEvent(new ValueEventListener() {
                                                @Override
                                                public void onDataChange(DataSnapshot hexSnap) {
                                                    String hex = hexSnap.getValue(String.class);
                                                    if (hex != null && !hex.isEmpty()) {
                                                        for (ChatItem ci : tempList) {
                                                            if (ci.otherUserId.equals(uid)) {
                                                                ci.otherNicknameColorHex = hex;
                                                                break;
                                                            }
                                                        }
                                                    }
                                                    finishPeerLoad();
                                                }

                                                @Override
                                                public void onCancelled(DatabaseError error) {
                                                    finishPeerLoad();
                                                }
                                            });
                                }

                                @Override
                                public void onCancelled(DatabaseError error) {
                                    finishPeerLoad();
                                }
                            });
                }
            }
            @Override
            public void onCancelled(DatabaseError error) {
                if (!retriedAfterFirebaseDenied
                        && error != null
                        && error.getCode() == DatabaseError.PERMISSION_DENIED
                        && ProxyApi.isProxyConfigured()) {
                    retriedAfterFirebaseDenied = true;
                    if (ProxyApi.shouldUseProxy()) {
                        loadChatsViaProxy();
                    } else {
                        ProxyApi.invalidateHealth();
                        FirebaseAuthBridge.syncSessionUid(MainActivity.this, currentUserId, MainActivity.this::loadChatsViaFirebase);
                    }
                    return;
                }
                Toast.makeText(MainActivity.this, R.string.error_loading_chats, Toast.LENGTH_SHORT).show();
            }
        };
        mDatabase.child("userChats").child(currentUserId).addValueEventListener(chatsListener);
        setupChatEventsListener();
    }

    private void refreshDeletedStatusForChatList() {
        if (ProxyApi.shouldUseProxy()) {
            return;
        }
        Set<String> checked = new HashSet<>();
        for (int i = 0; i < chatList.size(); i++) {
            MainActivity.ChatItem item = chatList.get(i);
            if (item.otherUserDeleted || checked.contains(item.otherUserId)) continue;
            checked.add(item.otherUserId);
            final String uid = item.otherUserId;
            mDatabase.child("users").child(uid).child("deleted").addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(DataSnapshot snapshot) {
                    if (!Boolean.TRUE.equals(snapshot.getValue(Boolean.class))) return;
                    for (int j = 0; j < chatList.size(); j++) {
                        if (chatList.get(j).otherUserId.equals(uid)) {
                            chatList.get(j).otherUserDeleted = true;
                            chatAdapter.notifyItemChanged(j);
                        }
                    }
                }
                @Override
                public void onCancelled(DatabaseError error) {}
            });
        }
    }

    /**
     * Следим за изменениями nickname / username у собеседников,
     * чтобы список чатов автоматически обновлял отображаемое имя.
     */
    private void setupNicknameListenersForChatList() {
        if (ProxyApi.shouldUseProxy()) {
            return;
        }
        // Список актуальных userId
        Set<String> currentUserIds = new HashSet<>();
        for (ChatItem item : chatList) {
            currentUserIds.add(item.otherUserId);
        }

        // Удаляем слушатели для тех, кто больше не в списке
        java.util.Iterator<java.util.Map.Entry<String, ValueEventListener>> it = nicknameListeners.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<String, ValueEventListener> e = it.next();
            if (!currentUserIds.contains(e.getKey())) {
                mDatabase.child("users").child(e.getKey()).child("nickname").removeEventListener(e.getValue());
                it.remove();
            }
        }

        // Добавляем слушатели для новых собеседников
        for (ChatItem item : chatList) {
            final String uid = item.otherUserId;
            if (nicknameListeners.containsKey(uid)) continue;

            ValueEventListener l = new ValueEventListener() {
                @Override
                public void onDataChange(DataSnapshot snapshot) {
                    // Слушаем только изменения nickname
                    String nickname = snapshot.getValue(String.class);
                    if (nickname == null) return;

                    // Обновляем отображаемое имя в списке чатов
                    for (int i = 0; i < chatList.size(); i++) {
                        if (chatList.get(i).otherUserId.equals(uid)) {
                            chatList.get(i).otherUsername = nickname;
                            chatAdapter.notifyItemChanged(i);
                            break;
                        }
                    }
                }

                @Override
                public void onCancelled(DatabaseError error) { }
            };

            nicknameListeners.put(uid, l);
            // Слушаем только поле nickname, чтобы избежать двойного срабатывания
            mDatabase.child("users").child(uid).child("nickname").addValueEventListener(l);
        }
    }

    private void updateUnreadCounts() {
        if (ProxyApi.shouldUseProxy() || chatList.isEmpty()) {
            return;
        }
        if (unreadCountRunnable != null) {
            mainHandler.removeCallbacks(unreadCountRunnable);
        }
        unreadCountRunnable = this::updateUnreadCountsNow;
        mainHandler.postDelayed(unreadCountRunnable, 400);
    }

    private void updateUnreadCountsNow() {
        if (chatList.isEmpty()) return;
        for (int i = 0; i < chatList.size(); i++) {
            final int index = i;
            ChatItem item = chatList.get(i);
            String chatId = item.chatId;
            if (chatId == null) continue;

            mDatabase.child("userChats").child(currentUserId).child(chatId)
                    .addListenerForSingleValueEvent(new ValueEventListener() {
                        @Override
                        public void onDataChange(DataSnapshot snapshot) {
                            Long lastReadTime = snapshot.child("lastReadTime").getValue(Long.class);
                            if (lastReadTime == null) lastReadTime = 0L;

                            mDatabase.child("messages").child(chatId)
                                    .orderByChild("timestamp").startAt(lastReadTime + 1)
                                    .limitToLast(40)
                                    .addListenerForSingleValueEvent(new ValueEventListener() {
                                        @Override
                                        public void onDataChange(DataSnapshot messagesSnap) {
                                            int count = 0;
                                            for (DataSnapshot ds : messagesSnap.getChildren()) {
                                                String senderId = ds.child("senderId").getValue(String.class);
                                                if (senderId != null && !senderId.equals(currentUserId)) {
                                                    count++;
                                                }
                                            }
                                            if (index < chatList.size()) {
                                                chatList.get(index).unreadCount = count;
                                                chatAdapter.notifyItemChanged(index);
                                            }
                                        }

                                        @Override
                                        public void onCancelled(DatabaseError error) {}
                                    });
                        }

                        @Override
                        public void onCancelled(DatabaseError error) {}
                    });
        }
    }

    public static class ChatItem {
        String chatId, otherUserId, otherUsername, lastMessage;
        String chatType;
        String displayTitle;
        String communityAvatarUrl;
        /** Цвет ника собеседника из {@code publicProfile} (hex), только если загружено. */
        String otherNicknameColorHex;
        long lastTime;
        boolean otherUserDeleted;
        boolean pinned;
        int unreadCount;

        ChatItem(String chatId, String otherUserId, String otherUsername, String lastMessage, long lastTime) {
            this(chatId, otherUserId, otherUsername, lastMessage, lastTime, false, ConversationHelper.TYPE_DM, otherUsername);
        }

        ChatItem(String chatId, String otherUserId, String otherUsername, String lastMessage, long lastTime, boolean pinned) {
            this(chatId, otherUserId, otherUsername, lastMessage, lastTime, pinned, ConversationHelper.TYPE_DM, otherUsername);
        }

        ChatItem(String chatId, String otherUserId, String titlePlaceholder, String lastMessage, long lastTime,
                 boolean pinned, String chatType, String displayTitle) {
            this.chatId = chatId;
            this.otherUserId = otherUserId;
            this.otherUsername = ConversationHelper.isCommunity(chatType) ? displayTitle : titlePlaceholder;
            this.lastMessage = lastMessage;
            this.lastTime = lastTime;
            this.pinned = pinned;
            this.chatType = chatType != null ? chatType : ConversationHelper.TYPE_DM;
            this.displayTitle = displayTitle != null ? displayTitle : "";
            this.unreadCount = 0;
            this.otherNicknameColorHex = null;
        }
    }

    public void showChatOptionsMenu(MainActivity.ChatItem chat) {
        android.view.View dialogView = getLayoutInflater().inflate(R.layout.dialog_chat_options, null);
        android.widget.Button optionPin = dialogView.findViewById(R.id.option_pin);
        android.widget.Button optionClear = dialogView.findViewById(R.id.option_clear);
        android.widget.Button optionDelete = dialogView.findViewById(R.id.option_delete);
        android.widget.Button optionProfile = dialogView.findViewById(R.id.option_profile);

        optionPin.setText(chat.pinned ? R.string.unpin_chat : R.string.pin_chat);

        androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setView(dialogView)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        optionPin.setOnClickListener(v -> {
            dialog.dismiss();
            boolean newPinned = !chat.pinned;
            if (ProxyApi.shouldUseProxy()) {
                new Thread(() -> {
                    try {
                        JSONObject u = new JSONObject();
                        u.put("pinned", newPinned);
                        DbProxy.updateJson("userChats/" + currentUserId + "/" + chat.chatId, u);
                        runOnUiThread(() -> {
                            chat.pinned = newPinned;
                            Collections.sort(chatList, (a, b) -> {
                                if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
                                return Long.compare(b.lastTime, a.lastTime);
                            });
                            chatAdapter.notifyDataSetChanged();
                        });
                    } catch (Exception ex) {
                        runOnUiThread(() -> Toast.makeText(MainActivity.this, R.string.error_proxy_server, Toast.LENGTH_SHORT).show());
                    }
                }).start();
                return;
            }
            mDatabase.child("userChats").child(currentUserId).child(chat.chatId).child("pinned").setValue(newPinned);
            chat.pinned = newPinned;
            Collections.sort(chatList, (a, b) -> {
                if (a.pinned != b.pinned) return a.pinned ? -1 : 1;
                return Long.compare(b.lastTime, a.lastTime);
            });
            chatAdapter.notifyDataSetChanged();
        });
        optionClear.setOnClickListener(v -> {
            dialog.dismiss();
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setMessage(R.string.clear_chat_confirm)
                    .setPositiveButton(R.string.clear_chat, (d, w) -> {
                        if (ProxyApi.shouldUseProxy()) {
                            new Thread(() -> {
                                try {
                                    DbProxy.deletePath("messages/" + chat.chatId);
                                    JSONObject z = new JSONObject();
                                    z.put("lastMessage", "");
                                    z.put("lastTime", 0);
                                    DbProxy.updateJson("userChats/" + currentUserId + "/" + chat.chatId, z);
                                    DbProxy.updateJson("userChats/" + chat.otherUserId + "/" + chat.chatId, z);
                                    runOnUiThread(() -> {
                                        chat.lastMessage = "";
                                        chat.lastTime = 0;
                                        chatAdapter.notifyDataSetChanged();
                                        Toast.makeText(MainActivity.this, R.string.message_deleted, Toast.LENGTH_SHORT).show();
                                    });
                                } catch (Exception ex) {
                                    runOnUiThread(() -> Toast.makeText(MainActivity.this, R.string.error_proxy_server, Toast.LENGTH_SHORT).show());
                                }
                            }).start();
                            return;
                        }
                        mDatabase.child("messages").child(chat.chatId).removeValue();
                        mDatabase.child("userChats").child(currentUserId).child(chat.chatId).child("lastMessage").setValue("");
                        mDatabase.child("userChats").child(currentUserId).child(chat.chatId).child("lastTime").setValue(0);
                        mDatabase.child("userChats").child(chat.otherUserId).child(chat.chatId).child("lastMessage").setValue("");
                        mDatabase.child("userChats").child(chat.otherUserId).child(chat.chatId).child("lastTime").setValue(0);
                        chat.lastMessage = "";
                        chat.lastTime = 0;
                        chatAdapter.notifyDataSetChanged();
                        Toast.makeText(this, R.string.message_deleted, Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        optionDelete.setOnClickListener(v -> {
            dialog.dismiss();
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setMessage(R.string.delete_chat_confirm)
                    .setPositiveButton(R.string.delete_chat, (d, w) -> {
                        if (ProxyApi.shouldUseProxy()) {
                            new Thread(() -> {
                                try {
                                    DbProxy.deletePath("userChats/" + currentUserId + "/" + chat.chatId);
                                    DbProxy.deletePath("userChats/" + chat.otherUserId + "/" + chat.chatId);
                                    runOnUiThread(() -> {
                                        chatList.remove(chat);
                                        chatAdapter.notifyDataSetChanged();
                                        emptyChats.setVisibility(chatList.isEmpty() ? View.VISIBLE : View.GONE);
                                        Toast.makeText(MainActivity.this, R.string.message_deleted, Toast.LENGTH_SHORT).show();
                                    });
                                } catch (Exception ex) {
                                    runOnUiThread(() -> Toast.makeText(MainActivity.this, R.string.error_proxy_server, Toast.LENGTH_SHORT).show());
                                }
                            }).start();
                            return;
                        }
                        mDatabase.child("userChats").child(currentUserId).child(chat.chatId).removeValue();
                        mDatabase.child("userChats").child(chat.otherUserId).child(chat.chatId).removeValue();
                        chatList.remove(chat);
                        chatAdapter.notifyDataSetChanged();
                        emptyChats.setVisibility(chatList.isEmpty() ? View.VISIBLE : View.GONE);
                        Toast.makeText(this, R.string.message_deleted, Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        optionProfile.setOnClickListener(v -> {
            dialog.dismiss();
            if (ConversationHelper.isCommunity(chat.chatType)) {
                startActivity(new Intent(this, GroupInfoActivity.class)
                        .putExtra(GroupInfoActivity.EXTRA_CHAT_ID, chat.chatId)
                        .putExtra(GroupInfoActivity.EXTRA_CHAT_TYPE, chat.chatType)
                        .putExtra(GroupInfoActivity.EXTRA_TITLE, chat.displayTitle));
            } else if (chat.otherUserId != null) {
                startActivity(new Intent(this, UserProfileActivity.class).putExtra("userId", chat.otherUserId));
            }
        });
        dialog.show();
    }
    
    @Override
    protected void onDestroy() {
        super.onDestroy();
        // Очищаем слушатели для предотвращения утечек памяти
        if (mDatabase != null && currentUserId != null) {
            if (chatsListener != null) {
                mDatabase.child("userChats").child(currentUserId).removeEventListener(chatsListener);
            }
            if (chatsEventsListener != null) {
                mDatabase.child("userChats").child(currentUserId).removeEventListener(chatsEventsListener);
            }
            if (nicknameListeners != null) {
                for (java.util.Map.Entry<String, ValueEventListener> e : nicknameListeners.entrySet()) {
                    mDatabase.child("users").child(e.getKey()).child("nickname").removeEventListener(e.getValue());
                }
                nicknameListeners.clear();
            }
        }
    }

    private void setupChatEventsListener() {
        if (chatsEventsListener != null) {
            mDatabase.child("userChats").child(currentUserId).removeEventListener(chatsEventsListener);
        }
        chatsEventsListener = new com.google.firebase.database.ChildEventListener() {
            @Override
            public void onChildAdded(com.google.firebase.database.DataSnapshot snapshot, String previousChildName) {
                handleChatUpdate(snapshot);
            }

            @Override
            public void onChildChanged(com.google.firebase.database.DataSnapshot snapshot, String previousChildName) {
                handleChatUpdate(snapshot);
            }

            @Override public void onChildRemoved(com.google.firebase.database.DataSnapshot snapshot) {}
            @Override public void onChildMoved(com.google.firebase.database.DataSnapshot snapshot, String previousChildName) {}
            @Override public void onCancelled(com.google.firebase.database.DatabaseError error) {}
        };
        mDatabase.child("userChats").child(currentUserId).addChildEventListener(chatsEventsListener);
    }

    private void handleChatUpdate(com.google.firebase.database.DataSnapshot snapshot) {
        String chatId = snapshot.getKey();
        if (chatId == null) return;

        String lastMessage = snapshot.child("lastMessage").getValue(String.class);
        Long lastTime = snapshot.child("lastTime").getValue(Long.class);
        String otherUserId = snapshot.child("otherUserId").getValue(String.class);
        String otherUsername = snapshot.child("otherUsername").getValue(String.class);

        if (lastMessage == null || lastMessage.isEmpty() || lastTime == null || otherUserId == null) {
            return;
        }

        Long prev = lastNotifiedTimes.get(chatId);
        if (prev != null && lastTime <= prev) {
            return;
        }
        lastNotifiedTimes.put(chatId, lastTime);

        // Проверяем, что последнее сообщение от собеседника
        mDatabase.child("messages").child(chatId)
                .orderByChild("timestamp").limitToLast(1)
                .addListenerForSingleValueEvent(new com.google.firebase.database.ValueEventListener() {
                    @Override
                    public void onDataChange(com.google.firebase.database.DataSnapshot ds) {
                        for (com.google.firebase.database.DataSnapshot msgSnap : ds.getChildren()) {
                            String senderId = msgSnap.child("senderId").getValue(String.class);
                            if (senderId == null || senderId.equals(currentUserId)) {
                                return;
                            }
                            showMessageNotification(chatId, otherUserId,
                                    otherUsername != null ? otherUsername : getString(R.string.app_name),
                                    lastMessage);
                        }
                    }

                    @Override
                    public void onCancelled(com.google.firebase.database.DatabaseError error) {}
                });
    }

    private void showMessageNotification(String chatId, String otherUserId, String title, String message) {
        Intent intent = new Intent(this, ChatActivity.class);
        intent.putExtra("chatId", chatId);
        intent.putExtra("otherUserId", otherUserId);
        intent.putExtra("otherUsername", title);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pendingIntent = PendingIntent.getActivity(this, chatId.hashCode(), intent, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, App.CHANNEL_MESSAGES_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(message)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT);

        NotificationManagerCompat nm = NotificationManagerCompat.from(this);
        nm.notify(chatId.hashCode(), builder.build());
    }
}
