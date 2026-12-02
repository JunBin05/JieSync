package my.edu.um.jiesync.data;

import java.util.Comparator;
import java.util.Locale;

/** Sort orders for the maintenance queue (FR4.1: by urgency, location and status). */
public final class TicketSorter {

    public enum SortMode {
        URGENCY("Urgent First", "Urgency (critical leaks first)", "Priority Dispatch"),
        LOCATION("Location", "Location (KK / faculty, block, floor)", "By Location"),
        STATUS("Status", "Status (lifecycle order)", "By Status");

        private final String pillLabel;
        private final String description;
        private final String sectionTitle;

        SortMode(String pillLabel, String description, String sectionTitle) {
            this.pillLabel = pillLabel;
            this.description = description;
            this.sectionTitle = sectionTitle;
        }

        public String getPillLabel() { return pillLabel; }
        public String getDescription() { return description; }
        public String getSectionTitle() { return sectionTitle; }
    }

    private TicketSorter() {
    }

    public static Comparator<Ticket> comparator(SortMode mode) {
        switch (mode) {
            case LOCATION:
                return BY_LOCATION.thenComparing(BY_URGENCY);
            case STATUS:
                return BY_STATUS.thenComparing(BY_URGENCY);
            case URGENCY:
            default:
                return BY_URGENCY;
        }
    }

    /**
     * Work staff can act on comes first (Pending Verification tickets sink to the bottom),
     * then active water leaks flagged by the AI (FR3.3), then severity tag, then 1-5 score,
     * then the oldest report.
     */
    static final Comparator<Ticket> BY_URGENCY = Comparator
            .comparing((Ticket t) -> t.getStatus() == TicketStatus.PENDING_VERIFICATION)
            .thenComparing((Ticket t) -> !t.isUrgentDispatch())
            .thenComparing(Ticket::getSeverity)
            .thenComparing(Ticket::getSeverityScore, Comparator.reverseOrder())
            .thenComparing(Ticket::getUpvoteCount, Comparator.reverseOrder())
            .thenComparing(Ticket::getCreatedAt, Comparator.nullsLast(Comparator.<java.util.Date>naturalOrder()))
            .thenComparing(Ticket::getId);

    /** Zone (KK2 before KK10), block, floor (Ground first), stall. */
    static final Comparator<Ticket> BY_LOCATION = Comparator
            .comparing(Ticket::getZone, TicketSorter::compareNatural)
            .thenComparing(Ticket::getBlock, TicketSorter::compareNatural)
            .thenComparing((Ticket t) -> floorSortKey(t.getFloor()), TicketSorter::compareNatural)
            .thenComparing(Ticket::getStallId, TicketSorter::compareNatural);

    /** Lifecycle order: Reported, Dispatched, In Repair, Pending Verification. */
    static final Comparator<Ticket> BY_STATUS = Comparator.comparing(Ticket::getStatus);

    /** Ground floor sorts before level 1. */
    static String floorSortKey(String floor) {
        if (floor == null) return null;
        String upper = floor.trim().toUpperCase(Locale.ROOT);
        if (upper.equals("G") || upper.equals("GF") || upper.startsWith("GROUND")) return "0";
        return floor;
    }

    /**
     * Case-insensitive "natural" order where digit runs compare by value,
     * so "KK2" < "KK10" and "Block 9" < "Block 12". Blank values sort last.
     */
    static int compareNatural(String a, String b) {
        boolean aBlank = a == null || a.trim().isEmpty();
        boolean bBlank = b == null || b.trim().isEmpty();
        if (aBlank || bBlank) {
            return aBlank == bBlank ? 0 : (aBlank ? 1 : -1);
        }
        String x = a.trim().toUpperCase(Locale.ROOT);
        String y = b.trim().toUpperCase(Locale.ROOT);
        int i = 0;
        int j = 0;
        while (i < x.length() && j < y.length()) {
            char cx = x.charAt(i);
            char cy = y.charAt(j);
            if (Character.isDigit(cx) && Character.isDigit(cy)) {
                int startX = i;
                int startY = j;
                while (i < x.length() && Character.isDigit(x.charAt(i))) i++;
                while (j < y.length() && Character.isDigit(y.charAt(j))) j++;
                String numX = stripLeadingZeros(x.substring(startX, i));
                String numY = stripLeadingZeros(y.substring(startY, j));
                if (numX.length() != numY.length()) {
                    return numX.length() - numY.length();
                }
                int cmp = numX.compareTo(numY);
                if (cmp != 0) {
                    return cmp;
                }
            } else {
                if (cx != cy) {
                    return cx - cy;
                }
                i++;
                j++;
            }
        }
        return (x.length() - i) - (y.length() - j);
    }

    private static String stripLeadingZeros(String digits) {
        int k = 0;
        while (k < digits.length() - 1 && digits.charAt(k) == '0') k++;
        return digits.substring(k);
    }
}
