package my.edu.um.jiesync.model;

public class LeaderboardEntry {
    private int rank;
    private String name;
    private String collegeOrFaculty;
    private String category; // "HOSTEL" or "FACULTY"
    private int xp;
    private boolean isCurrentUser;

    public LeaderboardEntry(int rank, String name, String collegeOrFaculty, String category, int xp, boolean isCurrentUser) {
        this.rank = rank;
        this.name = name;
        this.collegeOrFaculty = collegeOrFaculty;
        this.category = category;
        this.xp = xp;
        this.isCurrentUser = isCurrentUser;
    }

    public int getRank() { return rank; }
    public void setRank(int rank) { this.rank = rank; }
    public String getName() { return name; }
    public String getCollegeOrFaculty() { return collegeOrFaculty; }
    public String getCategory() { return category; }
    public int getXp() { return xp; }
    public boolean isCurrentUser() { return isCurrentUser; }
}
