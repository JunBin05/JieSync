package my.edu.um.jiesync.data;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** FR4.2: the closed-loop lifecycle rules. */
public class TicketStatusTest {

    @Test
    public void lifecycle_followsTheRequiredOrder() {
        assertEquals(TicketStatus.DISPATCHED, TicketStatus.REPORTED.next());
        assertEquals(TicketStatus.IN_REPAIR, TicketStatus.DISPATCHED.next());
        assertEquals(TicketStatus.PENDING_VERIFICATION, TicketStatus.IN_REPAIR.next());
        assertEquals(TicketStatus.RESOLVED, TicketStatus.PENDING_VERIFICATION.next());
        assertNull(TicketStatus.RESOLVED.next());
    }

    @Test
    public void staff_canAdvanceUpToPendingVerificationOnly() {
        assertTrue(TicketStatus.REPORTED.canStaffAdvance());
        assertTrue(TicketStatus.DISPATCHED.canStaffAdvance());
        assertTrue(TicketStatus.IN_REPAIR.canStaffAdvance());
        // Closing the ticket is the students' job (crowd verification, FR5.1)
        assertFalse(TicketStatus.PENDING_VERIFICATION.canStaffAdvance());
        assertFalse(TicketStatus.RESOLVED.canStaffAdvance());
    }

    @Test
    public void onlyFinishingARepair_needsAProofPhoto() {
        for (TicketStatus status : TicketStatus.values()) {
            assertEquals(status == TicketStatus.IN_REPAIR, status.requiresProofPhoto());
        }
    }

    @Test
    public void onlyResolved_isInactive() {
        for (TicketStatus status : TicketStatus.values()) {
            assertEquals(status != TicketStatus.RESOLVED, status.isActive());
        }
    }

    @Test
    public void fromValue_acceptsStoredNamesLabelsAndLegacyValues() {
        assertEquals(TicketStatus.IN_REPAIR, TicketStatus.fromValue("IN_REPAIR"));
        assertEquals(TicketStatus.IN_REPAIR, TicketStatus.fromValue("In Repair"));
        assertEquals(TicketStatus.PENDING_VERIFICATION, TicketStatus.fromValue("pending verification"));
        assertEquals(TicketStatus.IN_REPAIR, TicketStatus.fromValue("IN_PROGRESS"));
        assertEquals(TicketStatus.RESOLVED, TicketStatus.fromValue(" resolved "));
    }

    @Test
    public void fromValue_treatsMissingOrUnknownAsReported() {
        assertEquals(TicketStatus.REPORTED, TicketStatus.fromValue(null));
        assertEquals(TicketStatus.REPORTED, TicketStatus.fromValue("something else"));
    }

    @Test
    public void severity_resolvesFromTagThenScoreThenDefault() {
        assertEquals(Severity.HIGH, Severity.resolve("high", 5));      // tag wins over score
        assertEquals(Severity.CRITICAL, Severity.resolve(null, 5));    // fall back to score
        assertEquals(Severity.LOW, Severity.resolve("??", 2));
        assertEquals(Severity.MEDIUM, Severity.resolve(null, 0));      // nothing known: medium
        assertNull(Severity.fromScore(9));
    }
}
