package my.edu.um.jiesync.util;

import android.content.ContentResolver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.util.Base64;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Shrinks photos before upload (NFR 1: keep submissions under 3 seconds).
 * A 12 MP phone photo (~4 MB) becomes a ~150-300 KB JPEG at 1280 px, still clear enough
 * to show a repaired sink or toilet. Run off the main thread.
 */
public final class ImageCompressor {

    public static final int MAX_DIMENSION_PX = 1280;
    public static final int JPEG_QUALITY = 80;

    private ImageCompressor() {
    }

    @NonNull
    public static byte[] compressForUpload(@NonNull ContentResolver resolver, @NonNull Uri uri) throws IOException {
        // 1) Read only the image size.
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = open(resolver, uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("The selected file is not a readable image.");
        }

        // 2) Decode a down-sampled copy so big photos don't run out of memory.
        BitmapFactory.Options decode = new BitmapFactory.Options();
        decode.inSampleSize = calculateInSampleSize(bounds.outWidth, bounds.outHeight, MAX_DIMENSION_PX);
        Bitmap decoded;
        try (InputStream in = open(resolver, uri)) {
            decoded = BitmapFactory.decodeStream(in, null, decode);
        }
        if (decoded == null) {
            throw new IOException("Could not decode the photo.");
        }

        // 3) Scale to the final size and fix sideways camera photos (EXIF orientation).
        int rotation = readRotationDegrees(resolver, uri);
        float scale = Math.min(1f, (float) MAX_DIMENSION_PX / Math.max(decoded.getWidth(), decoded.getHeight()));
        Bitmap output = decoded;
        if (scale < 1f || rotation != 0) {
            Matrix matrix = new Matrix();
            matrix.postScale(scale, scale);
            matrix.postRotate(rotation);
            output = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), matrix, true);
            if (output != decoded) {
                decoded.recycle();
            }
        }

        // 4) Encode as JPEG.
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        output.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, bytes);
        output.recycle();
        return bytes.toByteArray();
    }

    /**
     * Compact JPEG data URI (~25-45 KB) used automatically when Firebase Cloud Storage is not enabled
     * on a Spark free-tier project, keeping Before/After photos working inside Firestore's 1 MB limit.
     */
    @NonNull
    public static String toDataUriThumbnail(@NonNull byte[] jpegBytes) {
        Bitmap src = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length);
        if (src == null) return "";
        int maxSide = 600;
        float scale = Math.min(1f, (float) maxSide / Math.max(src.getWidth(), src.getHeight()));
        Bitmap out = src;
        if (scale < 1f) {
            int nw = Math.max(1, Math.round(src.getWidth() * scale));
            int nh = Math.max(1, Math.round(src.getHeight() * scale));
            out = Bitmap.createScaledBitmap(src, nw, nh, true);
            if (out != src) src.recycle();
        }
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        out.compress(Bitmap.CompressFormat.JPEG, 62, baos);
        out.recycle();
        String b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP);
        return "data:image/jpeg;base64," + b64;
    }

    @Nullable
    public static Bitmap decodeDataUri(@Nullable String dataUri) {
        if (dataUri == null || !dataUri.startsWith("data:image/")) return null;
        int comma = dataUri.indexOf(',');
        if (comma < 0 || comma + 1 >= dataUri.length()) return null;
        try {
            byte[] decoded = Base64.decode(dataUri.substring(comma + 1), Base64.DEFAULT);
            return BitmapFactory.decodeByteArray(decoded, 0, decoded.length);
        } catch (Exception e) {
            return null;
        }
    }

    /** Largest power of two that keeps the decoded image at least {@code maxDimension} on its long side. */
    static int calculateInSampleSize(int width, int height, int maxDimension) {
        int sample = 1;
        int longSide = Math.max(width, height);
        while (longSide / (sample * 2) >= maxDimension) {
            sample *= 2;
        }
        return sample;
    }

    private static int readRotationDegrees(ContentResolver resolver, Uri uri) {
        try (InputStream in = open(resolver, uri)) {
            int orientation = new ExifInterface(in).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            switch (orientation) {
                case ExifInterface.ORIENTATION_ROTATE_90: return 90;
                case ExifInterface.ORIENTATION_ROTATE_180: return 180;
                case ExifInterface.ORIENTATION_ROTATE_270: return 270;
                default: return 0;
            }
        } catch (IOException e) {
            return 0; // no EXIF data: keep as is
        }
    }

    private static InputStream open(ContentResolver resolver, Uri uri) throws IOException {
        InputStream in = resolver.openInputStream(uri);
        if (in == null) {
            throw new IOException("Could not open the photo.");
        }
        return in;
    }
}
