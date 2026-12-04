package my.edu.um.jiesync.notifications;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.messaging.FirebaseMessaging;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Saves this device's FCM token so the Cloud Function knows where to send a reporter's
 * notifications. Stored in its own collection, pushTokens/{uid}, so it never clashes
 * with the users/{uid} profile written by the login screen.
 */
public final class PushTokenManager {

    public static final String COLLECTION = "pushTokens";
    private static final String TAG = "PushTokenManager";

    private PushTokenManager() {
    }

    /**
     * Call whenever a user is signed in (done automatically by JieSyncApp).
     * getToken() is marked deprecated in firebase-messaging 26 in favour of an opt-in
     * register()/onRegistered() flow, but it is still the default, documented way to get a token.
     */
    @SuppressWarnings("deprecation")
    public static void syncTokenForCurrentUser() {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return;
        }
        String uid = user.getUid();
        FirebaseMessaging.getInstance().getToken()
                .addOnSuccessListener(token -> saveToken(uid, token))
                .addOnFailureListener(e -> Log.w(TAG, "Could not get FCM token", e));
    }

    /** Removes this user's FCM token from Firestore on logout (safe no-op if uid is null/empty). */
    public static void clearTokenForUser(@Nullable String uid) {
        if (uid == null || uid.trim().isEmpty()) {
            return;
        }
        FirebaseFirestore.getInstance().collection(COLLECTION).document(uid)
                .delete()
                .addOnFailureListener(e -> Log.w(TAG, "Could not clear FCM token", e));
    }

    /**
     * Deletes pushTokens/{uid} while request.auth is still authenticated (required by firestore.rules),
     * then invokes FirebaseAuth.signOut() upon completion or after a 1-second offline safety timeout.
     */
    public static void clearTokenAndSignOut(@Nullable String uid) {
        clearTokenAndSignOut(uid, null);
    }

    /** As above; {@code onSignedOut} runs on the main thread right after FirebaseAuth.signOut(). */
    public static void clearTokenAndSignOut(@Nullable String uid, @Nullable Runnable onSignedOut) {
        if (uid == null || uid.trim().isEmpty() || FirebaseAuth.getInstance().getCurrentUser() == null) {
            FirebaseAuth.getInstance().signOut();
            if (onSignedOut != null) onSignedOut.run();
            return;
        }
        AtomicBoolean signedOut = new AtomicBoolean(false);
        Runnable finishSignOut = () -> {
            if (signedOut.compareAndSet(false, true)) {
                FirebaseAuth.getInstance().signOut();
                if (onSignedOut != null) onSignedOut.run();
            }
        };
        Handler mainHandler = new Handler(Looper.getMainLooper());
        mainHandler.postDelayed(finishSignOut, 1000L);
        FirebaseFirestore.getInstance().collection(COLLECTION).document(uid.trim())
                .delete()
                .addOnCompleteListener(task -> {
                    mainHandler.removeCallbacks(finishSignOut);
                    if (!task.isSuccessful() && task.getException() != null) {
                        Log.w(TAG, "Could not clear FCM token before sign-out", task.getException());
                    }
                    finishSignOut.run();
                });
    }

    /** Called by FCM when the token is created or rotated. */
    static void onNewToken(@NonNull String token) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user != null) {
            saveToken(user.getUid(), token);
        }
    }

    private static void saveToken(@NonNull String uid, @NonNull String token) {
        Map<String, Object> data = new HashMap<>();
        data.put("token", token);
        data.put("platform", "android");
        data.put("updatedAt", FieldValue.serverTimestamp());
        FirebaseFirestore.getInstance().collection(COLLECTION).document(uid)
                .set(data)
                .addOnFailureListener(e -> Log.w(TAG, "Could not save FCM token", e));
    }
}
