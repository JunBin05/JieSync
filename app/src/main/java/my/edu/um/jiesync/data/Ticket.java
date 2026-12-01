package my.edu.um.jiesync.data;

import java.util.Date;
import java.util.Locale;
import java.util.Objects;

/**
 * One maintenance ticket (a restroom incident report), stored in Firestore at tickets/{ticketId}.
 *
 * The FIELD_* constants are the shared database contract between:
 *   Module 2 (ReportIncidentScreen writes new tickets),
 *   Module 3 (AiTriageService fills severity / severityScore / urgentDispatch),
 *   Module 4 (OperationsQueueScreen dispatches and repairs),
 *   Module 5 (VerifyFixScreen resolves, heatmap / water-saved stats read the timestamps).
 *
 * Plain Java with no Android or Firebase imports, so it can be unit-tested on the JVM.
 */
public class Ticket {

    // ---- Firestore contract ---------------------------------------------------------------
    public static final String COLLECTION = "tickets";

    public static final String FIELD_REPORTER_UID = "reporterUid";
    public static final String FIELD_ZONE = "zone";                 // KK or faculty, e.g. "KK12", "FSKTM"
    public static final String FIELD_BLOCK = "block";               // e.g. "B"
    public static final String FIELD_FLOOR = "floor";               // e.g. "G", "1", "2"
    public static final String FIELD_STALL_ID = "stallId";          // e.g. "2"
    public static final String FIELD_ISSUE_TYPE = "issueType";      // e.g. "CLOGGED_SINK" or "Clogged Sink"
    public static final String FIELD_DESCRIPTION = "description";   // optional student comment
    public static final String FIELD_PHOTO_URL = "photoUrl";        // reporter's photo (Cloud Storage URL)
    public static final String FIELD_SEVERITY = "severity";         // CRITICAL | HIGH | MEDIUM | LOW  (FR3.2)
    public static final String FIELD_SEVERITY_SCORE = "severityScore"; // 1-5                      (FR3.2)
    public static final String FIELD_URGENT_DISPATCH = "urgentDispatch"; // active water leak     (FR3.3)
    public static final String FIELD_STATUS = "status";             // TicketStatus name
    public static final String FIELD_ASSIGNED_STAFF_UID = "assignedStaffUid";
    public static final String FIELD_ASSIGNED_STAFF_NAME = "assignedStaffName";
    public static final String FIELD_PROOF_PHOTO_URL = "proofPhotoUrl"; // contractor's proof of repair
    public static final String FIELD_CREATED_AT = "createdAt";
    public static final String FIELD_DISPATCHED_AT = "dispatchedAt";
    public static final String FIELD_REPAIR_STARTED_AT = "repairStartedAt";
    public static final String FIELD_COMPLETED_AT = "completedAt";  // proof uploaded -> PENDING_VERIFICATION
    public static final String FIELD_RESOLVED_AT = "resolvedAt";    // set by VerifyFixScreen
    public static final String FIELD_UPDATED_AT = "updatedAt";
    public static final String FIELD_STATUS_HISTORY = "statusHistory"; // [{status, changedBy, changedAt}]

    // ---- Data ----------------------------------------------------------------------------
    private final String id;
    private String reporterUid;
    private String zone;
    private String block;
    private String floor;
    private String stallId;
    private String issueType;
    private String description;
    private String photoUrl;
    private Severity severity = Severity.MEDIUM;
    private int severityScore;
    private boolean urgentDispatch;
    private TicketStatus status = TicketStatus.REPORTED;
    private String assignedStaffUid;
    private String assignedStaffName;
    private String proofPhotoUrl;
    private Date createdAt;
    private Date dispatchedAt;
    private Date repairStartedAt;
    private Date completedAt;
    private Date resolvedAt;

    public Ticket(String id) {
        this.id = Objects.requireNonNull(id, "id");
    }

