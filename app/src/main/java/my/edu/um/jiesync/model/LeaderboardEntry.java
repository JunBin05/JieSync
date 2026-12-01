package my.edu.um.jiesync.model;

public class LeaderboardEntry {
    private int rank;
    private String name;
    private String collegeOrFaculty;
    private String category; // "OVERALL", "HOSTEL", or "FACULTY"
    private int xp;
    private double waterSavedLiters;
    private boolean isCurrentUser;

    public LeaderboardEntry(int rank, String name, String collegeOrFaculty, String category, int xp, boolean isCurrentUser) {
        this(rank, name, collegeOrFaculty, category, xp, 0.0, isCurrentUser);
    }

    public LeaderboardEntry(int rank, String name, String collegeOrFaculty, String category,
                            int xp, double waterSavedLiters, boolean isCurrentUser) {
        this.rank = rank;
        this.name = name;
        this.collegeOrFaculty = collegeOrFaculty;
        this.category = category;
        this.xp = xp;
        this.waterSavedLiters = Math.max(0.0, waterSavedLiters);
        this.isCurrentUser = isCurrentUser;
    }

    public int getRank() { return rank; }
    public void setRank(int rank) { this.rank = rank; }
    public String getName() { return name; }
    public String getCollegeOrFaculty() { return collegeOrFaculty; }
    public String getCategory() { return category; }
    public int getXp() { return xp; }
    public double getWaterSavedLiters() { return waterSavedLiters; }
    public boolean isCurrentUser() { return isCurrentUser; }

    public String getSubtitle() {
        return WaterSavingsCalculator.formatWaterSaved(waterSavedLiters) + " water saved";
    }
}
