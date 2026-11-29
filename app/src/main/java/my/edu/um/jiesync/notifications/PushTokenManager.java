package my.edu.um.jiesync.notifications;

import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.messaging.FirebaseMessaging;

import java.util.HashMap;
import java.util.Map;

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
