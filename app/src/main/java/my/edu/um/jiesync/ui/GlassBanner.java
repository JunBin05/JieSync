package my.edu.um.jiesync.ui;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.annotation.Nullable;
import my.edu.um.jiesync.R;

/**
 * Apple Dynamic Island / Liquid Glass top notification pill.
 * Replaces Android system Toasts so no default Android robot icon ever appears.
 */
public final class GlassBanner {

    private static final String BANNER_TAG = "jiesync_glass_banner";
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static Runnable activeDismissRunnable;

    private GlassBanner() {}

    public static void show(@Nullable Activity activity, String message) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;

        ViewGroup root = activity.findViewById(android.R.id.content);
        if (root == null) return;

        if (activeDismissRunnable != null) {
            MAIN_HANDLER.removeCallbacks(activeDismissRunnable);
            activeDismissRunnable = null;
        }

        // A banner already on screen just swaps its text: no remove/re-add pop between messages
        View existing = root.findViewWithTag(BANNER_TAG);
        if (existing != null && existing.getAlpha() > 0.5f) {
            TextView tvExisting = existing.findViewById(R.id.tv_banner_message);
            if (tvExisting != null) {
                existing.animate().cancel();
                existing.setAlpha(1f);
                existing.setScaleX(1f);
                existing.setScaleY(1f);
                existing.setTranslationY(0f);
                tvExisting.setText(message);
                final View shown = existing;
                activeDismissRunnable = () -> dismiss(root, shown);
                MAIN_HANDLER.postDelayed(activeDismissRunnable, 2300);
                return;
            }
        }
        if (existing != null) {
            existing.animate().cancel();
            root.removeView(existing);
        }

        View banner = LayoutInflater.from(activity).inflate(R.layout.view_glass_banner, root, false);
        banner.setTag(BANNER_TAG);

        TextView tvMsg = banner.findViewById(R.id.tv_banner_message);
        if (tvMsg != null) {
            tvMsg.setText(message);
        }

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL
        );
        params.topMargin = dp(activity, 12);
        params.leftMargin = dp(activity, 20);
        params.rightMargin = dp(activity, 20);
        root.addView(banner, params);
        // Above every bottom sheet and scrim, so it is never drawn dimmed underneath one
        banner.setTranslationZ(dp(activity, 64));

        banner.setAlpha(0f);
        banner.setScaleX(0.92f);
        banner.setScaleY(0.92f);
        banner.setTranslationY(-dp(activity, 28));

        banner.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(280)
                .setInterpolator(new OvershootInterpolator(1.1f))
                .withLayer() // animate a cached GPU layer instead of redrawing the card every frame
                .start();

        banner.setOnClickListener(v -> dismiss(root, banner));

        activeDismissRunnable = () -> dismiss(root, banner);
        MAIN_HANDLER.postDelayed(activeDismissRunnable, 2300);
    }

    private static void dismiss(ViewGroup root, View banner) {
        if (banner.getParent() != root) return;
        banner.animate()
                .alpha(0f)
                .scaleX(0.94f)
                .scaleY(0.94f)
                .translationY(-dp(banner.getContext(), 24))
                .setDuration(200)
                .setInterpolator(new AccelerateInterpolator(1.5f))
                .withLayer()
                .withEndAction(() -> root.removeView(banner))
                .start();
    }

    private static int dp(android.content.Context context, int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP,
                value,
                context.getResources().getDisplayMetrics()
        ));
    }
}
