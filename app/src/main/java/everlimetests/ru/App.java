package everlimetests.ru;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.RingtoneManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import androidx.appcompat.app.AppCompatDelegate;

import org.webrtc.PeerConnectionFactory;

public class App extends Application {

    public static final String CHANNEL_MESSAGES_ID = "chat_messages";
    /** v2: канал со звуком по умолчанию (старый «calls» мог быть без звука). */
    public static final String CHANNEL_CALLS_ID = "calls_v2";

    private static boolean webrtcInitialized;

    public static boolean isWebRtcReady() {
        return webrtcInitialized;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        SharedPreferences prefs = getSharedPreferences("app_prefs", MODE_PRIVATE);
        boolean isDarkMode = prefs.getBoolean("dark_mode", false);
        AppCompatDelegate.setDefaultNightMode(
                isDarkMode ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO
        );

        ProxyApi.warmupAsync();
        registerProxyNetworkReset();
        initWebRtc();
        createNotificationChannels();
        String uid = SessionManager.getCurrentUserId(this);
        if (uid != null && !uid.isEmpty()) {
            FcmTokenRegistrar.registerCurrentToken(this);
        }
    }

    /** VPN / смена транспорта: снова перебираем все PROXY_BASE_URL, не залипаем на старом маршруте. */
    private void registerProxyNetworkReset() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return;
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return;
        cm.registerDefaultNetworkCallback(new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(Network network) {
                ProxyApi.onDefaultNetworkChanged();
            }

            @Override
            public void onLost(Network network) {
                ProxyApi.onDefaultNetworkChanged();
            }
        });
    }

    private void initWebRtc() {
        if (webrtcInitialized) return;
        try {
            PeerConnectionFactory.initialize(
                    PeerConnectionFactory.InitializationOptions.builder(this).createInitializationOptions()
            );
            webrtcInitialized = true;
        } catch (Throwable t) {
            Log.e("App", "WebRTC init failed", t);
        }
    }

    private void createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm == null) return;

            NotificationChannel channelMessages = new NotificationChannel(
                    CHANNEL_MESSAGES_ID,
                    "Сообщения",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channelMessages.setDescription("Уведомления о входящих сообщениях");
            channelMessages.enableVibration(true);
            nm.createNotificationChannel(channelMessages);

            NotificationChannel channelCalls = new NotificationChannel(
                    CHANNEL_CALLS_ID,
                    "Звонки",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channelCalls.setDescription("Входящие звонки");
            Uri ringUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            if (ringUri != null) {
                AudioAttributes ringAttrs = new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build();
                channelCalls.setSound(ringUri, ringAttrs);
            }
            channelCalls.enableVibration(true);
            nm.createNotificationChannel(channelCalls);
        }
    }
}
