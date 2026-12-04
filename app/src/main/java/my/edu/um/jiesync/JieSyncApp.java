package my.edu.um.jiesync;

import android.app.Application;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.FirebaseFirestore;

import my.edu.um.jiesync.notifications.NotificationHelper;
import my.edu.um.jiesync.notifications.PushTokenManager;
import my.edu.um.jiesync.notifications.TicketStatusCheckJob;
import my.edu.um.jiesync.notifications.TicketStatusWatcher;
import my.edu.um.jiesync.util.OfflineReportQueue;

/**
 * App-wide setup for FR4.3 push notifications. Hooks into Firebase sign-in/sign-out so no
 * other screen needs changing: as soon as anyone logs in, this device's push token is saved
 * and their reported tickets are watched for status changes.
 */
public class JieSyncApp extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        if (BuildConfig.USE_FIREBASE_EMULATOR) {
            // QA builds only (-PuseEmulator=true): 10.0.2.2 is the host machine from the Android emulator.
            FirebaseAuth.getInstance().useEmulator("10.0.2.2", 9099);
            FirebaseFirestore.getInstance().useEmulator("10.0.2.2", 8080);
        }
        NotificationHelper.createChannels(this);
        OfflineReportQueue.registerGlobalAutoSync(this);

        FirebaseAuth.getInstance().addAuthStateListener(auth -> {
            FirebaseUser user = auth.getCurrentUser();
            if (user != null) {
                PushTokenManager.syncTokenForCurrentUser();
                TicketStatusWatcher.start(this, user.getUid());
                TicketStatusCheckJob.schedule(this); // KI-04: updates while the app is closed
            } else {
                TicketStatusWatcher.stop();
                TicketStatusCheckJob.cancel(this);
            }
        });
    }
}
