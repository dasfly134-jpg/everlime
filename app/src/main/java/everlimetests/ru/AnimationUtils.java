package everlimetests.ru;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.ValueAnimator;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateDecelerateInterpolator;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.AlphaAnimation;
import android.view.animation.Animation;
import android.view.animation.AnimationSet;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.ScaleAnimation;
import android.view.animation.TranslateAnimation;
import androidx.recyclerview.widget.RecyclerView;

/**
 * Utility class for common animations across the app.
 */
public class AnimationUtils {

    // ==================== VIEW ANIMATIONS ====================

    /**
     * Fade in animation with optional delay
     */
    public static void fadeIn(View view, int durationMs, long delayMs) {
        view.setAlpha(0f);
        view.setVisibility(View.VISIBLE);
        if (delayMs > 0) {
            view.postDelayed(() -> {
                view.animate()
                        .alpha(1f)
                        .setDuration(durationMs)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }, delayMs);
        } else {
            view.animate()
                    .alpha(1f)
                    .setDuration(durationMs)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    public static void fadeIn(View view, int durationMs) {
        fadeIn(view, durationMs, 0);
    }

    public static void fadeIn(View view) {
        fadeIn(view, 300, 0);
    }

    /**
     * Fade out animation
     */
    public static void fadeOut(View view, int durationMs, AnimatorListenerAdapter listener) {
        view.animate()
                .alpha(0f)
                .setDuration(durationMs)
                .setInterpolator(new AccelerateInterpolator())
                .setListener(listener != null ? listener : new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        view.setVisibility(View.GONE);
                    }
                })
                .start();
    }

    public static void fadeOut(View view, int durationMs) {
        fadeOut(view, durationMs, null);
    }

    public static void fadeOut(View view) {
        fadeOut(view, 250, null);
    }

    /**
     * Slide up animation (from bottom)
     */
    public static void slideUp(View view, int durationMs, long delayMs) {
        view.setTranslationY(view.getHeight());
        view.setAlpha(0f);
        view.setVisibility(View.VISIBLE);
        
        if (delayMs > 0) {
            view.postDelayed(() -> {
                view.animate()
                        .translationY(0f)
                        .alpha(1f)
                        .setDuration(durationMs)
                        .setInterpolator(new DecelerateInterpolator())
                        .start();
            }, delayMs);
        } else {
            view.animate()
                    .translationY(0f)
                    .alpha(1f)
                    .setDuration(durationMs)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

    public static void slideUp(View view, int durationMs) {
        slideUp(view, durationMs, 0);
    }

    public static void slideUp(View view) {
        view.post(() -> slideUp(view, 350, 0));
    }

    /**
     * Slide down animation (to bottom)
     */
    public static void slideDown(View view, int durationMs, Runnable onEnd) {
        view.animate()
                .translationY(view.getHeight())
                .alpha(0f)
                .setDuration(durationMs)
                .setInterpolator(new AccelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        view.setVisibility(View.GONE);
                        view.setTranslationY(0f);
                        view.setAlpha(1f);
                        if (onEnd != null) onEnd.run();
                    }
                })
                .start();
    }

    public static void slideDown(View view, int durationMs) {
        slideDown(view, durationMs, null);
    }

    public static void slideDown(View view) {
        slideDown(view, 250, null);
    }

    /**
     * Scale up animation
     */
    public static void scaleUp(View view, int durationMs) {
        view.setScaleX(0f);
        view.setScaleY(0f);
        view.setAlpha(0f);
        view.setVisibility(View.VISIBLE);
        
        view.animate()
                .scaleX(1f)
                .scaleY(1f)
                .alpha(1f)
                .setDuration(durationMs)
                .setInterpolator(new OvershootInterpolator())
                .start();
    }

    public static void scaleUp(View view) {
        scaleUp(view, 300);
    }

