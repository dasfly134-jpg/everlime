package everlimetests.ru;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Toast;

import androidx.annotation.Nullable;

import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

public class CreateCommunityActivity extends BaseActivity {

    public static final String EXTRA_KIND = "kind";
    public static final String KIND_GROUP = "group";
    public static final String KIND_CHANNEL = "channel";

    private String kind;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_create_community);

        kind = getIntent().getStringExtra(EXTRA_KIND);
        if (kind == null) kind = KIND_GROUP;

        MaterialToolbar toolbar = findViewById(R.id.toolbar);
        toolbar.setTitle(KIND_CHANNEL.equals(kind) ? R.string.fab_create_channel : R.string.fab_create_group);
        toolbar.setNavigationOnClickListener(v -> finish());

        TextInputLayout layoutDescription = findViewById(R.id.layout_description);
        if (KIND_CHANNEL.equals(kind)) {
            layoutDescription.setVisibility(View.VISIBLE);
        }

        TextInputEditText inputName = findViewById(R.id.input_name);
        TextInputEditText inputDescription = findViewById(R.id.input_description);
        MaterialButton btnContinue = findViewById(R.id.btn_continue);

        btnContinue.setOnClickListener(v -> {
            String name = inputName.getText() != null ? inputName.getText().toString().trim() : "";
            if (name.isEmpty()) {
                Toast.makeText(this, R.string.community_name_required, Toast.LENGTH_SHORT).show();
                return;
            }
            String description = inputDescription.getText() != null ? inputDescription.getText().toString().trim() : "";
            Intent i = new Intent(this, PickMembersActivity.class);
            i.putExtra(PickMembersActivity.EXTRA_KIND, kind);
            i.putExtra(PickMembersActivity.EXTRA_NAME, name);
            i.putExtra(PickMembersActivity.EXTRA_DESCRIPTION, description);
            startActivity(i);
            finish();
        });
    }
}
