package everlimetests.ru;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.ValueEventListener;

import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class GroupInfoActivity extends BaseActivity {

    public static final String EXTRA_CHAT_ID = "chatId";
    public static final String EXTRA_CHAT_TYPE = "chatType";
    public static final String EXTRA_TITLE = "title";

    private String chatId;
    private String chatType;
    private String title;
    private String description;
    private String avatarUrl;
    private String wallpaperColor;
    private String ownerId;
    private String currentUserId;
    private boolean canManage;

    private final List<MemberItem> allMembers = new ArrayList<>();
    private final List<MemberItem> filteredMembers = new ArrayList<>();
    private MemberAdapter adapter;
    private TextView titleView;
    private TextView subtitleView;
    private TextView descriptionView;
    private TextView avatarLetter;
    private ImageView avatarPhoto;
    private View avatarWrap;
    private ActivityResultLauncher<String> pickAvatarLauncher;
    private View settingsBlock;
    private MaterialButton btnMute;
    private MaterialButton btnPermissions;
    private MaterialButton btnAdd;
    private boolean chatMuted;
    private boolean membersCanInvite = true;
    private String inviteCode;
    private View inviteBlock;
    private TextView inviteCodeText;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_group_info);

        chatId = getIntent().getStringExtra(EXTRA_CHAT_ID);
        chatType = getIntent().getStringExtra(EXTRA_CHAT_TYPE);
        title = getIntent().getStringExtra(EXTRA_TITLE);
        currentUserId = SessionManager.getCurrentUserId(this);
        if (chatId == null || currentUserId == null) {
            finish();
            return;
        }
        if (chatType == null) chatType = ConversationHelper.TYPE_GROUP;

        boolean isChannel = ConversationHelper.TYPE_CHANNEL.equals(chatType);
        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(isChannel ? R.string.channel_info : R.string.group_info);
        toolbar.setNavigationOnClickListener(v -> finish());

        avatarLetter = findViewById(R.id.community_avatar_letter);
        avatarPhoto = findViewById(R.id.community_avatar_photo);
        avatarWrap = findViewById(R.id.community_avatar_wrap);
        pickAvatarLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (uri != null) uploadCommunityAvatar(uri);
                });
        titleView = findViewById(R.id.community_title);
        subtitleView = findViewById(R.id.community_subtitle);
        descriptionView = findViewById(R.id.community_description);
        settingsBlock = findViewById(R.id.settings_block);

        bindHeader(title != null ? title : "");

        RecyclerView recycler = findViewById(R.id.recycler_members);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new MemberAdapter();
        recycler.setAdapter(adapter);

        EditText search = findViewById(R.id.members_search);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterMembers(s != null ? s.toString() : "");
            }
            @Override public void afterTextChanged(Editable s) {}
        });

        btnAdd = findViewById(R.id.btn_add_members);
        btnAdd.setText(isChannel ? R.string.pick_subscribers_title : R.string.add_members);
        btnAdd.setOnClickListener(v -> {
            Intent i = new Intent(this, PickMembersActivity.class);
            i.putExtra(PickMembersActivity.EXTRA_KIND, isChannel ? CreateCommunityActivity.KIND_CHANNEL : CreateCommunityActivity.KIND_GROUP);
            i.putExtra(PickMembersActivity.EXTRA_MODE, PickMembersActivity.MODE_ADD);
            i.putExtra(PickMembersActivity.EXTRA_CHAT_ID, chatId);
            i.putExtra(PickMembersActivity.EXTRA_NAME, titleView.getText().toString());
            startActivity(i);
        });

        findViewById(R.id.btn_leave).setOnClickListener(v -> leaveCommunity());
        findViewById(R.id.btn_change_avatar).setOnClickListener(v -> showAvatarOptions());
        if (avatarWrap != null) {
            avatarWrap.setOnClickListener(v -> {
                if (canManage) showAvatarOptions();
            });
        }
        findViewById(R.id.btn_edit_name).setOnClickListener(v -> showEditNameDialog());
        findViewById(R.id.btn_edit_wallpaper).setOnClickListener(v -> showWallpaperPicker());
        findViewById(R.id.btn_edit_description).setOnClickListener(v -> showEditDescriptionDialog());
        btnMute = findViewById(R.id.btn_mute);
        btnMute.setOnClickListener(v -> toggleMute());
        btnPermissions = findViewById(R.id.btn_permissions);
        btnPermissions.setOnClickListener(v -> showPermissionsDialog());

        inviteBlock = findViewById(R.id.invite_block);
        inviteCodeText = findViewById(R.id.invite_code_text);
        findViewById(R.id.btn_copy_invite).setOnClickListener(v -> copyInviteLink());
        findViewById(R.id.btn_regenerate_invite).setOnClickListener(v -> regenerateInviteLink());

        loadChatMeta();
        loadMuteState();
        loadMembers();
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadMembers();
    }

    private void updateInviteUi() {
        if (inviteBlock == null) return;
        if (inviteCode == null || inviteCode.isEmpty()) {
            ConversationHelper.ensureInviteCode(chatId, chatType, () ->
                    FirebaseDb.getInstance().child("chats").child(chatId).child("inviteCode")
                            .addListenerForSingleValueEvent(new ValueEventListener() {
                                @Override
                                public void onDataChange(DataSnapshot snapshot) {
                                    inviteCode = snapshot.getValue(String.class);
                                    runOnUiThread(() -> showInviteCode());
                                }

                                @Override
                                public void onCancelled(DatabaseError error) {}
                            }));
            return;
        }
        showInviteCode();
    }

    private void showInviteCode() {
        if (inviteCode == null || inviteCode.isEmpty()) {
            inviteBlock.setVisibility(View.GONE);
            return;
        }
        inviteBlock.setVisibility(View.VISIBLE);
        inviteCodeText.setText(inviteCode);
    }

    private void copyInviteLink() {
        if (inviteCode == null || inviteCode.isEmpty()) return;
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText("invite", inviteCode));
            Toast.makeText(this, R.string.invite_copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void regenerateInviteLink() {
        if (!canManage) {
            Toast.makeText(this, R.string.only_admin_can_edit, Toast.LENGTH_SHORT).show();
            return;
        }
        String old = inviteCode;
        String code = ConversationHelper.generateInviteCode();
        Map<String, Object> updates = new HashMap<>();
        updates.put("chats/" + chatId + "/inviteCode", code);
        Map<String, Object> link = new HashMap<>();
        link.put("chatId", chatId);
        link.put("chatType", chatType);
        updates.put("inviteLinks/" + code, link);
        if (old != null && !old.isEmpty()) {
            updates.put("inviteLinks/" + old, null);
        }
        CommunityDbHelper.applyUpdates(updates, () -> {
            inviteCode = code;
            showInviteCode();
            Toast.makeText(this, R.string.invite_regenerated, Toast.LENGTH_SHORT).show();
        }, () -> Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show());
    }

    private void bindHeader(String displayTitle) {
        titleView.setText(displayTitle);
        boolean isChannel = ConversationHelper.TYPE_CHANNEL.equals(chatType);
        CommunityAvatarHelper.bind(avatarPhoto, avatarLetter, avatarUrl, displayTitle, wallpaperColor, isChannel);
    }

    private void showAvatarOptions() {
        if (!canManage) {
            Toast.makeText(this, R.string.only_admin_can_edit, Toast.LENGTH_SHORT).show();
            return;
        }
        String[] items = (avatarUrl != null && !avatarUrl.isEmpty())
                ? new String[]{
                getString(R.string.change_community_avatar),
                getString(R.string.remove_community_avatar)
        }
                : new String[]{getString(R.string.change_community_avatar)};
        new AlertDialog.Builder(this)
                .setItems(items, (d, which) -> {
                    if (which == 0) {
                        pickAvatarLauncher.launch("image/*");
                    } else if (which == 1) {
                        removeCommunityAvatar();
                    }
                })
                .show();
    }

    private void uploadCommunityAvatar(Uri uri) {
        Toast.makeText(this, R.string.community_avatar_uploading, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                File file = CommunityAvatarHelper.copyUriToCache(this, uri);
                CommunityAvatarHelper.uploadAndSave(chatId, file,
                        () -> runOnUiThread(() -> {
                            Toast.makeText(this, R.string.community_avatar_saved, Toast.LENGTH_SHORT).show();
                            loadChatMeta();
                        }),
                        () -> runOnUiThread(() ->
                                Toast.makeText(this, R.string.community_avatar_failed, Toast.LENGTH_LONG).show()));
            } catch (Exception e) {
                runOnUiThread(() ->
                        Toast.makeText(this, R.string.community_avatar_failed, Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void removeCommunityAvatar() {
        CommunityAvatarHelper.removeAvatar(chatId,
                () -> runOnUiThread(() -> {
                    avatarUrl = "";
                    bindHeader(title != null ? title : "");
                    Toast.makeText(this, R.string.community_avatar_saved, Toast.LENGTH_SHORT).show();
                }),
                () -> runOnUiThread(() ->
                        Toast.makeText(this, R.string.community_avatar_failed, Toast.LENGTH_SHORT).show()));
    }

    private void applyChatMeta(JSONObject chat) {
        if (chat == null) return;
        String t = chat.optString("title", "");
        if (!t.isEmpty()) {
            title = t;
            bindHeader(t);
        }
        description = chat.optString("description", "");
        if (description != null && !description.isEmpty()) {
            descriptionView.setVisibility(View.VISIBLE);
            descriptionView.setText(description);
        } else {
            descriptionView.setVisibility(View.GONE);
        }
        avatarUrl = chat.optString("avatarUrl", "");
        if (avatarUrl == null || avatarUrl.equals("null")) avatarUrl = "";
        bindHeader(title != null && !title.isEmpty() ? title : (titleView.getText() != null ? titleView.getText().toString() : ""));
        wallpaperColor = chat.optString("wallpaperColor", "");
        inviteCode = chat.optString("inviteCode", "");
        updateInviteUi();
        ownerId = chat.optString("ownerId", "");
        String type = chat.optString("type", "");
        if (!type.isEmpty()) chatType = type;

        boolean isChannel = ConversationHelper.TYPE_CHANNEL.equals(chatType);
        JSONObject admins = chat.optJSONObject("admins");
        boolean isAdmin = admins != null && admins.optBoolean(currentUserId, false);
        canManage = currentUserId.equals(ownerId) || isAdmin;
        if (!isChannel && currentUserId.equals(ownerId)) canManage = true;

        settingsBlock.setVisibility(canManage ? View.VISIBLE : View.GONE);
        View btnChangeAvatar = findViewById(R.id.btn_change_avatar);
        if (btnChangeAvatar != null) {
            btnChangeAvatar.setVisibility(canManage ? View.VISIBLE : View.GONE);
        }
        JSONObject settings = chat.optJSONObject("settings");
        membersCanInvite = settings == null || settings.optBoolean("membersCanInvite", true);

        btnPermissions.setVisibility(canManage && !isChannel ? View.VISIBLE : View.GONE);
        boolean canAddMembers = canManage || (!isChannel && membersCanInvite);
        btnAdd.setVisibility(canAddMembers ? View.VISIBLE : View.GONE);

        JSONObject members = chat.optJSONObject(isChannel ? "subscribers" : "members");
        int count = members != null ? members.length() : 0;
        subtitleView.setText(isChannel
                ? getString(R.string.subscribers_count, count)
                : getString(R.string.members_count, count));
    }

    private void loadChatMeta() {
        CommunityDbHelper.loadChat(chatId, new CommunityDbHelper.ChatCallback() {
            @Override
            public void onResult(JSONObject chat) {
                applyChatMeta(chat);
            }

            @Override
            public void onError(Exception e) {
                FirebaseDb.getInstance().child("chats").child(chatId)
                        .addListenerForSingleValueEvent(new ValueEventListener() {
                            @Override
                            public void onDataChange(DataSnapshot snapshot) {
                                try {
                                    applyChatMeta(snapshotToJson(snapshot));
                                } catch (Exception ignored) {
                                }
                            }

                            @Override public void onCancelled(DatabaseError error) {}
                        });
            }
        });
    }

    private static JSONObject snapshotToJson(DataSnapshot snapshot) throws org.json.JSONException {
        JSONObject o = new JSONObject();
        if (!snapshot.exists()) return o;
        for (DataSnapshot child : snapshot.getChildren()) {
            String key = child.getKey();
            if (key == null) continue;
            if (child.hasChildren()) {
                o.put(key, snapshotToJson(child));
            } else {
                Object val = child.getValue();
                o.put(key, val != null ? val : JSONObject.NULL);
            }
        }
        return o;
    }

    private void loadMembers() {
        String path = ConversationHelper.TYPE_CHANNEL.equals(chatType) ? "subscribers" : "members";
        FirebaseDb.getInstance().child("chats").child(chatId).child(path)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot membersSnap) {
                        FirebaseDb.getInstance().child("chats").child(chatId)
                                .addListenerForSingleValueEvent(new ValueEventListener() {
                                    @Override
                                    public void onDataChange(DataSnapshot chatSnap) {
                                        List<String> uids = new ArrayList<>();
                                        for (DataSnapshot c : membersSnap.getChildren()) {
                                            if (c.getKey() != null) uids.add(c.getKey());
                                        }
                                        allMembers.clear();
                                        if (uids.isEmpty()) {
                                            filterMembers("");
                                            return;
                                        }
                                        final int total = uids.size();
                                        final int[] loaded = {0};
                                        for (String uid : uids) {
                                            final int role = roleForUid(uid, chatSnap);
                                            if (ProxyApi.shouldUseProxy()) {
                                                new Thread(() -> {
                                                    String nick = uid;
                                                    try {
                                                        org.json.JSONObject u = DbProxy.getUser(uid);
                                                        if (u != null) {
                                                            String n = u.optString("nickname", "");
                                                            if (!n.isEmpty()) nick = n;
                                                        }
                                                    } catch (Exception ignored) {
                                                    }
                                                    String finalNick = nick;
                                                    runOnUiThread(() -> {
                                                        allMembers.add(new MemberItem(uid, finalNick, role));
                                                        loaded[0]++;
                                                        if (loaded[0] >= total) finishMembersSort();
                                                    });
                                                }).start();
                                            } else {
                                                FirebaseDb.users().child(uid).child("nickname")
                                                        .addListenerForSingleValueEvent(new ValueEventListener() {
                                                            @Override
                                                            public void onDataChange(DataSnapshot nickSnap) {
                                                                String nick = nickSnap.getValue(String.class);
                                                                allMembers.add(new MemberItem(uid, nick != null ? nick : uid, role));
                                                                loaded[0]++;
                                                                if (loaded[0] >= total) finishMembersSort();
                                                            }

                                                            @Override
                                                            public void onCancelled(DatabaseError error) {
                                                                allMembers.add(new MemberItem(uid, uid, role));
                                                                loaded[0]++;
                                                                if (loaded[0] >= total) finishMembersSort();
                                                            }
                                                        });
                                            }
                                        }
                                    }

                                    @Override public void onCancelled(DatabaseError error) {}
                                });
                    }

                    @Override public void onCancelled(DatabaseError error) {}
                });
    }

    private int roleForUid(String uid, DataSnapshot chatSnap) {
        if (uid.equals(ownerId)) return MemberItem.ROLE_OWNER;
        if (Boolean.TRUE.equals(chatSnap.child("admins").child(uid).getValue(Boolean.class))) {
            return MemberItem.ROLE_ADMIN;
        }
        return ConversationHelper.TYPE_CHANNEL.equals(chatType)
                ? MemberItem.ROLE_SUBSCRIBER
                : MemberItem.ROLE_MEMBER;
    }

    private void finishMembersSort() {
        Collections.sort(allMembers, (a, b) -> {
            if (a.role != b.role) return Integer.compare(a.role, b.role);
            return a.name.compareToIgnoreCase(b.name);
        });
        EditText search = findViewById(R.id.members_search);
        filterMembers(search.getText() != null ? search.getText().toString() : "");
        boolean isChannel = ConversationHelper.TYPE_CHANNEL.equals(chatType);
        subtitleView.setText(isChannel
                ? getString(R.string.subscribers_count, allMembers.size())
                : getString(R.string.members_count, allMembers.size()));
    }

    private void filterMembers(String query) {
        String q = query.trim().toLowerCase(Locale.getDefault());
        filteredMembers.clear();
        for (MemberItem m : allMembers) {
            if (q.isEmpty() || m.name.toLowerCase(Locale.getDefault()).contains(q)) {
                filteredMembers.add(m);
            }
        }
        adapter.notifyDataSetChanged();
    }

    private void showEditNameDialog() {
        if (!canManage) {
            Toast.makeText(this, R.string.only_admin_can_edit, Toast.LENGTH_SHORT).show();
            return;
        }
        TextInputEditText input = new TextInputEditText(this);
        input.setText(titleView.getText());
        input.setSelection(input.getText() != null ? input.getText().length() : 0);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle(R.string.edit_name_dialog_title)
                .setView(input)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String name = input.getText() != null ? input.getText().toString().trim() : "";
                    if (name.isEmpty()) return;
                    saveTitle(name);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void saveTitle(String name) {
        CommunityDbHelper.setChatField(chatId, "title", name, () -> {
            ConversationHelper.broadcastUserChatField(chatId, chatType, "title", name);
            title = name;
            bindHeader(name);
            Toast.makeText(this, R.string.name_saved, Toast.LENGTH_SHORT).show();
        }, () -> Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show());
    }

    private void showWallpaperPicker() {
        if (!canManage) {
            Toast.makeText(this, R.string.only_admin_can_edit, Toast.LENGTH_SHORT).show();
            return;
        }
        GridLayout grid = new GridLayout(this);
        grid.setColumnCount(4);
        int size = (int) (56 * getResources().getDisplayMetrics().density);
        int margin = (int) (8 * getResources().getDisplayMetrics().density);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.pick_wallpaper_title)
                .setView(grid)
                .create();

        for (String hex : ChatWallpaperHelper.PRESET_HEX) {
            View swatch = new View(this);
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = size;
            lp.height = size;
            lp.setMargins(margin, margin, margin, margin);
            swatch.setLayoutParams(lp);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(ChatWallpaperHelper.parseColor(hex, 0xFFEEF6E6));
            d.setStroke(3, getColor(R.color.lime_primary));
            swatch.setBackground(d);
            swatch.setOnClickListener(v -> {
                dialog.dismiss();
                saveWallpaper(hex);
            });
            grid.addView(swatch);
        }
        dialog.show();
    }

    private void saveWallpaper(String hex) {
        CommunityDbHelper.setChatField(chatId, "wallpaperColor", hex, () -> {
            wallpaperColor = hex;
            bindHeader(title != null ? title : "");
            Toast.makeText(this, R.string.wallpaper_saved, Toast.LENGTH_SHORT).show();
        }, () -> Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show());
    }

    private void loadMuteState() {
        FirebaseDb.getInstance().child("userChats").child(currentUserId).child(chatId).child("muted")
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        chatMuted = Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                        updateMuteButton();
                    }

                    @Override public void onCancelled(DatabaseError error) {}
                });
    }

    private void updateMuteButton() {
        if (btnMute == null) return;
        btnMute.setText(chatMuted ? R.string.unmute_notifications : R.string.mute_notifications);
    }

    private void toggleMute() {
        chatMuted = !chatMuted;
        FirebaseDb.getInstance().child("userChats").child(currentUserId).child(chatId).child("muted")
                .setValue(chatMuted)
                .addOnSuccessListener(unused -> updateMuteButton());
    }

    private void showEditDescriptionDialog() {
        if (!canManage) {
            Toast.makeText(this, R.string.only_admin_can_edit, Toast.LENGTH_SHORT).show();
            return;
        }
        TextInputEditText input = new TextInputEditText(this);
        input.setText(description != null ? description : "");
        input.setMinLines(3);
        int pad = (int) (16 * getResources().getDisplayMetrics().density);
        input.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle(R.string.edit_description)
                .setView(input)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    String desc = input.getText() != null ? input.getText().toString().trim() : "";
                    CommunityDbHelper.setChatField(chatId, "description", desc, () -> {
                        description = desc;
                        if (desc.isEmpty()) {
                            descriptionView.setVisibility(View.GONE);
                        } else {
                            descriptionView.setVisibility(View.VISIBLE);
                            descriptionView.setText(desc);
                        }
                    }, () -> Toast.makeText(GroupInfoActivity.this, R.string.error_unknown, Toast.LENGTH_SHORT).show());
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showPermissionsDialog() {
        if (!canManage || ConversationHelper.TYPE_CHANNEL.equals(chatType)) return;
        Switch sw = new Switch(this);
        sw.setText(R.string.perm_members_can_invite);
        sw.setChecked(membersCanInvite);
        int pad = (int) (20 * getResources().getDisplayMetrics().density);
        sw.setPadding(pad, pad, pad, pad);

        new AlertDialog.Builder(this)
                .setTitle(R.string.group_permissions)
                .setView(sw)
                .setPositiveButton(android.R.string.ok, (d, w) -> {
                    membersCanInvite = sw.isChecked();
                    FirebaseDb.getInstance().child("chats").child(chatId)
                            .child("settings").child("membersCanInvite").setValue(membersCanInvite);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showMemberActions(MemberItem m) {
        if (!canManage || m.uid.equals(currentUserId)) return;
        if (m.role == MemberItem.ROLE_OWNER) return;

        boolean isChannel = ConversationHelper.TYPE_CHANNEL.equals(chatType);
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();

        if (!isChannel) {
            if (currentUserId.equals(ownerId)) {
                if (m.role == MemberItem.ROLE_MEMBER) {
                    labels.add(getString(R.string.promote_admin));
                    actions.add(() -> FirebaseDb.getInstance().child("chats").child(chatId)
                            .child("admins").child(m.uid).setValue(true)
                            .addOnSuccessListener(u -> loadMembers()));
                } else if (m.role == MemberItem.ROLE_ADMIN) {
                    labels.add(getString(R.string.demote_admin));
                    actions.add(() -> FirebaseDb.getInstance().child("chats").child(chatId)
                            .child("admins").child(m.uid).removeValue()
                            .addOnSuccessListener(u -> loadMembers()));
                }
            }
        }
        labels.add(getString(R.string.remove_member));
        actions.add(() -> new AlertDialog.Builder(this)
                .setMessage(getString(R.string.remove_member) + ": " + m.name + "?")
                .setPositiveButton(android.R.string.ok, (d, w) -> removeMember(m.uid))
                .setNegativeButton(android.R.string.cancel, null)
                .show());

        new AlertDialog.Builder(this)
                .setItems(labels.toArray(new String[0]), (d, which) -> actions.get(which).run())
                .show();
    }

    private void removeMember(String uid) {
        boolean isChannel = ConversationHelper.TYPE_CHANNEL.equals(chatType);
        String child = isChannel ? "subscribers" : "members";
        Map<String, Object> updates = new HashMap<>();
        updates.put("chats/" + chatId + "/" + child + "/" + uid, null);
        updates.put("chats/" + chatId + "/admins/" + uid, null);
        updates.put("userChats/" + uid + "/" + chatId, null);
        FirebaseDb.getInstance().updateChildren(updates)
                .addOnSuccessListener(unused -> {
                    Toast.makeText(this, R.string.member_removed, Toast.LENGTH_SHORT).show();
                    loadMembers();
                });
    }

    private void leaveCommunity() {
        boolean isChannel = ConversationHelper.TYPE_CHANNEL.equals(chatType);
        String child = isChannel ? "subscribers" : "members";
        Map<String, Object> updates = new HashMap<>();
        updates.put("chats/" + chatId + "/" + child + "/" + currentUserId, null);
        updates.put("userChats/" + currentUserId + "/" + chatId, null);
        if (isChannel) {
            updates.put("chats/" + chatId + "/admins/" + currentUserId, null);
        }
        FirebaseDb.getInstance().updateChildren(updates)
                .addOnSuccessListener(unused -> finish());
    }

    static class MemberItem {
        static final int ROLE_OWNER = 0;
        static final int ROLE_ADMIN = 1;
        static final int ROLE_MEMBER = 2;
        static final int ROLE_SUBSCRIBER = 3;

        final String uid;
        final String name;
        final int role;

        MemberItem(String uid, String name, int role) {
            this.uid = uid;
            this.name = name;
            this.role = role;
        }
    }

    private class MemberAdapter extends RecyclerView.Adapter<MemberAdapter.VH> {
        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new VH(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_member_row, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            MemberItem m = filteredMembers.get(position);
            h.name.setText(m.name);
            h.role.setVisibility(View.VISIBLE);
            switch (m.role) {
                case MemberItem.ROLE_OWNER:
                    h.role.setText(R.string.role_owner);
                    break;
                case MemberItem.ROLE_ADMIN:
                    h.role.setText(R.string.role_admin);
                    break;
                case MemberItem.ROLE_SUBSCRIBER:
                    h.role.setText(R.string.role_subscriber);
                    break;
                default:
                    h.role.setText(R.string.role_member);
                    break;
            }
            h.itemView.setOnClickListener(v ->
                    startActivity(new Intent(GroupInfoActivity.this, UserProfileActivity.class).putExtra("userId", m.uid)));
            h.itemView.setOnLongClickListener(v -> {
                showMemberActions(m);
                return true;
            });
            AvatarHelper.loadAvatar(h.avatar, FirebaseDb.users(), m.uid);
        }

        @Override
        public int getItemCount() {
            return filteredMembers.size();
        }

        class VH extends RecyclerView.ViewHolder {
            ImageView avatar;
            TextView name, role;

            VH(View v) {
                super(v);
                avatar = v.findViewById(R.id.member_avatar);
                name = v.findViewById(R.id.member_name);
                role = v.findViewById(R.id.member_role);
            }
        }
    }
}
