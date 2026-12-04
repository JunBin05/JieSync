package my.edu.um.jiesync.util;

import android.content.Context;
import android.net.Uri;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * Debug-only sample photos for demos and QA (KI-09).
 *
 * The photos are realistic restroom water faults (overflowing toilet, leaking bidet hose, clogged sink,
 * dry shower, burst pipe). They ship only in debug builds, under app/src/debug/assets/sample_faults/,
 * and each tap returns the next one as a normal content Uri. The photo then goes through the same
 * compression, upload and Gemini triage as a camera photo, so the AI result is real rather than a
 * fixed "Toilet Overflow, Critical" answer.
 */
public final class SamplePhotos {

    private static final String TAG = "SamplePhotos";
    private static final String ASSET_DIR = "sample_faults";
    private static int nextIndex = 0;

    private SamplePhotos() {
    }

    /** Copies the next bundled sample into the FileProvider cache folder; null if none are bundled. */
    @Nullable
    public static Uri next(@NonNull Context context) {
        try {
            String[] names = context.getAssets().list(ASSET_DIR);
            if (names == null || names.length == 0) return null;
            Arrays.sort(names);
            String name = names[nextIndex % names.length];
            nextIndex++;

            File dir = new File(context.getCacheDir(), "incident_photos");
            if (!dir.exists() && !dir.mkdirs()) return null;
            File out = new File(dir, "sample_" + System.currentTimeMillis() + "_" + name);
            try (InputStream in = context.getAssets().open(ASSET_DIR + "/" + name);
                 OutputStream os = new FileOutputStream(out)) {
                byte[] buf = new byte[16 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
            }
            return FileProvider.getUriForFile(context, context.getPackageName() + ".fileprovider", out);
        } catch (Exception e) {
            Log.w(TAG, "No sample photo available: " + e.getMessage());
            return null;
        }
    }

    /** Label of the sample that {@link #next(Context)} returned last, e.g. "2_bidet_leak". */
    @NonNull
    public static String describeLast(@NonNull Context context) {
        try {
            String[] names = context.getAssets().list(ASSET_DIR);
            if (names == null || names.length == 0 || nextIndex == 0) return "";
            Arrays.sort(names);
            String name = names[(nextIndex - 1) % names.length];
            int dot = name.lastIndexOf('.');
            return dot > 0 ? name.substring(0, dot) : name;
        } catch (Exception e) {
            return "";
        }
    }
}
