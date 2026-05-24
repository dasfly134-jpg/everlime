package everlimetests.ru;

import android.app.PendingIntent;
import android.content.Intent;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

public class MyFirebaseMessagingService extends FirebaseMessagingService {

    @Override
    public void onNewToken(@NonNull String token) {
        super.onNewToken(token);
        String userId = SessionManager.getCurrentUserId(this);
        if (userId != null && !userId.isEmpty()) {
            FcmTokenRegistrar.registerToken(this, userId, token);
        }
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage remoteMessage) {
        super.onMessageReceived(remoteMessage);

        java.util.Map<String, String> data = remoteMessage.getData();
        String type = data != null ? data.get("type") : null;

        if ("call".equals(type)) {
            showIncomingCallNotification(data);
            return;
        }

        showChatNotification(data);
    }

    private void showIncomingCallNotification(java.util.Map<String, String> data) {
        if (data == null) return;
        String callId = data.get("callId");
        if (callId == null || callId.isEmpty()) return;

        String title = data.get("title");
        String body = data.get("body");
        if (title == null) title = getString(R.string.incoming_call);
        if (body == null) body = getString(R.string.voice_call);

        Intent intent = new Intent(this, IncomingCallActivity.class);
        intent.putExtra(IncomingCallActivity.EXTRA_CALL_ID, callId);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS | Intent.FLAG_ACTIVITY_NO_HISTORY);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent fullScreenIntent = PendingIntent.getActivity(this, callId.hashCode(), intent, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, App.CHANNEL_CALLS_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setAutoCancel(true)
                .setContentIntent(fullScreenIntent)
                .setFullScreenIntent(fullScreenIntent, true)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setTimeoutAfter(60000);

        NotificationManagerCompat nm = NotificationManagerCompat.from(this);
        nm.notify(callId.hashCode(), builder.build());
    }

    private void showChatNotification(java.util.Map<String, String> data) {
        if (data == null) data = java.util.Collections.emptyMap();

        // title = nickname отправителя, body = текст сообщения
        String title = data.get("title");
        String body = data.get("body");
        String chatId = data.get("chatId");
        String otherUserId = data.get("otherUserId");
        String otherUsername = data.get("otherUsername");

        if (title == null || title.isEmpty()) title = getString(R.string.app_name);
        if (body == null) body = "";
        if (otherUsername == null) otherUsername = title;

        Intent intent = new Intent(this, ChatActivity.class);
        if (chatId != null) intent.putExtra("chatId", chatId);
        if (otherUserId != null) intent.putExtra("otherUserId", otherUserId);
        intent.putExtra("otherUsername", otherUsername);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }
        int notifId = chatId != null ? Math.abs(chatId.hashCode()) : (int) System.currentTimeMillis();
        PendingIntent pendingIntent = PendingIntent.getActivity(this, notifId, intent, flags);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, App.CHANNEL_MESSAGES_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setDefaults(NotificationCompat.DEFAULT_SOUND | NotificationCompat.DEFAULT_VIBRATE);

        NotificationManagerCompat nm = NotificationManagerCompat.from(this);
        nm.notify(notifId, builder.build());
    }

}

