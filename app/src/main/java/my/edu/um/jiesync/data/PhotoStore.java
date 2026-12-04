package my.edu.um.jiesync.data;

import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;

import java.util.HashMap;
import java.util.Map;

import my.edu.um.jiesync.util.ImageCompressor;

/**
 * KI-03: fallback photo storage for projects without Cloud Storage (Spark plan, or the emulator).
 *
 * Previously the fallback put a base64 photo (about 17 KB) inside each ticket document, so every
 * dashboard listener downloaded every photo of every active ticket (p95 17.7 s at 100 users). Now the
 * photo goes into its own document, ticketPhotos/{id}, and the ticket stores only a short reference
 * such as "fsphoto://AbC123". RemoteImageLoader fetches a photo only when a screen actually shows it,
 * and caches it on disk.
 */
public final class PhotoStore {

    public static final String COLLECTION = "ticketPhotos";
    public static final String REF_PREFIX = "fsphoto://";
    private static final String TAG = "PhotoStore";

    private PhotoStore() {
    }

    /**
     * Writes a compact JPEG thumbnail to ticketPhotos/{id} and returns its reference, or "" if the
     * bytes could not be encoded. The write is queued by Firestore, so this also works offline.
     */
    @NonNull
    public static String saveFallback(@NonNull FirebaseFirestore db, @NonNull String ownerUid, @NonNull byte[] jpeg) {
        String dataUri = ImageCompressor.toDataUriThumbnail(jpeg);
        if (dataUri.isEmpty()) return "";
        DocumentReference ref = db.collection(COLLECTION).document();
        Map<String, Object> doc = new HashMap<>();
        doc.put("ownerUid", ownerUid);
        doc.put("dataUri", dataUri);
        doc.put("createdAt", FieldValue.serverTimestamp());
        ref.set(doc).addOnFailureListener(e -> Log.w(TAG, "Could not save fallback photo: " + e.getMessage()));
        return REF_PREFIX + ref.getId();
    }

    public static boolean isRef(@Nullable String value) {
        return value != null && value.startsWith(REF_PREFIX) && value.length() > REF_PREFIX.length();
    }

    @NonNull
    public static String idOf(@NonNull String ref) {
        return ref.substring(REF_PREFIX.length());
    }

    /** True for anything RemoteImageLoader can show: http(s), data URI or ticketPhotos reference. */
    public static boolean isDisplayable(@Nullable String url) {
        return url != null && (url.startsWith("https://") || url.startsWith("http://")
                || url.startsWith("data:image/") || isRef(url));
    }
}