    /** Field-by-field copy, used when a change must produce a new object (e.g. for list diffing). */
    public Ticket copy() {
        return new Ticket(id)
                .setReporterUid(reporterUid)
                .setZone(zone)
                .setBlock(block)
                .setFloor(floor)
                .setStallId(stallId)
                .setIssueType(issueType)
                .setDescription(description)
                .setPhotoUrl(photoUrl)
                .setSeverity(severity)
                .setSeverityScore(severityScore)
                .setUrgentDispatch(urgentDispatch)
                .setStatus(status)
                .setAssignedStaffUid(assignedStaffUid)
                .setAssignedStaffName(assignedStaffName)
                .setProofPhotoUrl(proofPhotoUrl)
                .setCreatedAt(createdAt)
                .setDispatchedAt(dispatchedAt)
                .setRepairStartedAt(repairStartedAt)
                .setCompletedAt(completedAt)
                .setResolvedAt(resolvedAt);
    }

    // ---- Display helpers -----------------------------------------------------------------

    /** Short human-friendly code, e.g. "JS-8F3K2A". */
    public String getDisplayCode() {
        String shortId = id.length() > 6 ? id.substring(0, 6) : id;
        return "JS-" + shortId.toUpperCase(Locale.ROOT);
    }

    /** e.g. "KK10 • Block B (Ground Floor)". */
    public String getLocationTitle() {
        StringBuilder sb = new StringBuilder(formatShortLocation(zone, block).replace(" Block", " • Block"));
        String floorLabel = formatFloor(floor);
        if (!floorLabel.isEmpty()) {
            sb.append(sb.length() > 0 ? " (" + floorLabel + ")" : floorLabel);
        }
        return sb.length() > 0 ? sb.toString() : "Unknown location";
    }

    /** e.g. "Stall 2 • Toilet Bowl Overflow". */
    public String getStallAndIssue() {
        String issue = getIssueLabel();
        return isBlank(stallId) ? issue : "Stall " + stallId.trim() + " • " + issue;
    }

    /** e.g. "KK10 • Block B (Ground Floor) • Stall 2". */
    public String getFullLocation() {
        String title = getLocationTitle();
        return isBlank(stallId) ? title : title + " • Stall " + stallId.trim();
    }

