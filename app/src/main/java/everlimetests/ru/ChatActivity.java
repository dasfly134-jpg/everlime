 package everlimetests.ru;

import android.Manifest;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.OpenableColumns;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.os.Handler;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.PopupMenu;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.database.ChildEventListener;
import com.google.firebase.database.DataSnapshot;
import com.google.firebase.database.DatabaseError;
import com.google.firebase.database.DatabaseReference;
import com.google.firebase.database.ValueEventListener;

import org.json.JSONObject;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.FileInputStream;
import android.util.Base64;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ChatActivity extends BaseActivity {

    private static final int PERM_RECORD_AUDIO = 100;
    private static final int PERM_READ_MEDIA = 101;

    private static final String ATTACH_TYPE_IMAGE = "image";
    private static final String ATTACH_TYPE_VIDEO = "video";
    private static final String ATTACH_TYPE_FILE = "file";
    private static final String ATTACH_TYPE_VIDEO_NOTE = "video_note";

    private String replyToMessageId;
    private String replyToText;
    private String replyToSenderName;
    private boolean canManageCommunity;
    private ActivityResultLauncher<Intent> recordVideoNoteLauncher;

    private String chatId, otherUserId, otherUsername, currentUserId, currentUserNickname;
    private String chatType = ConversationHelper.TYPE_DM;
    private String chatTitle;
    private boolean isCommunityChat;
    private boolean showSenderLabels;
    private boolean canPostMessages = true;
    private final java.util.Map<String, String> senderNicknameCache = new HashMap<>();
    private DatabaseReference mDatabase;
    private RecyclerView recyclerMessages;
    private EditText messageInput;
    private MessageAdapter adapter;
    private List<MessageItem> messages = new ArrayList<>();
    private boolean isInitialLoad = true;
    private MediaRecorder mediaRecorder;
    private MediaPlayer mediaPlayer;
    private File recordingFile;
    private long recordingStartTime;
    private ValueEventListener presenceListener;
    private ValueEventListener typingListener;
    private ChildEventListener messagesListener;
    private boolean otherUserDeleted;
    private DatabaseReference myTypingRef;
    private DatabaseReference otherTypingRef;
    private boolean isOtherTyping = false;
    private Boolean otherUserOnline = null;
    private Handler uiHandler = new Handler();
    private Runnable typingDotsRunnable;
    private Runnable typingStopRunnable;
    private String pendingAttachType;
    private String pendingMimeType;
    private ActivityResultLauncher<Intent> pickAttachmentLauncher;
    private boolean retriedMessagesAfterFirebaseDenied;
    private ValueEventListener selfNicknameListener;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        setContentView(R.layout.activity_chat);

        View root = findViewById(R.id.main);
        View chatHeader = findViewById(R.id.chat_header);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            int top = insets.getInsets(WindowInsetsCompat.Type.systemBars()).top;
            int bottom = Math.max(
                insets.getInsets(WindowInsetsCompat.Type.ime()).bottom,
                insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            );
            chatHeader.setPadding(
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
        ViewCompat.requestApplyInsets(root);

        chatId = getIntent().getStringExtra("chatId");
        otherUserId = getIntent().getStringExtra("otherUserId");
        otherUsername = getIntent().getStringExtra("otherUsername");
        chatType = getIntent().getStringExtra("chatType");
        if (chatType == null) chatType = ConversationHelper.TYPE_DM;
        chatTitle = getIntent().getStringExtra("chatTitle");
        isCommunityChat = ConversationHelper.isCommunity(chatType);
        showSenderLabels = ConversationHelper.TYPE_GROUP.equals(chatType);

        currentUserId = SessionManager.getCurrentUserId(this);
        if (currentUserId == null || currentUserId.isEmpty()) {
            finish();
            return;
        }

        if (chatId == null) {
            finish();
            return;
        }
        if (!isCommunityChat && (otherUserId == null || otherUserId.isEmpty())) {
            finish();
            return;
        }
        if (isCommunityChat && (otherUserId == null || otherUserId.isEmpty())) {
            otherUserId = chatId;
        }

        mDatabase = FirebaseDb.getInstance();

        ImageView chatHeaderAvatar = findViewById(R.id.chat_header_avatar);
        TextView chatHeaderName = findViewById(R.id.chat_header_name);
        TextView chatHeaderStatus = findViewById(R.id.chat_header_status);
        View chatHeaderProfile = findViewById(R.id.chat_header_profile);

        findViewById(R.id.btn_back).setOnClickListener(v -> finish());
        chatHeaderProfile.setOnClickListener(v -> openChatHeaderProfile());

        findViewById(R.id.btn_delete_chat).setOnClickListener(v -> deleteChatAndFinish());
        findViewById(R.id.btn_chat_menu).setOnClickListener(v -> showChatOptionsInChat());
        View btnCall = findViewById(R.id.btn_call);
        if (isCommunityChat) {
            btnCall.setVisibility(View.GONE);
        } else {
            btnCall.setOnClickListener(this::showCallMenu);
        }

        recyclerMessages = findViewById(R.id.recycler_messages);
        messageInput = findViewById(R.id.message_input);

        LinearLayoutManager layoutManager = new LinearLayoutManager(this);
        recyclerMessages.setLayoutManager(layoutManager);
        adapter = new MessageAdapter(
                messages,
                currentUserId,
                chatId,
                (messageId, messageText) -> showMessageContextMenu(messageId, messageText),
                (messageId, attachmentUrl, attachmentType, attachmentName, isOwn) -> showAttachmentContextMenu(messageId, attachmentUrl, attachmentType, attachmentName, isOwn),
                nickname -> openProfileByNickname(nickname),
                this,
                showSenderLabels,
                ""
        );
        recyclerMessages.setAdapter(adapter);

        if (isCommunityChat) {
            String title = chatTitle != null && !chatTitle.isEmpty() ? chatTitle : otherUsername;
            chatHeaderName.setText(title != null ? title : "");
            chatHeaderStatus.setText(ConversationHelper.TYPE_CHANNEL.equals(chatType)
                    ? getString(R.string.chat_type_channel)
                    : getString(R.string.chat_type_group));
            chatHeaderAvatar.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        }

        // После custom token: шапка чата (Firebase), ник для пушей, сообщения.
        FirebaseAuthBridge.syncSessionUid(this, currentUserId, () -> {
            if (isCommunityChat) {
                loadCommunityMeta(chatHeaderName, chatHeaderStatus);
            } else {
                checkOtherUserDeleted(chatHeaderName, chatHeaderStatus, chatHeaderProfile);
            }
            setupSelfNicknameListener();
            loadMessages();
        });

        pickAttachmentLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() != RESULT_OK || result.getData() == null || pendingAttachType == null) return;
                    Uri uri = result.getData().getData();
                    if (uri != null) handlePickedAttachment(uri, pendingAttachType);
                    pendingAttachType = null;
                });

        findViewById(R.id.btn_send).setOnClickListener(v -> sendMessage());
        setupVoiceButton();
        setupAttachButton();
        setupVideoNoteButton();
        setupReplyBar();
        setupPinnedMessageBar();
        recordVideoNoteLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() != RESULT_OK || result.getData() == null) return;
                    String path = result.getData().getStringExtra(RecordVideoNoteActivity.EXTRA_PATH);
                    int dur = result.getData().getIntExtra(RecordVideoNoteActivity.EXTRA_DURATION_SEC, 1);
                    if (path != null) uploadAndSendVideoNote(new File(path), dur);
                });
        runChatEntranceAnimations();
    }

    @Override
    protected void onResume() {
        super.onResume();
        retriedMessagesAfterFirebaseDenied = false;
        FirebaseAuthBridge.syncSessionUid(this, currentUserId, () -> {
            if (ProxyApi.shouldUseProxy()) {
                reloadMessagesFromProxy();
            }
        });
    }

    /** Слушатель своего nickname — только после входа в Firebase (иначе PERMISSION_DENIED). */
    private void setupSelfNicknameListener() {
        if (selfNicknameListener != null) return;
        selfNicknameListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                String nick = snapshot.getValue(String.class);
                currentUserNickname = (nick != null && !nick.isEmpty()) ? nick : null;
                if (adapter != null) {
                    adapter.setMyNicknameLabel(currentUserNickname != null ? currentUserNickname : "");
                }
            }

            @Override
            public void onCancelled(DatabaseError error) {
            }
        };
        mDatabase.child("users").child(currentUserId).child("nickname").addValueEventListener(selfNicknameListener);
    }

    private void runChatEntranceAnimations() {
        View header = findViewById(R.id.chat_header);
        View input = findViewById(R.id.chat_input_container);
        if (header != null) {
            AnimationUtils.fadeIn(header, 220);
        }
        if (input != null) {
            AnimationUtils.slideUp(input, 240);
        }
        if (recyclerMessages != null) {
            recyclerMessages.post(() -> AnimationUtils.animateRecyclerViewItems(recyclerMessages, 220, 24));
        }
    }

    private void animateSendFeedback() {
        View btnSend = findViewById(R.id.btn_send);
        if (btnSend != null) {
            AnimationUtils.animateClickPress(btnSend);
            btnSend.animate()
                    .rotationBy(18f)
                    .setDuration(90)
                    .withEndAction(() -> btnSend.animate().rotation(0f).setDuration(110).start())
                    .start();
        }
        if (messageInput != null) {
            messageInput.animate()
                    .alpha(0.75f)
                    .setDuration(70)
                    .withEndAction(() -> messageInput.animate().alpha(1f).setDuration(120).start())
                    .start();
        }
    }

    private Handler recordingTimerHandler = new Handler();
    private Runnable recordingTimerRunnable;

    private void setupVoiceButton() {
        ImageButton btnVoice = findViewById(R.id.btn_voice);
        View overlay = findViewById(R.id.recording_overlay_include);

        btnVoice.setOnTouchListener((v, event) -> {
            if (event.getAction() == MotionEvent.ACTION_DOWN) {
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.RECORD_AUDIO}, PERM_RECORD_AUDIO);
                    return true;
                }
                startRecording();
                if (overlay != null) {
                    overlay.setVisibility(View.VISIBLE);
                    startRecordingTimer();
                }
                return true;
            } else if (event.getAction() == MotionEvent.ACTION_UP || event.getAction() == MotionEvent.ACTION_CANCEL) {
                if (mediaRecorder != null) {
                    stopRecordingTimer();
                    stopRecordingAndSend();
                    if (overlay != null) overlay.setVisibility(View.GONE);
                }
                return true;
            }
            return false;
        });

        // Кнопка отмены записи
        ImageButton btnCancel = findViewById(R.id.btn_cancel_recording);
        if (btnCancel != null) {
            btnCancel.setOnClickListener(v -> {
                if (mediaRecorder != null) {
                    stopRecordingTimer();
                    mediaRecorder.stop();
                    mediaRecorder.release();
                    mediaRecorder = null;
                    if (recordingFile != null && recordingFile.exists()) {
                        recordingFile.delete();
                    }
                    overlay.setVisibility(View.GONE);
                    Toast.makeText(this, "Запись отменена", Toast.LENGTH_SHORT).show();
                }
            });
        }
    }

    private void startRecordingTimer() {
        recordingStartTime = System.currentTimeMillis();
        recordingTimerRunnable = new Runnable() {
            @Override
            public void run() {
                long elapsed = (System.currentTimeMillis() - recordingStartTime) / 1000;
                TextView timer = findViewById(R.id.recording_timer);
                if (timer != null) {
                    timer.setText(formatVoiceTime((int) (elapsed * 1000)));
                }
                WaveformView waveform = findViewById(R.id.recording_waveform);
                if (waveform != null) {
                    waveform.setProgress((int) ((elapsed * 1000) % 100));
                }
                recordingTimerHandler.postDelayed(this, 200);
            }
        };
        recordingTimerHandler.post(recordingTimerRunnable);
    }

    private void stopRecordingTimer() {
        if (recordingTimerRunnable != null) {
            recordingTimerHandler.removeCallbacks(recordingTimerRunnable);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERM_RECORD_AUDIO && (grantResults.length == 0 || grantResults[0] != PackageManager.PERMISSION_GRANTED)) {
            Toast.makeText(this, R.string.record_permission_denied, Toast.LENGTH_SHORT).show();
        }
        if (requestCode == PERM_READ_MEDIA) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED && pendingAttachType != null && pendingMimeType != null) {
                launchPicker(pendingAttachType, pendingMimeType);
            } else if (grantResults.length == 0 || grantResults[0] != PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
            }
            pendingAttachType = null;
            pendingMimeType = null;
        }
    }

    private void setupAttachButton() {
        ImageButton btnAttach = findViewById(R.id.btn_attach);
        if (btnAttach == null) return;
        btnAttach.setOnClickListener(v -> {
            if (otherUserDeleted) return;
            String[] options = {
                    getString(R.string.attach_photo),
                    getString(R.string.attach_video),
                    getString(R.string.attach_file)
            };
            new AlertDialog.Builder(this)
                    .setItems(options, (dialog, which) -> {
                        if (which == 0) requestPermissionAndPick(ATTACH_TYPE_IMAGE, "image/*");
                        else if (which == 1) requestPermissionAndPick(ATTACH_TYPE_VIDEO, "video/*");
                        else requestPermissionAndPick(ATTACH_TYPE_FILE, "*/*");
                    })
                    .show();
        });
    }

    private void requestPermissionAndPick(String attachType, String mimeType) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED
                    && ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                String[] perms = "image/*".equals(mimeType) ? new String[]{Manifest.permission.READ_MEDIA_IMAGES}
                        : "video/*".equals(mimeType) ? new String[]{Manifest.permission.READ_MEDIA_VIDEO}
                        : new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO};
                pendingAttachType = attachType;
                pendingMimeType = mimeType;
                ActivityCompat.requestPermissions(this, perms, PERM_READ_MEDIA);
                return;
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // Scoped storage: no permission needed for GET_CONTENT
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                pendingAttachType = attachType;
                pendingMimeType = mimeType;
                ActivityCompat.requestPermissions(this, new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, PERM_READ_MEDIA);
                return;
            }
        }
        launchPicker(attachType, mimeType);
    }

    private void launchPicker(String attachType, String mimeType) {
        pendingAttachType = attachType;
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType(mimeType);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        pickAttachmentLauncher.launch(Intent.createChooser(intent, getString(R.string.attach)));
    }

    private void handlePickedAttachment(Uri uri, String attachType) {
        Toast.makeText(this, R.string.attachment_uploading, Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                String ext = getExtensionFromUri(uri, attachType);
                String displayName = getDisplayNameFromUri(uri);
                File temp = File.createTempFile("attach", "." + ext, getCacheDir());
                try (InputStream in = getContentResolver().openInputStream(uri);
                     FileOutputStream out = new FileOutputStream(temp)) {
                    if (in == null) throw new IOException("Cannot open stream");
                    byte[] buf = new byte[8192];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                File file = temp;
                runOnUiThread(() -> uploadAndSendAttachment(file, attachType, ext, displayName));
            } catch (IOException e) {
                runOnUiThread(() -> Toast.makeText(this, R.string.error_network, Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private String getExtensionFromUri(Uri uri, String attachType) {
        String mime = getContentResolver().getType(uri);
        if (mime != null) {
            if (mime.contains("jpeg") || mime.contains("jpg")) return "jpg";
            if (mime.contains("png")) return "png";
            if (mime.contains("gif")) return "gif";
            if (mime.contains("webp")) return "webp";
            if (mime.contains("mp4")) return "mp4";
            if (mime.contains("webm")) return "webm";
            if (mime.contains("3gpp")) return "3gp";
            if (mime.contains("pdf")) return "pdf";
        }
        String path = uri.getPath();
        if (path != null && path.contains(".")) {
            String part = path.substring(path.lastIndexOf('.') + 1);
            if (part.length() <= 4) return part;
        }
        return ATTACH_TYPE_IMAGE.equals(attachType) ? "jpg" : ATTACH_TYPE_VIDEO.equals(attachType) ? "mp4" : "bin";
    }

    private String getDisplayNameFromUri(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) return c.getString(i);
            }
        } catch (Exception ignored) {}
        return null;
    }

    private void uploadAndSendAttachment(File file, String attachType, String ext, String displayName) {
        SupabaseStorageHelper.uploadAttachment(file, chatId, ext,
                url -> {
                    sendAttachmentMessage(url, attachType, displayName);
                    file.delete();
                },
                err -> {
                    Toast.makeText(this, err, Toast.LENGTH_SHORT).show();
                    file.delete();
                });
    }

    private void sendAttachmentMessage(String attachmentUrl, String type, String fileName) {
        String previewText = type.equals(ATTACH_TYPE_IMAGE) ? getString(R.string.attach_photo)
                : type.equals(ATTACH_TYPE_VIDEO) ? getString(R.string.attach_video)
                : (fileName != null && !fileName.isEmpty() ? fileName : getString(R.string.attach_file));
        if (ProxyApi.useDirectFirebaseRtdb()) {
            sendAttachmentMessageViaFirebase(attachmentUrl, type, fileName, previewText);
            return;
        }
        new Thread(() -> {
            try {
                long now = System.currentTimeMillis();
                JSONObject msg = new JSONObject();
                msg.put("senderId", currentUserId);
                msg.put("type", type);
                msg.put("attachmentUrl", attachmentUrl);
                msg.put("attachmentName", fileName != null ? fileName : "");
                msg.put("text", previewText);
                msg.put("timestamp", now);
                DbProxy.pushMessage(chatId, msg);
                JSONObject updates = new JSONObject();
                updates.put("lastMessage", previewText);
                updates.put("lastTime", now);
                DbProxy.updateJson("userChats/" + currentUserId + "/" + chatId, updates);
                runOnUiThread(() -> {
                    if (!isCommunityChat) notifyViaSupabase(previewText);
                    reloadMessagesFromProxy();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (ProxyApi.useDirectFirebaseRtdb()) {
                        sendAttachmentMessageViaFirebase(attachmentUrl, type, fileName, previewText);
                    } else {
                        Toast.makeText(this, R.string.error_network, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    private void sendAttachmentMessageViaFirebase(String attachmentUrl, String type, String fileName, String previewText) {
        String key = mDatabase.child("messages").child(chatId).push().getKey();
        if (key == null) return;
        long now = System.currentTimeMillis();
        Map<String, Object> msg = new HashMap<>();
        msg.put("senderId", currentUserId);
        msg.put("type", type);
        msg.put("attachmentUrl", attachmentUrl);
        msg.put("attachmentName", fileName != null ? fileName : "");
        msg.put("text", previewText);
        msg.put("timestamp", now);
        mDatabase.child("messages").child(chatId).child(key).setValue(msg);
        updateChatLastMessage(previewText, now);
        if (!isCommunityChat) notifyViaSupabase(previewText);
        recyclerMessages.post(() -> { if (!messages.isEmpty()) recyclerMessages.scrollToPosition(messages.size() - 1); });
    }

    private void openChatHeaderProfile() {
        if (isCommunityChat) {
            startActivity(new Intent(this, GroupInfoActivity.class)
                    .putExtra(GroupInfoActivity.EXTRA_CHAT_ID, chatId)
                    .putExtra(GroupInfoActivity.EXTRA_CHAT_TYPE, chatType)
                    .putExtra(GroupInfoActivity.EXTRA_TITLE, chatTitle != null ? chatTitle : otherUsername));
        } else {
            startActivity(new Intent(this, UserProfileActivity.class).putExtra("userId", otherUserId));
        }
    }

    private void loadCommunityMeta(TextView nameView, TextView statusView) {
        ImageView headerAvatar = findViewById(R.id.chat_header_avatar);
        CommunityDbHelper.loadChat(chatId, new CommunityDbHelper.ChatCallback() {
            @Override
            public void onResult(org.json.JSONObject chat) {
                String title = chat.optString("title", "");
                if (!title.isEmpty()) {
                    chatTitle = title;
                    nameView.setText(title);
                }
                String wp = chat.optString("wallpaperColor", "");
                if (!wp.isEmpty()) {
                    ChatWallpaperHelper.apply(recyclerMessages, wp);
                }
                String avatar = chat.optString("avatarUrl", "");
                String display = chatTitle != null && !chatTitle.isEmpty() ? chatTitle : title;
                boolean isChannel = ConversationHelper.TYPE_CHANNEL.equals(
                        chat.optString("type", chatType != null ? chatType : ConversationHelper.TYPE_GROUP));
                CommunityAvatarHelper.bind(headerAvatar, null, avatar, display, wp, isChannel);

                String type = chat.optString("type", "");
                if (!type.isEmpty()) chatType = type;
                String ownerId = chat.optString("ownerId", "");
                org.json.JSONObject admins = chat.optJSONObject("admins");
                boolean isAdmin = admins != null && admins.optBoolean(currentUserId, false);

                if (ConversationHelper.TYPE_CHANNEL.equals(chatType)) {
                    canPostMessages = isAdmin;
                    canManageCommunity = isAdmin || currentUserId.equals(ownerId);
                    applyChannelPostRestrictions();
                } else {
                    org.json.JSONObject members = chat.optJSONObject("members");
                    canPostMessages = members != null && members.has(currentUserId);
                    canManageCommunity = currentUserId.equals(ownerId) || isAdmin;
                    showSenderLabels = true;
                    adapter.setShowSenderLabels(true);
                }
                loadPinnedMessage();
            }

            @Override
            public void onError(Exception e) {
                FirebaseDb.getInstance().child("chats").child(chatId)
                        .addListenerForSingleValueEvent(new ValueEventListener() {
                            @Override
                            public void onDataChange(DataSnapshot snapshot) {
                                String title = snapshot.child("title").getValue(String.class);
                                if (title != null && !title.isEmpty()) {
                                    chatTitle = title;
                                    nameView.setText(title);
                                }
                                String wp = snapshot.child("wallpaperColor").getValue(String.class);
                                if (wp != null) {
                                    ChatWallpaperHelper.apply(recyclerMessages, wp);
                                }
                                String type = snapshot.child("type").getValue(String.class);
                                if (type != null) chatType = type;
                                if (ConversationHelper.TYPE_CHANNEL.equals(chatType)) {
                                    Boolean admin = snapshot.child("admins").child(currentUserId).getValue(Boolean.class);
                                    canPostMessages = Boolean.TRUE.equals(admin);
                                    canManageCommunity = Boolean.TRUE.equals(admin)
                                            || currentUserId.equals(snapshot.child("ownerId").getValue(String.class));
                                    applyChannelPostRestrictions();
                                } else {
                                    canPostMessages = snapshot.child("members").child(currentUserId).exists();
                                    canManageCommunity = currentUserId.equals(snapshot.child("ownerId").getValue(String.class))
                                            || Boolean.TRUE.equals(snapshot.child("admins").child(currentUserId).getValue(Boolean.class));
                                    showSenderLabels = true;
                                    adapter.setShowSenderLabels(true);
                                }
                                loadPinnedMessage();
                            }

                            @Override public void onCancelled(DatabaseError error) {}
                        });
            }
        });
    }

    private void applyChannelPostRestrictions() {
        View inputBar = findViewById(R.id.chat_input_container);
        if (!canPostMessages) {
            messageInput.setEnabled(false);
            messageInput.setHint(R.string.channel_read_only);
            findViewById(R.id.btn_send).setEnabled(false);
            View btnVoice = findViewById(R.id.btn_voice);
            if (btnVoice != null) btnVoice.setEnabled(false);
            View btnAttach = findViewById(R.id.btn_attach);
            if (btnAttach != null) btnAttach.setEnabled(false);
        }
    }

    private void updateChatLastMessage(String preview, long now) {
        mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastMessage").setValue(preview);
        mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastTime").setValue(now);
        mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastReadTime").setValue(now);
        if (isCommunityChat) {
            String broadcastPreview = preview;
            if (ConversationHelper.TYPE_GROUP.equals(chatType) && currentUserNickname != null) {
                broadcastPreview = currentUserNickname + ": " + preview;
            }
            ConversationHelper.broadcastLastMessage(chatId, chatType, broadcastPreview, now);
        } else if (otherUserId != null && !otherUserId.equals(chatId)) {
            mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastMessage").setValue(preview);
            mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastTime").setValue(now);
        }
    }

    private void enrichMessagesWithNicknames(Runnable onDone) {
        if (!showSenderLabels) {
            if (onDone != null) onDone.run();
            return;
        }
        java.util.Set<String> missing = new HashSet<>();
        for (MessageItem item : messages) {
            if (item.senderId == null || item.senderId.equals(currentUserId)) continue;
            if (item.senderNickname != null && !item.senderNickname.isEmpty()) continue;
            if (senderNicknameCache.containsKey(item.senderId)) {
                item.senderNickname = senderNicknameCache.get(item.senderId);
                continue;
            }
            missing.add(item.senderId);
        }
        if (missing.isEmpty()) {
            if (onDone != null) onDone.run();
            return;
        }
        final int[] left = {missing.size()};
        for (String uid : missing) {
            FirebaseDb.users().child(uid).child("nickname").addListenerForSingleValueEvent(new ValueEventListener() {
                @Override
                public void onDataChange(DataSnapshot snapshot) {
                    String nick = snapshot.getValue(String.class);
                    if (nick == null || nick.isEmpty()) nick = uid;
                    senderNicknameCache.put(uid, nick);
                    for (MessageItem item : messages) {
                        if (uid.equals(item.senderId)) item.senderNickname = nick;
                    }
                    left[0]--;
                    if (left[0] <= 0 && onDone != null) onDone.run();
                }

                @Override
                public void onCancelled(DatabaseError error) {
                    senderNicknameCache.put(uid, uid);
                    left[0]--;
                    if (left[0] <= 0 && onDone != null) onDone.run();
                }
            });
        }
    }

    private void setupVideoNoteButton() {
        View btn = findViewById(R.id.btn_video_note);
        if (btn == null) return;
        btn.setOnClickListener(v -> {
            if (!canPostMessages) {
                Toast.makeText(this, R.string.channel_read_only, Toast.LENGTH_SHORT).show();
                return;
            }
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
                    || ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, PERM_RECORD_AUDIO);
                return;
            }
            recordVideoNoteLauncher.launch(new Intent(this, RecordVideoNoteActivity.class));
        });
    }

    private void setupReplyBar() {
        findViewById(R.id.btn_cancel_reply).setOnClickListener(v -> clearReply());
    }

    private void setupPinnedMessageBar() {
        findViewById(R.id.btn_unpin).setOnClickListener(v -> {
            if (!canManageCommunity) return;
            FirebaseDb.getInstance().child("chats").child(chatId).child("pinnedMessageId").removeValue();
            findViewById(R.id.pinned_message_bar).setVisibility(View.GONE);
        });
    }

    private void loadPinnedMessage() {
        if (!isCommunityChat) return;
        FirebaseDb.getInstance().child("chats").child(chatId).child("pinnedMessageId")
                .addValueEventListener(new ValueEventListener() {
                    @Override
                    public void onDataChange(DataSnapshot snapshot) {
                        String msgId = snapshot.getValue(String.class);
                        View bar = findViewById(R.id.pinned_message_bar);
                        TextView tv = findViewById(R.id.pinned_message_text);
                        if (msgId == null || msgId.isEmpty()) {
                            bar.setVisibility(View.GONE);
                            return;
                        }
                        mDatabase.child("messages").child(chatId).child(msgId)
                                .addListenerForSingleValueEvent(new ValueEventListener() {
                                    @Override
                                    public void onDataChange(DataSnapshot msgSnap) {
                                        String text = msgSnap.child("text").getValue(String.class);
                                        String type = msgSnap.child("type").getValue(String.class);
                                        if (text == null || text.isEmpty()) {
                                            if ("voice".equals(type)) text = getString(R.string.voice_message);
                                            else if (ATTACH_TYPE_VIDEO_NOTE.equals(type)) text = getString(R.string.video_note);
                                            else text = getString(R.string.message_pinned);
                                        }
                                        tv.setText(text);
                                        bar.setVisibility(View.VISIBLE);
                                    }
                                    @Override public void onCancelled(DatabaseError error) {}
                                });
                    }
                    @Override public void onCancelled(DatabaseError error) {}
                });
    }

    private void startReply(MessageItem item) {
        replyToMessageId = item.id;
        replyToText = item.text != null ? item.text : "";
        replyToSenderName = item.senderId != null && item.senderId.equals(currentUserId)
                ? getString(R.string.you_label)
                : (item.senderNickname != null ? item.senderNickname : item.senderId);
        View bar = findViewById(R.id.reply_preview_bar);
        bar.setVisibility(View.VISIBLE);
        ((TextView) findViewById(R.id.reply_preview_author)).setText(replyToSenderName);
        ((TextView) findViewById(R.id.reply_preview_text)).setText(replyToText);
    }

    private void clearReply() {
        replyToMessageId = null;
        replyToText = null;
        replyToSenderName = null;
        findViewById(R.id.reply_preview_bar).setVisibility(View.GONE);
    }

    private void pinMessage(String messageId) {
        if (!canManageCommunity) {
            Toast.makeText(this, R.string.only_admin_can_edit, Toast.LENGTH_SHORT).show();
            return;
        }
        FirebaseDb.getInstance().child("chats").child(chatId).child("pinnedMessageId").setValue(messageId);
        Toast.makeText(this, R.string.message_pinned, Toast.LENGTH_SHORT).show();
    }

    private void uploadAndSendVideoNote(File file, int durationSec) {
        SupabaseStorageHelper.uploadAttachment(file, chatId, "mp4",
                url -> sendVideoNoteMessage(url, durationSec),
                err -> Toast.makeText(this, err, Toast.LENGTH_SHORT).show());
    }

    private void sendVideoNoteMessage(String url, int durationSec) {
        String preview = getString(R.string.video_note);
        if (ProxyApi.useDirectFirebaseRtdb()) {
            long now = System.currentTimeMillis();
            Map<String, Object> msg = new HashMap<>();
            msg.put("senderId", currentUserId);
            msg.put("type", ATTACH_TYPE_VIDEO_NOTE);
            msg.put("attachmentUrl", url);
            msg.put("duration", durationSec);
            msg.put("text", preview);
            msg.put("timestamp", now);
            applyReplyFields(msg);
            String key = mDatabase.child("messages").child(chatId).push().getKey();
            if (key == null) return;
            mDatabase.child("messages").child(chatId).child(key).setValue(msg);
            updateChatLastMessage(preview, now);
            return;
        }
        new Thread(() -> {
            try {
                long now = System.currentTimeMillis();
                JSONObject msg = new JSONObject();
                msg.put("senderId", currentUserId);
                msg.put("type", ATTACH_TYPE_VIDEO_NOTE);
                msg.put("attachmentUrl", url);
                msg.put("duration", durationSec);
                msg.put("text", preview);
                msg.put("timestamp", now);
                applyReplyFields(msg);
                DbProxy.pushMessage(chatId, msg);
                JSONObject updates = new JSONObject();
                updates.put("lastMessage", preview);
                updates.put("lastTime", now);
                DbProxy.updateJson("userChats/" + currentUserId + "/" + chatId, updates);
                if (!isCommunityChat && otherUserId != null && !otherUserId.isEmpty()) {
                    JSONObject updatesOther = new JSONObject();
                    updatesOther.put("lastMessage", preview);
                    updatesOther.put("lastTime", now);
                    DbProxy.updateJson("userChats/" + otherUserId + "/" + chatId, updatesOther);
                } else if (isCommunityChat) {
                    ConversationHelper.broadcastLastMessage(chatId, chatType, preview, now);
                }
                runOnUiThread(() -> {
                    clearReply();
                    if (!isCommunityChat) notifyViaSupabase(preview);
                    reloadMessagesFromProxy();
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, R.string.error_network, Toast.LENGTH_SHORT).show());
            }
        }).start();
    }

    private void applyReplyFields(Map<String, Object> msg) {
        if (replyToMessageId != null) {
            msg.put("replyToId", replyToMessageId);
            msg.put("replyToText", replyToText != null ? replyToText : "");
            msg.put("replyToSenderName", replyToSenderName != null ? replyToSenderName : "");
            clearReply();
        }
    }

    private void applyReplyFields(JSONObject msg) throws org.json.JSONException {
        if (replyToMessageId != null) {
            msg.put("replyToId", replyToMessageId);
            msg.put("replyToText", replyToText != null ? replyToText : "");
            msg.put("replyToSenderName", replyToSenderName != null ? replyToSenderName : "");
        }
    }

    private void fillReplyFields(MessageItem item, DataSnapshot ds) {
        item.replyToId = ds.child("replyToId").getValue(String.class);
        item.replyToText = ds.child("replyToText").getValue(String.class);
        item.replyToSenderName = ds.child("replyToSenderName").getValue(String.class);
    }

    private void fillReplyFields(MessageItem item, JSONObject obj) {
        item.replyToId = obj.optString("replyToId", null);
        item.replyToText = obj.optString("replyToText", null);
        item.replyToSenderName = obj.optString("replyToSenderName", null);
    }

    private MessageItem buildMessageFromSnapshot(String id, DataSnapshot ds) {
        String senderId = ds.child("senderId").getValue(String.class);
        if (senderId == null) return null;
        String text = ds.child("text").getValue(String.class);
        String type = ds.child("type").getValue(String.class);
        String voiceUrl = ds.child("voiceUrl").getValue(String.class);
        String voiceBase64 = ds.child("voiceBase64").getValue(String.class);
        Long durationObj = ds.child("duration").getValue(Long.class);
        int duration = durationObj != null ? durationObj.intValue() : 0;
        Long time = ds.child("timestamp").getValue(Long.class);
        Boolean isEdited = ds.child("isEdited").getValue(Boolean.class);
        Boolean deletedForSender = ds.child("deletedForSender").getValue(Boolean.class);
        if (Boolean.TRUE.equals(deletedForSender) && senderId.equals(currentUserId)) return null;

        boolean isVoice = "voice".equals(type) && ((voiceUrl != null && !voiceUrl.isEmpty()) || (voiceBase64 != null && !voiceBase64.isEmpty()));
        String effectiveVoiceRef = (voiceBase64 != null && !voiceBase64.isEmpty()) ? ("base64:" + voiceBase64) : voiceUrl;
        String attachmentUrl = ds.child("attachmentUrl").getValue(String.class);
        String attachmentName = ds.child("attachmentName").getValue(String.class);
        String attachType = null;
        if (ATTACH_TYPE_VIDEO_NOTE.equals(type)) attachType = ATTACH_TYPE_VIDEO_NOTE;
        else if (type != null && (type.equals(ATTACH_TYPE_IMAGE) || type.equals(ATTACH_TYPE_VIDEO) || type.equals(ATTACH_TYPE_FILE))) {
            attachType = type;
        }
        String dispText = text != null ? text : (isVoice ? getString(R.string.voice_message)
                : (ATTACH_TYPE_VIDEO_NOTE.equals(type) ? getString(R.string.video_note)
                : (attachType != null ? (attachmentName != null && !attachmentName.isEmpty() ? attachmentName : getString(R.string.attach_file)) : "")));

        MessageItem item = new MessageItem(id, senderId, dispText, time != null ? time : 0, Boolean.TRUE.equals(isEdited),
                isVoice, effectiveVoiceRef, duration, attachType, attachmentUrl, attachmentName);
        fillReplyFields(item, ds);
        return item;
    }

    private void resolveNicknameForMessage(MessageItem item, String senderId) {
        if (senderNicknameCache.containsKey(senderId)) {
            item.senderNickname = senderNicknameCache.get(senderId);
            adapter.notifyDataSetChanged();
            return;
        }
        FirebaseDb.users().child(senderId).child("nickname").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                String nick = snapshot.getValue(String.class);
                if (nick == null || nick.isEmpty()) nick = senderId;
                senderNicknameCache.put(senderId, nick);
                item.senderNickname = nick;
                int idx = messages.indexOf(item);
                if (idx >= 0) adapter.notifyItemChanged(idx);
                else adapter.notifyDataSetChanged();
            }

            @Override
            public void onCancelled(DatabaseError error) {}
        });
    }

    /** Заголовок чата и статус собеседника через Firebase (fallback, если прокси не отдал данные). */
    private void checkOtherUserDeletedViaFirebase(TextView nameView, TextView statusView, View profileView) {
        mDatabase.child("users").child(otherUserId).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                Boolean deleted = snapshot.child("deleted").getValue(Boolean.class);
                otherUserDeleted = Boolean.TRUE.equals(deleted);

                if (otherUserDeleted) {
                    nameView.setText(R.string.deleted_account);
                    NicknameColorUi.apply(nameView, null);
                    statusView.setVisibility(View.GONE);
                    View inputContainer = findViewById(R.id.chat_input_container);
                    Button btnDelete = findViewById(R.id.btn_delete_chat);
                    if (inputContainer != null) inputContainer.setVisibility(View.GONE);
                    if (btnDelete != null) btnDelete.setVisibility(View.VISIBLE);
                    messageInput.setEnabled(false);
                    findViewById(R.id.btn_voice).setEnabled(false);
                    findViewById(R.id.btn_send).setEnabled(false);
                    View btnAttach = findViewById(R.id.btn_attach);
                    if (btnAttach != null) btnAttach.setEnabled(false);
                } else {
                    // Подписываемся на изменение nickname и username собеседника
                    mDatabase.child("users").child(otherUserId)
                            .addValueEventListener(new ValueEventListener() {
                                @Override
                                public void onDataChange(DataSnapshot snapshot) {
                                    String nick = snapshot.child("nickname").getValue(String.class);
                                    String username = snapshot.child("username").getValue(String.class);

                                    // Используем nickname как отображаемое имя
                                    String displayName = UsernameUtils.getDisplayName(
                                            nick,
                                            username,
                                            otherUsername != null ? otherUsername : getString(R.string.chats_title)
                                    );
                                    nameView.setText(displayName);
                                    mDatabase.child("publicProfile").child(otherUserId).child("nicknameColorHex")
                                            .addListenerForSingleValueEvent(new ValueEventListener() {
                                                @Override
                                                public void onDataChange(DataSnapshot snap) {
                                                    String hex = snap.getValue(String.class);
                                                    NicknameColorUi.apply(nameView, hex);
                                                }

                                                @Override
                                                public void onCancelled(DatabaseError error) {
                                                    NicknameColorUi.apply(nameView, null);
                                                }
                                            });
                                }

                                @Override
                                public void onCancelled(DatabaseError error) { }
                            });

                    AvatarHelper.loadAvatar((ImageView) findViewById(R.id.chat_header_avatar), mDatabase.child("users"), otherUserId);
                    setupPresenceListener(statusView);
                    setupTypingIndicator(statusView);
                }
            }
            @Override
            public void onCancelled(DatabaseError error) {
                nameView.setText(otherUsername != null ? otherUsername : getString(R.string.chats_title));
                AvatarHelper.loadAvatar((ImageView) findViewById(R.id.chat_header_avatar), mDatabase.child("users"), otherUserId);
                setupPresenceListener(statusView);
                setupTypingIndicator(statusView);
            }
        });
    }

    private void checkOtherUserDeleted(TextView nameView, TextView statusView, View profileView) {
        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    JSONObject user = DbProxy.getUser(otherUserId);
                    if (user == null) {
                        runOnUiThread(() -> checkOtherUserDeletedViaFirebase(nameView, statusView, profileView));
                        return;
                    }
                    runOnUiThread(() -> {
                        boolean deleted = user.optBoolean("deleted", false);
                        otherUserDeleted = deleted;
                        if (deleted) {
                            nameView.setText(R.string.deleted_account);
                            NicknameColorUi.apply(nameView, null);
                            statusView.setVisibility(View.GONE);
                            View inputContainer = findViewById(R.id.chat_input_container);
                            Button btnDelete = findViewById(R.id.btn_delete_chat);
                            if (inputContainer != null) inputContainer.setVisibility(View.GONE);
                            if (btnDelete != null) btnDelete.setVisibility(View.VISIBLE);
                            messageInput.setEnabled(false);
                            findViewById(R.id.btn_voice).setEnabled(false);
                            findViewById(R.id.btn_send).setEnabled(false);
                            View btnAttach = findViewById(R.id.btn_attach);
                            if (btnAttach != null) btnAttach.setEnabled(false);
                            return;
                        }

                        String nick = user.optString("nickname", null);
                        String username = user.optString("username", null);
                        String displayName = UsernameUtils.getDisplayName(
                                nick,
                                username,
                                otherUsername != null ? otherUsername : getString(R.string.chats_title)
                        );
                        nameView.setText(displayName);
                        NicknameColorUi.apply(nameView, user.optString("nicknameColorHex", ""));
                        AvatarHelper.loadAvatar((ImageView) findViewById(R.id.chat_header_avatar), mDatabase.child("users"), otherUserId);
                        if (!ProxyApi.shouldUseProxy()) {
                            setupPresenceListener(statusView);
                            setupTypingIndicator(statusView);
                        } else {
                            statusView.setText("");
                        }
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> checkOtherUserDeletedViaFirebase(nameView, statusView, profileView));
                }
            }).start();
            return;
        }
        checkOtherUserDeletedViaFirebase(nameView, statusView, profileView);
    }

    private void showChatOptionsInChat() {
        mDatabase.child("userChats").child(currentUserId).child(chatId).child("pinned").addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                boolean pinned = Boolean.TRUE.equals(snapshot.getValue(Boolean.class));
                showChatOptionsDialog(pinned);
            }
            @Override
            public void onCancelled(DatabaseError error) {
                showChatOptionsDialog(false);
            }
        });
    }

    private void showChatOptionsDialog(boolean pinned) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_chat_options, null);
        Button optionGroupInfo = dialogView.findViewById(R.id.option_group_info);
        Button optionPin = dialogView.findViewById(R.id.option_pin);
        Button optionClear = dialogView.findViewById(R.id.option_clear);
        Button optionDelete = dialogView.findViewById(R.id.option_delete);
        Button optionProfile = dialogView.findViewById(R.id.option_profile);

        if (isCommunityChat) {
            optionGroupInfo.setVisibility(View.VISIBLE);
            optionProfile.setVisibility(View.GONE);
        } else {
            optionGroupInfo.setVisibility(View.GONE);
            optionProfile.setVisibility(View.VISIBLE);
        }

        optionPin.setText(pinned ? R.string.unpin_chat : R.string.pin_chat);

        androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setView(dialogView)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }
        
        // Анимация появления диалога
        dialog.setOnShowListener(d -> {
            AnimationUtils.scaleUp(dialogView, 250);
        });

        optionGroupInfo.setOnClickListener(v -> {
            AnimationUtils.animateClickPress(v);
            dialog.dismiss();
            openChatHeaderProfile();
        });
        optionPin.setOnClickListener(v -> {
            AnimationUtils.animateClickPress(v);
            dialog.dismiss();
            mDatabase.child("userChats").child(currentUserId).child(chatId).child("pinned").setValue(!pinned);
        });
        optionClear.setOnClickListener(v -> {
            AnimationUtils.animateClickPress(v);
            dialog.dismiss();
            new androidx.appcompat.app.AlertDialog.Builder(this)
                    .setView(LayoutInflater.from(this).inflate(R.layout.dialog_message_actions, null))
                    .setMessage(R.string.clear_chat_confirm)
                    .setPositiveButton(R.string.clear_chat, (d, w) -> {
                        mDatabase.child("messages").child(chatId).removeValue();
                        mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastMessage").setValue("");
                        mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastTime").setValue(0);
                        if (!isCommunityChat && otherUserId != null && !otherUserId.isEmpty()) {
                            mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastMessage").setValue("");
                            mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastTime").setValue(0);
                        } else if (isCommunityChat) {
                            ConversationHelper.broadcastUserChatField(chatId, chatType, "lastMessage", "");
                            ConversationHelper.broadcastUserChatField(chatId, chatType, "lastTime", 0L);
                        }
                        messages.clear();
                        adapter.notifyDataSetChanged();
                        Toast.makeText(this, R.string.message_deleted, Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton(android.R.string.cancel, null)
                    .show();
        });
        optionDelete.setOnClickListener(v -> {
            AnimationUtils.animateClickPress(v);
            dialog.dismiss();
            deleteChatAndFinish();
        });
        optionProfile.setOnClickListener(v -> {
            AnimationUtils.animateClickPress(v);
            dialog.dismiss();
            startActivity(new Intent(this, UserProfileActivity.class).putExtra("userId", otherUserId));
        });
        dialog.show();
    }

    private void deleteChatAndFinish() {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(R.string.delete_chat_confirm)
                .setPositiveButton(R.string.delete_chat, (d, w) -> {
                    mDatabase.child("userChats").child(currentUserId).child(chatId).removeValue();
                    mDatabase.child("userChats").child(otherUserId).child(chatId).removeValue();
                    Toast.makeText(this, R.string.message_deleted, Toast.LENGTH_SHORT).show();
                    startActivity(new Intent(this, MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
                    finish();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void showCallMenu(View anchor) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 0, 0, getString(R.string.voice_call));
        menu.getMenu().add(0, 1, 1, getString(R.string.video_call));
        menu.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                startOutgoingCall("video");
            } else {
                startOutgoingCall("voice");
            }
            return true;
        });
        menu.show();
    }

    private void startOutgoingCall(String type) {
        try {
            if (currentUserId == null || otherUserId == null || chatId == null) {
                Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
                return;
            }
            if (!ProxyApi.useDirectFirebaseRtdb()) {
                startOutgoingCallViaProxy(type);
                return;
            }
            String id = FirebaseDb.getInstance().child("calls").push().getKey();
            if (id == null || id.isEmpty()) {
                Toast.makeText(this, R.string.error_unknown, Toast.LENGTH_SHORT).show();
                return;
            }

            long now = System.currentTimeMillis();
            Map<String, Object> call = new HashMap<>();
            call.put("callerId", currentUserId);
            call.put("calleeId", otherUserId);
            call.put("chatId", chatId);
            call.put("type", type);
            call.put("status", "ringing");
            call.put("createdAt", now);

            Map<String, Object> inbox = new HashMap<>();
            inbox.put("from", currentUserId);
            inbox.put("chatId", chatId);
            inbox.put("type", type);
            inbox.put("createdAt", now);

            Map<String, Object> updates = new HashMap<>();
            updates.put("calls/" + id, call);
            updates.put("call_inbox/" + otherUserId + "/" + id, inbox);
            FirebaseDb.getInstance().updateChildren(updates)
                    .addOnFailureListener(e -> runOnUiThread(() ->
                            Toast.makeText(this, getString(R.string.call_start_failed, e.getMessage()), Toast.LENGTH_LONG).show()));

            notifyCallViaSupabase(id, otherUserId, type);
            openOutgoingCallScreen(id, type);
        } catch (Exception e) {
            Toast.makeText(this, "Ошибка запуска звонка: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void startOutgoingCallViaProxy(String type) {
        new Thread(() -> {
            try {
                String id = ProxyApi.getPushKey("calls");
                if (id == null || id.isEmpty()) {
                    throw new IllegalStateException("no_call_id");
                }
                long now = System.currentTimeMillis();
                JSONObject call = new JSONObject();
                call.put("callerId", currentUserId);
                call.put("calleeId", otherUserId);
                call.put("chatId", chatId);
                call.put("type", type);
                call.put("status", "ringing");
                call.put("createdAt", now);
                JSONObject inbox = new JSONObject();
                inbox.put("from", currentUserId);
                inbox.put("chatId", chatId);
                inbox.put("type", type);
                inbox.put("createdAt", now);
                DbProxy.setJson("calls/" + id, call);
                DbProxy.setJson("call_inbox/" + otherUserId + "/" + id, inbox);
                final String callId = id;
                runOnUiThread(() -> {
                    notifyCallViaSupabase(callId, otherUserId, type);
                    openOutgoingCallScreen(callId, type);
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this,
                        getString(R.string.call_start_failed, e.getMessage() != null ? e.getMessage() : ""),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void openOutgoingCallScreen(String callId, String type) {
        Intent i = new Intent(this, CallActivity.class);
        i.putExtra(CallActivity.EXTRA_CALL_ID, callId);
        i.putExtra(CallActivity.EXTRA_OTHER_USER_ID, otherUserId);
        i.putExtra(CallActivity.EXTRA_CALL_TYPE, type);
        i.putExtra(CallActivity.EXTRA_IS_CALLER, true);
        startActivity(i);
    }

    private void setupPresenceListener(TextView statusView) {
        presenceListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                Boolean online = snapshot.getValue(Boolean.class);
                otherUserOnline = online;
                if (!isOtherTyping) {
                    statusView.setText(online != null && online ? R.string.status_online : R.string.status_offline);
                }
            }
            @Override
            public void onCancelled(DatabaseError error) {}
        };
        mDatabase.child("users").child(otherUserId).child("online").addValueEventListener(presenceListener);
        statusView.setText(R.string.status_offline);
    }

    private void setupTypingIndicator(TextView statusView) {
        myTypingRef = mDatabase.child("typing").child(chatId).child(currentUserId);
        otherTypingRef = mDatabase.child("typing").child(chatId).child(otherUserId);

        // Следим за полем ввода текущего пользователя и обновляем флаг typing
        messageInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (myTypingRef == null) return;
                myTypingRef.setValue(s != null && s.length() > 0);

                if (typingStopRunnable != null) {
                    uiHandler.removeCallbacks(typingStopRunnable);
                }
                typingStopRunnable = () -> {
                    if (myTypingRef != null) {
                        myTypingRef.setValue(false);
                    }
                };
                uiHandler.postDelayed(typingStopRunnable, 2000);
            }

            @Override
            public void afterTextChanged(android.text.Editable s) {}
        });

        // Слушаем флаг typing собеседника
        typingListener = new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                Boolean typing = snapshot.getValue(Boolean.class);
                if (typing != null && typing) {
                    isOtherTyping = true;
                    startTypingDots(statusView);
                } else {
                    isOtherTyping = false;
                    stopTypingDots();
                    if (otherUserOnline != null) {
                        statusView.setText(otherUserOnline ? R.string.status_online : R.string.status_offline);
                    } else {
                        statusView.setText(R.string.status_offline);
                    }
                }
            }

            @Override
            public void onCancelled(DatabaseError error) {}
        };
        otherTypingRef.addValueEventListener(typingListener);
    }

    private void startTypingDots(TextView statusView) {
        final String base = getString(R.string.status_typing);
        if (typingDotsRunnable != null) {
            uiHandler.removeCallbacks(typingDotsRunnable);
        }
        typingDotsRunnable = new Runnable() {
            int step = 0;
            @Override
            public void run() {
                String dots;
                switch (step % 4) {
                    case 1: dots = "."; break;
                    case 2: dots = ".."; break;
                    case 3: dots = "..."; break;
                    default: dots = ""; break;
                }
                statusView.setText(base + dots);
                step++;
                uiHandler.postDelayed(this, 400);
            }
        };
        uiHandler.post(typingDotsRunnable);
    }

    private void stopTypingDots() {
        if (typingDotsRunnable != null) {
            uiHandler.removeCallbacks(typingDotsRunnable);
            typingDotsRunnable = null;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (selfNicknameListener != null && mDatabase != null && currentUserId != null) {
            mDatabase.child("users").child(currentUserId).child("nickname").removeEventListener(selfNicknameListener);
            selfNicknameListener = null;
        }
        // Очищаем слушатель присутствия
        if (presenceListener != null && mDatabase != null && otherUserId != null) {
            mDatabase.child("users").child(otherUserId).child("online").removeEventListener(presenceListener);
        }
        // Очищаем слушатель печати
        if (typingListener != null && mDatabase != null && otherTypingRef != null) {
            otherTypingRef.removeEventListener(typingListener);
        }
        // Сбрасываем свой флаг typing
        if (myTypingRef != null) {
            myTypingRef.setValue(false);
        }
        // Очищаем слушатель сообщений для предотвращения утечек памяти
        if (messagesListener != null && mDatabase != null && chatId != null) {
            mDatabase.child("messages").child(chatId).removeEventListener(messagesListener);
        }
        // Освобождаем MediaPlayer
        if (mediaPlayer != null) {
            mediaPlayer.release();
            mediaPlayer = null;
        }
    }

    private void startRecording() {
        try {
            File dir = getCacheDir();
            recordingFile = new File(dir, "voice_" + System.currentTimeMillis() + ".m4a");

            mediaRecorder = new MediaRecorder();
            mediaRecorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            mediaRecorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4);
            mediaRecorder.setAudioEncoder(MediaRecorder.AudioEncoder.AAC);
            mediaRecorder.setAudioEncodingBitRate(128000);   // 128 kbps — высокое качество
            mediaRecorder.setAudioSamplingRate(44100);      // 44.1 kHz
            mediaRecorder.setAudioChannels(1);             // моно
            mediaRecorder.setOutputFile(recordingFile.getAbsolutePath());
            mediaRecorder.prepare();
            mediaRecorder.start();
        } catch (IOException e) {
            Toast.makeText(this, R.string.record_permission_denied, Toast.LENGTH_SHORT).show();
        }
    }

    private void stopRecordingAndSend() {
        try {
            if (mediaRecorder != null) {
                mediaRecorder.stop();
                mediaRecorder.release();
                mediaRecorder = null;
            }
            int durationSec = (int) ((System.currentTimeMillis() - recordingStartTime) / 1000);
            if (durationSec < 1) {
                recordingFile.delete();
                return;
            }
            if (recordingFile != null && recordingFile.exists()) {
                uploadAndSendVoice(recordingFile, durationSec);
            }
        } catch (Exception ignored) {}
    }

    private void uploadAndSendVoice(File file, int durationSec) {
        // Для стабильной работы без VPN отправляем голос напрямую в БД как base64.
        new Thread(() -> {
            try {
                String voiceBase64 = encodeFileBase64(file);
                runOnUiThread(() -> sendVoiceMessageInline(voiceBase64, durationSec));
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, R.string.error_network, Toast.LENGTH_SHORT).show());
            } finally {
                file.delete();
            }
        }).start();
    }

    private void sendVoiceMessageInline(String voiceBase64, int durationSec) {
        String lastPreview = getString(R.string.voice_message);
        if (ProxyApi.useDirectFirebaseRtdb()) {
            sendVoiceMessageViaFirebase(voiceBase64, durationSec);
            return;
        }
        new Thread(() -> {
            try {
                long now = System.currentTimeMillis();
                JSONObject msg = new JSONObject();
                msg.put("senderId", currentUserId);
                msg.put("type", "voice");
                msg.put("voiceBase64", voiceBase64);
                msg.put("duration", durationSec);
                msg.put("text", lastPreview);
                msg.put("timestamp", now);
                DbProxy.pushMessage(chatId, msg);
                JSONObject updates = new JSONObject();
                updates.put("lastMessage", lastPreview);
                updates.put("lastTime", now);
                DbProxy.updateJson("userChats/" + currentUserId + "/" + chatId, updates);
                runOnUiThread(() -> {
                    if (!isCommunityChat) notifyViaSupabase(lastPreview);
                    reloadMessagesFromProxy();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (ProxyApi.useDirectFirebaseRtdb()) {
                        sendVoiceMessageViaFirebase(voiceBase64, durationSec);
                    } else {
                        Toast.makeText(this, R.string.error_network, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    private void sendVoiceMessageViaFirebase(String voiceBase64, int durationSec) {
        String key = mDatabase.child("messages").child(chatId).push().getKey();
        if (key == null) return;
        String lastPreview = getString(R.string.voice_message);
        long now = System.currentTimeMillis();
        Map<String, Object> msg = new HashMap<>();
        msg.put("senderId", currentUserId);
        msg.put("type", "voice");
        msg.put("voiceBase64", voiceBase64);
        msg.put("duration", durationSec);
        msg.put("text", lastPreview);
        msg.put("timestamp", now);
        mDatabase.child("messages").child(chatId).child(key).setValue(msg);
        mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastMessage").setValue(lastPreview);
        mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastTime").setValue(now);
        mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastMessage").setValue(lastPreview);
        mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastTime").setValue(now);
        notifyViaSupabase(lastPreview);
        recyclerMessages.post(() -> { if (!messages.isEmpty()) recyclerMessages.scrollToPosition(messages.size() - 1); });
    }

    private String encodeFileBase64(File file) throws IOException {
        try (FileInputStream fis = new FileInputStream(file);
             java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = fis.read(buffer)) != -1) {
                bos.write(buffer, 0, read);
            }
            return Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP);
        }
    }

    private void loadMessages() {
        retriedMessagesAfterFirebaseDenied = false;
        if (ProxyApi.shouldUseProxy()) {
            loadMessagesInitialViaProxy();
            return;
        }
        if (FirebaseAuth.getInstance().getCurrentUser() != null) {
            loadMessagesViaFirebase();
            return;
        }
        FirebaseAuthBridge.syncSessionUid(this, currentUserId, () -> {
            if (FirebaseAuth.getInstance().getCurrentUser() != null) {
                loadMessagesViaFirebase();
            } else if (ProxyApi.isProxyConfigured()) {
                loadMessagesInitialViaProxy();
            } else {
                loadMessagesViaFirebase();
            }
        });
    }

    private void reloadMessagesFromProxy() {
        if (!ProxyApi.shouldUseProxy()) return;
        loadMessagesInitialViaProxy();
    }

    /** Однократная загрузка через HTTP-прокси, если Firebase Auth недоступен. */
    private void loadMessagesInitialViaProxy() {
        new Thread(() -> {
            try {
                JSONObject rootRaw = DbProxy.getChatMessages(chatId);
                // null = нет сообщений в узле messages/chatId; не переключаемся на прямой Firebase (см. MainActivity.loadChats).
                final JSONObject root = rootRaw == null ? new JSONObject() : rootRaw;
                List<MessageItem> temp = new ArrayList<>();
                java.util.List<String> ids = new java.util.ArrayList<>();
                for (java.util.Iterator<String> it = root.keys(); it.hasNext(); ) {
                    ids.add(it.next());
                }
                java.util.Collections.sort(ids, (a, b) -> {
                    JSONObject oa = root.optJSONObject(a);
                    JSONObject ob = root.optJSONObject(b);
                    long ta = oa != null ? oa.optLong("timestamp", 0L) : 0L;
                    long tb = ob != null ? ob.optLong("timestamp", 0L) : 0L;
                    return Long.compare(ta, tb);
                });

                for (String id : ids) {
                    JSONObject obj = root.optJSONObject(id);
                    if (obj == null) continue;
                    String senderId = obj.optString("senderId", null);
                    if (senderId == null) continue;
                    String text = obj.optString("text", null);
                    String type = obj.optString("type", null);
                    String voiceUrl = obj.optString("voiceUrl", null);
                    String voiceBase64 = obj.optString("voiceBase64", null);
                    int duration = obj.optInt("duration", 0);
                    long time = obj.optLong("timestamp", 0L);
                    boolean isEdited = obj.optBoolean("isEdited", false);

                    boolean deletedForSender = obj.optBoolean("deletedForSender", false);
                    if (deletedForSender && senderId.equals(currentUserId)) {
                        continue;
                    }

                    boolean isVoice = "voice".equals(type) && ((voiceUrl != null && !voiceUrl.isEmpty()) || (voiceBase64 != null && !voiceBase64.isEmpty()));
                    String effectiveVoiceRef = (voiceBase64 != null && !voiceBase64.isEmpty()) ? ("base64:" + voiceBase64) : voiceUrl;
                    String attachmentUrl = obj.optString("attachmentUrl", null);
                    String attachmentName = obj.optString("attachmentName", null);
                    String attachType = null;
                    if (ATTACH_TYPE_VIDEO_NOTE.equals(type)) attachType = ATTACH_TYPE_VIDEO_NOTE;
                    else if (type != null && (type.equals(ATTACH_TYPE_IMAGE) || type.equals(ATTACH_TYPE_VIDEO) || type.equals(ATTACH_TYPE_FILE))) {
                        attachType = type;
                    }
                    String dispText = text != null ? text
                            : (isVoice ? getString(R.string.voice_message)
                            : (ATTACH_TYPE_VIDEO_NOTE.equals(type) ? getString(R.string.video_note)
                            : (attachType != null
                            ? (attachmentName != null && !attachmentName.isEmpty() ? attachmentName : getString(R.string.attach_file))
                            : "")));

                    MessageItem item = new MessageItem(
                            id,
                            senderId,
                            dispText,
                            time,
                            isEdited,
                            isVoice,
                            effectiveVoiceRef,
                            duration,
                            attachType,
                            attachmentUrl,
                            attachmentName
                    );
                    fillReplyFields(item, obj);

                    JSONObject readBy = obj.optJSONObject("readBy");
                    if (readBy != null) {
                        item.readByOther = readBy.optBoolean(otherUserId, false);
                    }

                    temp.add(item);
                }

                runOnUiThread(() -> {
                    if (temp.isEmpty() && ProxyApi.useDirectFirebaseRtdb()) {
                        loadMessagesViaFirebase();
                        return;
                    }

                    messages.clear();
                    messages.addAll(temp);
                    enrichMessagesWithNicknames(() -> runOnUiThread(() -> {
                        adapter.notifyDataSetChanged();
                        if (!messages.isEmpty()) {
                            recyclerMessages.scrollToPosition(messages.size() - 1);
                        }
                        isInitialLoad = false;
                    }));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (ProxyApi.useDirectFirebaseRtdb()) {
                        loadMessagesViaFirebase();
                    } else {
                        Toast.makeText(ChatActivity.this, R.string.error_loading_messages, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    /** Загрузка сообщений напрямую через Firebase (когда прокси недоступен). */
    private void loadMessagesViaFirebase() {
        if (messagesListener != null) {
            mDatabase.child("messages").child(chatId).orderByKey().limitToLast(200)
                    .removeEventListener(messagesListener);
        }
        messagesListener = new ChildEventListener() {
            @Override
            public void onChildAdded(DataSnapshot ds, String prev) {
                String id = ds.getKey();
                if (id == null) return;
                for (MessageItem existing : messages) {
                    if (id.equals(existing.id)) return;
                }
                MessageItem item = buildMessageFromSnapshot(id, ds);
                if (item != null) {
                    Boolean readForOther = ds.child("readBy").child(otherUserId).getValue(Boolean.class);
                    item.readByOther = Boolean.TRUE.equals(readForOther);
                    if (showSenderLabels && !item.senderId.equals(currentUserId)) {
                        resolveNicknameForMessage(item, item.senderId);
                    }
                    messages.add(item);
                    adapter.notifyItemInserted(messages.size() - 1);
                    recyclerMessages.post(() -> {
                        LinearLayoutManager lm = (LinearLayoutManager) recyclerMessages.getLayoutManager();
                        if (lm != null && (isInitialLoad || messages.isEmpty() || lm.findLastCompletelyVisibleItemPosition() >= messages.size() - 3)) {
                            recyclerMessages.scrollToPosition(messages.size() - 1);
                        }
                    });
                    if (!item.senderId.equals(currentUserId)) {
                        mDatabase.child("messages").child(chatId).child(id).child("readBy").child(currentUserId).setValue(true);
                        mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastReadTime").setValue(item.timestamp);
                    }
                }
            }
            @Override
            public void onChildChanged(DataSnapshot ds, String prev) {
                String id = ds.getKey();
                if (id == null) return;
                MessageItem updated = buildMessageFromSnapshot(id, ds);
                if (updated == null) {
                    for (int i = 0; i < messages.size(); i++) {
                        if (id.equals(messages.get(i).id)) {
                            messages.remove(i);
                            adapter.notifyItemRemoved(i);
                            break;
                        }
                    }
                    return;
                }
                Boolean readForOther = ds.child("readBy").child(otherUserId).getValue(Boolean.class);
                updated.readByOther = Boolean.TRUE.equals(readForOther);
                for (int i = 0; i < messages.size(); i++) {
                    if (id.equals(messages.get(i).id)) {
                        if (showSenderLabels && messages.get(i).senderNickname != null) {
                            updated.senderNickname = messages.get(i).senderNickname;
                        }
                        messages.set(i, updated);
                        adapter.notifyItemChanged(i);
                        return;
                    }
                }
            }
            @Override
            public void onChildRemoved(DataSnapshot ds) {}
            @Override
            public void onChildMoved(DataSnapshot ds, String prev) {}
            @Override
            public void onCancelled(DatabaseError error) {
                if (!retriedMessagesAfterFirebaseDenied
                        && error != null
                        && error.getCode() == DatabaseError.PERMISSION_DENIED
                        && ProxyApi.isProxyConfigured()) {
                    retriedMessagesAfterFirebaseDenied = true;
                    if (ProxyApi.shouldUseProxy()) {
                        loadMessagesInitialViaProxy();
                    } else {
                        ProxyApi.invalidateHealth();
                        FirebaseAuthBridge.syncSessionUid(ChatActivity.this, currentUserId, ChatActivity.this::loadMessagesViaFirebase);
                    }
                    return;
                }
                Toast.makeText(ChatActivity.this, R.string.error_loading_messages, Toast.LENGTH_SHORT).show();
            }
        };
        mDatabase.child("messages").child(chatId).orderByKey().limitToLast(200)
                .addChildEventListener(messagesListener);
        recyclerMessages.postDelayed(() -> isInitialLoad = false, 1000);
    }
    
    private void showMessageContextMenu(String messageId, String messageText) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_message_menu, null);
        View menuEdit = dialogView.findViewById(R.id.menu_edit);
        View menuCopy = dialogView.findViewById(R.id.menu_copy);
        View menuSave = dialogView.findViewById(R.id.menu_save);
        View menuDelete = dialogView.findViewById(R.id.menu_delete);
        View menuReply = dialogView.findViewById(R.id.menu_reply);
        View menuPin = dialogView.findViewById(R.id.menu_pin);

        menuSave.setVisibility(View.GONE);
        if (menuPin != null) {
            menuPin.setVisibility(isCommunityChat && canManageCommunity ? View.VISIBLE : View.GONE);
        }

        androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setView(dialogView)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        if (menuReply != null) {
            menuReply.setOnClickListener(v -> {
                dialog.dismiss();
                for (MessageItem m : messages) {
                    if (messageId.equals(m.id)) {
                        startReply(m);
                        break;
                    }
                }
            });
        }
        if (menuPin != null) {
            menuPin.setOnClickListener(v -> {
                dialog.dismiss();
                pinMessage(messageId);
            });
        }

        menuEdit.setOnClickListener(v -> {
            dialog.dismiss();
            editMessage(messageId, messageText);
        });

        menuCopy.setOnClickListener(v -> {
            dialog.dismiss();
            copyMessage(messageText);
        });
        
        // Удалить
        menuDelete.setOnClickListener(v -> {
            dialog.dismiss();
            showDeleteDialog(messageId);
        });

        dialog.show();
    }

    private void showAttachmentContextMenu(String messageId, String attachmentUrl, String attachmentType, String attachmentName, boolean isOwn) {
        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_message_menu, null);
        View menuEdit = dialogView.findViewById(R.id.menu_edit);
        View menuCopy = dialogView.findViewById(R.id.menu_copy);
        View menuSave = dialogView.findViewById(R.id.menu_save);
        View menuDelete = dialogView.findViewById(R.id.menu_delete);

        // Для вложений: скрываем "Изменить" и "Копировать", показываем "Сохранить"
        menuEdit.setVisibility(View.GONE);
        menuCopy.setVisibility(View.GONE);
        menuSave.setVisibility(View.VISIBLE);

        androidx.appcompat.app.AlertDialog dialog = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setView(dialogView)
                .create();
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        }

        // Сохранить
        menuSave.setOnClickListener(v -> {
            dialog.dismiss();
            MediaViewerHelper.saveToDevice(this, attachmentUrl, attachmentType, attachmentName);
        });

        // Удалить
        menuDelete.setOnClickListener(v -> {
            dialog.dismiss();
            if (isOwn) {
                showDeleteDialog(messageId);
            }
        });

        // Если не своё сообщение, скрываем "Удалить"
        if (!isOwn) {
            menuDelete.setVisibility(View.GONE);
        }

        dialog.show();
    }
    
    private void copyMessage(String text) {
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        ClipData clip = ClipData.newPlainText("Message", text);
        clipboard.setPrimaryClip(clip);
        Toast.makeText(this, R.string.message_copied, Toast.LENGTH_SHORT).show();
    }
    
    private void editMessage(String messageId, String currentText) {
        androidx.appcompat.app.AlertDialog.Builder builder = new androidx.appcompat.app.AlertDialog.Builder(this);
        
        // Create custom layout with Material Design
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (24 * getResources().getDisplayMetrics().density);
        container.setPadding(padding, padding, padding, padding);
        
        TextView titleView = new TextView(this);
        titleView.setText(R.string.edit_message);
        titleView.setTextSize(20);
        titleView.setTextColor(Color.parseColor("#333333"));
        titleView.setPadding(0, 0, 0, padding);
        titleView.setTypeface(null, android.graphics.Typeface.BOLD);
        container.addView(titleView);
        
        // Use TextInputLayout for better Material Design
        TextInputLayout textInputLayout = new TextInputLayout(this, null, com.google.android.material.R.style.Widget_MaterialComponents_TextInputLayout_OutlinedBox);
        textInputLayout.setHint(getString(R.string.type_message));
        textInputLayout.setBoxStrokeColor(getResources().getColor(R.color.lime_primary));
        textInputLayout.setBoxBackgroundColor(getResources().getColor(R.color.lime_primary_light));
        
        final TextInputEditText input = new TextInputEditText(textInputLayout.getContext());
        input.setText(currentText);
        input.setSelection(currentText.length());
        input.setMinHeight((int) (120 * getResources().getDisplayMetrics().density));
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(5);
        textInputLayout.addView(input);
        
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        );
        textInputLayout.setLayoutParams(params);
        container.addView(textInputLayout);
        
        builder.setView(container);
        
        builder.setPositiveButton(R.string.send, (dialog, which) -> {
            String newText = input.getText() != null ? input.getText().toString().trim() : "";
            if (!TextUtils.isEmpty(newText) && !newText.equals(currentText)) {
                updateMessage(messageId, newText);
            }
        });
        builder.setNegativeButton(android.R.string.cancel, null);
        
        androidx.appcompat.app.AlertDialog dialog = builder.create();
        dialog.show();
        
        // Style the buttons
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setTextColor(getResources().getColor(R.color.lime_primary));
        dialog.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).setTextColor(getResources().getColor(R.color.lime_dark));
    }
    
    private void showDeleteDialog(String messageId) {
        String[] options = {getString(R.string.delete_for_me), getString(R.string.delete_for_everyone)};
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.delete_message)
                .setItems(options, (dialog, which) -> {
                    if (which == 0) {
                        // Delete for me only
                        deleteMessageForMe(messageId);
                    } else if (which == 1) {
                        // Delete for everyone
                        deleteMessageForEveryone(messageId);
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }
    
    private void deleteMessageForMe(String messageId) {
        // Find the message to check if current user is the sender
        MessageItem messageToDelete = null;
        int messageIndex = -1;
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i).id.equals(messageId)) {
                messageToDelete = messages.get(i);
                messageIndex = i;
                break;
            }
        }
        
        if (messageToDelete == null) return;
        
        // Only allow deleting for sender (current user must be the sender)
        if (!messageToDelete.senderId.equals(currentUserId)) {
            Toast.makeText(this, R.string.can_only_delete_own, Toast.LENGTH_SHORT).show();
            return;
        }
        
        // Mark message as deleted for sender only
        mDatabase.child("messages").child(chatId).child(messageId).child("deletedForSender").setValue(true);
        
        // Also store in separate node for easier querying
        mDatabase.child("deletedMessages").child(currentUserId).child(chatId).child(messageId).setValue(true);
        
        // Remove from local list
        if (messageIndex >= 0) {
            messages.remove(messageIndex);
            adapter.notifyItemRemoved(messageIndex);
        }
        
        Toast.makeText(this, R.string.message_deleted, Toast.LENGTH_SHORT).show();
    }
    
    private void deleteMessageForEveryone(String messageId) {
        // Find message text for updating last message preview
        String messageText = null;
        for (MessageItem msg : messages) {
            if (msg.id.equals(messageId)) {
                messageText = msg.text;
                break;
            }
        }
        
        // Delete message from database
        mDatabase.child("messages").child(chatId).child(messageId).removeValue();
        
        // Remove from local list
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i).id.equals(messageId)) {
                messages.remove(i);
                adapter.notifyItemRemoved(i);
                break;
            }
        }
        
        // Update last message preview if this was the last message
        if (messages.size() > 0 && messageText != null) {
            MessageItem lastMsg = messages.get(messages.size() - 1);
            String lastPreview = lastMsg.text.length() > 50 ? lastMsg.text.substring(0, 50) + "…" : lastMsg.text;
            mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastMessage").setValue(lastPreview);
            mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastMessage").setValue(lastPreview);
        } else {
            // Clear last message if no messages left
            mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastMessage").setValue("");
            mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastMessage").setValue("");
        }
        
        Toast.makeText(this, R.string.message_deleted, Toast.LENGTH_SHORT).show();
    }
    
    private void updateMessage(String messageId, String newText) {
        // Обновляем только текст и флаг редактирования — timestamp (время отправки) не меняем
        Map<String, Object> updates = new HashMap<>();
        updates.put("text", newText);
        updates.put("isEdited", true);
        mDatabase.child("messages").child(chatId).child(messageId).updateChildren(updates);
        
        // Update in local list
        for (int i = 0; i < messages.size(); i++) {
            if (messages.get(i).id.equals(messageId)) {
                messages.get(i).text = newText;
                messages.get(i).isEdited = true;
                adapter.notifyItemChanged(i);
                break;
            }
        }
        
        // Update last message preview
        String lastPreview = newText.length() > 50 ? newText.substring(0, 50) + "…" : newText;
        mDatabase.child("userChats").child(currentUserId).child(chatId).child("lastMessage").setValue(lastPreview);
        mDatabase.child("userChats").child(otherUserId).child(chatId).child("lastMessage").setValue(lastPreview);
    }

    private void sendMessage() {
        if (!canPostMessages) {
            Toast.makeText(this, R.string.channel_read_only, Toast.LENGTH_SHORT).show();
            return;
        }
        String text = messageInput.getText().toString().trim();
        if (TextUtils.isEmpty(text)) return;
        animateSendFeedback();
        messageInput.setText("");

        if (ProxyApi.useDirectFirebaseRtdb()) {
            sendMessageViaFirebase(text);
            return;
        }
        appendOutgoingMessageOptimistic(text);
        new Thread(() -> {
            try {
                long now = System.currentTimeMillis();
                String lastPreview = text.length() > 50 ? text.substring(0, 50) + "…" : text;
                JSONObject msg = new JSONObject();
                msg.put("senderId", currentUserId);
                msg.put("type", "text");
                msg.put("text", text);
                msg.put("timestamp", now);
                applyReplyFields(msg);
                DbProxy.pushMessage(chatId, msg);
                JSONObject updatesMe = new JSONObject();
                updatesMe.put("lastMessage", lastPreview);
                updatesMe.put("lastTime", now);
                updatesMe.put("lastReadTime", now);
                DbProxy.updateJson("userChats/" + currentUserId + "/" + chatId, updatesMe);
                if (!isCommunityChat && otherUserId != null && !otherUserId.equals(chatId)) {
                    JSONObject updatesOther = new JSONObject();
                    updatesOther.put("lastMessage", lastPreview);
                    updatesOther.put("lastTime", now);
                    DbProxy.updateJson("userChats/" + otherUserId + "/" + chatId, updatesOther);
                } else if (isCommunityChat) {
                    ConversationHelper.broadcastLastMessage(chatId, chatType, lastPreview, now);
                }
                runOnUiThread(() -> {
                    clearReply();
                    if (!isCommunityChat) notifyViaSupabase(text);
                    reloadMessagesFromProxy();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    if (ProxyApi.useDirectFirebaseRtdb()) {
                        sendMessageViaFirebase(text);
                    } else {
                        Toast.makeText(this, R.string.error_network, Toast.LENGTH_SHORT).show();
                    }
                });
            }
        }).start();
    }

    private void appendOutgoingMessageOptimistic(String text) {
        long now = System.currentTimeMillis();
        String tempId = "local_" + now;
        MessageItem item = new MessageItem(tempId, currentUserId, text, now, false);
        if (showSenderLabels && currentUserNickname != null) {
            item.senderNickname = currentUserNickname;
        }
        messages.add(item);
        adapter.notifyItemInserted(messages.size() - 1);
        recyclerMessages.scrollToPosition(messages.size() - 1);
    }

    private void sendMessageViaFirebase(String text) {
        String key = mDatabase.child("messages").child(chatId).push().getKey();
        if (key == null) return;
        String lastPreview = text.length() > 50 ? text.substring(0, 50) + "…" : text;
        long now = System.currentTimeMillis();
        Map<String, Object> msg = new HashMap<>();
        msg.put("senderId", currentUserId);
        msg.put("type", "text");
        msg.put("text", text);
        msg.put("timestamp", now);
        applyReplyFields(msg);
        mDatabase.child("messages").child(chatId).child(key).setValue(msg);
        updateChatLastMessage(lastPreview, now);
        clearReply();
        if (!isCommunityChat) notifyViaSupabase(text);
        recyclerMessages.post(() -> {
            if (!messages.isEmpty()) recyclerMessages.scrollToPosition(messages.size() - 1);
        });
    }
    
    private void notifyCallViaSupabase(String callId, String calleeId, String callType) {
        try {
            JSONObject body = new JSONObject();
            body.put("type", "call");
            body.put("callerId", currentUserId);
            body.put("calleeId", calleeId);
            body.put("callId", callId);
            body.put("callType", callType);
            body.put("chatId", chatId);
            body.put("title", otherUsername != null ? otherUsername : getString(R.string.app_name));
            PushNotifyHelper.send(body);
        } catch (Exception ignored) {}
    }

    private void notifyViaSupabase(String text) {
        if (otherUserId == null || otherUserId.isEmpty()) return;
        try {
            JSONObject body = new JSONObject();
            body.put("senderId", currentUserId);
            body.put("receiverId", otherUserId);
            body.put("chatId", chatId);
            body.put("text", text != null ? text : "");
            body.put("title", (currentUserNickname != null && !currentUserNickname.isEmpty())
                    ? currentUserNickname : getString(R.string.app_name));
            PushNotifyHelper.send(body);
        } catch (Exception ignored) {}
    }

    private void openProfileByNickname(String nickname) {
        if (nickname == null || nickname.isEmpty()) return;
        final String key = nickname.trim().toLowerCase();

        if (ProxyApi.shouldUseProxy()) {
            new Thread(() -> {
                try {
                    Object v = ProxyApi.getValue("usernames_lookup/" + key);
                    final String uid = v instanceof String ? (String) v : null;
                    runOnUiThread(() -> {
                        if (uid == null || uid.isEmpty()) {
                            Toast.makeText(ChatActivity.this, R.string.mention_user_not_found, Toast.LENGTH_SHORT).show();
                            return;
                        }
                        Intent intent = new Intent(ChatActivity.this, UserProfileActivity.class);
                        intent.putExtra("userId", uid);
                        startActivity(intent);
                    });
                } catch (Exception e) {
                    runOnUiThread(() -> Toast.makeText(ChatActivity.this, R.string.mention_user_not_found, Toast.LENGTH_SHORT).show());
                }
            }).start();
            return;
        }

        mDatabase.child("usernames_lookup").child(key).addListenerForSingleValueEvent(new ValueEventListener() {
            @Override
            public void onDataChange(DataSnapshot snapshot) {
                String uid = snapshot.getValue(String.class);
                if (uid == null || uid.isEmpty()) {
                    Toast.makeText(ChatActivity.this, R.string.mention_user_not_found, Toast.LENGTH_SHORT).show();
                    return;
                }
                Intent intent = new Intent(ChatActivity.this, UserProfileActivity.class);
                intent.putExtra("userId", uid);
                startActivity(intent);
            }

            @Override
            public void onCancelled(DatabaseError error) {
                Toast.makeText(ChatActivity.this, R.string.mention_user_not_found, Toast.LENGTH_SHORT).show();
            }
        });
    }

    private String formatVoiceTime(int ms) {
        int totalSec = Math.max(0, ms / 1000);
        int m = totalSec / 60;
        int s = totalSec % 60;
        return String.format(java.util.Locale.getDefault(), "%d:%02d", m, s);
    }

    public static class MessageItem {
        String id, senderId, text;
        String senderNickname;
        String replyToId, replyToText, replyToSenderName;
        long timestamp;
        boolean isEdited;
        boolean isVoice;
        String voiceUrl;
        int duration;
        String attachmentType;
        String attachmentUrl;
        String attachmentName;
        boolean readByOther;
        boolean isNew;

        MessageItem(String id, String senderId, String text, long timestamp, boolean isEdited) {
            this(id, senderId, text, timestamp, isEdited, false, null, 0, null, null, null);
        }

        MessageItem(String id, String senderId, String text, long timestamp, boolean isEdited, boolean isVoice, String voiceUrl, int duration) {
            this(id, senderId, text, timestamp, isEdited, isVoice, voiceUrl, duration, null, null, null);
        }

        MessageItem(String id, String senderId, String text, long timestamp, boolean isEdited, boolean isVoice, String voiceUrl, int duration, String attachmentType, String attachmentUrl, String attachmentName) {
            this.id = id;
            this.senderId = senderId;
            this.text = text;
            this.timestamp = timestamp;
            this.isEdited = isEdited;
            this.isVoice = isVoice;
            this.voiceUrl = voiceUrl;
            this.duration = duration;
            this.attachmentType = attachmentType;
            this.attachmentUrl = attachmentUrl;
            this.attachmentName = attachmentName;
            this.readByOther = false;
            this.isNew = true;
        }
    }
}
