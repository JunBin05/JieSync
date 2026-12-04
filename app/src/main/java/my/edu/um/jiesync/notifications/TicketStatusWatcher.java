package my.edu.um.jiesync.notifications;

import android.content.Context;

import androidx.annotation.NonNull;

import com.google.firebase.firestore.DocumentChange;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;

import java.util.HashMap;
import java.util.Map;

import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.data.TicketStatus;

/**
 * In-app real-time sync for the signed-in reporter: listens to the tickets they reported and
 * shows a notification when one changes status.
 *
 * Works without the Cloud Function / Blaze plan, but only while the app process is alive.
 * While the app is closed, {@link TicketStatusCheckJob} checks every 15 minutes (KI-04); the
 * Cloud Function + FCM, once deployed, makes that instant. If both fire, the
 * notification ids match, so the user only sees (and hears) it once.
 */
public final class TicketStatusWatcher {

    private static ListenerRegistration registration;
    private static String watchedUid;
    private static final Map<String, String> lastKnownStatus = new HashMap<>();

    private TicketStatusWatcher() {
    }

    public static synchronized void start(@NonNull Context context, @NonNull String reporterUid) {
        if (registration != null && reporterUid.equals(watchedUid)) {
            return; // already watching this user
        }
        stop();
        Context appContext = context.getApplicationContext();
        watchedUid = reporterUid;
        registration = FirebaseFirestore.getInstance()
                .collection(Ticket.COLLECTION)
                .whereEqualTo(Ticket.FIELD_REPORTER_UID, reporterUid)
                .addSnapshotListener((snapshot, error) -> {
                    if (snapshot == null) {
                        return; // e.g. permission denied; FCM push still works
                    }
                    for (DocumentChange change : snapshot.getDocumentChanges()) {
                        DocumentSnapshot doc = change.getDocument();
                        Object rawStatus = doc.get(Ticket.FIELD_STATUS);
                        String status = rawStatus == null ? TicketStatus.REPORTED.name() : rawStatus.toString();
                        String previous = lastKnownStatus.put(doc.getId(), status);
                        // shared with the background job so it does not repeat this notification
                        TicketStatusCheckJob.recordStatus(appContext, reporterUid, doc.getId(), status);

                        // The first snapshot only records statuses; later changes trigger a notification.
                        if (change.getType() == DocumentChange.Type.MODIFIED
                                && previous != null && !previous.equals(status)) {
                            String location = Ticket.formatShortLocation(
                                    asString(doc.get(Ticket.FIELD_ZONE)), asString(doc.get(Ticket.FIELD_BLOCK)));
                            NotificationHelper.showTicketStatusUpdate(
                                    appContext, doc.getId(), TicketStatus.fromValue(status), location);
                        }
                    }
                });
    }

    public static synchronized void stop() {
        if (registration != null) {
            registration.remove();
        }
        registration = null;
        watchedUid = null;
        lastKnownStatus.clear();
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }
}
