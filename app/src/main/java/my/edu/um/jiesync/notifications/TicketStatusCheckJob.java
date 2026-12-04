package my.edu.um.jiesync.notifications;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import androidx.annotation.NonNull;

import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Source;

import org.json.JSONObject;

import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.data.TicketStatus;

/**
 * KI-04: ticket status notifications while the app is closed, without the Cloud Function.
 *
 * Instant push needs the notification Cloud Function (Blaze plan), which is not deployed. Until it is,
 * this periodic job (Android's minimum interval, 15 minutes, only with a network connection) reads
 * the signed-in reporter's tickets from the server and posts a notification for each status that
 * changed since the last check. It keeps running after the app is swiped away and after a reboot.
 * The in-app {@link TicketStatusWatcher} records the same statuses, so a change already shown while
 * the app was open is not shown again.
 */
public class TicketStatusCheckJob extends JobService {

    public static final int JOB_ID = 4307;
    private static final String TAG = "TicketStatusCheckJob";
    private static final String PREFS = "ticket_status_snapshot";
    private static final String KEY_UID = "uid";
    private static final String KEY_STATUSES = "statuses";
    private static final long PERIOD_MS = 15L * 60L * 1000L;

    /** Schedules the periodic check for the signed-in user (safe to call repeatedly). */
    public static void schedule(@NonNull Context context) {
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler == null || scheduler.getPendingJob(JOB_ID) != null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, TicketStatusCheckJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(PERIOD_MS)
                .setPersisted(true)
                .build();
        int result = scheduler.schedule(job);
        Log.i(TAG, result == JobScheduler.RESULT_SUCCESS ? "Scheduled status checks" : "Could not schedule status checks");
    }

    public static void cancel(@NonNull Context context) {
        JobScheduler scheduler = (JobScheduler) context.getSystemService(Context.JOB_SCHEDULER_SERVICE);
        if (scheduler != null) scheduler.cancel(JOB_ID);
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply();
    }

    /**
     * Records the status this device last showed for a ticket. Returns the previous value, or null.
     * Shared by this job and {@link TicketStatusWatcher}.
     */
    static synchronized String recordStatus(@NonNull Context context, @NonNull String uid,
                                            @NonNull String ticketId, @NonNull String status) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        try {
            JSONObject map = uid.equals(prefs.getString(KEY_UID, ""))
                    ? new JSONObject(prefs.getString(KEY_STATUSES, "{}"))
                    : new JSONObject();
            String previous = map.has(ticketId) ? map.getString(ticketId) : null;
            map.put(ticketId, status);
            prefs.edit().putString(KEY_UID, uid).putString(KEY_STATUSES, map.toString()).apply();
            return previous;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public boolean onStartJob(JobParameters params) {
        FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
        if (user == null) {
            return false;
        }
        String uid = user.getUid();
        Context appContext = getApplicationContext();
        FirebaseFirestore.getInstance()
                .collection(Ticket.COLLECTION)
                .whereEqualTo(Ticket.FIELD_REPORTER_UID, uid)
                .limit(30)
                .get(Source.SERVER)
                .addOnSuccessListener(snapshot -> {
                    int shown = 0;
                    for (DocumentSnapshot doc : snapshot.getDocuments()) {
                        Object raw = doc.get(Ticket.FIELD_STATUS);
                        String status = raw == null ? TicketStatus.REPORTED.name() : raw.toString();
                        String previous = recordStatus(appContext, uid, doc.getId(), status);
                        if (previous != null && !previous.equals(status)) {
                            String location = Ticket.formatShortLocation(
                                    asString(doc.get(Ticket.FIELD_ZONE)), asString(doc.get(Ticket.FIELD_BLOCK)));
                            NotificationHelper.showTicketStatusUpdate(
                                    appContext, doc.getId(), TicketStatus.fromValue(status), location);
                            shown++;
                        }
                    }
                    Log.i(TAG, "Checked " + snapshot.size() + " tickets, " + shown + " update(s) shown");
                    jobFinished(params, false);
                })
                .addOnFailureListener(e -> {
                    Log.w(TAG, "Status check failed: " + e.getMessage());
                    jobFinished(params, true);
                });
        return true;
    }

    @Override
    public boolean onStopJob(JobParameters params) {
        return true;
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }
}
