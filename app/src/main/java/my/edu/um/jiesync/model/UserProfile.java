package my.edu.um.jiesync.model;

import java.util.Locale;

public class UserProfile {
    private String uid;
    private String name;
    private String email;
    private String role;
    private String college;
    private String faculty;
    private String defaultZone;
    private int totalXp;
    private double waterSavedLiters;
    private int reportsCount;
    private int verificationsCount;
    private String rankTitle;

    public UserProfile(String name, String email, String college, String faculty, int totalXp, String rankTitle) {
        this("", name, email, "STUDENT", college, faculty, college, totalXp, 0.0, 0, 0);
        if (rankTitle != null && !rankTitle.isEmpty()) {
            this.rankTitle = rankTitle;
        }
    }

    public UserProfile(String uid, String name, String email, String role,
                       String college, String faculty, String defaultZone,
                       int totalXp, double waterSavedLiters, int reportsCount, int verificationsCount) {
        this.uid = uid != null ? uid : "";
        this.name = (name != null && !name.trim().isEmpty()) ? name.trim() : "UM Resident";
        this.email = email != null ? email : "";
        this.role = (role != null && !role.isEmpty()) ? role : "STUDENT";
        this.college = college != null ? college : "";
        this.faculty = faculty != null ? faculty : "";
        this.defaultZone = defaultZone != null ? defaultZone : "";
        this.totalXp = Math.max(0, totalXp);
        this.waterSavedLiters = Math.max(0.0, waterSavedLiters);
        this.reportsCount = Math.max(0, reportsCount);
        this.verificationsCount = Math.max(0, verificationsCount);
        this.rankTitle = computeTierName(this.totalXp);
    }

    public String getUid() { return uid; }
    public String getName() { return name; }
    public String getEmail() { return email; }
    public String getRole() { return role; }
    public String getCollege() { return college; }
    public String getFaculty() { return faculty; }
    public String getDefaultZone() { return defaultZone; }
    public int getTotalXp() { return totalXp; }
    public void setTotalXp(int totalXp) {
        this.totalXp = Math.max(0, totalXp);
        this.rankTitle = computeTierName(this.totalXp);
    }
    public double getWaterSavedLiters() { return waterSavedLiters; }
    public int getReportsCount() { return reportsCount; }
    public int getVerificationsCount() { return verificationsCount; }
    public String getRankTitle() { return rankTitle; }

    public boolean isOffCampus() {
        return "OFF_CAMPUS".equalsIgnoreCase(college);
    }

    public String getInitials() {
        String trimmed = name.trim();
        if (trimmed.isEmpty()) return "UM";
        String[] parts = trimmed.split("\\s+");
        if (parts.length == 1) {
            return parts[0].substring(0, Math.min(2, parts[0].length())).toUpperCase(Locale.ROOT);
        }
        String first = parts[0].substring(0, 1);
        String last = parts[parts.length - 1].substring(0, 1);
        return (first + last).toUpperCase(Locale.ROOT);
    }

    public String getRoleDisplayLabel() {
        if ("STAFF".equalsIgnoreCase(role)) return "Maintenance Staff";
        if ("ADMIN".equalsIgnoreCase(role)) return "Admin";
        return "UM Resident";
    }

    public String getCollegeDisplayLabel() {
        if (college == null || college.isEmpty()) return "";
        if (isOffCampus()) return "Off-Campus";
        return college;
    }

    public String getFormattedMeta() {
        StringBuilder sb = new StringBuilder(getRoleDisplayLabel());
        String col = getCollegeDisplayLabel();
        if (!col.isEmpty()) {
            sb.append(" • ").append(col);
        }
        if (faculty != null && !faculty.isEmpty() && !faculty.equalsIgnoreCase(col)) {
            sb.append(" • ").append(faculty);
        }
        return sb.toString();
    }

    public static String computeTierName(int xp) {
        if (xp >= 1000) return "Campus Legend";
        if (xp >= 500) return "Eco Champion";
        if (xp >= 100) return "Water Guardian";
        return "Water Scout";
    }

    public int getNextTierTargetXp() {
        if (totalXp >= 1000) return 2000;
        if (totalXp >= 500) return 1000;
        if (totalXp >= 100) return 500;
        return 100;
    }

    public String getNextTierName() {
        if (totalXp >= 1000) return "Max Tier";
        if (totalXp >= 500) return "Campus Legend";
        if (totalXp >= 100) return "Eco Champion";
        return "Water Guardian";
    }

    public String getXpToNextLabel() {
        if (totalXp >= 1000) {
            return "Top SDG 6 tier unlocked";
        }
        int remaining = Math.max(0, getNextTierTargetXp() - totalXp);
        return remaining + " XP to " + getNextTierName();
    }
}
