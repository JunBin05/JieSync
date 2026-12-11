package my.edu.um.jiesync.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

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
     * FR4.2: moves a ticket one step forward with explicit admin override flag for ownership checks.
     */
    void advanceStatus(@NonNull String ticketId, @NonNull TicketStatus expectedStatus,
                       @NonNull String staffUid, @NonNull String staffName, boolean isAdmin,
                       @NonNull Callback callback);

    /**
     * FR4.2: uploads the proof-of-repair photo and moves the ticket IN_REPAIR -> PENDING_VERIFICATION.
     */
    void completeWithProof(@NonNull String ticketId, @NonNull byte[] jpegBytes,
                           @NonNull String staffUid, @NonNull String staffName, @NonNull Callback callback);

    /**
     * FR4.2: uploads proof-of-repair photo with optional contractor note and ownership enforcement.
     */
    void completeWithProof(@NonNull String ticketId, @NonNull byte[] jpegBytes,
                           @NonNull String staffUid, @NonNull String staffName,
                           @Nullable String contractorNote, boolean isAdmin, @NonNull Callback callback);

    /**
     * Releases a DISPATCHED ticket back to REPORTED and clears assigned staff.
     */
    void releaseTicket(@NonNull String ticketId, @NonNull String staffUid, boolean isAdmin,
                       @NonNull Callback callback);

    /**
     * Admin only: hands a ticket to a Maintenance Staff member. A REPORTED ticket becomes DISPATCHED
     * to that staff member; a DISPATCHED or IN_REPAIR ticket keeps its status and changes hands.
     * Fails if the ticket is no longer in {@code expectedStatus}.
     */
    void assignToStaff(@NonNull String ticketId, @NonNull TicketStatus expectedStatus,
                       @NonNull String adminUid, @NonNull String assigneeUid,
                       @NonNull String assigneeName, @NonNull Callback callback);

    /**
     * Dismisses an invalid/duplicate/false-alarm ticket directly to RESOLVED (DISMISSED_INVALID).
     */
    void dismissInvalidTicket(@NonNull String ticketId, @NonNull String staffUid,
                              @NonNull String staffName, @NonNull String reason,
                              @NonNull Callback callback);

    /**
     * Testing helper: inserts sample tickets reported by {@code reporterUid}. {@code photos} are JPEG
     * bytes for {@link SampleTickets#FIRESTORE_SAMPLE_PHOTOS}, in order (may be shorter or empty).
     */
    void addSampleTickets(@NonNull String reporterUid, @NonNull java.util.List<byte[]> photos,
                          @NonNull Callback callback);
}
