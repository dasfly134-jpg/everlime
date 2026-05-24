package everlimetests.ru;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONObject;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Синхронизирует {@link FirebaseAuth} с UID EverLime ({@link SessionManager}), чтобы при работе
 * напрямую с Realtime Database выполнялись правила {@code auth.uid == ...}.
 * Токен выдаёт прокси ({@code POST /auth/firebase-custom-token}).
 */
public final class FirebaseAuthBridge {

    private static final int AUTH_CONNECT_MS = 4500;
    private static final int AUTH_READ_MS = 12000;
    private static final int AUTH_ATTEMPTS = 4;
    private static final long AUTH_RETRY_DELAY_MS = 600L;

    private FirebaseAuthBridge() {}

    public static void syncSessionUid(Context context, String sessionUserId, Runnable onMainThreadContinue) {
        Handler main = new Handler(Looper.getMainLooper());
        Runnable done = onMainThreadContinue != null ? onMainThreadContinue : () -> {};
        if (context == null || sessionUserId == null || sessionUserId.isEmpty()) {
            main.post(done);
            return;
        }
        FirebaseUser cur = FirebaseAuth.getInstance().getCurrentUser();
        if (cur != null && sessionUserId.equals(cur.getUid())) {
            main.post(done);
            return;
        }
        if (!ProxyApi.isProxyConfigured()) {
            main.post(done);
            return;
        }

        new Thread(() -> {
            try {
                JSONObject body = new JSONObject();
                body.put("uid", sessionUserId);
                JSONObject res = null;
                Exception lastErr = null;
                for (int attempt = 0; attempt < AUTH_ATTEMPTS; attempt++) {
                    if (attempt > 0) {
                        try {
                            Thread.sleep(AUTH_RETRY_DELAY_MS);
                        } catch (InterruptedException ie) {
                            Thread.currentThread().interrupt();
                            break;
                        }
                    }
                    try {
                        res = ProxyApi.postJsonEndpoint(
                                "/auth/firebase-custom-token",
                                body,
                                AUTH_CONNECT_MS,
                                AUTH_READ_MS
                        );
                        break;
                    } catch (Exception e) {
                        lastErr = e;
                    }
                }
                String token = res != null ? res.optString("token", "") : "";
                if (token.isEmpty()) {
                    if (lastErr != null) {
                        ProxyApi.invalidateHealth();
                    }
                    throw new IllegalStateException("empty_token");
                }
                CountDownLatch latch = new CountDownLatch(1);
                AtomicBoolean ok = new AtomicBoolean(false);
                FirebaseAuth.getInstance().signInWithCustomToken(token)
                        .addOnCompleteListener(task -> {
                            ok.set(task.isSuccessful());
                            latch.countDown();
                        });
                latch.await(40, TimeUnit.SECONDS);
                if (!ok.get()) {
                    ProxyApi.invalidateHealth();
                }
            } catch (Exception e) {
                ProxyApi.invalidateHealth();
            }
            main.post(done);
        }, "everlime-firebase-auth").start();
    }
}
