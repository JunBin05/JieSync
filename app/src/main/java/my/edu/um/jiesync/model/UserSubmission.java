package my.edu.um.jiesync.model;

public class UserSubmission {
    private String id;
    private String title;
    private String location;
    private String timestamp;
    private int xpEarned;
    private double waterSavedLiters;
    private String status; // "REPORTED", "DISPATCHED", "IN_REPAIR", "PENDING_VERIFICATION", "RESOLVED"
    private long createdAtMillis;

    public UserSubmission(String id, String title, String location, String timestamp, int xpEarned, String status) {
        this(id, title, location, timestamp, xpEarned, 0.0, status, 0L);
    }

    public UserSubmission(String id, String title, String location, String timestamp,
                          int xpEarned, double waterSavedLiters, String status, long createdAtMillis) {
        this.id = id;
        this.title = title;
        this.location = location;
        this.timestamp = timestamp;
        this.xpEarned = xpEarned;
        this.waterSavedLiters = Math.max(0.0, waterSavedLiters);
        this.status = status != null ? status : "REPORTED";
        this.createdAtMillis = createdAtMillis;
    }

    public String getId() { return id; }
    public String getTitle() { return title; }
    public String getLocation() { return location; }
    public String getTimestamp() { return timestamp; }
    public int getXpEarned() { return xpEarned; }
    public double getWaterSavedLiters() { return waterSavedLiters; }
    public String getStatus() { return status; }
    public long getCreatedAtMillis() { return createdAtMillis; }

    public String getDisplayStatus() {
        switch (status) {
            case "RESOLVED":
            case "VERIFIED_FIXED":
                return "Resolved";
            case "PENDING_VERIFICATION":
                return "Pending Verify";
            case "IN_REPAIR":
            case "IN_PROGRESS":
                return "In Repair";
            case "DISPATCHED":
                return "Dispatched";
            default:
                return "Reported";
        }
    }
}
