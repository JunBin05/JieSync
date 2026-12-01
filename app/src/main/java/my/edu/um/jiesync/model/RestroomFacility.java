package my.edu.um.jiesync.model;

public class RestroomFacility {
    private String id;
    private String name;
    private String category; // "HOSTEL", "ACADEMIC", "WATER"
    private String locationTag; // e.g. "KK10", "FSKTM", "KK12"
    private int totalRestrooms;
    private int operationalRestrooms;
    private String status; // "OPERATIONAL", "MINOR_LEAK", "URGENT_OVERFLOW", "OUT_OF_ORDER"
    private int reportCount;
    private double avgFlowRateLpm; // L/min
    private double hoursSavedByAi;  // Hours saved by rapid AI dispatch
    private String lastInspected;
    private double latitude;
    private double longitude;

    public RestroomFacility(String id, String name, String category, String locationTag,
                            int totalRestrooms, int operationalRestrooms, String status,
                            int reportCount, double avgFlowRateLpm, double hoursSavedByAi,
                            String lastInspected) {
        this(id, name, category, locationTag, totalRestrooms, operationalRestrooms, status,
                reportCount, avgFlowRateLpm, hoursSavedByAi, lastInspected, 3.1220, 101.6538);
    }

    public RestroomFacility(String id, String name, String category, String locationTag,
                            int totalRestrooms, int operationalRestrooms, String status,
                            int reportCount, double avgFlowRateLpm, double hoursSavedByAi,
                            String lastInspected, double latitude, double longitude) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.locationTag = locationTag;
        this.totalRestrooms = totalRestrooms;
        this.operationalRestrooms = operationalRestrooms;
        this.status = status;
        this.reportCount = reportCount;
        this.avgFlowRateLpm = avgFlowRateLpm;
        this.hoursSavedByAi = hoursSavedByAi;
        this.lastInspected = lastInspected;
        this.latitude = latitude;
        this.longitude = longitude;
    }

    public double getLatitude() { return latitude; }
    public double getLongitude() { return longitude; }

    public String getId() { return id; }
    public String getName() { return name; }
    public String getCategory() { return category; }
    public String getLocationTag() { return locationTag; }
    public int getTotalRestrooms() { return totalRestrooms; }
    public int getOperationalRestrooms() { return operationalRestrooms; }
    public String getStatus() { return status; }
    public int getReportCount() { return reportCount; }
    public double getAvgFlowRateLpm() { return avgFlowRateLpm; }
    public double getHoursSavedByAi() { return hoursSavedByAi; }
    public String getLastInspected() { return lastInspected; }

    public double calculateWaterSavedLiters() {
        return WaterSavingsCalculator.calculateWaterSavedLiters(avgFlowRateLpm, hoursSavedByAi);
    }

    public int getHealthPercentage() {
        if (totalRestrooms <= 0) return 0;
        return (int) Math.round(((double) operationalRestrooms / totalRestrooms) * 100.0);
    }
}
