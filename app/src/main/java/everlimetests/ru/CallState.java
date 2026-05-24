package everlimetests.ru;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Глобальный флаг, чтобы не открывать входящий звонок несколько раз.
 */
public final class CallState {
    private static final AtomicBoolean CALL_UI_OPEN = new AtomicBoolean(false);

    public static boolean isCallUiOpen() {
        return CALL_UI_OPEN.get();
    }

    public static void setCallUiOpen(boolean open) {
        CALL_UI_OPEN.set(open);
    }

    private CallState() {}
}

