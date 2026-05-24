package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.card.MaterialCardView;

import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

public class UserProfileActivity extends BaseActivity {

    private DatabaseReference mDatabase;
    private ImageView avatarImage;
    private TextView usernameText, nicknameText, phoneValue, aboutValue, usernameValue, birthYearValue;
    private Button btnDeleteChat;
    private String userId;
    private boolean isDeleted;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_user_profile);

        userId = getIntent().getStringExtra("userId");
        if (userId == null) {
            finish();
            return;
        }
        mDatabase = FirebaseDb.getInstance();

        avatarImage = findViewById(R.id.avatar_image);
        usernameText = findViewById(R.id.username_text);
        nicknameText = findViewById(R.id.nickname_text);
        TextView labelPhone = findViewById(R.id.label_phone);
        TextView labelAbout = findViewById(R.id.label_about);
        TextView labelUsername = findViewById(R.id.label_username);
        TextView labelBirth = findViewById(R.id.label_birth_year);
        phoneValue = findViewById(R.id.phone_value);
        aboutValue = findViewById(R.id.about_value);
        usernameValue = findViewById(R.id.username_value);
        birthYearValue = findViewById(R.id.birth_year_value);
        btnDeleteChat = findViewById(R.id.btn_delete_chat);

        androidx.appcompat.widget.Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        avatarImage.setOnClickListener(v -> {
            Intent i = new Intent(this, FullscreenImageActivity.class);
            i.putExtra("user_id", userId);
            startActivity(i);
        });

        String selfId = SessionManager.getCurrentUserId(this);
        FirebaseAuthBridge.syncSessionUid(this, selfId, () -> {
            if (ProxyApi.shouldUseProxy()) {
                new Thread(() -> {
                    try {
                        org.json.JSONObject user = DbProxy.getUser(userId);
                        runOnUiThread(() -> applyUserProfileFromJson(user, labelPhone, labelAbout, labelUsername, labelBirth));
                    } catch (Exception e) {
                        runOnUiThread(() -> loadUserProfileViaFirebase(labelPhone, labelAbout, labelUsername, labelBirth));
                    }
                }).start();
            } else {
                loadUserProfileViaFirebase(labelPhone, labelAbout, labelUsername, labelBirth);
            }
        });
    }

    private void loadUserProfileViaFirebase(TextView labelPhone, TextView labelAbout, TextView labelUsername, TextView labelBirth) {
        mDatabase.child("users").child(userId).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    return;
                }
                org.json.JSONObject user = new org.json.JSONObject();
                try {
                    user.put("deleted", Boolean.TRUE.equals(snapshot.child("deleted").getValue(Boolean.class)));
                    user.put("username", snapshot.child("username").getValue(String.class));
                    user.put("nickname", snapshot.child("nickname").getValue(String.class));
                    user.put("phone", snapshot.child("phone").getValue(String.class));
                    user.put("about", snapshot.child("about").getValue(String.class));
                    user.put("birthDate", snapshot.child("birthDate").getValue(String.class));
                    Long by = snapshot.child("birthYear").getValue(Long.class);
                    if (by != null) user.put("birthYear", by);
                    Boolean showPhone = snapshot.child("showPhone").getValue(Boolean.class);
                    Boolean showUsername = snapshot.child("showUsername").getValue(Boolean.class);
                    Boolean showAbout = snapshot.child("showAbout").getValue(Boolean.class);
                    Boolean showBirthYear = snapshot.child("showBirthYear").getValue(Boolean.class);
                    String avatarBase64 = snapshot.child("avatarBase64").getValue(String.class);
                    if (showPhone != null) user.put("showPhone", showPhone);
                    if (showUsername != null) user.put("showUsername", showUsername);
                    if (showAbout != null) user.put("showAbout", showAbout);
                    if (showBirthYear != null) user.put("showBirthYear", showBirthYear);
                    if (avatarBase64 != null) user.put("avatarBase64", avatarBase64);
                    String legacyHex = snapshot.child("avatarRingColorHex").getValue(String.class);
                    String legacyId = snapshot.child("avatarRingColorId").getValue(String.class);
                    if (legacyHex != null && !legacyHex.isEmpty()) user.put("avatarRingColorHex", legacyHex);
                    if (legacyId != null && !legacyId.isEmpty()) user.put("avatarRingColorId", legacyId);
                } catch (Exception ignored) {}
                final org.json.JSONObject userFinal = user;
                mDatabase.child("publicProfile").child(userId).addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot pub) {
                        org.json.JSONObject pubJson = new org.json.JSONObject();
                        if (pub.exists()) {
                            try {
                                String hex = pub.child("avatarRingColorHex").getValue(String.class);
                                String id = pub.child("avatarRingColorId").getValue(String.class);
                                if (hex != null && !hex.isEmpty()) pubJson.put("avatarRingColorHex", hex);
                                if (id != null && !id.isEmpty()) pubJson.put("avatarRingColorId", id);
                                String nickHex = pub.child("nicknameColorHex").getValue(String.class);
                                String nickId = pub.child("nicknameColorId").getValue(String.class);
                                if (nickHex != null && !nickHex.isEmpty()) pubJson.put("nicknameColorHex", nickHex);
                                if (nickId != null && !nickId.isEmpty()) pubJson.put("nicknameColorId", nickId);
                            } catch (Exception ignored) {}
                        }
                        DbProxy.mergePublicProfileRing(userFinal, pubJson);
                        applyUserProfileFromJson(userFinal, labelPhone, labelAbout, labelUsername, labelBirth);
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        applyUserProfileFromJson(userFinal, labelPhone, labelAbout, labelUsername, labelBirth);
                    }
                });
            }

            @Override
            public void onCancelled(DatabaseError error) {}
        });
    }

    private void applyUserProfileFromJson(org.json.JSONObject user, TextView labelPhone, TextView labelAbout, TextView labelUsername, TextView labelBirth) {
        if (user == null) return;

        isDeleted = user.optBoolean("deleted", false);

        if (isDeleted) {
            usernameText.setText(R.string.deleted_account);
            NicknameColorUi.apply(usernameText, null);
            nicknameText.setVisibility(View.GONE);
            btnDeleteChat.setVisibility(View.VISIBLE);
            btnDeleteChat.setOnClickListener(v -> deleteChatAndFinish());
            return;
        }

        String username = user.optString("username", null);
        String nickname = user.optString("nickname", null);
        String phone = user.optString("phone", null);
        String about = user.optString("about", null);
        String birthDate = user.optString("birthDate", null);
        long birthYear = user.optLong("birthYear", 0L);
        boolean hasBirthYear = user.has("birthYear");

        Boolean showPhone = user.has("showPhone") ? user.optBoolean("showPhone") : null;
        Boolean showUsername = user.has("showUsername") ? user.optBoolean("showUsername") : null;
        Boolean showAbout = user.has("showAbout") ? user.optBoolean("showAbout") : null;
        Boolean showBirthYear = user.has("showBirthYear") ? user.optBoolean("showBirthYear") : null;
        String avatarBase64 = user.optString("avatarBase64", null);

        String displayName = UsernameUtils.getDisplayName(nickname, username, getString(R.string.profile_title));
        usernameText.setText(displayName);
        NicknameColorUi.apply(usernameText, user.optString("nicknameColorHex", ""));

        if (showUsername == null || showUsername) {
            if (username != null && !username.isEmpty() && !UsernameUtils.usernameLooksLikePhone(username)) {
                nicknameText.setVisibility(View.VISIBLE);
                nicknameText.setText(UsernameUtils.formatUsername(username));
            } else {
                nicknameText.setVisibility(View.GONE);
            }
        } else {
            nicknameText.setVisibility(View.GONE);
        }

        boolean sp = showPhone == null || showPhone;
        boolean su = showUsername == null || showUsername;
        boolean sa = showAbout == null || showAbout;
        boolean sb = showBirthYear == null || showBirthYear;

        if (sp && phone != null && !phone.isEmpty()) {
            labelPhone.setVisibility(View.VISIBLE);
            phoneValue.setVisibility(View.VISIBLE);
            phoneValue.setText(formatPhone(phone));
        } else {
            labelPhone.setVisibility(View.GONE);
            phoneValue.setVisibility(View.GONE);
        }

        if (sa && about != null && !about.isEmpty()) {
            labelAbout.setVisibility(View.VISIBLE);
            aboutValue.setVisibility(View.VISIBLE);
            aboutValue.setText(about);
        } else {
            labelAbout.setVisibility(View.GONE);
            aboutValue.setVisibility(View.GONE);
        }

        if (su && username != null && !username.isEmpty() && !UsernameUtils.usernameLooksLikePhone(username)) {
            labelUsername.setVisibility(View.VISIBLE);
            usernameValue.setVisibility(View.VISIBLE);
            usernameValue.setText(UsernameUtils.formatUsername(username));
        } else {
            labelUsername.setVisibility(View.GONE);
            usernameValue.setVisibility(View.GONE);
        }

        if (sb) {
            String value = null;
            if (birthDate != null && !birthDate.isEmpty()) {
                value = birthDate;
            } else if (hasBirthYear) {
                value = String.valueOf(birthYear);
            }
            if (value != null) {
                labelBirth.setVisibility(View.VISIBLE);
                birthYearValue.setVisibility(View.VISIBLE);
                birthYearValue.setText(value);
            } else {
                labelBirth.setVisibility(View.GONE);
                birthYearValue.setVisibility(View.GONE);
            }
        } else {
            labelBirth.setVisibility(View.GONE);
            birthYearValue.setVisibility(View.GONE);
        }

        if (avatarBase64 != null && !avatarBase64.isEmpty()) {
            try {
                byte[] bytes = android.util.Base64.decode(avatarBase64, android.util.Base64.DEFAULT);
                com.bumptech.glide.Glide.with(UserProfileActivity.this).load(bytes)
                        .apply(com.bumptech.glide.request.RequestOptions.bitmapTransform(new com.bumptech.glide.load.resource.bitmap.CircleCrop()))
                        .into(avatarImage);
            } catch (Exception ignored) {}
        } else {
            AvatarHelper.loadAvatar(avatarImage, mDatabase.child("users"), userId);
        }

        MaterialCardView ringCard = findViewById(R.id.avatar_ring_card);
        AvatarRingUi.applyToCard(ringCard, user);
        
        // Анимация появления элементов профиля
        AnimationUtils.fadeIn(avatarImage, 400);
        AnimationUtils.fadeIn(usernameText, 300, 100);
        AnimationUtils.fadeIn(nicknameText, 300, 200);
        AnimationUtils.fadeIn(btnDeleteChat, 300, 300);
    }

    private void deleteChatAndFinish() {
        String currentUserId = SessionManager.getCurrentUserId(this);
        if (currentUserId == null) {
            finish();
            return;
        }
        String chatId = currentUserId.compareTo(userId) < 0 ? currentUserId + "_" + userId : userId + "_" + currentUserId;

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(R.string.delete_chat_confirm)
                .setPositiveButton(R.string.delete_chat, (d, w) -> {
                    mDatabase.child("userChats").child(currentUserId).child(chatId).removeValue();
                    mDatabase.child("userChats").child(userId).child(chatId).removeValue();
                    Toast.makeText(this, R.string.message_deleted, Toast.LENGTH_SHORT).show();
                    startActivity(new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                    finish();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private String formatPhone(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String clean = raw.replaceAll("\\D", "");
        if (clean.startsWith("7")) {
            return "+" + clean;
        }
        return clean;
    }

    @Override
    public boolean onSupportNavigateUp() {
        finish();
        return true;
    }
}
