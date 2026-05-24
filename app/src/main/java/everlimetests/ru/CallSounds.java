package everlimetests.ru;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.media.ToneGenerator;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/**
 * Мелодия входящего и «гудки» ожидания при исходящем звонке.
 */
public final class CallSounds {

    private static Ringtone incomingRingtone;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable ringbackRunnable;
    private ToneGenerator toneGen;

    public static void playIncoming(Context ctx) {
        stopIncoming();
        try {
            Context app = ctx.getApplicationContext();
            Uri uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
            if (uri == null) return;
            incomingRingtone = RingtoneManager.getRingtone(app, uri);
            if (incomingRingtone == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                incomingRingtone.setLooping(true);
            }
            incomingRingtone.setAudioAttributes(
                    new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
            );
            incomingRingtone.play();
        } catch (Exception ignored) {
            incomingRingtone = null;
        }
    }

    public static void stopIncoming() {
        try {
            if (incomingRingtone != null) {
                incomingRingtone.stop();
            }
        } catch (Exception ignored) {
        } finally {
            incomingRingtone = null;
        }
    }

    /** Короткие гудки ожидания ответа (исходящий звонок). */
    public void startRingback() {
        stopRingback();
        try {
            toneGen = new ToneGenerator(AudioManager.STREAM_VOICE_CALL, 72);
        } catch (Throwable ignored) {
            return;
        }
        ringbackRunnable = new Runnable() {
            @Override
            public void run() {
                if (toneGen != null) {
                    try {
                        toneGen.startTone(ToneGenerator.TONE_SUP_RINGTONE, 900);
                    } catch (Throwable ignored) {
                    }
                }
                if (ringbackRunnable != null) {
                    handler.postDelayed(ringbackRunnable, 2800);
                }
            }
        };
        handler.post(ringbackRunnable);
    }

    public void stopRingback() {
        if (ringbackRunnable != null) {
            handler.removeCallbacks(ringbackRunnable);
            ringbackRunnable = null;
        }
        if (toneGen != null) {
            try {
                toneGen.release();
            } catch (Exception ignored) {
            }
            toneGen = null;
        }
    }
}
