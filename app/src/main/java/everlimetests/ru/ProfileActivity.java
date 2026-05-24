package everlimetests.ru;

import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;

import androidx.appcompat.app.AppCompatDelegate;
import android.os.Handler;
import android.os.Looper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.google.android.material.switchmaterial.SwitchMaterial;
import com.google.android.material.textfield.TextInputEditText;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ProfileActivity extends BaseActivity {

    // Resend API конфигурация — берём из BuildConfig
    private static final String RESEND_API_KEY = BuildConfig.RESEND_API_KEY;
    private static final String FROM_EMAIL = "EverLime <Verification@everlime.ru>";
    
    private SwitchMaterial switchShowPhone, switchShowUsername, switchShowAbout, switchShowBirthYear, switchDarkTheme;
    private TextView textBalanceValue;
    private TextInputEditText promoInput;
    private TextInputEditText emailInput;
    private TextView emailStatus;
    private View progressBar;
    private FirebaseAuth mAuth;
    private DatabaseReference mDatabase;
    private String currentUserId;
    private boolean isVerifyingDelete = false;
    private EmeraldPurchaseHelper emeraldPurchaseHelper;
    private boolean firstProfileResume = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_profile);
        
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

        // Используем SessionManager как основной источник userId.
        currentUserId = SessionManager.getCurrentUserId(this);
        if (currentUserId == null || currentUserId.isEmpty()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }

        mDatabase = FirebaseDb.getInstance();

        switchShowPhone = findViewById(R.id.switch_show_phone);
        switchShowUsername = findViewById(R.id.switch_show_username);
        switchShowAbout = findViewById(R.id.switch_show_about);
        switchShowBirthYear = findViewById(R.id.switch_show_birth_year);
        switchDarkTheme = findViewById(R.id.switch_dark_theme);
        textBalanceValue = findViewById(R.id.text_balance_value);
        progressBar = findViewById(R.id.progress_bar);

        setupThemeSwitch();
        ViewGroup accentRow = findViewById(R.id.accent_picker_row);
        if (accentRow != null) {
            ThemeAccentHelper.bindAccentPicker(this, accentRow);
        }
        emailInput = findViewById(R.id.email_input);
        emailStatus = findViewById(R.id.email_status);

        loadProfile();

        findViewById(R.id.btn_toolbar_save).setOnClickListener(v -> saveProfile());
        findViewById(R.id.btn_language).setOnClickListener(v -> showLanguageDialog());
        findViewById(R.id.btn_logout).setOnClickListener(v -> showLogoutDialog());
        findViewById(R.id.btn_toolbar_back).setOnClickListener(v -> finish());
        findViewById(R.id.btn_delete_account).setOnClickListener(v -> showDeleteAccountDialog());
        findViewById(R.id.btn_bind_email).setOnClickListener(v -> startEmailBindFlow());

        emeraldPurchaseHelper = new EmeraldPurchaseHelper(this, currentUserId, this::loadProfile);
        findViewById(R.id.btn_buy_emerald).setOnClickListener(v -> showEmeraldPurchaseDialog());

        promoInput = findViewById(R.id.promo_input);
        findViewById(R.id.btn_redeem_promo).setOnClickListener(v -> redeemPromo());
        findViewById(R.id.btn_avatar_ring).setOnClickListener(v -> openAvatarRingShop());
        findViewById(R.id.btn_nickname_color).setOnClickListener(v -> openNicknameColorShop());
    }

    private void openAvatarRingShop() {
        setLoading(true);
        new Thread(() -> {
            JSONObject catalog = null;
            if (ProxyApi.isProxyConfigured()) {
                try {
                    String q = URLEncoder.encode(currentUserId, StandardCharsets.UTF_8.name());
                    catalog = ProxyApi.getJsonEndpoint("/cosmetics/avatar-rings/catalog?uid=" + q);
                } catch (Exception ignored) {
                }
            }
            if (catalog == null
                    || catalog.optJSONArray("colors") == null
                    || catalog.optJSONArray("colors").length() == 0) {
                try {
                    catalog = CosmeticsCatalogHelper.buildAvatarRingCatalogFirebase(mDatabase, currentUserId);
                } catch (Exception ignored) {
                }
            }
            final JSONObject c = catalog;
            runOnUiThread(() -> {
                setLoading(false);
                if (c == null
                        || c.optJSONArray("colors") == null
                        || c.optJSONArray("colors").length() == 0) {
                    Toast.makeText(ProfileActivity.this, R.string.error_proxy_server, Toast.LENGTH_LONG).show();
                    return;
                }
                showAvatarRingDialog(c);
            });
        }).start();
    }

    private void showAvatarRingDialog(JSONObject catalog) {
        if (catalog == null) {
            Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
            return;
        }
        int price = catalog.optInt("priceEmeralds", 5);
        JSONArray colors = catalog.optJSONArray("colors");
        if (colors == null || colors.length() == 0) {
            Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
            return;
        }
        Set<String> owned = new HashSet<>();
        JSONArray oa = catalog.optJSONArray("ownedColorIds");
        if (oa != null) {
            for (int i = 0; i < oa.length(); i++) {
                String id = oa.optString(i, "");
                if (!id.isEmpty()) owned.add(id);
            }
        }
        String activeId = catalog.optString("activeColorId", "");

        List<String> labels = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < colors.length(); i++) {
            JSONObject c = colors.optJSONObject(i);
            if (c == null) continue;
            String id = c.optString("id", "");
            String name = c.optString("name", id);
            ids.add(id);
            boolean isOwned = owned.contains(id);
            boolean isActive = id.equals(activeId);
            String suffix;
            if (isActive) {
                suffix = " — " + getString(R.string.avatar_ring_active);
            } else if (isOwned) {
                suffix = " — " + getString(R.string.avatar_ring_owned);
            } else {
                suffix = " — " + getString(R.string.avatar_ring_buy, price);
            }
            labels.add(name + suffix);
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.avatar_ring_title)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    if (which < 0 || which >= ids.size()) return;
                    String colorId = ids.get(which);
                    onAvatarRingColorChosen(colorId, owned.contains(colorId), colorId.equals(activeId), price);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void onAvatarRingColorChosen(String colorId, boolean isOwned, boolean isActive, int price) {
        if (isActive) {
            Toast.makeText(this, R.string.avatar_ring_already_active, Toast.LENGTH_SHORT).show();
            return;
        }
        if (isOwned) {
            postAvatarRingSelect(colorId);
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setMessage(getString(R.string.avatar_ring_buy, price))
                .setPositiveButton(android.R.string.ok, (d, w) -> postAvatarRingPurchase(colorId))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void postAvatarRingPurchase(String colorId) {
        if (!ProxyApi.isProxyConfigured()) {
            Toast.makeText(this, R.string.avatar_ring_need_proxy, Toast.LENGTH_LONG).show();
            return;
        }
        setLoading(true);
        new Thread(() -> {
            try {
                EmeraldWalletHelper.bootstrapIfNeeded(ProfileActivity.this, currentUserId);
                JSONObject b = new JSONObject();
                b.put("uid", currentUserId);
                b.put("colorId", colorId);
                JSONObject res = postCosmeticsJson("/cosmetics/avatar-rings/purchase", b);
                runOnUiThread(() -> {
                    setLoading(false);
                    if (res.optBoolean("alreadyOwned", false)) {
                        Toast.makeText(ProfileActivity.this, R.string.avatar_ring_owned, Toast.LENGTH_SHORT).show();
                        loadProfile();
                    } else if (res.optBoolean("ok", false)
                            || (!res.optString("activeColorId", "").isEmpty() && !res.optString("activeColorHex", "").isEmpty())) {
                        Toast.makeText(ProfileActivity.this, R.string.avatar_ring_purchased, Toast.LENGTH_SHORT).show();
                        loadProfile();
                    } else {
                        Toast.makeText(ProfileActivity.this, R.string.cosmetics_server_failed, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                runOnUiThread(() -> {
                    setLoading(false);
                    showCosmeticsError(msg);
                });
            }
        }).start();
    }

    private void postAvatarRingSelect(String colorId) {
        if (!ProxyApi.isProxyConfigured()) {
            Toast.makeText(this, R.string.avatar_ring_need_proxy, Toast.LENGTH_LONG).show();
            return;
        }
        setLoading(true);
        new Thread(() -> {
            try {
                JSONObject b = new JSONObject();
                b.put("uid", currentUserId);
                b.put("colorId", colorId);
                JSONObject res = postCosmeticsJson("/cosmetics/avatar-rings/select", b);
                runOnUiThread(() -> {
                    setLoading(false);
                    boolean ok = res.optBoolean("ok", false) || !res.optString("activeColorId", "").isEmpty();
                    if (ok) {
                        Toast.makeText(ProfileActivity.this, R.string.avatar_ring_equipped, Toast.LENGTH_SHORT).show();
                        loadProfile();
                    } else {
                        Toast.makeText(ProfileActivity.this, R.string.cosmetics_server_failed, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                runOnUiThread(() -> {
                    setLoading(false);
                    if ("not_owned".equals(msg) || msg.contains("not_owned")) {
                        Toast.makeText(ProfileActivity.this, R.string.avatar_ring_not_owned, Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(ProfileActivity.this, R.string.cosmetics_server_failed, Toast.LENGTH_LONG).show();
                    }
                });
            }
        }).start();
    }

    private void openNicknameColorShop() {
        setLoading(true);
        new Thread(() -> {
            JSONObject catalog = null;
            if (ProxyApi.isProxyConfigured()) {
                try {
                    String q = URLEncoder.encode(currentUserId, StandardCharsets.UTF_8.name());
                    catalog = ProxyApi.getJsonEndpoint("/cosmetics/nickname-colors/catalog?uid=" + q);
                } catch (Exception ignored) {
                }
            }
            if (catalog == null
                    || catalog.optJSONArray("colors") == null
                    || catalog.optJSONArray("colors").length() == 0) {
                try {
                    catalog = CosmeticsCatalogHelper.buildNicknameColorCatalogFirebase(mDatabase, currentUserId);
                } catch (Exception ignored) {
                }
            }
            final JSONObject c = catalog;
            runOnUiThread(() -> {
                setLoading(false);
                if (c == null
                        || c.optJSONArray("colors") == null
                        || c.optJSONArray("colors").length() == 0) {
                    Toast.makeText(ProfileActivity.this, R.string.error_proxy_server, Toast.LENGTH_LONG).show();
                    return;
                }
                showNicknameColorDialog(c);
            });
        }).start();
    }

    private void showNicknameColorDialog(JSONObject catalog) {
        if (catalog == null) {
            Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
            return;
        }
        int price = catalog.optInt("priceEmeralds", 5);
        JSONArray colors = catalog.optJSONArray("colors");
        if (colors == null || colors.length() == 0) {
            Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
            return;
        }
        Set<String> owned = new HashSet<>();
        JSONArray oa = catalog.optJSONArray("ownedColorIds");
        if (oa != null) {
            for (int i = 0; i < oa.length(); i++) {
                String id = oa.optString(i, "");
                if (!id.isEmpty()) owned.add(id);
            }
        }
        String activeId = catalog.optString("activeColorId", "");

        List<String> labels = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < colors.length(); i++) {
            JSONObject c = colors.optJSONObject(i);
            if (c == null) continue;
            String id = c.optString("id", "");
            String name = c.optString("name", id);
            ids.add(id);
            boolean isOwned = owned.contains(id);
            boolean isActive = id.equals(activeId);
            String suffix;
            if (isActive) {
                suffix = " — " + getString(R.string.avatar_ring_active);
            } else if (isOwned) {
                suffix = " — " + getString(R.string.avatar_ring_owned);
            } else {
                suffix = " — " + getString(R.string.avatar_ring_buy, price);
            }
            labels.add(name + suffix);
        }

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.nickname_color_title)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    if (which < 0 || which >= ids.size()) return;
                    String colorId = ids.get(which);
                    onNicknameColorChosen(colorId, owned.contains(colorId), colorId.equals(activeId), price);
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void onNicknameColorChosen(String colorId, boolean isOwned, boolean isActive, int price) {
        if (isActive) {
            Toast.makeText(this, R.string.avatar_ring_already_active, Toast.LENGTH_SHORT).show();
            return;
        }
        if (isOwned) {
            postNicknameColorSelect(colorId);
            return;
        }
        new MaterialAlertDialogBuilder(this)
                .setMessage(getString(R.string.avatar_ring_buy, price))
                .setPositiveButton(android.R.string.ok, (d, w) -> postNicknameColorPurchase(colorId))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void postNicknameColorPurchase(String colorId) {
        if (!ProxyApi.isProxyConfigured()) {
            Toast.makeText(this, R.string.avatar_ring_need_proxy, Toast.LENGTH_LONG).show();
            return;
        }
        setLoading(true);
        new Thread(() -> {
            try {
                EmeraldWalletHelper.bootstrapIfNeeded(ProfileActivity.this, currentUserId);
                JSONObject b = new JSONObject();
                b.put("uid", currentUserId);
                b.put("colorId", colorId);
                JSONObject res = postCosmeticsJson("/cosmetics/nickname-colors/purchase", b);
                runOnUiThread(() -> {
                    setLoading(false);
                    if (res.optBoolean("alreadyOwned", false)) {
                        Toast.makeText(ProfileActivity.this, R.string.avatar_ring_owned, Toast.LENGTH_SHORT).show();
                        loadProfile();
                    } else if (res.optBoolean("ok", false)
                            || (!res.optString("activeColorId", "").isEmpty() && !res.optString("activeColorHex", "").isEmpty())) {
                        Toast.makeText(ProfileActivity.this, R.string.nickname_color_purchased, Toast.LENGTH_SHORT).show();
                        loadProfile();
                    } else {
                        Toast.makeText(ProfileActivity.this, R.string.cosmetics_server_failed, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                runOnUiThread(() -> {
                    setLoading(false);
                    showCosmeticsError(msg);
                });
            }
        }).start();
    }

    private void postNicknameColorSelect(String colorId) {
        if (!ProxyApi.isProxyConfigured()) {
            Toast.makeText(this, R.string.avatar_ring_need_proxy, Toast.LENGTH_LONG).show();
            return;
        }
        setLoading(true);
        new Thread(() -> {
            try {
                JSONObject b = new JSONObject();
                b.put("uid", currentUserId);
                b.put("colorId", colorId);
                JSONObject res = postCosmeticsJson("/cosmetics/nickname-colors/select", b);
                runOnUiThread(() -> {
                    setLoading(false);
                    boolean ok = res.optBoolean("ok", false) || !res.optString("activeColorId", "").isEmpty();
                    if (ok) {
                        Toast.makeText(ProfileActivity.this, R.string.nickname_color_equipped, Toast.LENGTH_SHORT).show();
                        loadProfile();
                    } else {
                        Toast.makeText(ProfileActivity.this, R.string.cosmetics_server_failed, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                String msg = e.getMessage() != null ? e.getMessage() : "";
                runOnUiThread(() -> {
                    setLoading(false);
                    if ("not_owned".equals(msg) || msg.contains("not_owned")) {
                        Toast.makeText(ProfileActivity.this, R.string.avatar_ring_not_owned, Toast.LENGTH_LONG).show();
                    } else {
                        Toast.makeText(ProfileActivity.this, R.string.cosmetics_server_failed, Toast.LENGTH_LONG).show();
                    }
                });
            }
        }).start();
    }

    private void showCosmeticsError(String msg) {
        if (msg == null) msg = "";
        if ("insufficient_emeralds".equals(msg) || msg.contains("insufficient_emeralds")) {
            Toast.makeText(this, R.string.avatar_ring_insufficient_emeralds, Toast.LENGTH_LONG).show();
        } else if ("user_not_found".equals(msg) || msg.contains("user_not_found")) {
            Toast.makeText(this, R.string.cosmetics_user_not_found, Toast.LENGTH_LONG).show();
        } else if ("invalid_uid_or_color".equals(msg) || msg.contains("invalid_uid")) {
            Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, R.string.cosmetics_server_failed, Toast.LENGTH_LONG).show();
        }
    }

    /** Несколько попыток POST на /cosmetics/* (нестабильная сеть). */
    private static JSONObject postCosmeticsJson(String endpoint, JSONObject body) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            try {
                return ProxyApi.postJsonEndpoint(endpoint, body);
            } catch (Exception e) {
                last = e;
                if (attempt < 2) {
                    try {
                        Thread.sleep(450);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
            }
        }
        throw last != null ? last : new IllegalStateException("cosmetics");
    }

    private void redeemPromo() {
        if (!ProxyApi.shouldUseProxy()) {
            Toast.makeText(this, R.string.promo_need_proxy, Toast.LENGTH_LONG).show();
            return;
        }
        String raw = promoInput.getText() != null ? promoInput.getText().toString().trim() : "";
        if (raw.isEmpty()) {
            Toast.makeText(this, R.string.promo_empty, Toast.LENGTH_SHORT).show();
            return;
        }
        setLoading(true);
        final String code = raw;
        new Thread(() -> {
            try {
                JSONObject b = new JSONObject();
                b.put("uid", currentUserId);
                b.put("code", code);
                JSONObject res = ProxyApi.postJsonEndpoint("/promo/redeem", b);
                if (res.optBoolean("ok", false)) {
                    int added = res.optInt("added", 0);
                    runOnUiThread(() -> {
                        setLoading(false);
                        if (promoInput != null) {
                            promoInput.setText("");
                        }
                        Toast.makeText(
                                ProfileActivity.this,
                                getString(R.string.promo_success, added),
                                Toast.LENGTH_LONG).show();
                        loadProfile();
                    });
                    return;
                }
                runOnUiThread(() -> {
                    setLoading(false);
                    Toast.makeText(ProfileActivity.this, R.string.promo_err_generic, Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                String m = e.getMessage();
                int rid = R.string.promo_err_generic;
                if (m != null) {
                    if (m.contains("already_used")) {
                        rid = R.string.promo_err_already_used;
                    } else if (m.contains("exhausted")) {
                        rid = R.string.promo_err_exhausted;
                    } else if (m.contains("inactive")) {
                        rid = R.string.promo_err_inactive;
                    } else if (m.contains("invalid_code")
                            || m.contains("invalid_or_inactive")
                            || m.contains("invalid_uid")) {
                        rid = R.string.promo_err_invalid;
                    }
                }
                int finalRid = rid;
                runOnUiThread(() -> {
                    setLoading(false);
                    Toast.makeText(ProfileActivity.this, finalRid, Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (firstProfileResume) {
            firstProfileResume = false;
            return;
        }
        if (currentUserId != null && !currentUserId.isEmpty()) {
            loadProfile();
        }
    }

    @Override
    protected void onDestroy() {
        if (emeraldPurchaseHelper != null) {
            emeraldPurchaseHelper.destroy();
            emeraldPurchaseHelper = null;
        }
        super.onDestroy();
    }

    private void showEmeraldPurchaseDialog() {
        String[] labels = {
                getString(R.string.emerald_pack_100),
                getString(R.string.emerald_pack_500),
                getString(R.string.emerald_pack_1000)
        };
        final String[] ids = {
                EmeraldPurchaseHelper.PRODUCT_100,
                EmeraldPurchaseHelper.PRODUCT_500,
                EmeraldPurchaseHelper.PRODUCT_1000
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.emerald_purchase_title)
                .setItems(labels, (d, which) -> showEmeraldPaymentMethodDialog(ids[which]))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showEmeraldPaymentMethodDialog(String productId) {
        String[] methods = {
                getString(R.string.emerald_pay_google_play),
                getString(R.string.emerald_pay_card)
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.emerald_choose_payment)
                .setItems(methods, (d, which) -> {
                    if (which == 0) {
                        if (emeraldPurchaseHelper != null) {
                            emeraldPurchaseHelper.purchase(productId);
                        }
                    } else {
                        EmeraldCardPayment.openYooKassaCheckout(this, currentUserId, productId);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showLogoutDialog() {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.logout)
                .setMessage("Вы точно хотите выйти?")
                .setPositiveButton("Да", (d, w) -> {
                    mAuth.signOut();
                    SessionManager.clearSession(this);
                    startActivity(new Intent(this, LoginActivity.class));
                    finish();
                })
                .setNegativeButton("Отмена", null)
                .show();
    }

    private void showDeleteAccountDialog() {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.delete_account)
                .setMessage(R.string.delete_account_confirm)
                .setPositiveButton("Да", (d, w) -> showVerificationDialog())
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showVerificationDialog() {
        // Загружаем данные пользователя из нашей базы (email и phone)
        mDatabase.child("users").child(currentUserId).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                String email = snapshot.child("email").getValue(String.class);
                Boolean emailVerified = snapshot.child("emailVerified").getValue(Boolean.class);
                String phone = snapshot.child("phone").getValue(String.class);

                boolean hasEmail = (email != null && !email.isEmpty() && Boolean.TRUE.equals(emailVerified));

                android.view.View dialogView = LayoutInflater.from(ProfileActivity.this).inflate(R.layout.dialog_verification_code, null);
                com.google.android.material.textfield.TextInputEditText codeInput =
                        dialogView.findViewById(R.id.verification_code_input);
                TextView descriptionText = dialogView.findViewById(R.id.verification_description);

                if (hasEmail && email != null) {
                    descriptionText.setText("Введите код из письма на " + maskEmail(email));
                } else if (phone != null && !phone.isEmpty()) {
                    descriptionText.setText("Введите код из SMS на " + maskPhone(phone));
                } else {
                    descriptionText.setText("Введите код подтверждения");
                }

                sendVerificationCode(hasEmail, email, phone);

                androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(ProfileActivity.this)
                        .setTitle("Подтверждение удаления")
                        .setView(dialogView)
                        .setPositiveButton("Удалить", null)
                        .setNegativeButton(android.R.string.cancel, null)
                        .create();

                dialog.show();

                dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE)
                        .setOnClickListener(v -> {
                            String code = codeInput.getText() != null ? codeInput.getText().toString().trim() : "";
                            if (code.isEmpty()) {
                                codeInput.setError("Введите код");
                                return;
                            }
                            verifyAndDeleteAccount(code, dialog);
                        });
            }

            @Override
            public void onCancelled(DatabaseError error) {
                Toast.makeText(ProfileActivity.this, R.string.error_network, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void sendVerificationCode(boolean hasEmail, String recipientEmail, String recipientPhone) {
        String code = String.format("%06d", new java.util.Random().nextInt(999999));
        VerificationCodeManager.getInstance().saveCode(currentUserId, code);

        if (hasEmail && recipientEmail != null && !recipientEmail.isEmpty()) {
            sendEmailViaResend(recipientEmail, code);
        } else if (recipientPhone != null && !recipientPhone.isEmpty()) {
            sendSmsViaSmsRu(recipientPhone, code);
        } else {
            Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_LONG).show();
        }
    }

    private void sendSmsViaSmsRu(String phone, String code) {
        String cleanPhone = phone.replaceAll("\\D", "");
        if (cleanPhone.startsWith("8")) cleanPhone = "7" + cleanPhone.substring(1);
        else if (cleanPhone.length() == 10) cleanPhone = "7" + cleanPhone;

        String message = "EverLime: Код подтверждения удаления аккаунта: " + code;
        String SMS_API_ID = "B43C7956-3C98-F654-A139-A2950E8C8C83";
        String SMS_FROM = "EverLime.ru";

        SmsRuClient.getApi().sendSms(SMS_API_ID, cleanPhone, message, SMS_FROM, 0)
                .enqueue(new retrofit2.Callback<SmsRuResponse>() {
                    @Override
                    public void onResponse(retrofit2.Call<SmsRuResponse> call, retrofit2.Response<SmsRuResponse> response) {
                        if (response.isSuccessful() && response.body() != null && response.body().isSuccess()) {
                            Toast.makeText(ProfileActivity.this,
                                    "Код отправлен на " + maskPhone(phone),
                                    Toast.LENGTH_SHORT).show();
                        } else {
                            Toast.makeText(ProfileActivity.this, R.string.error_sms_failed, Toast.LENGTH_LONG).show();
                        }
                    }

                    @Override
                    public void onFailure(retrofit2.Call<SmsRuResponse> call, Throwable t) {
                        Toast.makeText(ProfileActivity.this, R.string.error_sms_failed, Toast.LENGTH_LONG).show();
                    }
                });
    }
    
    private void sendEmailViaResend(String toEmail, String code) {
        String subject = "🔐 Код подтверждения - EverLime";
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
            ".warning { background: #fff3cd; border-left: 4px solid #ffc107; padding: 15px; margin-top: 20px; border-radius: 4px; }" +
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
            "<p class='info'>Вы запросили удаление аккаунта в EverLime. Для подтверждения введите следующий код:</p>" +
            "<div class='code-box'>" +
            "<div class='code'>" + code + "</div>" +
            "</div>" +
            "<p class='info'>⏱️ Код действителен в течение <strong>5 минут</strong>.</p>" +
            "<div class='warning'>" +
            "<strong>⚠️ Внимание:</strong> Если вы не запрашивали удаление аккаунта, просто проигнорируйте это письмо. Ваш аккаунт останется в безопасности." +
            "</div>" +
            "</div>" +
            "<div class='footer'>" +
            "© 2025 EverLime. Все права защищены.<br>" +
            "Это письмо отправлено автоматически, не отвечайте на него." +
            "</div>" +
            "</div>" +
            "</body>" +
            "</html>";
        
        String textContent = "EverLime - Код подтверждения\n\n" +
            "Здравствуйте!\n\n" +
            "Вы запросили удаление аккаунта. Ваш код: " + code + "\n\n" +
            "Код действителен 5 минут.\n\n" +
            "Если вы не запрашивали удаление, проигнорируйте это письмо.\n\n" +
            "© 2025 EverLime";
        
        ResendRequest request = new ResendRequest(FROM_EMAIL, toEmail, subject, htmlContent, textContent);
        
        // Проверяем что API ключ не пустой
        if (RESEND_API_KEY == null || RESEND_API_KEY.isEmpty()) {
            Toast.makeText(this, 
                R.string.error_email_provider,
                Toast.LENGTH_LONG).show();
            return;
        }
        
        ResendClient.getApi().sendEmail("Bearer " + RESEND_API_KEY, request)
            .enqueue(new Callback<ResendResponse>() {
                @Override
                public void onResponse(Call<ResendResponse> call, Response<ResendResponse> response) {
                    if (response.isSuccessful()) {
                        Toast.makeText(ProfileActivity.this,
                            "Код отправлен на " + maskEmail(toEmail),
                            Toast.LENGTH_LONG).show();
                    } else {
                        String errorMsg = "Ошибка: " + response.code();
                        try {
                            if (response.errorBody() != null) {
                                errorMsg += " " + response.errorBody().string();
                            }
                        } catch (Exception e) {}
                        Toast.makeText(ProfileActivity.this, errorMsg, Toast.LENGTH_LONG).show();
                    }
                }
                
                @Override
                public void onFailure(Call<ResendResponse> call, Throwable t) {
                    Toast.makeText(ProfileActivity.this,
                        "Ошибка сети: " + t.getMessage(),
                        Toast.LENGTH_LONG).show();
                }
            });
    }

    private void verifyAndDeleteAccount(String code, androidx.appcompat.app.AlertDialog dialog) {
        // Проверяем код через VerificationCodeManager
        boolean isValid = VerificationCodeManager.getInstance().verifyCode(currentUserId, code);
        
        if (isValid) {
            // Код верный, удаляем аккаунт
            dialog.dismiss();
            deleteAccount();
        } else {
            // Неверный код
            TextInputEditText codeInput = dialog.findViewById(R.id.verification_code_input);
            if (codeInput != null) {
                codeInput.setError("Неверный код или истёк срок действия");
            }
        }
    }

    private String maskEmail(String email) {
        if (email == null || email.length() < 5) return email;
        int atIndex = email.indexOf("@");
        if (atIndex < 3) return email;
        return email.substring(0, 3) + "***" + email.substring(atIndex);
    }

    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 5) return phone;
        return phone.substring(0, phone.length() - 4).replaceAll("\\d", "*") + 
               phone.substring(phone.length() - 4);
    }

    /**
     * Полное удаление аккаунта из всех баз:
     * - users/<userId>
     * - usernames_lookup/<nickname>
     * - userChats/<userId>
     * - userChats/<otherUserId>/<chatId> для каждого чата
     * - messages/<chatId> для каждого чата
     */
    private void deleteAccount() {
        setLoading(true);
        mDatabase.child("users").child(currentUserId).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot userSnapshot) {
                if (!userSnapshot.exists()) {
                    performAuthDelete();
                    return;
                }
                String nickname = userSnapshot.child("nickname").getValue(String.class);

                // 1. Удаляем usernames_lookup
                if (nickname != null && !nickname.isEmpty()) {
                    mDatabase.child("usernames_lookup").child(nickname.trim().toLowerCase()).removeValue();
                }

                // 2. Загружаем чаты и удаляем с обеих сторон + сообщения
                mDatabase.child("userChats").child(currentUserId).addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot chatsSnapshot) {
                        if (chatsSnapshot.exists()) {
                            for (DataSnapshot chatDs : chatsSnapshot.getChildren()) {
                                String chatId = chatDs.getKey();
                                String otherUserId = chatDs.child("otherUserId").getValue(String.class);
                                if (chatId != null) {
                                    mDatabase.child("messages").child(chatId).removeValue();
                                    if (otherUserId != null) {
                                        mDatabase.child("userChats").child(otherUserId).child(chatId).removeValue();
                                    }
                                }
                            }
                        }
                        mDatabase.child("userChats").child(currentUserId).removeValue();

                        // 3. Удаляем deletedMessages
                        mDatabase.child("deletedMessages").child(currentUserId).removeValue();

                        // 4. Удаляем пользователя
                        mDatabase.child("users").child(currentUserId).removeValue()
                                .addOnSuccessListener(aVoid -> performAuthDelete())
                                .addOnFailureListener(e -> {
                                    setLoading(false);
                                    Toast.makeText(ProfileActivity.this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
                                });
                    }

                    @Override
                    public void onCancelled(DatabaseError e) {
                        setLoading(false);
                        Toast.makeText(ProfileActivity.this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
                    }
                });
            }

            @Override
            public void onCancelled(DatabaseError e) {
                setLoading(false);
                Toast.makeText(ProfileActivity.this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void performAuthDelete() {
        if (mAuth.getCurrentUser() != null) {
            mAuth.getCurrentUser().delete()
                .addOnSuccessListener(v -> {
                    mAuth.signOut();
                    SessionManager.clearSession(this);
                    startActivity(new Intent(this, LoginActivity.class));
                    finish();
                })
                .addOnFailureListener(e -> {
                    setLoading(false);
                    Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
                });
        } else {
            // Если в FirebaseAuth пользователя нет, просто очищаем сессию EverLime.
            SessionManager.clearSession(this);
            setLoading(false);
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        }
    }

    private void setupThemeSwitch() {
        SharedPreferences prefs = getSharedPreferences("app_prefs", MODE_PRIVATE);
        boolean isDarkMode = prefs.getBoolean("dark_mode", false);
        switchDarkTheme.setChecked(isDarkMode);

        switchDarkTheme.setOnCheckedChangeListener((buttonView, isChecked) -> {
            prefs.edit().putBoolean("dark_mode", isChecked).apply();
            AppCompatDelegate.setDefaultNightMode(
                    isChecked ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO
            );
            recreate();
        });
    }

    private void showLanguageDialog() {
        String[] options = {getString(R.string.lang_en), getString(R.string.lang_ru)};
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.language)
                .setItems(options, (d, which) -> {
                    String lang = which == 0 ? "en" : "ru";
                    LocaleHelper.setLanguage(this, lang);
                    recreate();
                })
                .show();
    }

    private void loadProfile() {
        FirebaseAuthBridge.syncSessionUid(this, currentUserId, this::loadProfileAfterAuth);
    }

    private void loadProfileAfterAuth() {
        setLoading(true);

        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    EmeraldWalletHelper.bootstrapIfNeeded(ProfileActivity.this, currentUserId);
                    java.util.concurrent.ExecutorService ex = java.util.concurrent.Executors.newFixedThreadPool(2);
                    try {
                        java.util.concurrent.Future<org.json.JSONObject> fu =
                                ex.submit(() -> DbProxy.getUser(currentUserId));
                        java.util.concurrent.Future<Long> fw = ex.submit(() -> {
                            try {
                                return DbProxy.getEmeraldWalletBalance(currentUserId);
                            } catch (Exception e) {
                                return null;
                            }
                        });
                        org.json.JSONObject user = fu.get();
                        Long wallet = fw.get();
                        if (user == null) {
                            runOnUiThread(() -> loadProfileViaFirebase());
                            return;
                        }
                        org.json.JSONObject merged = mergeEmeraldIntoProfile(user, wallet);
                        runOnUiThread(() -> applyProfileSettingsFromJson(merged));
                    } finally {
                        ex.shutdown();
                    }
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        Toast.makeText(ProfileActivity.this, R.string.error_proxy_server, Toast.LENGTH_SHORT).show();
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
                org.json.JSONObject user = null;
                if (snapshot.exists()) {
                    user = new org.json.JSONObject();
                    try {
                        Boolean showPhone = snapshot.child("showPhone").getValue(Boolean.class);
                        Boolean showUsername = snapshot.child("showUsername").getValue(Boolean.class);
                        Boolean showAbout = snapshot.child("showAbout").getValue(Boolean.class);
                        Boolean showBirthYear = snapshot.child("showBirthYear").getValue(Boolean.class);
                        String email = snapshot.child("email").getValue(String.class);
                        Boolean emailVerified = snapshot.child("emailVerified").getValue(Boolean.class);

                        if (showPhone != null) user.put("showPhone", showPhone);
                        if (showUsername != null) user.put("showUsername", showUsername);
                        if (showAbout != null) user.put("showAbout", showAbout);
                        if (showBirthYear != null) user.put("showBirthYear", showBirthYear);
                        if (email != null) user.put("email", email);
                        if (emailVerified != null) user.put("emailVerified", emailVerified);
                    } catch (Exception ignored) {}
                }
                final org.json.JSONObject userJson = user;
                final DataSnapshot userSnap = snapshot;
                mDatabase.child("emeralds").child(currentUserId).addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot es) {
                        Long wallet = null;
                        if (es.exists()) {
                            Object v = es.getValue();
                            if (v instanceof Number) wallet = ((Number) v).longValue();
                        }
                        org.json.JSONObject out = mergeEmeraldIntoProfile(userJson, wallet);
                        if (wallet == null && userSnap.exists()) {
                            Object legacy = userSnap.child("emeraldBalance").getValue();
                            if (legacy instanceof Number) {
                                try {
                                    out.put("emeraldBalance", ((Number) legacy).longValue());
                                } catch (Exception ignored) {}
                            }
                        }
                        applyProfileSettingsFromJson(out);
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        org.json.JSONObject out = mergeEmeraldIntoProfile(userJson, null);
                        if (userSnap.exists()) {
                            Object legacy = userSnap.child("emeraldBalance").getValue();
                            if (legacy instanceof Number) {
                                try {
                                    out.put("emeraldBalance", ((Number) legacy).longValue());
                                } catch (Exception ignored) {}
                            }
                        }
                        applyProfileSettingsFromJson(out);
                    }
                });
            }

            @Override
            public void onCancelled(DatabaseError error) {
                setLoading(false);
            }
        });
    }

    /** Склеивает профиль и баланс из кошелька {@code emeralds/uid} (приоритет над полем в users). */
    private static org.json.JSONObject mergeEmeraldIntoProfile(org.json.JSONObject user, Long walletBalance) {
        org.json.JSONObject out = user != null ? user : new org.json.JSONObject();
        try {
            if (walletBalance != null) {
                out.put("emeraldBalance", walletBalance);
            }
        } catch (Exception ignored) {}
        return out;
    }

    private void applyEmeraldBalance(org.json.JSONObject user) {
        if (textBalanceValue == null) return;
        long v = 0;
        if (user != null && user.has("emeraldBalance") && !user.isNull("emeraldBalance")) {
            v = user.optLong("emeraldBalance", 0);
            if (v == 0) {
                double d = user.optDouble("emeraldBalance", 0);
                if (d != 0) v = (long) Math.floor(d);
            }
        }
        NumberFormat nf = NumberFormat.getIntegerInstance(Locale.getDefault());
        textBalanceValue.setText(nf.format(v));
    }

    private void applyProfileSettingsFromJson(org.json.JSONObject user) {
        setLoading(false);
        applyEmeraldBalance(user);
        if (user == null) return;

        Boolean showPhone = user.has("showPhone") ? user.optBoolean("showPhone") : null;
        Boolean showUsername = user.has("showUsername") ? user.optBoolean("showUsername") : null;
        Boolean showAbout = user.has("showAbout") ? user.optBoolean("showAbout") : null;
        Boolean showBirthYear = user.has("showBirthYear") ? user.optBoolean("showBirthYear") : null;
        String email = user.optString("email", null);
        boolean emailVerified = user.optBoolean("emailVerified", false);

        switchShowPhone.setChecked(showPhone == null || showPhone);
        switchShowUsername.setChecked(showUsername == null || showUsername);
        switchShowAbout.setChecked(showAbout == null || showAbout);
        switchShowBirthYear.setChecked(showBirthYear == null || showBirthYear);

        if (emailInput != null) {
            emailInput.setText(email != null ? email : "");
        }
        if (emailStatus != null) {
            if (email == null || email.isEmpty()) {
                emailStatus.setText(R.string.email_not_linked);
            } else if (emailVerified) {
                emailStatus.setText(R.string.email_verified);
            } else {
                emailStatus.setText(R.string.email_not_verified);
            }
        }
    }

    private void saveProfile() {
        setLoading(true);
        boolean showPhone = switchShowPhone.isChecked();
        boolean showUsername = switchShowUsername.isChecked();
        boolean showAbout = switchShowAbout.isChecked();
        boolean showBirthYear = switchShowBirthYear.isChecked();

        long now = System.currentTimeMillis();

        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    org.json.JSONObject updates = new org.json.JSONObject();
                    updates.put("showPhone", showPhone);
                    updates.put("showUsername", showUsername);
                    updates.put("showAbout", showAbout);
                    updates.put("showBirthYear", showBirthYear);
                    updates.put("updatedAt", now);
                    DbProxy.updateJson("users/" + currentUserId, updates);
                    runOnUiThread(this::finishSave);
                } catch (Exception e) {
                    // если прокси не сработал — пробуем через Firebase напрямую
                    runOnUiThread(() -> saveProfileViaFirebase(showPhone, showUsername, showAbout, showBirthYear, now));
                }
            }).start();
        } else {
            saveProfileViaFirebase(showPhone, showUsername, showAbout, showBirthYear, now);
        }
    }

    private void saveProfileViaFirebase(boolean showPhone, boolean showUsername, boolean showAbout, boolean showBirthYear, long timestamp) {
        Map<String, Object> userUpdates = new HashMap<>();
        userUpdates.put("showPhone", showPhone);
        userUpdates.put("showUsername", showUsername);
        userUpdates.put("showAbout", showAbout);
        userUpdates.put("showBirthYear", showBirthYear);
        userUpdates.put("updatedAt", timestamp);

        mDatabase.child("users").child(currentUserId).updateChildren(userUpdates)
                .addOnSuccessListener(aVoid -> finishSave())
                .addOnFailureListener(e -> {
                    setLoading(false);
                    Toast.makeText(ProfileActivity.this, "Ошибка сохранения", Toast.LENGTH_SHORT).show();
                });
    }

    /**
     * Старт привязки почты: валидация email, проверка на уникальность и отправка кода.
     */
    private void startEmailBindFlow() {
        if (emailInput == null) return;

        String raw = emailInput.getText() != null ? emailInput.getText().toString().trim() : "";
        final String email = raw.toLowerCase();

        if (email.isEmpty() || !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            emailInput.setError(getString(R.string.error_invalid_email));
            return;
        }

        if (RESEND_API_KEY == null || RESEND_API_KEY.isEmpty()) {
            Toast.makeText(this, R.string.error_email_provider, Toast.LENGTH_SHORT).show();
            return;
        }

        setLoading(true);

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
                        sendBindEmailCode(email, code);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> {
                        setLoading(false);
                        Toast.makeText(ProfileActivity.this, R.string.error_proxy_server, Toast.LENGTH_LONG).show();
                    });
                }
            }).start();
            return;
        }

        // Проверяем, что email не используется другим пользователем.
        mDatabase.child("users")
                .orderByChild("email")
                .equalTo(email)
                .addListenerForSingleValueEvent(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        // Если кто-то найден и это не мы — email занят.
                        for (DataSnapshot ds : snapshot.getChildren()) {
                            String uid = ds.getKey();
                            if (uid != null && !uid.equals(currentUserId)) {
                                setLoading(false);
                                emailInput.setError(getString(R.string.error_email_taken));
                                return;
                            }
                        }

                        // Генерируем код и отправляем письмо.
                        String code = String.format("%06d", new java.util.Random().nextInt(999999));
                        sendBindEmailCode(email, code);
                    }

                    @Override
                    public void onCancelled(DatabaseError error) {
                        setLoading(false);
                        Toast.makeText(ProfileActivity.this,
                                R.string.error_network,
                                Toast.LENGTH_SHORT).show();
                    }
                });
    }

    private void sendBindEmailCode(String email, String code) {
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
                "<p class='info'>Вы привязываете email к своему аккаунту EverLime. Введите код ниже, чтобы подтвердить адрес:</p>" +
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
                "Вы привязываете email к своему аккаунту.\n" +
                "Ваш код: " + code + "\n\n" +
                "Код действителен 5 минут.\n\n" +
                "© 2025 EverLime";

        ResendRequest request = new ResendRequest(FROM_EMAIL, email, subject, htmlContent, textContent);

        ResendClient.getApi().sendEmail("Bearer " + RESEND_API_KEY, request)
                .enqueue(new Callback<ResendResponse>() {
                    @Override
                    public void onResponse(Call<ResendResponse> call, Response<ResendResponse> response) {
                        setLoading(false);
                        if (response.isSuccessful()) {
                            Toast.makeText(ProfileActivity.this,
                                    getString(R.string.code_sent_to_email, email),
                                    Toast.LENGTH_SHORT).show();

                            // Открываем экран ввода кода
                            Intent intent = new Intent(ProfileActivity.this, EmailBindVerificationActivity.class);
                            intent.putExtra("email", email);
                            intent.putExtra("expected_code", code);
                            startActivity(intent);
                        } else {
                            Toast.makeText(ProfileActivity.this,
                                    R.string.error_email_send_failed,
                                    Toast.LENGTH_LONG).show();
                        }
                    }

                    @Override
                    public void onFailure(Call<ResendResponse> call, Throwable t) {
                        setLoading(false);
                        Toast.makeText(ProfileActivity.this,
                                R.string.error_email_send_failed,
                                Toast.LENGTH_LONG).show();
                    }
                });
    }

    private void finishSave() {
        setLoading(false);
        Toast.makeText(this, R.string.profile_saved, Toast.LENGTH_SHORT).show();
        startActivity(new Intent(this, MyProfileActivity.class));
        finish();
    }

    private void setLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        findViewById(R.id.btn_toolbar_save).setEnabled(!loading);
    }
}
