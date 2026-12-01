package my.edu.um.jiesync.notifications;

import androidx.annotation.NonNull;

import com.google.firebase.messaging.FirebaseMessagingService;
import com.google.firebase.messaging.RemoteMessage;

import java.util.Map;

import my.edu.um.jiesync.data.TicketStatus;

/**
 * Receives FCM push messages sent by the Cloud Function (functions/index.js) when a ticket's
 * status changes. Messages are data-only ({ticketId, status, location}) so this method runs
 * whether the app is in the foreground or background, and the wording stays in Java.
 */
public class JieSyncMessagingService extends FirebaseMessagingService {

    // Deprecated in firebase-messaging 26 alongside getToken(); see PushTokenManager.
    @SuppressWarnings("deprecation")
    @Override
    public void onNewToken(@NonNull String token) {
        PushTokenManager.onNewToken(token);
    }

    @Override
    public void onMessageReceived(@NonNull RemoteMessage message) {
        Map<String, String> data = message.getData();
        String ticketId = data.get("ticketId");
        String status = data.get("status");
        if (ticketId == null || status == null) {
            return;
        }
        NotificationHelper.showTicketStatusUpdate(this, ticketId, TicketStatus.fromValue(status), data.get("location"));
    }
}