    /** "CLOGGED_SINK" -> "Clogged Sink"; free text is kept as typed. */
    public String getIssueLabel() {
        if (isBlank(issueType)) {
            return "Unclassified issue";
        }
        String trimmed = issueType.trim();
        if (!trimmed.equals(trimmed.toUpperCase(Locale.ROOT))) {
            return trimmed; // already human-readable
        }
        StringBuilder sb = new StringBuilder();
        for (String word : trimmed.toLowerCase(Locale.ROOT).split("[_\\s]+")) {
            if (word.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return sb.toString();
    }

    /** e.g. ("KK10", "B") -> "KK10 Block B"; used in notifications too. */
    public static String formatShortLocation(String zone, String block) {
        StringBuilder sb = new StringBuilder();
        if (!isBlank(zone)) {
            sb.append(zone.trim());
        }
        if (!isBlank(block)) {
            String b = block.trim();
            if (sb.length() > 0) sb.append(' ');
            sb.append(b.toLowerCase(Locale.ROOT).startsWith("block") ? b : "Block " + b);
        }
        return sb.toString();
    }

    /** "G" -> "Ground Floor", "1" -> "1st Floor", "Level 3" stays as is. */
    public static String formatFloor(String floor) {
        if (isBlank(floor)) {
            return "";
        }
        String f = floor.trim();
        String upper = f.toUpperCase(Locale.ROOT);
        if (upper.equals("G") || upper.equals("GF") || upper.equals("0") || upper.startsWith("GROUND")) {
            return "Ground Floor";
        }
        if (f.matches("\\d+")) {
            int n = Integer.parseInt(f);
            String suffix;
            if (n % 100 >= 11 && n % 100 <= 13) suffix = "th";
            else if (n % 10 == 1) suffix = "st";
            else if (n % 10 == 2) suffix = "nd";
            else if (n % 10 == 3) suffix = "rd";
            else suffix = "th";
            return n + suffix + " Floor";
        }
        return f;
    }

    static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    // ---- Getters / fluent setters ---------------------------------------------------------

    public String getId() { return id; }

    public String getReporterUid() { return reporterUid; }
    public Ticket setReporterUid(String reporterUid) { this.reporterUid = reporterUid; return this; }

    public String getZone() { return zone; }
    public Ticket setZone(String zone) { this.zone = zone; return this; }

    public String getBlock() { return block; }
    public Ticket setBlock(String block) { this.block = block; return this; }

    public String getFloor() { return floor; }
    public Ticket setFloor(String floor) { this.floor = floor; return this; }

    public String getStallId() { return stallId; }
    public Ticket setStallId(String stallId) { this.stallId = stallId; return this; }

    public String getIssueType() { return issueType; }
    public Ticket setIssueType(String issueType) { this.issueType = issueType; return this; }

    public String getDescription() { return description; }
    public Ticket setDescription(String description) { this.description = description; return this; }

    public String getPhotoUrl() { return photoUrl; }
    public Ticket setPhotoUrl(String photoUrl) { this.photoUrl = photoUrl; return this; }

    public Severity getSeverity() { return severity; }
    public Ticket setSeverity(Severity severity) { this.severity = severity != null ? severity : Severity.MEDIUM; return this; }

    public int getSeverityScore() { return severityScore; }
    public Ticket setSeverityScore(int severityScore) { this.severityScore = severityScore; return this; }

    public boolean isUrgentDispatch() { return urgentDispatch; }
    public Ticket setUrgentDispatch(boolean urgentDispatch) { this.urgentDispatch = urgentDispatch; return this; }

    public TicketStatus getStatus() { return status; }
    public Ticket setStatus(TicketStatus status) { this.status = status != null ? status : TicketStatus.REPORTED; return this; }

    public String getAssignedStaffUid() { return assignedStaffUid; }
    public Ticket setAssignedStaffUid(String assignedStaffUid) { this.assignedStaffUid = assignedStaffUid; return this; }

    public String getAssignedStaffName() { return assignedStaffName; }
    public Ticket setAssignedStaffName(String assignedStaffName) { this.assignedStaffName = assignedStaffName; return this; }

    public String getProofPhotoUrl() { return proofPhotoUrl; }
    public Ticket setProofPhotoUrl(String proofPhotoUrl) { this.proofPhotoUrl = proofPhotoUrl; return this; }

    public Date getCreatedAt() { return createdAt; }
    public Ticket setCreatedAt(Date createdAt) { this.createdAt = createdAt; return this; }

    public Date getDispatchedAt() { return dispatchedAt; }
    public Ticket setDispatchedAt(Date dispatchedAt) { this.dispatchedAt = dispatchedAt; return this; }

    public Date getRepairStartedAt() { return repairStartedAt; }
    public Ticket setRepairStartedAt(Date repairStartedAt) { this.repairStartedAt = repairStartedAt; return this; }

    public Date getCompletedAt() { return completedAt; }
    public Ticket setCompletedAt(Date completedAt) { this.completedAt = completedAt; return this; }

    public Date getResolvedAt() { return resolvedAt; }
    public Ticket setResolvedAt(Date resolvedAt) { this.resolvedAt = resolvedAt; return this; }

    // ---- Equality (used by the list adapter to detect changed rows) -------------------------

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Ticket)) return false;
        Ticket t = (Ticket) o;
        return severityScore == t.severityScore
                && urgentDispatch == t.urgentDispatch
                && id.equals(t.id)
                && Objects.equals(reporterUid, t.reporterUid)
                && Objects.equals(zone, t.zone)
                && Objects.equals(block, t.block)
                && Objects.equals(floor, t.floor)
                && Objects.equals(stallId, t.stallId)
                && Objects.equals(issueType, t.issueType)
                && Objects.equals(description, t.description)
                && Objects.equals(photoUrl, t.photoUrl)
                && severity == t.severity
                && status == t.status
                && Objects.equals(assignedStaffUid, t.assignedStaffUid)
                && Objects.equals(assignedStaffName, t.assignedStaffName)
                && Objects.equals(proofPhotoUrl, t.proofPhotoUrl)
                && Objects.equals(createdAt, t.createdAt)
                && Objects.equals(dispatchedAt, t.dispatchedAt)
                && Objects.equals(repairStartedAt, t.repairStartedAt)
                && Objects.equals(completedAt, t.completedAt)
                && Objects.equals(resolvedAt, t.resolvedAt);
    }

    @Override
    public int hashCode() {
        return Objects.hash(id, status, severity, severityScore, urgentDispatch, assignedStaffUid, proofPhotoUrl);
    }
}
