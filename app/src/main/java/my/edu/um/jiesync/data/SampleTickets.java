package my.edu.um.jiesync.data;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * Realistic sample tickets for testing the operations queue before the reporting screen
 * (Module 2) writes real ones. Used by the demo repository and the debug-only
 * "Add sample tickets" button.
 */
public final class SampleTickets {

    private SampleTickets() {
    }

    /**
     * @param reporterUid who the samples are "reported by". Passing your own uid lets you
     *                    test FR4.3 notifications on a single phone.
     */
    public static List<Ticket> create(String reporterUid) {
        long now = System.currentTimeMillis();
        List<Ticket> list = new ArrayList<>();

        list.add(newTicket(reporterUid, "KK10", "B", "G", "2", "Toilet Bowl Overflow",
                Severity.CRITICAL, 5, true, now - minutes(32))
                .setDescription("Water is flowing out onto the corridor floor."));

        list.add(newTicket(reporterUid, "KK12", "A", "2", "4", "Broken Bidet Leak",
                Severity.HIGH, 4, true, now - minutes(15))
                .setDescription("Bidet hose split, spraying non-stop."));

        list.add(newTicket(reporterUid, "KK8", "D", "1", "3", "Running Flush Valve",
                Severity.HIGH, 4, true, now - minutes(70))
                .setStatus(TicketStatus.IN_REPAIR)
                .setAssignedStaffUid("demo-staff-b")
                .setAssignedStaffName("Plumbing Team B")
                .setDispatchedAt(new Date(now - minutes(45)))
                .setRepairStartedAt(new Date(now - minutes(10))));

        list.add(newTicket(reporterUid, "KK4", "C", "3", "6", "Dry Shower Pipe",
                Severity.MEDIUM, 3, false, now - minutes(125))
                .setDescription("No water supply in the shower since morning."));

        list.add(newTicket(reporterUid, "FSKTM", "A", "1", "1", "Sink Tap Leaking",
                Severity.LOW, 2, false, now - minutes(185))
                .setStatus(TicketStatus.DISPATCHED)
                .setAssignedStaffUid("demo-staff-a")
                .setAssignedStaffName("Plumbing Team A")
                .setDispatchedAt(new Date(now - minutes(20))));

        list.add(newTicket(reporterUid, "KK1", "E", "G", "2", "Clogged Sink",
                Severity.MEDIUM, 3, false, now - minutes(300)));

        return list;
    }

    private static Ticket newTicket(String reporterUid, String zone, String block, String floor,
                                    String stallId, String issue, Severity severity, int score,
                                    boolean urgent, long createdAtMillis) {
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        return new Ticket(id)
                .setReporterUid(reporterUid)
                .setZone(zone)
                .setBlock(block)
                .setFloor(floor)
                .setStallId(stallId)
                .setIssueType(issue)
                .setSeverity(severity)
                .setSeverityScore(score)
                .setUrgentDispatch(urgent)
                .setStatus(TicketStatus.REPORTED)
                .setCreatedAt(new Date(createdAtMillis));
    }

    /**
     * Debug-asset photos for {@link #createForFirestore}, in the same order (assets/sample_faults,
     * debug builds only).
     */
    public static final String[] FIRESTORE_SAMPLE_PHOTOS = {
            "sample_faults/1_toilet_overflow.jpg",
            "sample_faults/2_bidet_leak.jpg",
            "sample_faults/3_clogged_sink.jpg",
    };

    /**
     * Three new (REPORTED) floor-level tickets for the live Firestore queue. The security rules only
     * let a signed-in user create a REPORTED ticket reported by themselves, so these are exactly that;
     * the admin then dispatches them like any real report. Photos come from {@link #FIRESTORE_SAMPLE_PHOTOS}.
     */
    public static List<Ticket> createForFirestore(String reporterUid) {
        long now = System.currentTimeMillis();
        List<Ticket> list = new ArrayList<>();
        list.add(newTicket(reporterUid, "KK10", "Block B", "Level 1", "", "Toilet Bowl Overflow",
                Severity.CRITICAL, 5, true, now - minutes(12))
                .setDescription("Toilet overflowing, water spreading onto the restroom floor."));
        list.add(newTicket(reporterUid, "KK12", "Block A", "Level 2", "", "Broken Bidet Leak",
                Severity.HIGH, 4, true, now - minutes(35))
                .setDescription("Bidet hose split and spraying non-stop."));
        list.add(newTicket(reporterUid, "FSKTM", "Block A", "Level 1", "", "Clogged Sink",
                Severity.MEDIUM, 3, false, now - minutes(80))
                .setDescription("Sink blocked, water not draining."));
        return list;
    }

    private static long minutes(int m) {
        return m * 60_000L;
    }
}
