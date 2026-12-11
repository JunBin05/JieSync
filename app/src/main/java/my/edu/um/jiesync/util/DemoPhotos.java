package my.edu.um.jiesync.util;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.widget.ImageView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.InputStream;
import java.util.Locale;

/**
 * Debug-only demo photos for tickets that have no real Before / After photo (for example the seeded
 * demo tickets). Instead of the vector illustrations, the Verify Fix screen then shows a real photo that
 * matches the fault type.
 *
 * Like {@link SamplePhotos}, the files ship only in debug builds (app/src/debug/assets/), so a release
 * build never shows a stand-in photo for a real ticket; there the illustrations stay.
 *   Before: sample_faults/{n}_{fault}.jpg (the same photos the Report screen's sample button uses)
 *   After:  demo_after/after_{kind}.jpg
 */
public final class DemoPhotos {

    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override
        protected int sizeOf(@NonNull String key, @NonNull Bitmap value) {
            return value.getAllocationByteCount();
        }
    };

    private DemoPhotos() {
    }

    /** Fault family of a ticket's issue type: sink, bidet, toilet, shower or pipe (the default). */
    @Nullable
    static String kindOf(@Nullable String issueType) {
        if (issueType == null) return null;
        String s = issueType.toLowerCase(Locale.ROOT);
        if (s.contains("bidet")) return "bidet";
        if (s.contains("shower") || s.contains("dry") || s.contains("no water")
                || s.contains("supply") || s.contains("pressure")) return "shower";
        if (s.contains("toilet") || s.contains("flush") || s.contains("overflow")) return "toilet";
        if (s.contains("sink") || s.contains("tap") || s.contains("basin") || s.contains("faucet")) return "sink";
        // pipes, leaks and anything unclassified: the generic plumbing photo
        return "pipe";
    }

    @Nullable
    private static String assetPath(@NonNull String kind, boolean after) {
        if (after) return "demo_after/after_" + kind + ".jpg";
        switch (kind) {
            case "toilet": return "sample_faults/1_toilet_overflow.jpg";
            case "bidet": return "sample_faults/2_bidet_leak.jpg";
            case "sink": return "sample_faults/3_clogged_sink.jpg";
            case "shower": return "sample_faults/4_dry_shower.jpg";
            case "pipe": return "sample_faults/5_burst_pipe.jpg";
            default: return null;
        }
    }

    /**
     * When the ticket has no photo of its own, shows the bundled demo photo for its fault type.
     * Returns false (and leaves the view alone) when the ticket has a photo or no demo photo fits.
     */
    public static boolean showIfNoPhoto(@NonNull Context context,
                                        @Nullable String ticketPhotoUrl,
                                        @Nullable String issueType,
                                        boolean after,
                                        @NonNull ImageView target) {
        if (ticketPhotoUrl != null && !ticketPhotoUrl.trim().isEmpty()) return false;
        return show(context, issueType, after, target);
    }

    /**
     * Shows the bundled demo photo for the fault type, e.g. when the ticket's own photo failed to load.
     * Returns false (and leaves the view alone) when no demo photo is bundled for it.
     */
    public static boolean show(@NonNull Context context,
                               @Nullable String issueType,
                               boolean after,
                               @NonNull ImageView target) {
        String kind = kindOf(issueType);
        if (kind == null) return false;
        String path = assetPath(kind, after);
        if (path == null) return false;

        Bitmap bmp = CACHE.get(path);
        if (bmp == null) {
            try (InputStream in = context.getAssets().open(path)) {
                bmp = BitmapFactory.decodeStream(in);
            } catch (Exception e) {
                return false; // not bundled (release build, or no After photo for this kind)
            }
            if (bmp == null) return false;
            CACHE.put(path, bmp);
        }
        target.setTag(null);
        target.setImageBitmap(bmp);
        return true;
    }
}
