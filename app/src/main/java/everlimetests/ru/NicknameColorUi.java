package everlimetests.ru;

import android.graphics.Color;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

/**
 * Цвет отображаемого имени из {@code publicProfile.nicknameColorHex} (сервер / косметика).
 */
public final class NicknameColorUi {

    private NicknameColorUi() {}

    public static void apply(TextView tv, String hex) {
        if (tv == null) return;
        if (hex == null || hex.isEmpty()) {
            tv.setTextColor(ContextCompat.getColor(tv.getContext(), R.color.chat_name_text));
            return;
        }
        try {
            tv.setTextColor(Color.parseColor(hex));
        } catch (Exception e) {
            tv.setTextColor(ContextCompat.getColor(tv.getContext(), R.color.chat_name_text));
        }
    }
}
