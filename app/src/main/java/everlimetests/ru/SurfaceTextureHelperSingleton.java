package everlimetests.ru;

import android.content.Context;

import org.webrtc.EglBase;
import org.webrtc.SurfaceTextureHelper;

/**
 * Один SurfaceTextureHelper на процесс, чтобы не плодить потоки.
 */
public final class SurfaceTextureHelperSingleton {
    private static SurfaceTextureHelper helper;

    public static synchronized SurfaceTextureHelper get(Context context, EglBase.Context eglContext) {
        if (helper == null) {
            helper = SurfaceTextureHelper.create("CaptureThread", eglContext);
        }
        return helper;
    }

    private SurfaceTextureHelperSingleton() {}
}

