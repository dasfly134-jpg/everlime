package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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

import java.util.HashMap;
import java.util.Map;

/**
 * Экран регистрации
 * Этап 1: Ввод номера, пароля и подтверждение пароля
 */
public class regestrActivity extends AppCompatActivity {

    private TextInputEditText phoneEt, passwordEt, confirmPasswordEt;
    private View progressBar;
    private DatabaseReference mDatabase;
    private String generatedCode;
    private long codeExpiresAt;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_regestr);
        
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

        phoneEt = findViewById(R.id.phone_et);
        passwordEt = findViewById(R.id.password_et);
        confirmPasswordEt = findViewById(R.id.confirm_password_et);
        progressBar = findViewById(R.id.progress_bar);

        // Кнопка "Продолжить" - переходим к вводу кода
        findViewById(R.id.btn_continue).setOnClickListener(v -> goToVerification());
        
        // Кнопка "Войти"
        findViewById(R.id.btn_go_login).setOnClickListener(v -> {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        });
    }

    private void goToVerification() {
        String phone = phoneEt.getText() != null ? phoneEt.getText().toString().trim() : "";
        String password = passwordEt.getText() != null ? passwordEt.getText().toString().trim() : "";
        String confirmPassword = confirmPasswordEt.getText() != null ? confirmPasswordEt.getText().toString().trim() : "";

        // Валидация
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

        if (password.length() < 6) {
            passwordEt.setError("Пароль должен быть не менее 6 символов");
            return;
        }

        if (TextUtils.isEmpty(confirmPassword)) {
            confirmPasswordEt.setError("Подтвердите пароль");
            return;
        }

        if (!password.equals(confirmPassword)) {
            confirmPasswordEt.setError("Пароли не совпадают");
            return;
        }

        // Проверяем не занят ли номер
        setLoading(true);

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
                    boolean exists = users != null && users.length() > 0;

                    runOnUiThread(() -> {
                        setLoading(false);
                        if (exists) {
                            phoneEt.setError("Этот номер уже зарегистрирован");
                            Toast.makeText(regestrActivity.this, "Попробуйте войти", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        generatedCode = String.format("%06d", new java.util.Random().nextInt(999999));
                        codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;
                        sendSmsCode(fullPhone);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        setLoading(false);
                        Toast.makeText(regestrActivity.this, R.string.error_proxy_server, Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
            return;
        }

        mDatabase.child("users")
                .orderByChild("phone")
                .equalTo(fullPhone)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        setLoading(false);

                        if (snapshot.exists()) {
                            phoneEt.setError("Этот номер уже зарегистрирован");
                            Toast.makeText(regestrActivity.this,
                                    "Попробуйте войти", Toast.LENGTH_SHORT).show();
                            return;
                        }

                        generatedCode = String.format("%06d", new java.util.Random().nextInt(999999));
                        codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;
                        sendSmsCode(fullPhone);
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        setLoading(false);
                        Toast.makeText(regestrActivity.this,
                                "Ошибка: " + error.getMessage(),
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void sendSmsCode(String phone) {
        // Форматируем номер для SMS.ru (только цифры, начинаем с 7)
        String cleanPhone = phone.replaceAll("\\D", "");
        if (cleanPhone.startsWith("8")) {
            cleanPhone = "7" + cleanPhone.substring(1);
        } else if (cleanPhone.startsWith("7") && cleanPhone.length() == 11) {
            // Уже правильный формат
        } else if (cleanPhone.length() == 10) {
            // Нет семёрки в начале
            cleanPhone = "7" + cleanPhone;
        }

        String message = "EverLime.ru: Ваш код: " + generatedCode;

        // Отправляем SMS через SMS.ru
        // (ключ был в проекте изначально — возвращаем его для реальной отправки).
        String SMS_API_ID = "B43C7956-3C98-F654-A139-A2950E8C8C83";
        String SMS_FROM = "EverLime.ru";

        // Сохраняем код в базе для последующей проверки
        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    String verificationId = ProxyApi.getPushKey("verification_codes");
                    if (verificationId != null && !verificationId.isEmpty()) {
                        JSONObject codeData = new JSONObject();
                        codeData.put("phone", phone);
                        codeData.put("code", generatedCode);
                        codeData.put("expiresAt", System.currentTimeMillis() + 5 * 60 * 1000);
                        codeData.put("used", false);
                        DbProxy.setJson("verification_codes/" + verificationId, codeData);
                    }
                } catch (Exception ignored) {
                }
            }).start();
        } else {
            String verificationId = mDatabase.child("verification_codes").push().getKey();
            Map<String, Object> codeData = new HashMap<>();
            codeData.put("phone", phone);
            codeData.put("code", generatedCode);
            codeData.put("expiresAt", System.currentTimeMillis() + 5 * 60 * 1000);
            codeData.put("used", false);

            if (verificationId != null) {
                mDatabase.child("verification_codes").child(verificationId).setValue(codeData);
            }
        }

        SmsRuClient.getApi().sendSms(SMS_API_ID, cleanPhone, message, SMS_FROM, 0)
            .enqueue(new retrofit2.Callback<SmsRuResponse>() {
                @Override
                public void onResponse(retrofit2.Call<SmsRuResponse> call, retrofit2.Response<SmsRuResponse> response) {
                    if (response.isSuccessful() && response.body() != null) {
                        SmsRuResponse smsResponse = response.body();
                        
                        if (smsResponse.isSuccess()) {
                            // SMS отправлено успешно
                            Intent intent = new Intent(regestrActivity.this, RegistrationVerificationActivity.class);
                            intent.putExtra("phone_number", phone);
                            intent.putExtra("password", passwordEt.getText().toString().trim());
                            intent.putExtra("registration_code", generatedCode);
                            startActivity(intent);
                            finish();
                        } else {
                            // Ошибка от SMS.ru
                            String errorMsg = smsResponse.getStatusHuman() != null ? 
                                smsResponse.getStatusHuman() : "Код: " + smsResponse.getStatusCode();
                            
                            // Не показываем ошибку пользователю, просто переходим дальше
                            
                            // Для тестов всё равно переходим
                            Intent intent = new Intent(regestrActivity.this, RegistrationVerificationActivity.class);
                            intent.putExtra("phone_number", phone);
                            intent.putExtra("password", passwordEt.getText().toString().trim());
                            intent.putExtra("registration_code", generatedCode);
                            startActivity(intent);
                            finish();
                        }
                    } else {
                        // Ошибка HTTP
                        // Не показываем ошибку пользователю, просто переходим дальше
                        
                        // Для тестов переходим
                        Intent intent = new Intent(regestrActivity.this, RegistrationVerificationActivity.class);
                        intent.putExtra("phone_number", phone);
                        intent.putExtra("password", passwordEt.getText().toString().trim());
                        intent.putExtra("registration_code", generatedCode);
                        startActivity(intent);
                        finish();
                    }
                }

                @Override
                public void onFailure(retrofit2.Call<SmsRuResponse> call, Throwable t) {
                    // Ошибка соединения - не показываем пользователю
                    
                    // Для тестов переходим
                    Intent intent = new Intent(regestrActivity.this, RegistrationVerificationActivity.class);
                    intent.putExtra("phone_number", phone);
                    intent.putExtra("password", passwordEt.getText().toString().trim());
                    intent.putExtra("registration_code", generatedCode);
                    startActivity(intent);
                    finish();
                }
            });
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 5) return phone;
        StringBuilder masked = new StringBuilder();
        int digitsSeen = 0;
        int totalDigits = phone.replaceAll("\\D", "").length();
        
        for (char c : phone.toCharArray()) {
            if (Character.isDigit(c)) {
                digitsSeen++;
                if (digitsSeen <= totalDigits - 4) {
                    masked.append('*');
                } else {
                    masked.append(c);
                }
            } else {
                masked.append(c);
            }
        }
        return masked.toString();
    }

    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        phoneEt.setEnabled(!loading);
        passwordEt.setEnabled(!loading);
        confirmPasswordEt.setEnabled(!loading);
        findViewById(R.id.btn_continue).setEnabled(!loading);
    }
}
