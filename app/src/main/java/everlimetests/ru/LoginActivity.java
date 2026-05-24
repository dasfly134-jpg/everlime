package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import org.json.JSONObject;

/**
 * Экран входа по номеру телефона и паролю
 * Этап 1: Ввод номера и пароля
 */
public class LoginActivity extends AppCompatActivity {

    private TextInputEditText phoneEt, passwordEt;
    private View progressBar;
    private DatabaseReference mDatabase;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_login);
        
        // Обработка системных отступов
        View root = findViewById(R.id.main);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            int top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top;
            int bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom;
            v.setPadding(
                insets.getInsets(WindowInsetsCompat.Type.systemBars()).left,
                0,
                insets.getInsets(WindowInsetsCompat.Type.systemBars()).right,
                bottom
            );
            return WindowInsetsCompat.CONSUMED;
        });

        mDatabase = FirebaseDb.getInstance();
        
        // Если в SessionManager уже есть userId — сразу идём в главный экран.
        if (SessionManager.isLoggedIn(this)) {
            startActivity(new Intent(this, MainActivity.class));
            finish();
            return;
        }

        phoneEt = findViewById(R.id.phone_et);
        passwordEt = findViewById(R.id.password_et);
        progressBar = findViewById(R.id.progress_bar);

        // Кнопка "Войти" - проверяем номер и пароль
        findViewById(R.id.btn_login).setOnClickListener(v -> loginWithPhoneAndPassword());
        
        // Кнопка "Зарегистрироваться"
        findViewById(R.id.btn_go_register).setOnClickListener(v ->
                startActivity(new Intent(this, regestrActivity.class)));
    }

    private void loginWithPhoneAndPassword() {
        String phone = phoneEt.getText() != null ? phoneEt.getText().toString().trim() : "";
        String password = passwordEt.getText() != null ? passwordEt.getText().toString().trim() : "";
        
        if (TextUtils.isEmpty(phone)) {
            phoneEt.setError("Введите номер");
            return;
        }
        
        // Убираем префикс +7 для проверки (он уже есть в подсказке)
        String cleanPhone = phone.replace("+7", "").replace("+", "").replaceAll("\\D", "");
        
        if (cleanPhone.length() < 10) {
            phoneEt.setError("Неверный формат номера");
            return;
        }
        
        // Формируем полный номер
        String fullPhone = "+7" + cleanPhone;
        
        if (TextUtils.isEmpty(password)) {
            passwordEt.setError("Введите пароль");
            return;
        }

        setLoading(true);

        // Если прокси настроен — делаем поиск через VPS (без VPN).
        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    JSONObject q = new JSONObject();
                    q.put("path", "users");
                    q.put("orderByChild", "phone");
                    q.put("equalTo", fullPhone);
                    q.put("limitToFirst", 1);

                    JSONObject res = ProxyApi.postJsonEndpoint("/rtdb/query", q);
                    Object value = res != null ? res.opt("value") : null;
                    JSONObject users = value instanceof JSONObject ? (JSONObject) value : null;

                    if (users == null || users.length() == 0) {
                        runOnUiThread(() -> {
                            setLoading(false);
                            phoneEt.setError("Аккаунт с таким номером не существует");
                            Toast.makeText(LoginActivity.this, "Сначала зарегистрируйтесь", Toast.LENGTH_SHORT).show();
                        });
                        return;
                    }

                    String userId = null;
                    JSONObject user = null;
                    java.util.Iterator<String> it = users.keys();
                    if (it.hasNext()) {
                        userId = it.next();
                        user = users.optJSONObject(userId);
                    }

                    final String finalUserId = userId;
                    final JSONObject finalUser = user;

                    runOnUiThread(() -> {
                        setLoading(false);
                        if (finalUserId == null || finalUser == null) {
                            Toast.makeText(LoginActivity.this, R.string.error_proxy_server, Toast.LENGTH_SHORT).show();
                            return;
                        }

                        String storedPasswordHash = finalUser.optString("password", null);
                        String email = finalUser.optString("email", null);
                        boolean emailVerified = finalUser.optBoolean("emailVerified", false);

                        if (storedPasswordHash == null || !PasswordUtils.verifyPassword(password, storedPasswordHash)) {
                            passwordEt.setError("Неверный пароль");
                            return;
                        }

                        String emailForVerification = (email != null && !email.isEmpty() && emailVerified) ? email : null;

                        Intent intent = new Intent(LoginActivity.this, VerificationActivity.class);
                        intent.putExtra("phone_number", fullPhone);
                        intent.putExtra("email", emailForVerification);
                        intent.putExtra("user_id", finalUserId);
                        startActivity(intent);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        Toast.makeText(LoginActivity.this, R.string.error_proxy_server, Toast.LENGTH_SHORT).show();
                        loginWithPhoneAndPasswordViaFirebase(fullPhone, password);
                    });
                }
            }).start();
            return;
        }

        loginWithPhoneAndPasswordViaFirebase(fullPhone, password);
    }

    /** Прямой запрос к Firebase (VPN / прокси недоступен). */
    private void loginWithPhoneAndPasswordViaFirebase(String fullPhone, String password) {
        mDatabase.child("users")
                .orderByChild("phone")
                .equalTo(fullPhone)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        setLoading(false);

                        if (!snapshot.exists()) {
                            phoneEt.setError("Аккаунт с таким номером не существует");
                            Toast.makeText(LoginActivity.this,
                                    "Сначала зарегистрируйтесь", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        for (DataSnapshot userSnapshot : snapshot.getChildren()) {
                            String storedPasswordHash = userSnapshot.child("password").getValue(String.class);
                            String email = userSnapshot.child("email").getValue(String.class);
                            Boolean emailVerified = userSnapshot.child("emailVerified").getValue(Boolean.class);
                            String userId = userSnapshot.getKey();

                            if (storedPasswordHash == null || !PasswordUtils.verifyPassword(password, storedPasswordHash)) {
                                passwordEt.setError("Неверный пароль");
                                return;
                            }

                            String emailForVerification = (email != null && !email.isEmpty() && Boolean.TRUE.equals(emailVerified))
                                    ? email
                                    : null;

                            Intent intent = new Intent(LoginActivity.this, VerificationActivity.class);
                            intent.putExtra("phone_number", fullPhone);
                            intent.putExtra("email", emailForVerification);
                            intent.putExtra("user_id", userId);
                            startActivity(intent);
                            return;
                        }
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        setLoading(false);
                        Toast.makeText(LoginActivity.this,
                                "Ошибка: " + error.getMessage(),
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        phoneEt.setEnabled(!loading);
        passwordEt.setEnabled(!loading);
        findViewById(R.id.btn_login).setEnabled(!loading);
    }
}
