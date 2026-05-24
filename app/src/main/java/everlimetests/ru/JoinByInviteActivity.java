package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;

public class JoinByInviteActivity extends BaseActivity {

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_join_invite);

        String currentUserId = SessionManager.getCurrentUserId(this);
        if (currentUserId == null) {
            finish();
            return;
        }

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        TextInputEditText input = findViewById(R.id.input_invite_code);
        MaterialButton btnJoin = findViewById(R.id.btn_join);

        String prefill = getIntent().getStringExtra("invite_code");
        if (prefill != null && !prefill.isEmpty()) {
            input.setText(prefill);
        }

        btnJoin.setOnClickListener(v -> {
            String code = input.getText() != null ? input.getText().toString().trim().toUpperCase() : "";
            if (code.isEmpty()) {
                Toast.makeText(this, R.string.invite_code_hint, Toast.LENGTH_SHORT).show();
                return;
            }
            btnJoin.setEnabled(false);
            ConversationHelper.joinByInviteCode(code, currentUserId, new ConversationHelper.JoinCallback() {
                @Override
                public void onSuccess(String chatId, String chatType, String title) {
                    runOnUiThread(() -> {
                        Toast.makeText(JoinByInviteActivity.this, R.string.joined_community, Toast.LENGTH_SHORT).show();
                        Intent i = new Intent(JoinByInviteActivity.this, ChatActivity.class);
                        i.putExtra("chatId", chatId);
                        i.putExtra("chatType", chatType);
                        i.putExtra("chatTitle", title);
                        i.putExtra("otherUserId", "");
                        startActivity(i);
                        finish();
                    });
                }

                @Override
                public void onError(String reason) {
                    runOnUiThread(() -> {
                        btnJoin.setEnabled(true);
                        int msg = R.string.join_failed;
                        if ("invite_not_found".equals(reason)) {
                            msg = R.string.invite_not_found;
                        }
                        Toast.makeText(JoinByInviteActivity.this, msg, Toast.LENGTH_LONG).show();
                    });
                }
            });
        });
    }
}
