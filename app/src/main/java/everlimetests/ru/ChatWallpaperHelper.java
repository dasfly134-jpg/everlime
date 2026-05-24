package everlimetests.ru;

import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.Nullable;

/**
 * Фон чата сообщества (как обои в Telegram) — цвет из {@code chats/<id>/wallpaperColor}.
 */
public final class ChatWallpaperHelper {

    public static final String[] PRESET_HEX = {
            "#EEF6E6",
            "#E8F5E9",
            "#DCEDC8",
            "#C8E6C9",
            "#FFF9E6",
            "#E3F2FD",
            "#F3E5F5",
            "#FCE4EC",
            "#ECEFF1",
            "#FFFFFF",
            "#1B2E1F",
            "#0F0F0F"
    };

    private ChatWallpaperHelper() {}

    public static void apply(@Nullable View target, @Nullable String hex) {
        if (target == null) return;
        int color = parseColor(hex, target.getContext().getColor(R.color.chat_list_bg));
        target.setBackground(new ColorDrawable(color));
    }

    public static int parseColor(@Nullable String hex, int fallback) {
        if (hex == null || hex.isEmpty()) return fallback;
        try {
            return Color.parseColor(hex.startsWith("#") ? hex : ("#" + hex));
        } catch (Exception e) {
            return fallback;
        }
    }
}
