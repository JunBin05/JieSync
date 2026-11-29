package my.edu.um.jiesync.model;

public class UserProfile {
    private String name;
    private String email;
    private String college;
    private String faculty;
    private int totalXp;
    private String rankTitle;

    public UserProfile(String name, String email, String college, String faculty, int totalXp, String rankTitle) {
        this.name = name;
        this.email = email;
        this.college = college;
        this.faculty = faculty;
        this.totalXp = totalXp;
        this.rankTitle = rankTitle;
    }

    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getCollege() { return college; }
    public String getFaculty() { return faculty; }
    public int getTotalXp() { return totalXp; }
    public void setTotalXp(int totalXp) { this.totalXp = totalXp; }
    public String getRankTitle() { return rankTitle; }
}
