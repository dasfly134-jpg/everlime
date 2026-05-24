package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.database.DatabaseReference;

import java.util.HashMap;
import java.util.Map;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Экран подтверждения кода при привязке email.
 */
public class EmailBindVerificationActivity extends BaseActivity {

    private static final String RESEND_API_KEY = BuildConfig.RESEND_API_KEY;
    private static final String FROM_EMAIL = "EverLime <Verification@everlime.ru>";

    private TextInputEditText codeInput;
    private TextView descriptionText;
    private Button btnVerify, btnResend;
    private ProgressBar progressBar;
    private ImageButton btnBack;

    private String email;
    private String expectedCode;
    private long codeExpiresAt;

    private DatabaseReference mDatabase;
    private String currentUserId;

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
        currentUserId = SessionManager.getCurrentUserId(this);
        if (currentUserId == null || currentUserId.isEmpty()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        email = getIntent().getStringExtra("email");
        expectedCode = getIntent().getStringExtra("expected_code");

        if (email == null || expectedCode == null) {
            Toast.makeText(this, "Ошибка привязки почты", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;

        codeInput = findViewById(R.id.verification_code_input);
        descriptionText = findViewById(R.id.verification_description);
        btnVerify = findViewById(R.id.btn_verify);
        btnResend = findViewById(R.id.btn_resend_code);
        progressBar = findViewById(R.id.progress_bar);
        btnBack = findViewById(R.id.btn_back);

        // Заголовок и описание для привязки почты
        descriptionText.setText(getString(R.string.email_verify_description, maskEmail(email)));

        btnBack.setOnClickListener(v -> finish());
        btnVerify.setOnClickListener(v -> verifyCode());
        btnResend.setOnClickListener(v -> resendCode());
    }

    private void verifyCode() {
        String code = codeInput.getText() != null ? codeInput.getText().toString().trim() : "";

        if (code.isEmpty()) {
            codeInput.setError(getString(R.string.error_code_empty));
            return;
        }

        if (code.length() != 6) {
            codeInput.setError(getString(R.string.error_invalid_code));
            return;
        }

        if (System.currentTimeMillis() > codeExpiresAt) {
            codeInput.setError(getString(R.string.error_invalid_code));
            return;
        }

        if (!code.equals(expectedCode)) {
            codeInput.setError(getString(R.string.error_invalid_code));
            return;
        }

        // Код валидный — сохраняем email в профиле
        setLoading(true);
        Map<String, Object> updates = new HashMap<>();
        updates.put("email", email);
        updates.put("emailVerified", true);
        updates.put("updatedAt", System.currentTimeMillis());

        boolean fromRegistration = getIntent().getBooleanExtra("from_registration", false);

        mDatabase.child("users").child(currentUserId).updateChildren(updates)
                .addOnSuccessListener(aVoid -> {
                    setLoading(false);
                    Toast.makeText(this, R.string.email_linked_success, Toast.LENGTH_SHORT).show();
                    if (fromRegistration) {
                        // При регистрации — идём на онбординг профиля
                        startActivity(new Intent(this, OnboardingProfileActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
                    } else {
                        startActivity(new Intent(this, ProfileActivity.class)
                                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                    }
                    finish();
                })
                .addOnFailureListener(e -> {
                    setLoading(false);
                    Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
                });
    }

    private void resendCode() {
        if (System.currentTimeMillis() < codeExpiresAt) {
            long remainingSeconds = (codeExpiresAt - System.currentTimeMillis()) / 1000;
            Toast.makeText(this,
                    "Код ещё действителен. Подождите " + remainingSeconds + " сек.",
                    Toast.LENGTH_SHORT).show();
            return;
        }

        expectedCode = String.format("%06d", new java.util.Random().nextInt(999999));
        codeExpiresAt = System.currentTimeMillis() + 5 * 60 * 1000;

        if (RESEND_API_KEY == null || RESEND_API_KEY.isEmpty()) {
            Toast.makeText(this, R.string.error_email_provider, Toast.LENGTH_SHORT).show();
            return;
        }

        sendEmailCode(email, expectedCode);
    }

    private void sendEmailCode(String email, String code) {
        String subject = getString(R.string.email_verify_title);
        String htmlContent = "<html>" +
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
                "<p class='info'>Вы подтверждаете почту для входа в EverLime. Введите код ниже:</p>" +
                "<div class='code-box'>" +
                "<div class='code'>" + code + "</div>" +
                "</div>" +
                "<p class='info'>⏱️ Код действителен в течение <strong>5 минут</strong>.</p>" +
                "</div>" +
                "<div class='footer'>" +
                "© 2025 EverLime. Все права защищены.<br>" +
                "Это письмо отправлено автоматически." +
                "</div>" +
                "</div>" +
                "</body>" +
                "</html>";

        String textContent = "EverLime - подтверждение почты\n\n" +
                "Вы подтверждаете email для входа.\n" +
                "Ваш код: " + code + "\n\n" +
                "Код действителен 5 минут.\n\n" +
                "© 2025 EverLime";

        ResendRequest request = new ResendRequest(FROM_EMAIL, email, subject, htmlContent, textContent);

        ResendClient.getApi().sendEmail("Bearer " + RESEND_API_KEY, request)
                .enqueue(new Callback<ResendResponse>() {
                    @Override
                    public void onResponse(Call<ResendResponse> call, Response<ResendResponse> response) {
                        if (response.isSuccessful()) {
                            Toast.makeText(EmailBindVerificationActivity.this,
                                    getString(R.string.code_sent_to_email, maskEmail(email)),
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(EmailBindVerificationActivity.this,
                                    R.string.error_email_send_failed,
                                    Toast.LENGTH_LONG).show();
                        }
                    }

                    @Override
                    public void onFailure(Call<ResendResponse> call, Throwable t) {
                        Toast.makeText(EmailBindVerificationActivity.this,
                                R.string.error_email_send_failed,
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    private String maskEmail(String email) {
        if (email == null || email.length() < 5) return email;
        int atIndex = email.indexOf("@");
        if (atIndex < 3) return email;
        return email.substring(0, 3) + "***" + email.substring(atIndex);
    }

    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnVerify.setEnabled(!loading);
        btnResend.setEnabled(!loading);
    }
}

