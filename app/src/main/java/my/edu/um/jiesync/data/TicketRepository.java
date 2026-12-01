package my.edu.um.jiesync.data;

import androidx.annotation.NonNull;

import java.util.List;

/**
 * Everything the operations queue needs from the backend (Module 4).
 *
 * The screen only talks to this interface, so it works the same with the real
 * {@link FirestoreTicketRepository} and the offline {@link DemoTicketRepository}.
 * All callbacks are delivered on the main thread.
 */
public interface TicketRepository {

    interface QueueListener {
        void onTicketsChanged(@NonNull List<Ticket> activeTickets);

        void onError(@NonNull Exception error);
    }

    interface CountListener {
        void onCountChanged(int count);
    }

    interface Callback {
        void onSuccess();

        void onFailure(@NonNull Exception error);
    }

    /** Handle returned by listen methods; call {@link #cancel()} to stop receiving updates. */
    interface Subscription {
        void cancel();
    }

    /** FR4.1 + real-time sync: every open ticket (status != RESOLVED), updated live. */
    Subscription listenToActiveTickets(@NonNull QueueListener listener);

    /** Number of tickets resolved since midnight, updated live. */
    Subscription listenToResolvedTodayCount(@NonNull CountListener listener);

    /**
     * FR4.2: moves a ticket one step forward (REPORTED -> DISPATCHED, or DISPATCHED -> IN_REPAIR).
     * Fails if the ticket is no longer in {@code expectedStatus}, e.g. another staff member got there first.
     */
    void advanceStatus(@NonNull String ticketId, @NonNull TicketStatus expectedStatus,
                       @NonNull String staffUid, @NonNull String staffName, @NonNull Callback callback);

    /**
     * FR4.2: uploads the proof-of-repair photo and moves the ticket IN_REPAIR -> PENDING_VERIFICATION.
     */
    void completeWithProof(@NonNull String ticketId, @NonNull byte[] jpegBytes,
                           @NonNull String staffUid, @NonNull String staffName, @NonNull Callback callback);

    /** Testing helper: inserts {@link SampleTickets} reported by {@code reporterUid}. */
    void addSampleTickets(@NonNull String reporterUid, @NonNull Callback callback);
}
