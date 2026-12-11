package my.edu.um.jiesync.ui;

import android.text.TextUtils;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import my.edu.um.jiesync.data.Ticket;
import my.edu.um.jiesync.data.TicketStatus;

/**
 * Who may do what on an Operations ticket, shared by the queue card, the details sheet and the map sheet.
 *
 *   Admin: accepts a REPORTED ticket and dispatches it to a Maintenance Staff member, and can reassign a
 *          DISPATCHED / IN_REPAIR ticket to another staff member. Admin never repairs or uploads proof.
 *   Staff: works only on tickets dispatched to them: Start Repair, then Upload Proof.
 *          A REPORTED ticket waits for the admin to dispatch it.
 */
final class OpsAction {

    enum Kind { DISPATCH, REASSIGN, START_REPAIR, UPLOAD_PROOF, NONE }

    @NonNull final Kind kind;
    @NonNull final String label;

    private OpsAction(@NonNull Kind kind, @NonNull String label) {
        this.kind = kind;
        this.label = label;
    }

    boolean isEnabled() {
        return kind != Kind.NONE;
    }

    /** Null when the ticket has no Operations action at all (Pending Verification, Resolved). */
    @Nullable
    static OpsAction forTicket(@NonNull Ticket t, @Nullable String currentUid, boolean isAdmin) {
        TicketStatus status = t.getStatus();
        if (!status.canStaffAdvance()) return null;

        if (isAdmin) {
            return status == TicketStatus.REPORTED
                    ? new OpsAction(Kind.DISPATCH, "Dispatch to Staff")
                    : new OpsAction(Kind.REASSIGN, "Reassign Staff");
        }

        if (status == TicketStatus.REPORTED) {
            return new OpsAction(Kind.NONE, "Awaiting Admin Dispatch");
        }
        String assignedUid = t.getAssignedStaffUid();
        boolean mine = !TextUtils.isEmpty(assignedUid) && assignedUid.equals(currentUid);
        if (!mine) {
            return new OpsAction(Kind.NONE, "Assigned to " + shortName(t.getAssignedStaffName()));
        }
        return status == TicketStatus.DISPATCHED
                ? new OpsAction(Kind.START_REPAIR, "Start Repair")
                : new OpsAction(Kind.UPLOAD_PROOF, "Upload Proof");
    }

    @NonNull
    static String shortName(@Nullable String name) {
        if (TextUtils.isEmpty(name)) return "another staff";
        String trimmed = name.trim();
        int space = trimmed.indexOf(' ');
        return space > 0 ? trimmed.substring(0, space) : trimmed;
    }
}
