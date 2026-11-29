package my.edu.um.jiesync.notifications;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.app.ActivityCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;

import my.edu.um.jiesync.MainActivity;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.data.TicketStatus;

/** Builds and shows "your ticket status changed" notifications for the original reporter (FR4.3). */
public final class NotificationHelper {

    public static final String CHANNEL_TICKET_UPDATES = "ticket_status_updates";
    public static final String EXTRA_TICKET_ID = "ticketId";

    private static final String NOTIFICATION_TAG = "ticket_status";
    private static final int PERMISSION_REQUEST_CODE = 4301;

    private NotificationHelper() {
    }

    /** Safe to call many times; Android ignores duplicates. */
    public static void createChannels(@NonNull Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_TICKET_UPDATES, "Ticket status updates", NotificationManager.IMPORTANCE_HIGH);
        channel.setDescription("Alerts when maintenance staff update a restroom issue you reported.");
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        if (manager != null) {
            manager.createNotificationChannel(channel);
        }
    }

    /** Android 13+ needs runtime permission to show notifications. Call from an Activity. */
    public static void requestPermissionIfNeeded(@NonNull Activity activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !canPostNotifications(activity)) {
            ActivityCompat.requestPermissions(activity,
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, PERMISSION_REQUEST_CODE);
        }
    }

    public static boolean canPostNotifications(@NonNull Context context) {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
                || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    /**
     * Shows the notification. Both the FCM push and the in-app {@link TicketStatusWatcher}
     * call this with the same ticket + status, so the notification id is the same and
     * Android replaces the duplicate silently instead of alerting twice.
     */
    @SuppressLint("MissingPermission") // checked by canPostNotifications()
    public static void showTicketStatusUpdate(@NonNull Context context, @NonNull String ticketId,
                                              @NonNull TicketStatus status, @Nullable String location) {
        if (!canPostNotifications(context)) {
            return;
        }
        createChannels(context);

        Intent openApp = new Intent(context, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                .putExtra(EXTRA_TICKET_ID, ticketId);
        PendingIntent contentIntent = PendingIntent.getActivity(context, ticketId.hashCode(), openApp,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String body = reporterMessage(status, location);
        NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CHANNEL_TICKET_UPDATES)
                .setSmallIcon(R.drawable.ic_stat_water_drop)
                .setColor(ContextCompat.getColor(context, R.color.cobalt_blue))
                .setContentTitle("Ticket update: " + status.getLabel())
                .setContentText(body)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentIntent);

        try {
            NotificationManagerCompat.from(context)
                    .notify(NOTIFICATION_TAG, (ticketId + ":" + status.name()).hashCode(), builder.build());
        } catch (SecurityException ignored) {
            // Permission revoked between the check and the call; nothing else to do.
        }
    }

    /** Text the student sees for each step of the lifecycle. */
    static String reporterMessage(@NonNull TicketStatus status, @Nullable String location) {
        String where = (location == null || location.trim().isEmpty()) ? "your reported facility" : location;
        switch (status) {
            case DISPATCHED:
                return "A maintenance team has accepted your report for " + where + " and is on the way.";
            case IN_REPAIR:
                return "Repair work has started at " + where + ".";
            case PENDING_VERIFICATION:
                return "Repair finished at " + where + ". Please check it and confirm the fix.";
            case RESOLVED:
                return "Fix confirmed at " + where + ". Thanks for helping UM save water!";
            case REPORTED:
            default:
                return "Your report for " + where + " is back in the maintenance queue.";
        }
    }
}
