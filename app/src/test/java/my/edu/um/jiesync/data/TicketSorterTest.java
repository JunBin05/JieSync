package my.edu.um.jiesync.data;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** FR4.1: tickets sorted by urgency, location and status. */
public class TicketSorterTest {

    private static Ticket ticket(String id, Severity severity, boolean urgent, TicketStatus status, long createdMinutesAgo) {
        return new Ticket(id)
                .setSeverity(severity)
                .setSeverityScore(severity == Severity.CRITICAL ? 5 : severity == Severity.HIGH ? 4 : 2)
                .setUrgentDispatch(urgent)
                .setStatus(status)
                .setCreatedAt(new Date(System.currentTimeMillis() - createdMinutesAgo * 60_000L));
    }

    private static List<String> idsSortedBy(TicketSorter.SortMode mode, Ticket... tickets) {
        List<Ticket> list = new ArrayList<>(Arrays.asList(tickets));
        Collections.reverse(list); // make sure the input order isn't already correct
        Collections.sort(list, TicketSorter.comparator(mode));
        List<String> ids = new ArrayList<>();
        for (Ticket t : list) ids.add(t.getId());
        return ids;
    }

    @Test
    public void urgency_putsActiveLeaksAndCriticalFirst_andAwaitingVerificationLast() {
        List<String> ids = idsSortedBy(TicketSorter.SortMode.URGENCY,
                ticket("low-old", Severity.LOW, false, TicketStatus.REPORTED, 300),
                ticket("pending-critical", Severity.CRITICAL, true, TicketStatus.PENDING_VERIFICATION, 10),
                ticket("critical-leak", Severity.CRITICAL, true, TicketStatus.REPORTED, 5),
                ticket("high-not-leaking", Severity.HIGH, false, TicketStatus.DISPATCHED, 60),
                ticket("high-leak", Severity.HIGH, true, TicketStatus.REPORTED, 20));

        assertEquals(Arrays.asList("critical-leak", "high-leak", "high-not-leaking", "low-old", "pending-critical"), ids);
    }

    @Test
    public void urgency_breaksTiesByOldestReportFirst() {
        List<String> ids = idsSortedBy(TicketSorter.SortMode.URGENCY,
                ticket("newer", Severity.HIGH, true, TicketStatus.REPORTED, 5),
                ticket("older", Severity.HIGH, true, TicketStatus.REPORTED, 50));

        assertEquals(Arrays.asList("older", "newer"), ids);
    }

    @Test
    public void urgency_breaksTiesByHigherUpvotesThenOldestReport() {
        Ticket lowUpvotesOlder = ticket("older-0", Severity.HIGH, false, TicketStatus.REPORTED, 50).setUpvoteCount(0);
        Ticket highUpvotesNewer = ticket("newer-2", Severity.HIGH, false, TicketStatus.REPORTED, 5).setUpvoteCount(2);
        List<String> ids = idsSortedBy(TicketSorter.SortMode.URGENCY, lowUpvotesOlder, highUpvotesNewer);

        assertEquals(Arrays.asList("newer-2", "older-0"), ids);
    }

    @Test
    public void location_usesNaturalOrderAndGroundFloorFirst() {
        Ticket kk10 = ticket("kk10", Severity.LOW, false, TicketStatus.REPORTED, 1).setZone("KK10").setBlock("A").setFloor("1");
        Ticket kk2Floor1 = ticket("kk2-1", Severity.LOW, false, TicketStatus.REPORTED, 1).setZone("KK2").setBlock("A").setFloor("1");
        Ticket kk2Ground = ticket("kk2-g", Severity.LOW, false, TicketStatus.REPORTED, 1).setZone("KK2").setBlock("A").setFloor("G");
        Ticket noZone = ticket("none", Severity.CRITICAL, true, TicketStatus.REPORTED, 1);

        List<String> ids = idsSortedBy(TicketSorter.SortMode.LOCATION, kk10, kk2Floor1, kk2Ground, noZone);

        assertEquals(Arrays.asList("kk2-g", "kk2-1", "kk10", "none"), ids);
    }

    @Test
    public void status_followsLifecycleThenUrgency() {
        List<String> ids = idsSortedBy(TicketSorter.SortMode.STATUS,
                ticket("repair", Severity.LOW, false, TicketStatus.IN_REPAIR, 1),
                ticket("reported-low", Severity.LOW, false, TicketStatus.REPORTED, 1),
                ticket("reported-critical", Severity.CRITICAL, true, TicketStatus.REPORTED, 1),
                ticket("dispatched", Severity.MEDIUM, false, TicketStatus.DISPATCHED, 1));

        assertEquals(Arrays.asList("reported-critical", "reported-low", "dispatched", "repair"), ids);
    }

    @Test
    public void naturalCompare_handlesNumbersInsideText() {
        assertTrue(TicketSorter.compareNatural("KK2", "KK10") < 0);
        assertTrue(TicketSorter.compareNatural("kk12", "KK4") > 0);
        assertEquals(0, TicketSorter.compareNatural("Block 07", "block 7"));
        assertTrue(TicketSorter.compareNatural("FSKTM", null) < 0); // blanks last
    }
}
