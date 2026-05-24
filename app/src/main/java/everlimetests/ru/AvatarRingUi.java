package everlimetests.ru;

import android.graphics.Color;
import android.view.View;

import com.google.android.material.card.MaterialCardView;

import org.json.JSONObject;

/**
 * UI-хелпер для «кольца» аватарки (MaterialCardView-обводка).
 * Цвет приходит с сервера в профиле пользователя: {@code avatarRingColorHex} / {@code avatarRingColorId}.
 */
public final class AvatarRingUi {

    private AvatarRingUi() {}

    public static void applyToCard(MaterialCardView card, JSONObject user) {
        if (card == null) return;
        int strokePx = dp(card, 2);
        int fallback = card.getContext().getResources().getColor(R.color.lime_primary);
        if (user == null) {
            card.setStrokeWidth(strokePx);
            card.setStrokeColor(fallback);
            return;
        }
        String hex = user.optString("avatarRingColorHex", "");
        int c = parseHexColor(hex, fallback);
        card.setStrokeWidth(strokePx);
        card.setStrokeColor(c);
    }

    public static void applyToCardWithFallback(MaterialCardView card, JSONObject user, int fallbackColor) {
        if (card == null) return;
        int strokePx = dp(card, 2);
        if (user == null) {
            card.setStrokeWidth(strokePx);
            card.setStrokeColor(fallbackColor);
            return;
        }
        String hex = user.optString("avatarRingColorHex", "");
        int c = parseHexColor(hex, fallbackColor);
        card.setStrokeWidth(strokePx);
        card.setStrokeColor(c);
    }

    /** Находит ближайший {@link MaterialCardView} среди предков {@code inner}. */
    public static MaterialCardView findRingCard(View inner) {
        if (inner == null) return null;
        View v = inner;
        for (int i = 0; i < 6 && v != null; i++) {
            if (v instanceof MaterialCardView) return (MaterialCardView) v;
            Object p = v.getParent();
            v = p instanceof View ? (View) p : null;
        }
        return null;
    }

    private static int dp(View v, int dp) {
        float d = v.getResources().getDisplayMetrics().density;
        return Math.max(1, Math.round(dp * d));
    }

    private static int parseHexColor(String hex, int fallback) {
        if (hex == null) return fallback;
        String h = hex.trim();
        if (h.isEmpty()) return fallback;
        try {
            if (!h.startsWith("#")) h = "#" + h;
            return Color.parseColor(h);
        } catch (Exception e) {
            return fallback;
        }
    }
}
