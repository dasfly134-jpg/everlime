package everlimetests.ru;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.util.Base64;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.card.MaterialCardView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public class MyProfileActivity extends BaseActivity {

    private ImageView avatarImage;
    private TextView nameText;
    private TextView handleText;
    private TextView labelPhone, labelAbout, labelUsername, labelBirth;
    private TextView phoneValue, aboutValue, usernameValue, birthYearValue;
    private ProgressBar progressBar;
    private FirebaseAuth mAuth;
    private DatabaseReference mDatabase;
    private String currentUserId;
    private Uri selectedImageUri;

    private final ActivityResultLauncher<Intent> imagePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    selectedImageUri = result.getData().getData();
                    if (selectedImageUri != null) {
                        uploadAvatar();
                    }
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_my_profile);
        
        // Правильная обработка системных отступов
        View root = findViewById(R.id.main);
        View header = findViewById(R.id.header);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            int top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top;
            int bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
            header.setPadding(
                insets.getInsets(WindowInsetsCompat.Type.systemBars()).left,
                top,
                insets.getInsets(WindowInsetsCompat.Type.systemBars()).right,
                0
            );
            v.setPadding(
                insets.getInsets(WindowInsetsCompat.Type.systemBars()).left,
                0,
                insets.getInsets(WindowInsetsCompat.Type.systemBars()).right,
                bottom
            );
            return WindowInsetsCompat.CONSUMED;
        });

        mAuth = FirebaseAuth.getInstance();

        // Берём userId из SessionManager, чтобы профиль открывался без прямой зависимости от FirebaseAuth.
        currentUserId = SessionManager.getCurrentUserId(this);
        if (currentUserId == null || currentUserId.isEmpty()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        mDatabase = FirebaseDb.getInstance();

        avatarImage = findViewById(R.id.avatar_image);
        nameText = findViewById(R.id.name_text);
        handleText = findViewById(R.id.handle_text);
        labelPhone = findViewById(R.id.label_phone);
        labelAbout = findViewById(R.id.label_about);
        labelUsername = findViewById(R.id.label_username);
        labelBirth = findViewById(R.id.label_birth_year);
        phoneValue = findViewById(R.id.phone_value);
        aboutValue = findViewById(R.id.about_value);
        usernameValue = findViewById(R.id.username_value);
        birthYearValue = findViewById(R.id.birth_year_value);
        progressBar = findViewById(R.id.progress_bar);

        Button btnChoosePhoto = findViewById(R.id.btn_choose_photo);
        Button btnEdit = findViewById(R.id.btn_edit_profile);
        Button btnSettings = findViewById(R.id.btn_open_settings);
        ImageButton btnBack = findViewById(R.id.btn_back);

        btnBack.setOnClickListener(v -> finish());
        btnChoosePhoto.setOnClickListener(v -> openImagePicker());
        btnEdit.setOnClickListener(v -> startActivity(new Intent(this, OnboardingProfileActivity.class)));
        btnSettings.setOnClickListener(v -> startActivity(new Intent(this, ProfileActivity.class)));

        avatarImage.setOnClickListener(v -> {
            Intent i = new Intent(this, FullscreenImageActivity.class);
            i.putExtra("user_id", currentUserId);
            startActivity(i);
        });

        FirebaseAuthBridge.syncSessionUid(this, currentUserId, this::loadProfile);
    }

    private void openImagePicker() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        imagePickerLauncher.launch(Intent.createChooser(intent, getString(R.string.change_avatar)));
    }

    private void uploadAvatar() {
        setLoading(true);
        String avatarBase64 = compressAndEncodeImage(selectedImageUri);
        if (avatarBase64 == null) {
            setLoading(false);
            Toast.makeText(this, "Ошибка загрузки фото", Toast.LENGTH_SHORT).show();
            return;
        }

        long now = System.currentTimeMillis();

        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    org.json.JSONObject updates = new org.json.JSONObject();
                    updates.put("avatarBase64", avatarBase64);
                    updates.put("updatedAt", now);
                    DbProxy.updateJson("users/" + currentUserId, updates);
                    runOnUiThread(() -> {
                        setLoading(false);
                        AvatarHelper.loadAvatar(avatarImage, mDatabase.child("users"), currentUserId);
                        Toast.makeText(this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
                        selectedImageUri = null;
                    });
                } catch (Exception e) {
                    // fallback к прямому Firebase, если прокси недоступен
                    runOnUiThread(() -> uploadAvatarViaFirebase(avatarBase64, now));
                }
            }).start();
        } else {
            uploadAvatarViaFirebase(avatarBase64, now);
        }
    }

    private void uploadAvatarViaFirebase(String avatarBase64, long timestamp) {
        Map<String, Object> updates = new HashMap<>();
        updates.put("avatarBase64", avatarBase64);
        updates.put("updatedAt", timestamp);

        mDatabase.child("users").child(currentUserId).updateChildren(updates)
                .addOnSuccessListener(aVoid -> {
                    setLoading(false);
                    AvatarHelper.loadAvatar(avatarImage, mDatabase.child("users"), currentUserId);
                    Toast.makeText(this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
                    selectedImageUri = null;
                })
                .addOnFailureListener(e -> {
                    setLoading(false);
                    Toast.makeText(this, "Ошибка сохранения", Toast.LENGTH_SHORT).show();
                });
    }

    private String compressAndEncodeImage(Uri uri) {
        try {
            InputStream is = getContentResolver().openInputStream(uri);
            if (is == null) return null;

            Bitmap original = BitmapFactory.decodeStream(is);
            is.close();
            if (original == null) return null;

            int maxSize = 768;
            int w = original.getWidth();
            int h = original.getHeight();
            if (w > maxSize || h > maxSize) {
                float scale = Math.min((float) maxSize / w, (float) maxSize / h);
                w = Math.round(w * scale);
                h = Math.round(h * scale);
                Bitmap scaled = Bitmap.createScaledBitmap(original, w, h, true);
                original.recycle();
                original = scaled;
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            original.compress(Bitmap.CompressFormat.JPEG, 90, baos);
            original.recycle();

            byte[] bytes = baos.toByteArray();
            return Base64.encodeToString(bytes, Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    private void loadProfile() {
        setLoading(true);
        AvatarHelper.loadAvatar(avatarImage, mDatabase.child("users"), currentUserId);

        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    org.json.JSONObject user = DbProxy.getUser(currentUserId);
                    if (user == null) {
                        runOnUiThread(() -> loadProfileViaFirebase());
                        return;
                    }
                    runOnUiThread(() -> applyProfileFromJson(user));
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        Toast.makeText(MyProfileActivity.this, R.string.error_proxy_server, Toast.LENGTH_SHORT).show();
                        loadProfileViaFirebase();
                    });
                }
            }).start();
        } else {
            loadProfileViaFirebase();
        }
    }

    private void loadProfileViaFirebase() {
        mDatabase.child("users").child(currentUserId).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                if (!snapshot.exists()) {
                    setLoading(false);
                    Toast.makeText(MyProfileActivity.this, "Профиль не найден", Toast.LENGTH_SHORT).show();
                    return;
                }
                org.json.JSONObject user = new org.json.JSONObject();
                try {
                    user.put("username", snapshot.child("username").getValue(String.class));
                    user.put("nickname", snapshot.child("nickname").getValue(String.class));
                    user.put("phone", snapshot.child("phone").getValue(String.class));
                    user.put("about", snapshot.child("about").getValue(String.class));
                    user.put("birthDate", snapshot.child("birthDate").getValue(String.class));
                    Long by = snapshot.child("birthYear").getValue(Long.class);
                    if (by != null) user.put("birthYear", by);
                    Boolean sp = snapshot.child("showPhone").getValue(Boolean.class);
                    Boolean su = snapshot.child("showUsername").getValue(Boolean.class);
                    Boolean sa = snapshot.child("showAbout").getValue(Boolean.class);
                    Boolean sb = snapshot.child("showBirthYear").getValue(Boolean.class);
                    if (sp != null) user.put("showPhone", sp);
                    if (su != null) user.put("showUsername", su);
                    if (sa != null) user.put("showAbout", sa);
                    if (sb != null) user.put("showBirthYear", sb);
                    String legacyHex = snapshot.child("avatarRingColorHex").getValue(String.class);
                    String legacyId = snapshot.child("avatarRingColorId").getValue(String.class);
                    if (legacyHex != null && !legacyHex.isEmpty()) user.put("avatarRingColorHex", legacyHex);
                    if (legacyId != null && !legacyId.isEmpty()) user.put("avatarRingColorId", legacyId);
                } catch (Exception ignored) {}
                final org.json.JSONObject userFinal = user;
                mDatabase.child("publicProfile").child(currentUserId).addListenerForSingleValueEvent(new ValueEventListener() {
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
                        applyProfileFromJson(userFinal);
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        applyProfileFromJson(userFinal);
                    }
                });
            }

            @Override
            public void onCancelled(DatabaseError error) {
                setLoading(false);
            }
        });
    }

    private void applyProfileFromJson(org.json.JSONObject user) {
        setLoading(false);
        if (user == null) {
            Toast.makeText(this, "Профиль не найден", Toast.LENGTH_SHORT).show();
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

        String displayName = UsernameUtils.getDisplayName(nickname, username, getString(R.string.profile_title));
        nameText.setText(displayName);
        NicknameColorUi.apply(nameText, user.optString("nicknameColorHex", ""));

        String handle = null;
        if (username != null && !username.isEmpty() && !UsernameUtils.usernameLooksLikePhone(username)) {
            handle = UsernameUtils.formatUsername(username);
        }
        if (handle != null && !handle.isEmpty()) {
            handleText.setVisibility(View.VISIBLE);
            handleText.setText(handle);
        } else {
            handleText.setVisibility(View.GONE);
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

        MaterialCardView avatarCard = findViewById(R.id.avatar_container);
        AvatarRingUi.applyToCard(avatarCard, user);
    }

    private String formatPhone(String raw) {
        if (raw == null || raw.isEmpty()) return "";
        String clean = raw.replaceAll("\\D", "");
        if (clean.startsWith("7")) {
            return "+" + clean;
        }
        return clean;
    }

    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
    }
}

