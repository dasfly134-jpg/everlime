package everlimetests.ru;

import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.bumptech.glide.Glide;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

/**
 * Показывает аватар на весь экран. Закрывается по нажатию.
 */
public class FullscreenImageActivity extends AppCompatActivity {

    private ImageView fullscreenImage;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        View decorView = getWindow().getDecorView();
        int flags = View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
        decorView.setSystemUiVisibility(flags);
        setContentView(R.layout.activity_fullscreen_image);

        fullscreenImage = findViewById(R.id.fullscreen_image);

        String imageUrl = getIntent().getStringExtra("image_url");
        String userId = getIntent().getStringExtra("user_id");
        String imageBase64 = getIntent().getStringExtra("image_base64");

        if (imageUrl != null && !imageUrl.isEmpty()) {
            Glide.with(this).load(imageUrl).into(fullscreenImage);
        } else if (imageBase64 != null && !imageBase64.isEmpty()) {
            try {
                byte[] bytes = android.util.Base64.decode(imageBase64, android.util.Base64.DEFAULT);
                Glide.with(this).load(bytes).into(fullscreenImage);
            } catch (Exception e) {
                Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
                finish();
            }
        } else if (userId != null) {
            if (ProxyApi.shouldUseProxy()) {
                new Thread(() -> {
                    try {
                        org.json.JSONObject user = DbProxy.getUser(userId);
                        String base64 = user != null ? user.optString("avatarBase64", null) : null;
                        if (base64 != null && !base64.isEmpty()) {
                            byte[] bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
                            runOnUiThread(() -> Glide.with(FullscreenImageActivity.this).load(bytes).into(fullscreenImage));
                        }
                    } catch (Exception ignored) {
                        loadAvatarViaFirebase(userId);
                    }
                }).start();
            } else {
                loadAvatarViaFirebase(userId);
            }
        }

        fullscreenImage.setOnClickListener(v -> finish());
    }

    private void loadAvatarViaFirebase(String userId) {
        DatabaseReference ref = FirebaseDb.getInstance().child("users").child(userId).child("avatarBase64");
        ref.addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot ds) {
                String base64 = ds.getValue(String.class);
                if (base64 != null && !base64.isEmpty()) {
                    try {
                        byte[] bytes = android.util.Base64.decode(base64, android.util.Base64.DEFAULT);
                        Glide.with(FullscreenImageActivity.this).load(bytes).into(fullscreenImage);
                    } catch (Exception ignored) {}
                }
            }

            @Override
            public void onCancelled(DatabaseError e) {}
        });
    }
}
