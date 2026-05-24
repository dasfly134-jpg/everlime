package everlimetests.ru;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.MediaController;
import android.widget.Toast;
import android.widget.VideoView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.PopupMenu;

import com.bumptech.glide.Glide;
import com.google.firebase.database.DatabaseReference;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;

/**
 * Просмотр фото, видео или файла из чата.
 * Выход: стрелка назад или меню (три точки) — Сохранить, Изменить (если своё).
 */
public class MediaViewerActivity extends AppCompatActivity {

    public static final String EXTRA_MEDIA_URL = "media_url";
    public static final String EXTRA_MEDIA_TYPE = "media_type";
    public static final String EXTRA_FILE_NAME = "file_name";
    public static final String EXTRA_IS_OWN = "is_own";
    public static final String EXTRA_CHAT_ID = "chat_id";
    public static final String EXTRA_MESSAGE_ID = "message_id";

    private static final int REQ_EDIT_IMAGE = 2010;

    private String mediaUrl;
    private String mediaType;
    private String fileName;
    private boolean isOwn;
    private String chatId;
    private String messageId;

    private ImageView mediaImage;
    private ActivityResultLauncher<String> editImageLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_media_viewer);

        mediaUrl = getIntent().getStringExtra(EXTRA_MEDIA_URL);
        mediaType = getIntent().getStringExtra(EXTRA_MEDIA_TYPE);
        fileName = getIntent().getStringExtra(EXTRA_FILE_NAME);
        isOwn = getIntent().getBooleanExtra(EXTRA_IS_OWN, false);
        chatId = getIntent().getStringExtra(EXTRA_CHAT_ID);
        messageId = getIntent().getStringExtra(EXTRA_MESSAGE_ID);

        if (mediaUrl == null || mediaUrl.isEmpty()) {
            Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        ImageButton btnBack = findViewById(R.id.btn_back);
        ImageButton btnMenu = findViewById(R.id.btn_menu);
        mediaImage = findViewById(R.id.media_image);
        VideoView mediaVideo = findViewById(R.id.media_video);
        LinearLayout filePlaceholder = findViewById(R.id.media_file_placeholder);
        View openBtn = findViewById(R.id.media_file_open);

        btnBack.setOnClickListener(v -> finish());

        editImageLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                this::onNewImagePicked
        );

        btnMenu.setOnClickListener(v -> {
            PopupMenu menu = new PopupMenu(this, v);
            menu.getMenu().add(0, 0, 0, getString(R.string.save));
            if (isOwn && "image".equals(mediaType)) {
                menu.getMenu().add(0, 1, 1, getString(R.string.edit));
            }
            menu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 0) {
                    MediaViewerHelper.saveToDevice(this, mediaUrl, mediaType, fileName);
                    return true;
                }
                if (item.getItemId() == 1) {
                    // Изменить своё фото: выбираем новое изображение
                    if (chatId != null && messageId != null) {
                        editImageLauncher.launch("image/*");
                    } else {
                        Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }
                return false;
            });
            menu.show();
        });

        String type = mediaType != null ? mediaType : "file";

        if ("image".equals(type)) {
            mediaImage.setVisibility(View.VISIBLE);
            mediaVideo.setVisibility(View.GONE);
            filePlaceholder.setVisibility(View.GONE);
            Glide.with(this).load(mediaUrl).into(mediaImage);
        } else if ("video".equals(type)) {
            mediaImage.setVisibility(View.GONE);
            mediaVideo.setVisibility(View.VISIBLE);
            filePlaceholder.setVisibility(View.GONE);
            mediaVideo.setVideoURI(Uri.parse(mediaUrl));
            MediaController ctrl = new MediaController(this);
            ctrl.setAnchorView(mediaVideo);
            mediaVideo.setMediaController(ctrl);
            mediaVideo.start();
        } else {
            mediaImage.setVisibility(View.GONE);
            mediaVideo.setVisibility(View.GONE);
            filePlaceholder.setVisibility(View.VISIBLE);
            android.widget.TextView nameView = findViewById(R.id.media_file_name);
            if (nameView != null) {
                nameView.setText(fileName != null && !fileName.isEmpty() ? fileName : getString(R.string.attach_file));
            }
            openBtn.setOnClickListener(v -> openWithExternal(mediaUrl, mediaType));
        }
    }

    private void onNewImagePicked(@Nullable Uri uri) {
        if (uri == null || chatId == null || messageId == null) return;
        try {
            File temp = File.createTempFile("edit_image", ".jpg", getCacheDir());
            try (InputStream in = getContentResolver().openInputStream(uri);
                 FileOutputStream out = new FileOutputStream(temp)) {
                if (in == null) {
                    Toast.makeText(this, R.string.error_network, Toast.LENGTH_SHORT).show();
                    return;
                }
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                }
            }

            SupabaseStorageHelper.uploadAttachment(temp, chatId, "jpg",
                    url -> {
                        DatabaseReference ref = FirebaseDb.messages(chatId).child(messageId);
                        ref.child("attachmentUrl").setValue(url);
                        mediaUrl = url;
                        if ("image".equals(mediaType) && mediaImage != null) {
                            Glide.with(MediaViewerActivity.this).load(url).into(mediaImage);
                        }
                        Toast.makeText(MediaViewerActivity.this, R.string.saved, Toast.LENGTH_SHORT).show();
                        temp.delete();
                    },
                    err -> {
                        Toast.makeText(MediaViewerActivity.this, err, Toast.LENGTH_SHORT).show();
                        temp.delete();
                    }
            );
        } catch (Exception e) {
            Toast.makeText(this, R.string.error_network, Toast.LENGTH_SHORT).show();
        }
    }

    private void openWithExternal(String url, String type) {
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setData(Uri.parse(url));
        if ("video".equals(type)) intent.setType("video/*");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(Intent.createChooser(intent, getString(R.string.open_with)));
        } catch (Exception e) {
            Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
        }
    }
}
