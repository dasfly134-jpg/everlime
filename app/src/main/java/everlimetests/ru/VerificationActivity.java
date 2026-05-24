package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import org.json.JSONObject;

import java.util.HashMap;
import java.util.Map;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Экран подтверждения входа кодом из SMS/Email
 */
public class VerificationActivity extends AppCompatActivity {

    private static final String RESEND_API_KEY = BuildConfig.RESEND_API_KEY;
    private static final String FROM_EMAIL = "EverLime <Verification@everlime.ru>";
    
    // SMS.ru конфигурация
    private static final String SMS_API_ID = "B43C7956-3C98-F654-A139-A2950E8C8C83";
    private static final String SMS_FROM = "EverLime.ru";
    
    private TextInputEditText codeInput;
    private TextView descriptionText;
    private Button btnVerify, btnResend;
    private ProgressBar progressBar;
    private ImageButton btnBack;

    private String phoneNumber;
    private String email;
    private boolean hasEmail;
    private String generatedCode;
    private long codeExpiresAt;

    private FirebaseAuth mAuth;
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

        mAuth = FirebaseAuth.getInstance();
        mDatabase = FirebaseDb.getInstance();

        // Получаем данные из Intent
        phoneNumber = getIntent().getStringExtra("phone_number");
        email = getIntent().getStringExtra("email");
        
