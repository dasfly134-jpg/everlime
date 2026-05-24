package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.DatabaseReference;

import java.util.HashMap;
import java.util.Map;

/**
 * Экран подтверждения кода при регистрации
 */
public class RegistrationVerificationActivity extends AppCompatActivity {

    private TextInputEditText codeInput;
    private TextView descriptionText;
    private Button btnVerify, btnResend;
    private ProgressBar progressBar;
    private ImageButton btnBack;

    private String phoneNumber;
    private String password;
    private String expectedCode;
    private long codeExpiresAt;

    private DatabaseReference mDatabase;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_verification);

        // Обработка системных отступов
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

        // Получаем данные из Intent
        phoneNumber = getIntent().getStringExtra("phone_number");
        password = getIntent().getStringExtra("password");
        expectedCode = getIntent().getStringExtra("registration_code");
        
        if (phoneNumber == null || expectedCode == null) {
            Toast.makeText(this, "Ошибка регистрации", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;

        // Инициализация view
        codeInput = findViewById(R.id.verification_code_input);
        descriptionText = findViewById(R.id.verification_description);
        btnVerify = findViewById(R.id.btn_verify);
        btnResend = findViewById(R.id.btn_resend_code);
        progressBar = findViewById(R.id.progress_bar);
        btnBack = findViewById(R.id.btn_back);

        // Настраиваем UI для регистрации
        descriptionText.setText("Код отправлен на номер:\n" + maskPhone(phoneNumber));

        // Кнопка назад
        btnBack.setOnClickListener(v -> finish());

        // Кнопка подтверждения
        btnVerify.setOnClickListener(v -> verifyCode());

        // Кнопка повторной отправки
        btnResend.setOnClickListener(v -> resendCode());
    }

    private void verifyCode() {
        String code = codeInput.getText() != null ? codeInput.getText().toString().trim() : "";

        if (code.isEmpty()) {
            codeInput.setError("Введите код");
            return;
        }

        if (code.length() != 6) {
            codeInput.setError("Код должен содержать 6 цифр");
            return;
        }

        // Проверяем не истёк ли код
        if (System.currentTimeMillis() > codeExpiresAt) {
            codeInput.setError("Срок действия кода истёк. Запросите новый.");
            return;
        }

        // Проверяем код
        if (!code.equals(expectedCode)) {
            codeInput.setError("Неверный код");
            return;
        }

        // Код верный - регистрируем пользователя
        setLoading(true);
        registerUser();
    }

    private void registerUser() {
        // Создаём запись пользователя в базе
        String userId = mDatabase.child("users").push().getKey();
        
        Map<String, Object> userData = new HashMap<>();
        userData.put("phone", phoneNumber);
        // Храним только хеш пароля, а не сам пароль.
        userData.put("password", PasswordUtils.hashPassword(password));
        userData.put("createdAt", System.currentTimeMillis());
        userData.put("showPhone", true);
        userData.put("showUsername", true);
        userData.put("showAbout", true);
        userData.put("showBirthYear", true);

        if (userId == null) {
            setLoading(false);
            Toast.makeText(this, "Ошибка регистрации", Toast.LENGTH_SHORT).show();
            return;
        }

        mDatabase.child("users").child(userId).setValue(userData)
            .addOnSuccessListener(aVoid -> {
                new Thread(() -> EmeraldWalletHelper.bootstrapIfNeeded(RegistrationVerificationActivity.this, userId)).start();
                // Успешно зарегистрирован - сохраняем сессию и идём на заполнение профиля
                SessionManager.setCurrentUserId(RegistrationVerificationActivity.this, userId);
                FcmTokenRegistrar.registerCurrentToken(RegistrationVerificationActivity.this);
                goToOnboarding();
            })
            .addOnFailureListener(e -> {
                setLoading(false);
                Toast.makeText(this, "Ошибка: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            });
    }

    private void goToOnboarding() {
        // Сначала показываем необязательный экран привязки почты (та же тема), затем — онбординг.
        // userId уже сохранён в SessionManager.
        Intent intent = new Intent(this, OptionalEmailBindActivity.class);
        intent.putExtra("phone_number", phoneNumber);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void resendCode() {
        // Проверяем можно ли отправить код повторно
        if (codeExpiresAt > System.currentTimeMillis()) {
            long remainingSeconds = (codeExpiresAt - System.currentTimeMillis()) / 1000;
            Toast.makeText(this,
                "Код ещё действителен. Подождите " + remainingSeconds + " сек.",
                Toast.LENGTH_SHORT).show();
            return;
        }

        // Перегенерируем код
        expectedCode = String.format("%06d", new java.util.Random().nextInt(999999));
        codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;
        
        // Отправляем SMS повторно (с защитой от отсутствия реального API‑ключа)
        String cleanPhone = phoneNumber.replaceAll("\\D", "");
        if (cleanPhone.startsWith("8")) {
            cleanPhone = "7" + cleanPhone.substring(1);
        }

        String message = "EverLime.ru: Ваш код регистрации: " + expectedCode;
        // Возвращаем реальную отправку SMS.ru как было раньше.
        String SMS_API_ID = "B43C7956-3C98-F654-A139-A2950E8C8C83";
        String SMS_FROM = "EverLime.ru";

        SmsRuClient.getApi().sendSms(SMS_API_ID, cleanPhone, message, SMS_FROM, 0)
            .enqueue(new retrofit2.Callback<SmsRuResponse>() {
                @Override
                public void onResponse(retrofit2.Call<SmsRuResponse> call, retrofit2.Response<SmsRuResponse> response) {
                    if (response.isSuccessful() && response.body() != null && response.body().isSuccess()) {
                        Toast.makeText(RegistrationVerificationActivity.this,
                            "Код отправлен повторно",
                            Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(RegistrationVerificationActivity.this,
                            "Не удалось отправить код, попробуйте позже",
                            Toast.LENGTH_LONG).show();
                    }
                }

                @Override
                public void onFailure(retrofit2.Call<SmsRuResponse> call, Throwable t) {
                    Toast.makeText(RegistrationVerificationActivity.this,
                        "Ошибка отправки кода, проверьте интернет",
                        Toast.LENGTH_LONG).show();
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
        codeInput.setEnabled(!loading);
        btnVerify.setEnabled(!loading);
        btnResend.setEnabled(!loading);
    }
}
