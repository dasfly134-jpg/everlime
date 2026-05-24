package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.Query;
import com.google.firebase.database.ValueEventListener;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

public class SearchUsersActivity extends BaseActivity {

    private DatabaseReference mDatabase;
    private String currentUserId;
    private RecyclerView recyclerUsers;
    private TextView emptyUsers;
    private UserAdapter adapter;
    private List<UserItem> userList = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search_users);

        currentUserId = SessionManager.getCurrentUserId(this);
        if (currentUserId == null || currentUserId.isEmpty()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        mDatabase = FirebaseDb.getInstance();

        String query = getIntent().getStringExtra("query");
        EditText searchInput = findViewById(R.id.search_input);
        if (query != null) searchInput.setText(query);

        recyclerUsers = findViewById(R.id.recycler_users);
        emptyUsers = findViewById(R.id.empty_users);
        recyclerUsers.setLayoutManager(new LinearLayoutManager(this));

        adapter = new UserAdapter(userList, currentUserId, mDatabase.child("users"), new UserAdapter.OnUserClick() {
            @Override
            public void onClick(SearchUsersActivity.UserItem user) {
                openChat(user.uid, user.username);
            }
            @Override
            public void onProfileClick(SearchUsersActivity.UserItem user) {
                Intent i = new Intent(SearchUsersActivity.this, UserProfileActivity.class);
                i.putExtra("userId", user.uid);
                startActivity(i);
            }
        });
        recyclerUsers.setAdapter(adapter);

        findViewById(R.id.search_input).setOnClickListener(v -> {});
        searchUsers(query != null ? query : "");

        searchInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                searchUsers(s.toString().trim());
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {}
        });
    }

    private void searchUsers(String query) {
        if (query.isEmpty()) {
            userList.clear();
            adapter.notifyDataSetChanged();
            emptyUsers.setVisibility(View.GONE);
            return;
        }
        if (ProxyApi.shouldUseProxy()) {
            searchUsersViaProxy(query);
            return;
        }
        searchUsersViaFirebase(query);
    }

    private void searchUsersViaProxy(String query) {
        final String lower = query.toLowerCase(Locale.ROOT);
        new Thread(() -> {
            try {
                JSONObject users = ProxyApi.getJson("users");
                List<UserItem> temp = new ArrayList<>();
                if (users != null) {
                    for (Iterator<String> it = users.keys(); it.hasNext(); ) {
                        String uid = it.next();
                        if (uid == null || uid.equals(currentUserId)) continue;
                        JSONObject user = users.optJSONObject(uid);
                        if (user == null) continue;
                        if (user.optBoolean("deleted", false)) continue;
                        String nickname = user.optString("nickname", "");
                        if (nickname == null) nickname = "";
                        if (!nickname.toLowerCase(Locale.ROOT).startsWith(lower)) continue;
                        String username = user.optString("username", uid);
                        String nickHex = null;
                        try {
                            JSONObject merged = DbProxy.getUser(uid);
                            if (merged != null) {
                                String h = merged.optString("nicknameColorHex", "");
                                if (!h.isEmpty()) nickHex = h;
                            }
                        } catch (Exception ignored) {
                        }
                        temp.add(new UserItem(uid, username, nickname, nickHex));
                        if (temp.size() >= 20) break;
                    }
                }
                runOnUiThread(() -> {
                    userList.clear();
                    userList.addAll(temp);
                    adapter.notifyDataSetChanged();
                    emptyUsers.setVisibility(userList.isEmpty() ? View.VISIBLE : View.GONE);
                    
                    // Анимация появления результатов поиска
                    if (!userList.isEmpty()) {
                        AnimationUtils.animateRecyclerViewItems(recyclerUsers, 250, 40);
                    }
                });
            } catch (Exception e) {
                runOnUiThread(() -> searchUsersViaFirebase(query));
            }
        }).start();
    }

    private void searchUsersViaFirebase(String query) {
        String lower = query.toLowerCase();
        String start = lower;
        String end = lower + "\uf8ff";

        Query q = mDatabase.child("users").orderByChild("nickname")
                .startAt(start).endAt(end).limitToFirst(20);

        q.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                userList.clear();
                for (DataSnapshot ds : snapshot.getChildren()) {
                    String uid = ds.getKey();
                    if (uid == null || uid.equals(currentUserId)) continue;
                    Boolean deleted = ds.child("deleted").getValue(Boolean.class);
                    if (Boolean.TRUE.equals(deleted)) continue;
                    String username = ds.child("username").getValue(String.class);
                    if (username == null) username = uid;
                    String nickname = ds.child("nickname").getValue(String.class);
                    userList.add(new UserItem(uid, username, nickname));
                }
                adapter.notifyDataSetChanged();
                emptyUsers.setVisibility(userList.isEmpty() ? View.VISIBLE : View.GONE);
                
                // Анимация появления результатов поиска
                if (!userList.isEmpty()) {
                    AnimationUtils.animateRecyclerViewItems(recyclerUsers, 250, 40);
                }
            }

            @Override
            public void onCancelled(DatabaseError error) {
                emptyUsers.setVisibility(View.VISIBLE);
            }
        });
    }

    private void openChat(String otherUserId, String otherUsername) {
        String chatId = makeChatId(currentUserId, otherUserId);
        if (ProxyApi.shouldUseProxy()) {
            openChatViaProxy(chatId, otherUserId, otherUsername);
            return;
        }
        openChatViaFirebase(chatId, otherUserId, otherUsername);
    }

    private void openChatViaProxy(String chatId, String otherUserId, String otherUsername) {
        new Thread(() -> {
            try {
                JSONObject me = DbProxy.getUser(currentUserId);
                String myName = me != null ? me.optString("username", null) : null;
                if (myName == null || myName.isEmpty()) {
                    if (FirebaseAuth.getInstance().getCurrentUser() != null) {
                        myName = FirebaseAuth.getInstance().getCurrentUser().getEmail();
                    }
                }
                if (myName == null || myName.isEmpty()) myName = currentUserId;

                DbProxy.setValue("chats/" + chatId + "/participants/" + currentUserId, Boolean.TRUE);
                DbProxy.setValue("chats/" + chatId + "/participants/" + otherUserId, Boolean.TRUE);

                JSONObject myChat = new JSONObject();
                myChat.put("otherUserId", otherUserId);
                myChat.put("otherUsername", otherUsername);
                myChat.put("lastMessage", "");
                myChat.put("lastTime", 0);
                DbProxy.setJson("userChats/" + currentUserId + "/" + chatId, myChat);

                JSONObject otherChat = new JSONObject();
                otherChat.put("otherUserId", currentUserId);
                otherChat.put("otherUsername", myName);
                otherChat.put("lastMessage", "");
                otherChat.put("lastTime", 0);
                DbProxy.setJson("userChats/" + otherUserId + "/" + chatId, otherChat);

                runOnUiThread(() -> {
                    Intent i = new Intent(SearchUsersActivity.this, ChatActivity.class);
                    i.putExtra("chatId", chatId);
                    i.putExtra("otherUserId", otherUserId);
                    i.putExtra("otherUsername", otherUsername);
                    startActivity(i);
                    finish();
                });
            } catch (Exception e) {
                runOnUiThread(() -> openChatViaFirebase(chatId, otherUserId, otherUsername));
            }
        }).start();
    }

    private void openChatViaFirebase(String chatId, String otherUserId, String otherUsername) {
        mDatabase.child("users").child(currentUserId).child("username").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot ds) {
                String myName = ds.getValue(String.class);
                if (myName == null) myName = FirebaseAuth.getInstance().getCurrentUser().getEmail();
                if (myName == null) myName = currentUserId;

                mDatabase.child("chats").child(chatId).child("participants").child(currentUserId).setValue(true);
                mDatabase.child("chats").child(chatId).child("participants").child(otherUserId).setValue(true);

                mDatabase.child("userChats").child(currentUserId).child(chatId).child("otherUserId").setValue(otherUserId);
                mDatabase.child("userChats").child(currentUserId).child(chatId).child("otherUsername").setValue(otherUsername);
                mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastMessage").setValue("");
                mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastTime").setValue(0);

                mDatabase.child("userChats").child(otherUserId).child(chatId).child("otherUserId").setValue(currentUserId);
                mDatabase.child("userChats").child(otherUserId).child(chatId).child("otherUsername").setValue(myName);
                mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastMessage").setValue("");
                mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastTime").setValue(0);

                Intent i = new Intent(SearchUsersActivity.this, ChatActivity.class);
                i.putExtra("chatId", chatId);
                i.putExtra("otherUserId", otherUserId);
                i.putExtra("otherUsername", otherUsername);
                startActivity(i);
                finish();
            }
            @Override
            public void onCancelled(DatabaseError e) {
                Toast.makeText(SearchUsersActivity.this, "Error", Toast.LENGTH_SHORT).show();
            }
        });
    }

    static String makeChatId(String a, String b) {
        return a.compareTo(b) < 0 ? a + "_" + b : b + "_" + a;
    }

    public static class UserItem {
        String uid, username, nickname;
        String nicknameColorHex;

        UserItem(String uid, String username, String nickname) {
            this(uid, username, nickname, null);
        }

        UserItem(String uid, String username, String nickname, String nicknameColorHex) {
            this.uid = uid;
            this.username = username;
            this.nickname = nickname;
            this.nicknameColorHex = nicknameColorHex;
        }
    }
}