    /**
     * Scale down animation
     */
    public static void scaleDown(View view, int durationMs, Runnable onEnd) {
        view.animate()
                .scaleX(0f)
                .scaleY(0f)
                .alpha(0f)
                .setDuration(durationMs)
                .setInterpolator(new AccelerateInterpolator())
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        view.setVisibility(View.GONE);
                        view.setScaleX(1f);
                        view.setScaleY(1f);
                        view.setAlpha(1f);
                        if (onEnd != null) onEnd.run();
                    }
                })
                .start();
    }

    public static void scaleDown(View view) {
        scaleDown(view, 200, null);
    }

    // ==================== INTERACTIVE ANIMATIONS ====================

    /**
     * Click press animation (shrink)
     */
    public static void animateClickPress(View view) {
        view.animate()
                .scaleX(0.95f)
                .scaleY(0.95f)
                .setDuration(100)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> view.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(100)
                        .setInterpolator(new DecelerateInterpolator())
                        .start())
                .start();
    }

    /**
     * Pulse animation (continuous)
     */
    public static ObjectAnimator startPulse(View view) {
        ObjectAnimator pulse = ObjectAnimator.ofPropertyValuesHolder(view,
                PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.08f),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.08f));
        pulse.setDuration(800);
        pulse.setRepeatCount(ObjectAnimator.INFINITE);
        pulse.setRepeatMode(ObjectAnimator.REVERSE);
        pulse.setInterpolator(new AccelerateDecelerateInterpolator());
        pulse.start();
        return pulse;
    }

    /**
     * Rotate animation (for loading indicators)
     */
    public static ObjectAnimator startRotation(View view) {
        ObjectAnimator rotation = ObjectAnimator.ofFloat(view, "rotation", 0f, 360f);
        rotation.setDuration(1000);
        rotation.setRepeatCount(ObjectAnimator.INFINITE);
        rotation.setInterpolator(new DecelerateInterpolator());
        rotation.start();
        return rotation;
    }

    // ==================== RECYCLERVIEW ANIMATIONS ====================

    /**
     * Animate RecyclerView items appearing one by one
     */
    public static void animateRecyclerViewItems(RecyclerView recyclerView, int durationMs, int delayPerItem) {
        recyclerView.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                recyclerView.getViewTreeObserver().removeOnPreDrawListener(this);
                
                for (int i = 0; i < recyclerView.getChildCount(); i++) {
                    View child = recyclerView.getChildAt(i);
                    child.setAlpha(0f);
                    child.setTranslationY(30f);
                    
                    final int index = i;
                    child.postDelayed(() -> {
                        child.animate()
                                .alpha(1f)
                                .translationY(0f)
                                .setDuration(durationMs)
                                .setInterpolator(new DecelerateInterpolator())
                                .start();
                    }, index * delayPerItem);
                }
                return true;
            }
        });
    }

    public static void animateRecyclerViewItems(RecyclerView recyclerView) {
        animateRecyclerViewItems(recyclerView, 300, 50);
    }

    // ==================== LAYOUT ANIMATIONS ====================

    /**
     * Animate height change of a ViewGroup (expand/collapse)
     */
    public static void animateHeightChange(ViewGroup view, int targetHeight, int durationMs) {
        int startHeight = view.getHeight();
        ValueAnimator animator = ValueAnimator.ofInt(startHeight, targetHeight);
        animator.addUpdateListener(animation -> {
            ViewGroup.LayoutParams params = view.getLayoutParams();
            params.height = (int) animation.getAnimatedValue();
            view.setLayoutParams(params);
        });
        animator.setDuration(durationMs);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.start();
    }

    // ==================== ACTIVITY TRANSITIONS ====================

    /**
     * Apply slide-in-right transition for opening new Activity
     */
    public static void applyOpenTransition(android.app.Activity activity) {
        activity.overridePendingTransition(R.anim.slide_in_right, R.anim.slide_out_left);
    }

    /**
     * Apply slide-out-right transition for closing Activity (back press)
     */
    public static void applyCloseTransition(android.app.Activity activity) {
        activity.overridePendingTransition(R.anim.slide_in_left, R.anim.slide_out_right);
    }

    /**
     * Apply fade transition
     */
    public static void applyFadeTransition(android.app.Activity activity) {
        activity.overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }

    /**
     * Apply bottom sheet style transition
     */
    public static void applyBottomSheetOpenTransition(android.app.Activity activity) {
        activity.overridePendingTransition(R.anim.fade_in_up, android.R.anim.fade_out);
    }

    public static void applyBottomSheetCloseTransition(android.app.Activity activity) {
        activity.overridePendingTransition(android.R.anim.fade_in, R.anim.fade_out_down);
    }
}
