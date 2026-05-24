package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.checkbox.MaterialCheckBox;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.ValueEventListener;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class PickMembersActivity extends BaseActivity {

    public static final String EXTRA_KIND = "kind";
    public static final String EXTRA_NAME = "name";
    public static final String EXTRA_DESCRIPTION = "description";
    public static final String EXTRA_MODE = "mode";
    public static final String EXTRA_CHAT_ID = "chat_id";
    public static final String MODE_CREATE = "create";
    public static final String MODE_ADD = "add";

    private String currentUserId;
    private String kind;
    private String communityName;
    private String description;
    private String mode;
    private String existingChatId;

    private final List<ContactItem> contacts = new ArrayList<>();
    private final Set<String> selected = new HashSet<>();
    private PickAdapter adapter;
    private TextView selectedCountView;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_pick_members);

        currentUserId = SessionManager.getCurrentUserId(this);
        if (currentUserId == null) {
            finish();
            return;
        }

        kind = getIntent().getStringExtra(EXTRA_KIND);
        if (kind == null) kind = CreateCommunityActivity.KIND_GROUP;
        communityName = getIntent().getStringExtra(EXTRA_NAME);
        description = getIntent().getStringExtra(EXTRA_DESCRIPTION);
        mode = getIntent().getStringExtra(EXTRA_MODE);
        if (mode == null) mode = MODE_CREATE;
        existingChatId = getIntent().getStringExtra(EXTRA_CHAT_ID);

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        boolean isChannel = CreateCommunityActivity.KIND_CHANNEL.equals(kind);
        toolbar.setTitle(isChannel && MODE_CREATE.equals(mode)
                ? R.string.pick_subscribers_title
                : R.string.pick_members_title);
        toolbar.setNavigationOnClickListener(v -> finish());

        selectedCountView = findViewById(R.id.selected_count);
        updateSelectedCount();

        RecyclerView recycler = findViewById(R.id.recycler_members);
        TextView empty = findViewById(R.id.empty_members);
        recycler.setLayoutManager(new LinearLayoutManager(this));
        adapter = new PickAdapter();
        recycler.setAdapter(adapter);

        MaterialButton btnCreate = findViewById(R.id.btn_create);
        btnCreate.setText(MODE_ADD.equals(mode) ? R.string.add_members : R.string.community_create);
        btnCreate.setOnClickListener(v -> onConfirm());

        loadContacts(empty);
    }

    private void updateSelectedCount() {
        selectedCountView.setText(getString(R.string.selected_members_count, selected.size()));
    }

    private void loadContacts(TextView empty) {
        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    JSONObject root = DbProxy.getUserChats(currentUserId);
                    List<ContactItem> list = parseContacts(root);
                    runOnUiThread(() -> applyContacts(list, empty));
                } catch (Exception e) {
                    runOnUiThread(() -> loadContactsFirebase(empty));
                }
            }).start();
        } else {
            loadContactsFirebase(empty);
        }
    }

    private void loadContactsFirebase(TextView empty) {
        FirebaseDb.getInstance().child("userChats").child(currentUserId)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        List<ContactItem> list = new ArrayList<>();
                        for (DataSnapshot ds : snapshot.getChildren()) {
                            String otherId = ds.child("otherUserId").getValue(String.class);
                            if (otherId == null || otherId.isEmpty()) continue;
                            String chatType = ds.child("chatType").getValue(String.class);
                            if (chatType != null && ConversationHelper.isCommunity(chatType)) continue;
                            String name = ds.child("otherUsername").getValue(String.class);
                            if (name == null) name = otherId;
                            list.add(new ContactItem(otherId, name));
                        }
                        applyContacts(list, empty);
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        empty.setVisibility(View.VISIBLE);
                    }
                });
    }

    private List<ContactItem> parseContacts(JSONObject root) throws org.json.JSONException {
        List<ContactItem> list = new ArrayList<>();
        if (root == null) return list;
        Iterator<String> it = root.keys();
        while (it.hasNext()) {
            String chatId = it.next();
            JSONObject obj = root.optJSONObject(chatId);
            if (obj == null) continue;
            String chatType = obj.optString("chatType", ConversationHelper.TYPE_DM);
            if (ConversationHelper.isCommunity(chatType)) continue;
            String otherId = obj.optString("otherUserId", "");
            if (otherId.isEmpty()) continue;
            String name = obj.optString("otherUsername", otherId);
            list.add(new ContactItem(otherId, name));
        }
        return list;
    }

    private void applyContacts(List<ContactItem> list, TextView empty) {
        contacts.clear();
        contacts.addAll(list);
        adapter.notifyDataSetChanged();
        empty.setVisibility(contacts.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void onConfirm() {
        List<String> memberIds = new ArrayList<>(selected);
        if (MODE_ADD.equals(mode) && existingChatId != null) {
            addMembersToExisting(existingChatId, memberIds);
            return;
        }
        if (communityName == null || communityName.isEmpty()) {
            Toast.makeText(this, R.string.community_name_required, Toast.LENGTH_SHORT).show();
            return;
        }

        boolean isGroup = CreateCommunityActivity.KIND_GROUP.equals(kind);
        String chatId = isGroup ? ConversationHelper.newGroupChatId() : ConversationHelper.newChannelChatId();
        Runnable openChat = () -> runOnUiThread(() -> {
            Toast.makeText(this, R.string.community_created, Toast.LENGTH_SHORT).show();
            Intent i = new Intent(this, ChatActivity.class);
            i.putExtra("chatId", chatId);
            i.putExtra("chatType", isGroup ? ConversationHelper.TYPE_GROUP : ConversationHelper.TYPE_CHANNEL);
            i.putExtra("chatTitle", communityName);
            i.putExtra("otherUserId", "");
            startActivity(i);
            finish();
        });
        Runnable onError = () -> runOnUiThread(() ->
                Toast.makeText(this, R.string.community_create_failed, Toast.LENGTH_LONG).show());

        if (ProxyApi.shouldUseProxy()) {
            if (isGroup) {
                ConversationHelper.createGroupProxy(chatId, currentUserId, communityName, memberIds, openChat, onError);
            } else {
                ConversationHelper.createChannelProxy(chatId, currentUserId, communityName, description, memberIds, openChat, onError);
            }
        } else {
            if (isGroup) {
                ConversationHelper.createGroupFirebase(chatId, currentUserId, communityName, memberIds, openChat, onError);
            } else {
                ConversationHelper.createChannelFirebase(chatId, currentUserId, communityName, description, memberIds, openChat, onError);
            }
        }
    }

    private void addMembersToExisting(String chatId, List<String> memberIds) {
        if (memberIds.isEmpty()) {
            finish();
            return;
        }
        boolean isChannel = CreateCommunityActivity.KIND_CHANNEL.equals(kind);
        String child = isChannel ? "subscribers" : "members";
        Map<String, Object> updates = new HashMap<>();
        for (String uid : memberIds) {
            updates.put("chats/" + chatId + "/" + child + "/" + uid, true);
            Map<String, Object> entry = new HashMap<>();
            entry.put("chatType", isChannel ? ConversationHelper.TYPE_CHANNEL : ConversationHelper.TYPE_GROUP);
            entry.put("title", communityName != null ? communityName : "");
            entry.put("lastMessage", "");
            entry.put("lastTime", System.currentTimeMillis());
            updates.put("userChats/" + uid + "/" + chatId, entry);
        }
        CommunityDbHelper.applyUpdates(updates, () -> {
            Toast.makeText(this, R.string.community_created, Toast.LENGTH_SHORT).show();
            finish();
        }, () -> Toast.makeText(this, R.string.community_create_failed, Toast.LENGTH_SHORT).show());
    }

    static class ContactItem {
        final String uid;
        final String displayName;

        ContactItem(String uid, String displayName) {
            this.uid = uid;
            this.displayName = displayName;
        }
    }

    private class PickAdapter extends RecyclerView.Adapter<PickAdapter.VH> {
        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_pick_member, parent, false);
            return new VH(v);
        }

        @Override
        public void onBindViewHolder(@NonNull VH h, int position) {
            ContactItem c = contacts.get(position);
            h.name.setText(c.displayName);
            h.check.setOnCheckedChangeListener(null);
            h.check.setChecked(selected.contains(c.uid));
            h.check.setOnCheckedChangeListener((btn, checked) -> {
                if (checked) selected.add(c.uid);
                else selected.remove(c.uid);
                updateSelectedCount();
            });
            h.itemView.setOnClickListener(v -> h.check.setChecked(!h.check.isChecked()));
            AvatarHelper.loadAvatar(h.avatar, FirebaseDb.users(), c.uid);
        }

        @Override
        public int getItemCount() {
            return contacts.size();
        }

        class VH extends RecyclerView.ViewHolder {
            MaterialCheckBox check;
            ImageView avatar;
            TextView name;

            VH(View v) {
                super(v);
                check = v.findViewById(R.id.check);
                avatar = v.findViewById(R.id.avatar);
                name = v.findViewById(R.id.name);
            }
        }
    }
}