        if (phoneNumber == null) {
            Toast.makeText(this, "Ошибка: номер не передан", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        // Инициализация view
        codeInput = findViewById(R.id.verification_code_input);
        descriptionText = findViewById(R.id.verification_description);
        btnVerify = findViewById(R.id.btn_verify);
        btnResend = findViewById(R.id.btn_resend_code);
        progressBar = findViewById(R.id.progress_bar);
        btnBack = findViewById(R.id.btn_back);

        // Кнопка назад
        btnBack.setOnClickListener(v -> finish());

        // Проверяем есть ли email - если есть то показываем email верификацию
        if (email != null && !email.isEmpty()) {
            hasEmail = true;
            showEmailVerification();
        } else {
            hasEmail = false;
            showSmsVerification();
        }

        // Кнопка подтверждения
        btnVerify.setOnClickListener(v -> verifyCode());

        // Кнопка повторной отправки
        btnResend.setOnClickListener(v -> resendCode());
        
        // Запрашиваем код из базы (для входа)
        // Для регистрации код уже сохранён в regestrActivity
        loadVerificationCode();
    }

    private void loadVerificationCode() {
        // Если прокси настроен — получаем код через VPS (без VPN).
        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    JSONObject q = new JSONObject();
                    q.put("path", "verification_codes");
                    q.put("orderByChild", "phone");
                    q.put("equalTo", phoneNumber);
                    q.put("limitToLast", 1);
                    JSONObject res = ProxyApi.postJsonEndpoint("/rtdb/query", q);
                    Object value = res != null ? res.opt("value") : null;
                    JSONObject root = value instanceof JSONObject ? (JSONObject) value : null;

                    if (root != null && root.length() > 0) {
                        String anyKey = root.keys().next();
                        JSONObject codeObj = root.optJSONObject(anyKey);
                        if (codeObj != null) {
                            String code = codeObj.optString("code", null);
                            long expiresAt = codeObj.optLong("expiresAt", 0L);
                            if (code != null && expiresAt > System.currentTimeMillis()) {
                                generatedCode = code;
                                codeExpiresAt = expiresAt;
                                return;
                            }
                        }
                    }

                    // Нет кода или истёк — создаём новый и сохраняем через прокси
                    generatedCode = String.format("%06d", new java.util.Random().nextInt(999999));
                    codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;
                    try {
                        String verificationId = ProxyApi.getPushKey("verification_codes");
                        if (verificationId != null && !verificationId.isEmpty()) {
                            JSONObject codeData = new JSONObject();
                            codeData.put("phone", phoneNumber);
                            codeData.put("code", generatedCode);
                            codeData.put("expiresAt", codeExpiresAt);
                            codeData.put("used", false);
                            DbProxy.setJson("verification_codes/" + verificationId, codeData);
                        }
                    } catch (Exception ignored) {}

                    runOnUiThread(() -> {
                        if (hasEmail && email != null) sendCodeViaEmail();
                        else sendCodeViaSms();
                    });
                } catch (Exception e) {
                    generatedCode = String.format("%06d", new java.util.Random().nextInt(999999));
                    codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;
                }
            }).start();
            return;
        }

        mDatabase.child("verification_codes")
                .orderByChild("phone")
                .equalTo(phoneNumber)
                .limitToLast(1)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        if (snapshot.exists()) {
                            for (DataSnapshot codeSnapshot : snapshot.getChildren()) {
                                String code = codeSnapshot.child("code").getValue(String.class);
                                Long expiresAt = codeSnapshot.child("expiresAt").getValue(Long.class);

                                if (code != null && expiresAt != null && expiresAt > System.currentTimeMillis()) {
                                    generatedCode = code;
                                    codeExpiresAt = expiresAt;
                                    return;
                                }
                            }
                        }

                        generatedCode = String.format("%06d", new java.util.Random().nextInt(999999));
                        codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;

                        String verificationId = mDatabase.child("verification_codes").push().getKey();
                        Map<String, Object> codeData = new HashMap<>();
                        codeData.put("phone", phoneNumber);
                        codeData.put("code", generatedCode);
                        codeData.put("expiresAt", codeExpiresAt);
                        codeData.put("used", false);

                        if (verificationId != null) {
                            mDatabase.child("verification_codes").child(verificationId).setValue(codeData);
                        }

                        if (hasEmail && email != null) {
                            sendCodeViaEmail();
                        } else {
                            sendCodeViaSms();
                        }
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        generatedCode = String.format("%06d", new java.util.Random().nextInt(999999));
                        codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;
                    }
                });
    }

    private void showEmailVerification() {
        String maskedEmail = maskEmail(email);
        descriptionText.setText("Код отправлен на email:\n" + maskedEmail);
        sendCodeViaEmail();
    }

    private void showSmsVerification() {
        String maskedPhone = maskPhone(phoneNumber);
        descriptionText.setText("Код отправлен на номер:\n" + maskedPhone);
        sendCodeViaSms();
    }

    private void sendCodeViaEmail() {
        // Генерируем 6-значный код
        generatedCode = String.format("%06d", new java.util.Random().nextInt(999999));
        codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000; // 5 минут

        String subject = "🔐 Код подтверждения входа - EverLime";
        String htmlContent = createEmailHtml(generatedCode, "вход в аккаунт");
        String textContent = "Ваш код подтверждения для входа в EverLime: " + generatedCode;

        ResendRequest request = new ResendRequest(FROM_EMAIL, email, subject, htmlContent, textContent);

        // Если ключ не настроен — просто выходим без отправки (без показа кода).
        if (RESEND_API_KEY == null || RESEND_API_KEY.isEmpty()) {
            return;
        }

        ResendClient.getApi().sendEmail("Bearer " + RESEND_API_KEY, request)
            .enqueue(new Callback<ResendResponse>() {
                @Override
                public void onResponse(Call<ResendResponse> call, Response<ResendResponse> response) {
                    if (response.isSuccessful()) {
                        Toast.makeText(VerificationActivity.this,
                            "Код отправлен на email",
                            Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(VerificationActivity.this,
                            "Ошибка отправки кода",
                            Toast.LENGTH_SHORT).show();
                    }
                }

                @Override
                public void onFailure(Call<ResendResponse> call, Throwable t) {
                    Toast.makeText(VerificationActivity.this,
                        "Ошибка сети: " + t.getMessage(),
                        Toast.LENGTH_SHORT).show();
                }
            });
    }

    private void sendCodeViaSms() {
        // Генерируем 6-значный код
        generatedCode = String.format("%06d", new java.util.Random().nextInt(999999));
        codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;

        // Форматируем номер для SMS.ru (убираем +)
        String cleanPhone = phoneNumber.replaceAll("\\D", "");
        if (cleanPhone.startsWith("8")) {
            cleanPhone = "7" + cleanPhone.substring(1);
        }

        String message = "EverLime: Ваш код подтверждения: " + generatedCode;

        // Отправляем SMS через SMS.ru
        SmsRuClient.getApi().sendSms(SMS_API_ID, cleanPhone, message, SMS_FROM, 0)
            .enqueue(new Callback<SmsRuResponse>() {
                @Override
                public void onResponse(Call<SmsRuResponse> call, Response<SmsRuResponse> response) {
                    if (response.isSuccessful() && response.body() != null) {
                        SmsRuResponse smsResponse = response.body();
                        
                        if (smsResponse.isSuccess()) {
                            String maskedPhone = maskPhone(phoneNumber);
                            Toast.makeText(VerificationActivity.this,
                                "Код отправлен на " + maskedPhone,
                                Toast.LENGTH_SHORT).show();
                        } else {
                            // Ошибка от SMS.ru
                            String errorMsg = smsResponse.getStatusHuman() != null ? 
                                smsResponse.getStatusHuman() : "Ошибка: " + smsResponse.getStatusCode();
                            Toast.makeText(VerificationActivity.this,
                                "Ошибка отправки SMS: " + errorMsg,
                                Toast.LENGTH_LONG).show();
                        }
                    } else {
                        Toast.makeText(VerificationActivity.this,
                            "Ошибка сети: " + response.code(),
                            Toast.LENGTH_SHORT).show();
                    }
                }

                @Override
                public void onFailure(Call<SmsRuResponse> call, Throwable t) {
                    Toast.makeText(VerificationActivity.this,
                        "Ошибка сети: " + t.getMessage(),
                        Toast.LENGTH_SHORT).show();
                }
            });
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
        if (code.equals(generatedCode)) {
            // Код верный - выполняем вход
            setLoading(true);
            performLogin();
        } else {
            // Код неверный
            codeInput.setError("Неверный код");
        }
    }

    private void performLogin() {
        // На этапе входа у нас должен быть userId из LoginActivity.
        final String explicitUserId = getIntent().getStringExtra("user_id");

        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    JSONObject q = new JSONObject();
                    q.put("path", "users");
                    q.put("orderByChild", "phone");
                    q.put("equalTo", phoneNumber);
                    q.put("limitToFirst", 1);
                    JSONObject res = ProxyApi.postJsonEndpoint("/rtdb/query", q);
                    Object value = res != null ? res.opt("value") : null;
                    JSONObject users = value instanceof JSONObject ? (JSONObject) value : null;

                    String resolvedUserId = explicitUserId;
                    JSONObject user = null;
                    if (users != null && users.length() > 0) {
                        String k = users.keys().next();
                        if (resolvedUserId == null) resolvedUserId = k;
                        user = users.optJSONObject(k);
                    }

                    final String finalResolvedUserId = resolvedUserId;
                    final JSONObject finalUser = user;

                    runOnUiThread(() -> {
                        setLoading(false);
                        if (finalResolvedUserId == null) {
                            startActivity(new Intent(VerificationActivity.this, regestrActivity.class)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                            finish();
                            return;
                        }

                        SessionManager.setCurrentUserId(VerificationActivity.this, finalResolvedUserId);
                        FcmTokenRegistrar.registerCurrentToken(VerificationActivity.this);

                        boolean hasProfile = false;
                        if (finalUser != null) {
                            String username = finalUser.optString("username", "");
                            String nickname = finalUser.optString("nickname", "");
                            hasProfile = (!username.isEmpty()) || (!nickname.isEmpty());
                        }

                        if (hasProfile) {
                            Intent intent = new Intent(VerificationActivity.this, MainActivity.class);
                            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                            startActivity(intent);
                            finish();
                        } else {
                            Intent intent = new Intent(VerificationActivity.this, OnboardingProfileActivity.class);
                            intent.putExtra("phone_number", phoneNumber);
                            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                            startActivity(intent);
                            finish();
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        Toast.makeText(VerificationActivity.this, R.string.error_proxy_server, Toast.LENGTH_SHORT).show();
                        performLoginViaFirebaseRtdb();
                    });
                }
            }).start();
            return;
        }

        performLoginViaFirebaseRtdb();
    }

    /** Вход после кода: чтение users по телефону напрямую из Firebase (если прокси недоступен). */
    private void performLoginViaFirebaseRtdb() {
        final String explicitUserId = getIntent().getStringExtra("user_id");
        setLoading(true);
        mDatabase.child("users")
                .orderByChild("phone")
                .equalTo(phoneNumber)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        setLoading(false);

                        String resolvedUserId = explicitUserId;
                        DataSnapshot userSnapshot = null;

                        if (snapshot.exists()) {
                            for (DataSnapshot ds : snapshot.getChildren()) {
                                userSnapshot = ds;
                                if (resolvedUserId == null) {
                                    resolvedUserId = ds.getKey();
                                }
                                break;
                            }
                        }

                        if (resolvedUserId == null) {
                            startActivity(new Intent(VerificationActivity.this, regestrActivity.class)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                            finish();
                            return;
                        }

                        SessionManager.setCurrentUserId(VerificationActivity.this, resolvedUserId);
                        FcmTokenRegistrar.registerCurrentToken(VerificationActivity.this);

                        boolean hasProfile = false;
                        if (userSnapshot != null) {
                            String username = userSnapshot.child("username").getValue(String.class);
                            String nickname = userSnapshot.child("nickname").getValue(String.class);
                            hasProfile = (username != null && !username.isEmpty())
                                    || (nickname != null && !nickname.isEmpty());
                        }

                        if (hasProfile) {
                            Intent intent = new Intent(VerificationActivity.this, MainActivity.class);
                            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                            startActivity(intent);
                            finish();
                        } else {
                            Intent intent = new Intent(VerificationActivity.this, OnboardingProfileActivity.class);
                            intent.putExtra("phone_number", phoneNumber);
                            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                            startActivity(intent);
                            finish();
                        }
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        setLoading(false);
                        Toast.makeText(VerificationActivity.this, R.string.error_network, Toast.LENGTH_SHORT).show();
                    }
                });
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

        // Отправляем код повторно
        if (hasEmail && email != null) {
            sendCodeViaEmail();
        } else {
            sendCodeViaSms();
        }
        Toast.makeText(this, "Код отправлен повторно", Toast.LENGTH_SHORT).show();
    }

    private String createEmailHtml(String code, String action) {
        return "<html>" +
            "<head>" +
            "<meta charset='UTF-8'>" +
            "<style>" +
            "body { font-family: 'Segoe UI', Arial, sans-serif; padding: 30px; background-color: #f5f5f5; margin: 0; }" +
            ".container { max-width: 500px; margin: 0 auto; background: white; border-radius: 12px; overflow: hidden; box-shadow: 0 4px 12px rgba(0,0,0,0.1); }" +
            ".header { background: linear-gradient(135deg, #8BC34A 0%, #51B648 100%); padding: 30px; text-align: center; }" +
            ".header h1 { color: white; margin: 0; font-size: 24px; }" +
            ".content { padding: 30px; }" +
            ".code-box { background: #f0f0f0; border-radius: 8px; padding: 20px; text-align: center; margin: 20px 0; }" +
            ".code { font-size: 32px; font-weight: bold; color: #4CAF50; letter-spacing: 8px; font-family: monospace; }" +
            ".info { color: #666; font-size: 14px; line-height: 1.6; }" +
            ".footer { background: #f8f8f8; padding: 20px; text-align: center; color: #999; font-size: 12px; }" +
            "</style>" +
            "</head>" +
            "<body>" +
            "<div class='container'>" +
            "<div class='header'>" +
            "<h1>🛡️ EverLime</h1>" +
            "</div>" +
            "<div class='content'>" +
            "<p class='info'>Здравствуйте!</p>" +
            "<p class='info'>Вы пытаетесь войти в аккаунт EverLime. Для подтверждения введите код:</p>" +
            "<div class='code-box'>" +
            "<div class='code'>" + code + "</div>" +
            "</div>" +
            "<p class='info'>⏱️ Код действителен в течение <strong>5 минут</strong>.</p>" +
            "<p class='info'>Если вы не пытались войти, проигнорируйте это письмо.</p>" +
            "</div>" +
            "<div class='footer'>" +
            "© 2025 EverLime. Все права защищены.<br>" +
            "Это письмо отправлено автоматически." +
            "</div>" +
            "</div>" +
            "</body>" +
            "</html>";
    }

    private String maskEmail(String email) {
        if (email == null || email.length() < 5) return email;
        int atIndex = email.indexOf("@");
        if (atIndex < 3) return email;
        return email.substring(0, 3) + "***" + email.substring(atIndex);
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 5) return phone;
        // Маскируем все цифры кроме последних 4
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
        btnVerify.setEnabled(!loading);
        btnResend.setEnabled(!loading);
    }
}
