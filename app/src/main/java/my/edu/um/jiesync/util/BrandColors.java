package my.edu.um.jiesync.util;

import android.content.Context;

import androidx.annotation.ColorInt;
import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;

import my.edu.um.jiesync.R;

/**
 * KI-14 (WCAG 2.1 AA): the brand "text" colours (cobalt_blue, emerald_green) are lightened in dark mode
 * so they stay readable on dark surfaces, which makes them too light to sit behind a white label.
 * Any button or badge that puts white text on a brand colour must use these fill colours instead;
 * they are the same in light and dark mode and give at least 5:1 against white.
 */
public final class BrandColors {

    private BrandColors() {
    }

    @ColorInt
    public static int primaryFill(@NonNull Context context) {
        return ContextCompat.getColor(context, R.color.cobalt_fill);
    }

    @ColorInt
    public static int successFill(@NonNull Context context) {
        return ContextCompat.getColor(context, R.color.emerald_fill);
    }

    @ColorInt
    public static int warningFill(@NonNull Context context) {
        return ContextCompat.getColor(context, R.color.amber_fill);
    }
}
