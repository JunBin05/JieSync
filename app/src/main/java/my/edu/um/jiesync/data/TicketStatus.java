package my.edu.um.jiesync.data;

import java.util.Locale;

/**
 * Closed-loop ticket lifecycle (FR4.2):
 * REPORTED -> DISPATCHED -> IN_REPAIR -> PENDING_VERIFICATION -> RESOLVED.
 *
 * Stored in Firestore as the enum name (e.g. "IN_REPAIR") in the "status" field.
 */
public enum TicketStatus {
    REPORTED("Reported"),
    DISPATCHED("Dispatched"),
    IN_REPAIR("In Repair"),
    PENDING_VERIFICATION("Pending Verification"),
    RESOLVED("Resolved");

    private final String label;

    TicketStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }

    /** The next step in the lifecycle, or null when the ticket is already RESOLVED. */
    public TicketStatus next() {
        TicketStatus[] all = values();
        return ordinal() + 1 < all.length ? all[ordinal() + 1] : null;
    }

    /** Every status except RESOLVED is still open and shows up in the operations queue. */
    public boolean isActive() {
        return this != RESOLVED;
    }

    /**
     * Maintenance staff may only move a ticket one step forward, and never close it themselves:
     * PENDING_VERIFICATION -> RESOLVED is decided by students on the Verify Fix screen (FR5.1).
     */
    public boolean canStaffAdvance() {
        return this == REPORTED || this == DISPATCHED || this == IN_REPAIR;
    }

    /** Leaving IN_REPAIR (job done) requires a proof-of-repair photo (FR4.2). */
    public boolean requiresProofPhoto() {
        return this == IN_REPAIR;
    }

    /**
     * Parses a stored status. Tolerates labels ("In Repair"), lower case and the old
     * placeholder "IN_PROGRESS". Unknown or missing values count as REPORTED so the
     * ticket still reaches staff instead of disappearing.
     */
    public static TicketStatus fromValue(String value) {
        if (value == null) {
            return REPORTED;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT).replace(' ', '_').replace('-', '_');
        if (normalized.equals("IN_PROGRESS")) {
            return IN_REPAIR;
        }
        for (TicketStatus status : values()) {
            if (status.name().equals(normalized)) {
                return status;
            }
        }
        return REPORTED;
    }
}
