package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ProgressBar;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.database.DatabaseReference;

import org.json.JSONObject;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Необязательный экран привязки почты при регистрации.
 * После проверки SMS-кода пользователь может привязать почту или пропустить.
 */
public class OptionalEmailBindActivity extends AppCompatActivity {

    private static final String RESEND_API_KEY = BuildConfig.RESEND_API_KEY;
    private static final String FROM_EMAIL = "EverLime <Verification@everlime.ru>";

    private TextInputEditText emailInput;
    private Button btnBind, btnSkip;
    private ProgressBar progressBar;
    private ImageButton btnBack;

    private String phoneNumber;
    private DatabaseReference mDatabase;
    private String currentUserId;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_optional_email_bind);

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
        phoneNumber = getIntent().getStringExtra("phone_number");

        if (currentUserId == null || currentUserId.isEmpty()) {
            goToOnboarding();
            return;
        }

        emailInput = findViewById(R.id.email_input);
        btnBind = findViewById(R.id.btn_bind_email);
        btnSkip = findViewById(R.id.btn_skip);
        progressBar = findViewById(R.id.progress_bar);
        btnBack = findViewById(R.id.btn_back);

        btnBack.setOnClickListener(v -> goToOnboarding());
        btnSkip.setOnClickListener(v -> goToOnboarding());
        btnBind.setOnClickListener(v -> tryBindEmail());
    }

    private void tryBindEmail() {
        String raw = emailInput.getText() != null ? emailInput.getText().toString().trim() : "";
        final String email = raw.toLowerCase();

        if (email.isEmpty()) {
            // Поле пустое — считаем пропуском
            goToOnboarding();
            return;
        }

        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            emailInput.setError(getString(R.string.error_invalid_email));
            return;
        }

        if (RESEND_API_KEY == null || RESEND_API_KEY.isEmpty()) {
            Toast.makeText(this, R.string.error_email_provider, Toast.LENGTH_SHORT).show();
            return;
        }

        setLoading(true);

        // Проверяем, что email не занят (через VPS, если прокси задан)
        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    JSONObject q = new JSONObject();
                    q.put("path", "users");
                    q.put("orderByChild", "email");
                    q.put("equalTo", email);
                    q.put("limitToFirst", 3);
                    JSONObject res = ProxyApi.postJsonEndpoint("/rtdb/query", q);
                    Object value = res != null ? res.opt("value") : null;
                    JSONObject users = value instanceof JSONObject ? (JSONObject) value : null;
                    boolean taken = false;
                    if (users != null) {
                        for (java.util.Iterator<String> it = users.keys(); it.hasNext(); ) {
                            String uid = it.next();
                            if (uid != null && !uid.equals(currentUserId)) {
                                taken = true;
                                break;
                            }
                        }
                    }
                    final boolean finalTaken = taken;
                    runOnUiThread(() -> {
                        if (finalTaken) {
                            setLoading(false);
                            emailInput.setError(getString(R.string.error_email_taken));
                            return;
                        }
                        String code = String.format("%06d", new java.util.Random().nextInt(999999));
                        sendCodeAndGoToVerification(email, code);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        setLoading(false);
                        Toast.makeText(OptionalEmailBindActivity.this, R.string.error_proxy_server, Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
            return;
        }

        mDatabase.child("users")
                .orderByChild("email")
                .equalTo(email)
                .addListenerForSingleValueEvent(new com.google.firebase.database.ValueEventListener() {
                    @Override
                    public void onDataChange(com.google.firebase.database.DataSnapshot snapshot) {
                        for (com.google.firebase.database.DataSnapshot ds : snapshot.getChildren()) {
                            String uid = ds.getKey();
                            if (uid != null && !uid.equals(currentUserId)) {
                                setLoading(false);
                                emailInput.setError(getString(R.string.error_email_taken));
                                return;
                            }
                        }
                        String code = String.format("%06d", new java.util.Random().nextInt(999999));
                        sendCodeAndGoToVerification(email, code);
                    }

                    @Override
                    public void onCancelled(com.google.firebase.database.DatabaseError error) {
                        setLoading(false);
                        Toast.makeText(OptionalEmailBindActivity.this, R.string.error_network, Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void sendCodeAndGoToVerification(String email, String code) {
        String subject = getString(R.string.email_verify_title);
        String htmlContent = createEmailHtml(code);
        String textContent = "EverLime - подтверждение почты\n\nВаш код: " + code + "\n\nКод действителен 5 минут.\n\n© 2025 EverLime";

        ResendRequest request = new ResendRequest(FROM_EMAIL, email, subject, htmlContent, textContent);

        ResendClient.getApi().sendEmail("Bearer " + RESEND_API_KEY, request)
                .enqueue(new Callback<ResendResponse>() {
                    @Override
                    public void onResponse(Call<ResendResponse> call, Response<ResendResponse> response) {
                        setLoading(false);
                        if (response.isSuccessful()) {
                            Toast.makeText(OptionalEmailBindActivity.this,
                                    getString(R.string.code_sent_to_email, maskEmail(email)),
                                    Toast.LENGTH_SHORT).show();

                            Intent intent = new Intent(OptionalEmailBindActivity.this, EmailBindVerificationActivity.class);
                            intent.putExtra("email", email);
                            intent.putExtra("expected_code", code);
                            intent.putExtra("from_registration", true);
                            intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                            startActivity(intent);
                            finish();
                        } else {
                            Toast.makeText(OptionalEmailBindActivity.this, R.string.error_email_send_failed, Toast.LENGTH_LONG).show();
                        }
                    }

                    @Override
                    public void onFailure(Call<ResendResponse> call, Throwable t) {
                        setLoading(false);
                        Toast.makeText(OptionalEmailBindActivity.this, R.string.error_email_send_failed, Toast.LENGTH_LONG).show();
                    }
                });
    }

    private String createEmailHtml(String code) {
        return "<html><head><meta charset='UTF-8'><style>" +
                "body { font-family: 'Segoe UI', Arial, sans-serif; padding: 30px; background-color: #f5f5f5; margin: 0; }" +
                ".container { max-width: 500px; margin: 0 auto; background: white; border-radius: 12px; overflow: hidden; box-shadow: 0 4px 12px rgba(0,0,0,0.1); }" +
                ".header { background: linear-gradient(135deg, #8BC34A 0%, #51B648 100%); padding: 30px; text-align: center; }" +
                ".header h1 { color: white; margin: 0; font-size: 24px; }" +
                ".content { padding: 30px; }" +
                ".code-box { background: #f0f0f0; border-radius: 8px; padding: 20px; text-align: center; margin: 20px 0; }" +
                ".code { font-size: 32px; font-weight: bold; color: #4CAF50; letter-spacing: 8px; font-family: monospace; }" +
                ".info { color: #666; font-size: 14px; line-height: 1.6; }" +
                ".footer { background: #f8f8f8; padding: 20px; text-align: center; color: #999; font-size: 12px; }" +
                "</style></head><body><div class='container'>" +
                "<div class='header'><h1>🛡️ EverLime</h1></div>" +
                "<div class='content'>" +
                "<p class='info'>Здравствуйте!</p>" +
                "<p class='info'>Вы привязываете email к аккаунту EverLime. Введите код ниже:</p>" +
                "<div class='code-box'><div class='code'>" + code + "</div></div>" +
                "<p class='info'>⏱️ Код действителен 5 минут.</p>" +
                "</div><div class='footer'>© 2025 EverLime</div></div></body></html>";
    }

    private String maskEmail(String email) {
        if (email == null || email.length() < 5) return email;
        int atIndex = email.indexOf("@");
        if (atIndex < 3) return email;
        return email.substring(0, 3) + "***" + email.substring(atIndex);
    }

    private void goToOnboarding() {
        Intent intent = new Intent(this, OnboardingProfileActivity.class);
        intent.putExtra("phone_number", phoneNumber);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        btnBind.setEnabled(!loading);
        btnSkip.setEnabled(!loading);
    }
}
