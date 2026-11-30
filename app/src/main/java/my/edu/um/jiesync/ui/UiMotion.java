package my.edu.um.jiesync.ui;

import android.annotation.SuppressLint;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/**
 * Apple HIG-inspired tactile spring press feedback and subtle entrance choreography.
 */
public final class UiMotion {

    private UiMotion() {}

    @SuppressLint("ClickableViewAccessibility")
    public static void attachSpringPress(View... views) {
        if (views == null) return;
        for (View view : views) {
            if (view == null) continue;
            view.setOnTouchListener((v, event) -> {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        v.animate()
                                .scaleX(0.965f)
                                .scaleY(0.965f)
                                .setDuration(110)
                                .setInterpolator(new DecelerateInterpolator(2.0f))
                                .start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.animate()
                                .scaleX(1.0f)
                                .scaleY(1.0f)
                                .setDuration(180)
                                .setInterpolator(new OvershootInterpolator(1.6f))
                                .start();
                        break;
                }
                return false;
            });
        }
    }

    public static void playSubtleEntrance(View root) {
        if (!(root instanceof ViewGroup)) return;
        ViewGroup group = (ViewGroup) root;
        int count = Math.min(group.getChildCount(), 8);
        for (int i = 0; i < count; i++) {
            View child = group.getChildAt(i);
            if (child == null || child.getVisibility() != View.VISIBLE) continue;
            child.setAlpha(0f);
            child.setTranslationY(18f);
            child.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(i * 35L)
                    .setDuration(260)
                    .setInterpolator(new DecelerateInterpolator(2.2f))
                    .start();
        }
    }
}
