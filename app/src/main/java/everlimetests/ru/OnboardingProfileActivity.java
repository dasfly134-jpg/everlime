package everlimetests.ru;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Base64;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.CircleCrop;
import com.bumptech.glide.request.RequestOptions;
import com.google.android.gms.tasks.Task;
import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

public class OnboardingProfileActivity extends BaseActivity {

    private ImageView avatarImage;
    // usernameEt – Никнейм (произвольное имя), nicknameEt – Имя пользователя (handle без @)
    private TextInputEditText usernameEt, nicknameEt, aboutEt, birthDateEt;
    private View progressBar;
    private Uri selectedImageUri;
    private DatabaseReference mDatabase;
    private String currentUserId;

    private final ActivityResultLauncher<Intent> imagePickerLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    selectedImageUri = result.getData().getData();
                    if (selectedImageUri != null) {
                        Glide.with(this).load(selectedImageUri)
                                .apply(RequestOptions.bitmapTransform(new CircleCrop()))
                                .into(avatarImage);
                    }
                }
            }
    );

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_onboarding_profile);
        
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

        mDatabase = FirebaseDb.getInstance();

        // Получаем данные из Intent (при регистрации/входе)
        String phoneNumber = getIntent().getStringExtra("phone_number");

        avatarImage = findViewById(R.id.avatar_image);
        usernameEt = findViewById(R.id.username_et);
        nicknameEt = findViewById(R.id.nickname_et);
        aboutEt = findViewById(R.id.about_et);
        birthDateEt = findViewById(R.id.birth_date_et);
        progressBar = findViewById(R.id.progress_bar);

        ImageButton btnBack = findViewById(R.id.btn_back);
        ImageButton btnSave = findViewById(R.id.btn_save);

        // Берём текущего пользователя из SessionManager
        currentUserId = SessionManager.getCurrentUserId(this);
        if (currentUserId == null || currentUserId.isEmpty()) {
            // Нет активной сессии — возвращаем на экран входа
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        loadProfileIfExists();

        // Добавляем маску для даты рождения
        setupDateMask(birthDateEt);

        btnBack.setOnClickListener(v -> {
            // Если это новый пользователь - отменяем регистрацию
            if (phoneNumber != null) {
                startActivity(new Intent(this, LoginActivity.class));
            }
            finish();
        });
        findViewById(R.id.btn_change_avatar).setOnClickListener(v -> openImagePicker());
        findViewById(R.id.avatar_container).setOnClickListener(v -> openImagePicker());
        btnSave.setOnClickListener(v -> saveProfile(phoneNumber));
    }

    private void setupDateMask(android.widget.EditText editText) {
        editText.addTextChangedListener(new android.text.TextWatcher() {
            private boolean isUpdating;
            private String oldText = "";

            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
                oldText = s.toString();
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (isUpdating) return;

                String newText = s.toString().replaceAll("\\D", "");
                if (newText.length() > 8) newText = newText.substring(0, 8);

                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < newText.length(); i++) {
                    if (i == 2 || i == 4) {
                        if (i < newText.length()) sb.append(".");
                    }
                    sb.append(newText.charAt(i));
                }

                isUpdating = true;
                editText.setText(sb.toString());
                editText.setSelection(sb.toString().length());
                isUpdating = false;
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {}
        });
    }

    private boolean isValidBirthDate(String birthDate) {
        try {
            String[] parts = birthDate.split("\\.");
            if (parts.length != 3) return false;

            int day = Integer.parseInt(parts[0]);
            int month = Integer.parseInt(parts[1]);
            int year = Integer.parseInt(parts[2]);

            // Проверяем разумность значений
            if (day < 1 || day > 31) return false;
            if (month < 1 || month > 12) return false;
            if (year < 1900 || year > 2026) return false;

            // Проверяем что дата не позже 01.01.2026
            if (year > 2026) return false;
            if (year == 2026 && month > 1) return false;
            if (year == 2026 && month == 1 && day > 1) return false;

            // Проверяем корректность даты (например, 31.02 не существует)
            java.util.Calendar calendar = java.util.Calendar.getInstance();
            calendar.setLenient(false);
            calendar.set(year, month - 1, day);
            calendar.getTime(); // Бросит исключение если дата некорректна

            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void openImagePicker() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("image/*");
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        imagePickerLauncher.launch(Intent.createChooser(intent, getString(R.string.change_avatar)));
    }

    private void loadProfileIfExists() {
        setLoading(true);
        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    JSONObject user = DbProxy.getUser(currentUserId);
                    runOnUiThread(() -> {
                        setLoading(false);
                        if (user == null) return;
                        String displayName = user.optString("nickname", null);
                        String handle = user.optString("username", null);
                        String about = user.optString("about", null);
                        String birthDate = user.optString("birthDate", null);
                        String avatarBase64 = user.optString("avatarBase64", null);
                        if (displayName != null) usernameEt.setText(displayName);
                        if (handle != null) nicknameEt.setText(handle);
                        if (about != null) aboutEt.setText(about);
                        if (birthDate != null) birthDateEt.setText(birthDate);
                        if (avatarBase64 != null && !avatarBase64.isEmpty()) {
                            loadAvatarFromBase64(avatarBase64);
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(this::loadProfileIfExistsViaFirebase);
                }
            }).start();
            return;
        }
        loadProfileIfExistsViaFirebase();
    }

    private void loadProfileIfExistsViaFirebase() {
        mDatabase.child("users").child(currentUserId).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                setLoading(false);
                if (snapshot.exists()) {
                    // В базе: nickname = отображаемое имя, username = handle без @
                    String displayName = snapshot.child("nickname").getValue(String.class);
                    String handle = snapshot.child("username").getValue(String.class);
                    String about = snapshot.child("about").getValue(String.class);
                    String birthDate = snapshot.child("birthDate").getValue(String.class);
                    String avatarBase64 = snapshot.child("avatarBase64").getValue(String.class);

                    if (displayName != null) usernameEt.setText(displayName);
                    if (handle != null) nicknameEt.setText(handle);
                    if (about != null) aboutEt.setText(about);
                    if (birthDate != null) birthDateEt.setText(birthDate);
                    if (avatarBase64 != null && !avatarBase64.isEmpty()) {
                        loadAvatarFromBase64(avatarBase64);
                    }
                }
            }

            @Override
            public void onCancelled(DatabaseError error) {
                setLoading(false);
            }
        });
    }

    private void saveProfile(String phoneNumber) {
        // Никнейм (произвольное отображаемое имя)
        String displayName = usernameEt.getText().toString().trim();
        // Имя пользователя (handle, только латиница/цифры/_, без @, храним в нижнем регистре)
        String username = nicknameEt.getText().toString().trim().toLowerCase();
        String about = aboutEt.getText().toString().trim();
        String birthDate = birthDateEt.getText().toString().trim();

        if (TextUtils.isEmpty(displayName)) {
            usernameEt.setError("Введите имя");
            return;
        }

        if (TextUtils.isEmpty(username)) {
            usernameEt.setError("Введите имя пользователя");
            return;
        }

        // Валидация даты рождения
        if (!TextUtils.isEmpty(birthDate)) {
            if (!birthDate.matches("^\\d{2}\\.\\d{2}\\.\\d{4}$")) {
                birthDateEt.setError("Формат: ДД.ММ.ГГГГ");
                return;
            }
            if (!isValidBirthDate(birthDate)) {
                birthDateEt.setError("Дата не может быть позже 01.01.2026");
                return;
            }
        }

        usernameEt.setError(null);
        nicknameEt.setError(null);
        birthDateEt.setError(null);

        setLoading(true);
        String avatarBase64 = selectedImageUri != null ? compressAndEncodeImage(selectedImageUri) : null;

        // Для новых и существующих пользователей:
        // проверяем уникальность имени пользователя (username) и обновляем профиль по currentUserId.
        checkNicknameAndSave(displayName, username, about, birthDate, avatarBase64);
    }

    // displayName – никнейм (произвольное имя), username – имя пользователя (handle, уникальное)
    private void checkNicknameAndSave(String displayName, String username, String about, String birthDate, String avatarBase64) {
        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    Object existing = ProxyApi.getValue("usernames_lookup/" + username);
                    String existingUserId = existing instanceof String ? (String) existing : null;
                    if (existingUserId != null && !existingUserId.equals(currentUserId)) {
                        runOnUiThread(() -> {
                            setLoading(false);
                            nicknameEt.setError(getString(R.string.error_username_taken));
                            Toast.makeText(OnboardingProfileActivity.this, R.string.error_username_taken, Toast.LENGTH_SHORT).show();
                        });
                        return;
                    }
                    saveToDatabaseProxy(displayName, username, about, birthDate, avatarBase64);
                } catch (Exception e) {
                    runOnUiThread(() -> checkNicknameAndSaveViaFirebase(displayName, username, about, birthDate, avatarBase64));
                }
            }).start();
            return;
        }
        checkNicknameAndSaveViaFirebase(displayName, username, about, birthDate, avatarBase64);
    }

    private void checkNicknameAndSaveViaFirebase(String displayName, String username, String about, String birthDate, String avatarBase64) {
        DatabaseReference lookupRef = mDatabase.child("usernames_lookup").child(username);
        lookupRef.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot ds) {
                String existingUserId = ds.getValue(String.class);
                if (existingUserId != null && !existingUserId.equals(currentUserId)) {
                    setLoading(false);
                    nicknameEt.setError(getString(R.string.error_username_taken));
                    Toast.makeText(OnboardingProfileActivity.this, R.string.error_username_taken, Toast.LENGTH_SHORT).show();
                    return;
                }
                saveToDatabase(displayName, username, about, birthDate, avatarBase64);
            }

            @Override
            public void onCancelled(DatabaseError e) {
                setLoading(false);
                Toast.makeText(OnboardingProfileActivity.this, "Error", Toast.LENGTH_SHORT).show();
            }
        });
    }

    private String compressAndEncodeImage(Uri uri) {
        try {
            InputStream is = getContentResolver().openInputStream(uri);
            if (is == null) return null;

            Bitmap original = BitmapFactory.decodeStream(is);
            is.close();
            if (original == null) return null;

            int maxSize = 512;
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

    private void loadAvatarFromBase64(String base64) {
        try {
            byte[] bytes = Base64.decode(base64, Base64.DEFAULT);
            Glide.with(this).load(bytes)
                    .apply(RequestOptions.bitmapTransform(new CircleCrop()))
                    .into(avatarImage);
        } catch (Exception ignored) {}
    }

    // Создание нового пользователя с номером и паролем теперь делается
    // на этапе RegistrationVerificationActivity.registerUser().
    // В онбординге мы только дополняем/обновляем профиль.

    // displayName – никнейм (произвольное имя), username – имя пользователя (handle)
    private void saveToDatabase(String displayName, String username, String about, String birthDate, String avatarBase64) {
        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    saveToDatabaseProxy(displayName, username, about, birthDate, avatarBase64);
                } catch (Exception e) {
                    runOnUiThread(() -> saveToDatabaseViaFirebase(displayName, username, about, birthDate, avatarBase64));
                }
            }).start();
            return;
        }
        saveToDatabaseViaFirebase(displayName, username, about, birthDate, avatarBase64);
    }

    private void saveToDatabaseProxy(String displayName, String username, String about, String birthDate, String avatarBase64) throws Exception {
        JSONObject current = DbProxy.getUser(currentUserId);
        String oldUsername = current != null ? current.optString("username", null) : null;
        if (oldUsername != null) oldUsername = oldUsername.trim().toLowerCase();

        JSONObject userUpdates = new JSONObject();
        userUpdates.put("nickname", displayName);
        userUpdates.put("username", username);
        userUpdates.put("about", about);
        if (!TextUtils.isEmpty(birthDate)) {
            userUpdates.put("birthDate", birthDate);
        }
        if (avatarBase64 != null) userUpdates.put("avatarBase64", avatarBase64);
        userUpdates.put("updatedAt", System.currentTimeMillis());

        DbProxy.updateJson("users/" + currentUserId, userUpdates);
        DbProxy.setValue("usernames_lookup/" + username, currentUserId);
        if (oldUsername != null && !oldUsername.equals(username)) {
            DbProxy.setValue("usernames_lookup/" + oldUsername, null);
        }
        runOnUiThread(this::finishSave);
    }

    private void saveToDatabaseViaFirebase(String displayName, String username, String about, String birthDate, String avatarBase64) {
        mDatabase.child("users").child(currentUserId).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                // Сохраняем старое имя пользователя (handle), чтобы обновить usernames_lookup
                String raw = snapshot.child("username").getValue(String.class);
                final String oldUsername = raw != null ? raw.trim().toLowerCase() : null;

                Map<String, Object> userUpdates = new HashMap<>();
                // В базе: nickname = отображаемое имя, username = handle
                userUpdates.put("nickname", displayName);
                userUpdates.put("username", username);
                userUpdates.put("about", about);
                if (!TextUtils.isEmpty(birthDate)) {
                    userUpdates.put("birthDate", birthDate);
                }
                if (avatarBase64 != null) userUpdates.put("avatarBase64", avatarBase64);
                userUpdates.put("updatedAt", System.currentTimeMillis());

                mDatabase.child("users").child(currentUserId).updateChildren(userUpdates)
                        .addOnSuccessListener(aVoid -> {
                            Task<?> setTask = mDatabase.child("usernames_lookup").child(username).setValue(currentUserId);
                            if (oldUsername != null && !oldUsername.equals(username)) {
                                setTask.addOnSuccessListener(__ ->
                                        mDatabase.child("usernames_lookup").child(oldUsername).removeValue()
                                                .addOnCompleteListener(t -> finishSave()));
                            } else {
                                setTask.addOnCompleteListener(t -> finishSave());
                            }
                        })
                        .addOnFailureListener(e -> {
                            setLoading(false);
                            Toast.makeText(OnboardingProfileActivity.this, "Ошибка сохранения", Toast.LENGTH_SHORT).show();
                        });
            }

            @Override
            public void onCancelled(DatabaseError error) {
                setLoading(false);
            }
        });
    }

    private void finishSave() {
        setLoading(false);
        Toast.makeText(this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
        selectedImageUri = null;
        startActivity(new Intent(this, MainActivity.class));
        finish();
    }

    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        findViewById(R.id.btn_save).setEnabled(!loading);
    }
}

