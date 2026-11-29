package my.edu.um.jiesync.model;

public class UserSubmission {
    private String id;
    private String title;
    private String location;
    private String timestamp;
    private int xpEarned;
    private String status; // "VERIFIED_FIXED", "IN_PROGRESS", "REPORTED"

    public UserSubmission(String id, String title, String location, String timestamp, int xpEarned, String status) {
        this.id = id;
        this.title = title;
        this.location = location;
        this.timestamp = timestamp;
        this.xpEarned = xpEarned;
        this.status = status;
    }

    public String getId() { return id; }
    public String getTitle() { return title; }
    public String getLocation() { return location; }
    public String getTimestamp() { return timestamp; }
    public int getXpEarned() { return xpEarned; }
    public String getStatus() { return status; }
}
