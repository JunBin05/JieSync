package my.edu.um.jiesync.data;

import android.os.Handler;
import android.os.Looper;

import androidx.annotation.NonNull;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * In-memory stand-in for the backend, so the operations screen can be built and demoed
 * without Firebase (e.g. before login and security rules are ready).
 * Turn it on with {@link TicketRepositoryProvider#USE_DEMO_DATA}. Data resets when the app restarts.
 */
public final class DemoTicketRepository implements TicketRepository {

    private static final long FAKE_NETWORK_DELAY_MS = 400;
    private static final long FAKE_UPLOAD_DELAY_MS = 1200;

    private static DemoTicketRepository instance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final List<Ticket> tickets = new ArrayList<>();
    private final List<QueueListener> queueListeners = new ArrayList<>();
    private final List<CountListener> countListeners = new ArrayList<>();
    private int resolvedToday = 0;

    public static synchronized DemoTicketRepository getInstance() {
        if (instance == null) {
            instance = new DemoTicketRepository();
        }
        return instance;
    }

    private DemoTicketRepository() {
        tickets.addAll(SampleTickets.create("demo-student"));
    }

    @Override
    public Subscription listenToActiveTickets(@NonNull QueueListener listener) {
        queueListeners.add(listener);
        mainHandler.post(() -> {
            if (queueListeners.contains(listener)) listener.onTicketsChanged(activeCopies());
        });
        return () -> queueListeners.remove(listener);
    }

    @Override
    public Subscription listenToResolvedTodayCount(@NonNull CountListener listener) {
        countListeners.add(listener);
        mainHandler.post(() -> {
            if (countListeners.contains(listener)) listener.onCountChanged(resolvedToday);
        });
        return () -> countListeners.remove(listener);
    }

    @Override
    public void advanceStatus(@NonNull String ticketId, @NonNull TicketStatus expectedStatus,
                              @NonNull String staffUid, @NonNull String staffName,
                              @NonNull Callback callback) {
        mainHandler.postDelayed(() -> {
            int index = indexOf(ticketId);
            if (index < 0 || tickets.get(index).getStatus() != expectedStatus
                    || !expectedStatus.canStaffAdvance() || expectedStatus.requiresProofPhoto()) {
                callback.onFailure(new IllegalStateException("Ticket was already updated."));
                return;
            }
            Date now = new Date();
            Ticket updated = tickets.get(index).copy().setStatus(expectedStatus.next());
            if (updated.getStatus() == TicketStatus.DISPATCHED) {
                updated.setAssignedStaffUid(staffUid).setAssignedStaffName(staffName).setDispatchedAt(now);
            } else if (updated.getStatus() == TicketStatus.IN_REPAIR) {
                updated.setRepairStartedAt(now);
            }
            tickets.set(index, updated);
            notifyQueueListeners();
            callback.onSuccess();
        }, FAKE_NETWORK_DELAY_MS);
    }

    @Override
    public void completeWithProof(@NonNull String ticketId, @NonNull byte[] jpegBytes,
                                  @NonNull String staffUid, @NonNull String staffName,
                                  @NonNull Callback callback) {
        mainHandler.postDelayed(() -> {
            int index = indexOf(ticketId);
            if (index < 0 || tickets.get(index).getStatus() != TicketStatus.IN_REPAIR) {
                callback.onFailure(new IllegalStateException("Ticket is no longer in repair."));
                return;
            }
            Ticket updated = tickets.get(index).copy()
                    .setStatus(TicketStatus.PENDING_VERIFICATION)
                    .setProofPhotoUrl("demo://proof/" + ticketId + " (" + jpegBytes.length / 1024 + " KB)")
                    .setCompletedAt(new Date());
            tickets.set(index, updated);
            notifyQueueListeners();
            callback.onSuccess();
        }, FAKE_UPLOAD_DELAY_MS);
    }

    @Override
    public void addSampleTickets(@NonNull String reporterUid, @NonNull Callback callback) {
        tickets.addAll(SampleTickets.create(reporterUid));
        notifyQueueListeners();
        mainHandler.post(callback::onSuccess);
    }

    private void notifyQueueListeners() {
        List<Ticket> snapshot = activeCopies();
        for (QueueListener listener : new ArrayList<>(queueListeners)) {
            listener.onTicketsChanged(snapshot);
        }
    }

    private List<Ticket> activeCopies() {
        List<Ticket> copies = new ArrayList<>();
        for (Ticket t : tickets) {
            if (t.getStatus().isActive()) copies.add(t.copy());
        }
        return copies;
    }

    private int indexOf(String ticketId) {
        for (int i = 0; i < tickets.size(); i++) {
            if (tickets.get(i).getId().equals(ticketId)) return i;
        }
        return -1;
    }
}
