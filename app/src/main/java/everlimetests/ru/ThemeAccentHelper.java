package everlimetests.ru;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

/**
 * Акцентные цвета приложения (лайм, океан, закат и т.д.) — отдельно от тёмной темы.
 */
public final class ThemeAccentHelper {

    public static final String PREF_NAME = "app_prefs";
    public static final String KEY_ACCENT = "theme_accent";

    public static final String ACCENT_LIME = "lime";
    public static final String ACCENT_OCEAN = "ocean";
    public static final String ACCENT_SUNSET = "sunset";
    public static final String ACCENT_VIOLET = "violet";
    public static final String ACCENT_ROSE = "rose";

    public static final class AccentOption {
        public final String id;
        public final int labelRes;
        public final int themeRes;
        public final int swatchColor;

        AccentOption(String id, int labelRes, int themeRes, int swatchColor) {
            this.id = id;
            this.labelRes = labelRes;
            this.themeRes = themeRes;
            this.swatchColor = swatchColor;
        }
    }

    private static final AccentOption[] OPTIONS = {
            new AccentOption(ACCENT_LIME, R.string.theme_accent_lime, R.style.Theme_Everlimetests, 0xFF7CB342),
            new AccentOption(ACCENT_OCEAN, R.string.theme_accent_ocean, R.style.Theme_Everlimetests_Accent_Ocean, 0xFF0891B2),
            new AccentOption(ACCENT_SUNSET, R.string.theme_accent_sunset, R.style.Theme_Everlimetests_Accent_Sunset, 0xFFEA580C),
            new AccentOption(ACCENT_VIOLET, R.string.theme_accent_violet, R.style.Theme_Everlimetests_Accent_Violet, 0xFF7C3AED),
            new AccentOption(ACCENT_ROSE, R.string.theme_accent_rose, R.style.Theme_Everlimetests_Accent_Rose, 0xFFE11D48),
    };

    private ThemeAccentHelper() {}

    public static AccentOption[] options() {
        return OPTIONS;
    }

    public static String getSavedAccentId(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
        return prefs.getString(KEY_ACCENT, ACCENT_LIME);
    }

    public static int getThemeResId(Context context) {
        String id = getSavedAccentId(context);
        for (AccentOption o : OPTIONS) {
            if (o.id.equals(id)) return o.themeRes;
        }
        return R.style.Theme_Everlimetests;
    }

    public static void saveAccent(Context context, String accentId) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ACCENT, accentId)
                .apply();
    }

    public static void applyThemeBeforeCreate(@NonNull AppCompatActivity activity) {
        activity.setTheme(getThemeResId(activity));
    }

    public static void bindAccentPicker(@NonNull AppCompatActivity activity, @NonNull ViewGroup container) {
        container.removeAllViews();
        String active = getSavedAccentId(activity);
        int size = (int) (52 * activity.getResources().getDisplayMetrics().density);
        int margin = (int) (10 * activity.getResources().getDisplayMetrics().density);
        int stroke = (int) (3 * activity.getResources().getDisplayMetrics().density);

        for (AccentOption option : OPTIONS) {
            FrameLayout wrap = new FrameLayout(activity);
            ViewGroup.MarginLayoutParams lp = new ViewGroup.MarginLayoutParams(size, size);
            lp.setMargins(margin, margin, margin, margin);
            wrap.setLayoutParams(lp);

            View swatch = new View(activity);
            FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            swatch.setLayoutParams(slp);
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(option.swatchColor);
            if (option.id.equals(active)) {
                bg.setStroke(stroke, activity.getColor(R.color.chat_name_text));
            } else {
                bg.setStroke(stroke / 2, 0x44000000);
            }
            swatch.setBackground(bg);
            wrap.addView(swatch);

            if (option.id.equals(active)) {
                ImageView check = new ImageView(activity);
                FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                        (int) (22 * activity.getResources().getDisplayMetrics().density),
                        (int) (22 * activity.getResources().getDisplayMetrics().density));
                clp.gravity = android.view.Gravity.CENTER;
                check.setLayoutParams(clp);
                check.setImageResource(android.R.drawable.checkbox_on_background);
                check.setColorFilter(0xFFFFFFFF);
                wrap.addView(check);
            }

            wrap.setContentDescription(activity.getString(option.labelRes));
            wrap.setOnClickListener(v -> {
                if (option.id.equals(getSavedAccentId(activity))) return;
                saveAccent(activity, option.id);
                activity.recreate();
            });
            container.addView(wrap);
        }
    }
}
