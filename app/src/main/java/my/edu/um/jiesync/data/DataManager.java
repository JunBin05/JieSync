package my.edu.um.jiesync.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import my.edu.um.jiesync.model.LeaderboardEntry;
import my.edu.um.jiesync.model.RestroomFacility;
import my.edu.um.jiesync.model.UserProfile;
import my.edu.um.jiesync.model.UserSubmission;
import my.edu.um.jiesync.model.WaterSavingsCalculator;

public class DataManager {

    private static DataManager instance;

    public interface OnDataChangeListener {
        void onDataChanged();
    }

    private final List<OnDataChangeListener> listeners = new ArrayList<>();

    private UserProfile currentUser;
    private final List<RestroomFacility> facilities = new ArrayList<>();
    private final List<LeaderboardEntry> leaderboardEntries = new ArrayList<>();
    private final List<UserSubmission> userSubmissions = new ArrayList<>();

    private DataManager() {
        seedInitialData();
    }

    public static synchronized DataManager getInstance() {
        if (instance == null) {
            instance = new DataManager();
        }
        return instance;
    }

    public void addListener(OnDataChangeListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(OnDataChangeListener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        for (OnDataChangeListener listener : listeners) {
            if (listener != null) {
                listener.onDataChanged();
            }
        }
    }

    private void seedInitialData() {
        // User Profile
        currentUser = new UserProfile(
                "Lee Wuey Yong",
                "wueyyong@siswa.um.edu.my",
                "KK10",
                "FSKTM",
                420,
                "King of Toilets"
        );

        // Facilities across UM (KK & Faculties)
        facilities.add(new RestroomFacility("F-101", "KK10 Block B Restrooms", "HOSTEL", "KK10", 12, 12, "OPERATIONAL", 0, 0.0, 18.0, "15m ago"));
        facilities.add(new RestroomFacility("F-102", "KK12 Block A Restrooms", "HOSTEL", "KK12", 10, 8, "MINOR_LEAK", 2, 4.5, 12.0, "40m ago"));
        facilities.add(new RestroomFacility("F-103", "FSKTM Block A Restrooms", "ACADEMIC", "FSKTM", 15, 14, "OPERATIONAL", 1, 1.2, 24.5, "5m ago"));
        facilities.add(new RestroomFacility("F-104", "Faculty of Engineering BIdg E", "ACADEMIC", "ENG", 20, 15, "URGENT_OVERFLOW", 5, 12.5, 8.0, "1h ago"));
        facilities.add(new RestroomFacility("F-105", "KK1 Block C Restrooms", "HOSTEL", "KK1", 8, 7, "MINOR_LEAK", 1, 3.0, 10.0, "2h ago"));
        facilities.add(new RestroomFacility("F-106", "Dewan Tunku Canselor (DTC)", "ACADEMIC", "DTC", 14, 14, "OPERATIONAL", 0, 0.0, 30.0, "10m ago"));
        facilities.add(new RestroomFacility("F-107", "Water Dispenser Station KK10", "WATER", "KK10", 4, 4, "OPERATIONAL", 0, 0.0, 15.0, "30m ago"));
        facilities.add(new RestroomFacility("F-108", "Faculty of Science Restrooms", "ACADEMIC", "SCIENCE", 18, 16, "MINOR_LEAK", 3, 5.0, 14.0, "1h ago"));

        // Leaderboard Entries
        leaderboardEntries.add(new LeaderboardEntry(1, "Alex", "KK12", "HOSTEL", 520, false));
        leaderboardEntries.add(new LeaderboardEntry(2, "Lee Wuey Yong (You)", "KK10", "HOSTEL", 420, true));
        leaderboardEntries.add(new LeaderboardEntry(3, "Sarah", "KK10", "HOSTEL", 390, false));
        leaderboardEntries.add(new LeaderboardEntry(4, "Faculty of Engineering", "Engineering", "FACULTY", 980, false));
        leaderboardEntries.add(new LeaderboardEntry(5, "FSKTM", "FSKTM", "FACULTY", 840, false));
        leaderboardEntries.add(new LeaderboardEntry(6, "Faculty of Science", "Science", "FACULTY", 760, false));
        leaderboardEntries.add(new LeaderboardEntry(7, "Tan Ah Kow", "KK1", "HOSTEL", 340, false));
        leaderboardEntries.add(new LeaderboardEntry(8, "Nurul Aini", "KK5", "HOSTEL", 310, false));

        // User Submissions History
        userSubmissions.add(new UserSubmission("SUB-101", "Minor Leak Verified Fixed", "KK10 Block B - Level 2", "2 hours ago", 5, "VERIFIED_FIXED"));
        userSubmissions.add(new UserSubmission("SUB-102", "Urgent Tap Overflow Reported", "Faculty of Engineering Bldg E", "Yesterday", 10, "IN_PROGRESS"));
        userSubmissions.add(new UserSubmission("SUB-103", "Restroom Cleanliness Report", "FSKTM Block A", "3 days ago", 10, "VERIFIED_FIXED"));
        userSubmissions.add(new UserSubmission("SUB-104", "Water Dispenser Filter Checked", "KK10 Dining Hall", "5 days ago", 15, "VERIFIED_FIXED"));
    }

    public UserProfile getCurrentUser() {
        return currentUser;
    }

    public List<RestroomFacility> getAllFacilities() {
        return new ArrayList<>(facilities);
    }

    public List<RestroomFacility> getFilteredFacilities(String categoryFilter, String searchQuery) {
        List<RestroomFacility> result = new ArrayList<>();
        String query = searchQuery != null ? searchQuery.trim().toLowerCase() : "";

        for (RestroomFacility f : facilities) {
            boolean matchesCategory = true;
            if (categoryFilter != null && !categoryFilter.equalsIgnoreCase("ALL")) {
                matchesCategory = f.getCategory().equalsIgnoreCase(categoryFilter);
            }

            boolean matchesQuery = query.isEmpty() ||
                    f.getName().toLowerCase().contains(query) ||
                    f.getLocationTag().toLowerCase().contains(query) ||
                    f.getStatus().toLowerCase().contains(query);

            if (matchesCategory && matchesQuery) {
                result.add(f);
            }
        }
        return result;
    }

    public int getOverallCampusHealthPercentage() {
        int total = 0;
        int operational = 0;
        for (RestroomFacility f : facilities) {
            total += f.getTotalRestrooms();
            operational += f.getOperationalRestrooms();
        }
        if (total == 0) return 100;
        return (int) Math.round(((double) operational / total) * 100.0);
    }

    public int getTotalOperationalRestrooms() {
        int count = 0;
        for (RestroomFacility f : facilities) {
            count += f.getOperationalRestrooms();
        }
        return count;
    }

    public int getTotalRestroomsCount() {
        int count = 0;
        for (RestroomFacility f : facilities) {
            count += f.getTotalRestrooms();
        }
        return count;
    }

    /**
     * Clean Water Saved Calculator:
     * Water Saved (Liters) = Average Leak Flow Rate (L/min) * 60 (min/hr) * Hours Saved by Rapid AI Dispatch
     */
    public double getTotalWaterSavedLiters() {
        double totalSavedLiters = 0.0;
        for (RestroomFacility f : facilities) {
            totalSavedLiters += f.calculateWaterSavedLiters();
        }
        return totalSavedLiters;
    }

    public double getAverageLeakFlowRateLpm() {
        double totalFlow = 0.0;
        int count = 0;
        for (RestroomFacility f : facilities) {
            if (f.getAvgFlowRateLpm() > 0) {
                totalFlow += f.getAvgFlowRateLpm();
                count++;
            }
        }
        return count == 0 ? 3.5 : (totalFlow / count);
    }

    public double getTotalHoursSavedByAi() {
        double totalHours = 0.0;
        for (RestroomFacility f : facilities) {
            totalHours += f.getHoursSavedByAi();
        }
        return totalHours;
    }

    public List<LeaderboardEntry> getLeaderboardEntries(String filterType) {
        List<LeaderboardEntry> result = new ArrayList<>();
        for (LeaderboardEntry entry : leaderboardEntries) {
            if (filterType == null || filterType.equalsIgnoreCase("OVERALL")) {
                result.add(entry);
            } else if (filterType.equalsIgnoreCase("HOSTELS") && entry.getCategory().equalsIgnoreCase("HOSTEL")) {
                result.add(entry);
            } else if (filterType.equalsIgnoreCase("FACULTIES") && entry.getCategory().equalsIgnoreCase("FACULTY")) {
                result.add(entry);
            }
        }

        // Sort by XP descending
        Collections.sort(result, (e1, e2) -> Integer.compare(e2.getXp(), e1.getXp()));

        // Assign ranks 1..N
        for (int i = 0; i < result.size(); i++) {
            result.get(i).setRank(i + 1);
        }
        return result;
    }

    public List<UserSubmission> getUserSubmissions() {
        return new ArrayList<>(userSubmissions);
    }

    public void addIncidentReport(String title, String locationTag, String category) {
        currentUser.setTotalXp(currentUser.getTotalXp() + 10);
        userSubmissions.add(0, new UserSubmission(
                "SUB-" + (100 + userSubmissions.size() + 1),
                title,
                locationTag,
                "Just now",
                10,
                "IN_PROGRESS"
        ));
        notifyListeners();
    }

    public void addVerification(String title, String locationTag) {
        currentUser.setTotalXp(currentUser.getTotalXp() + 5);
        userSubmissions.add(0, new UserSubmission(
                "SUB-" + (100 + userSubmissions.size() + 1),
                title,
                locationTag,
                "Just now",
                5,
                "VERIFIED_FIXED"
        ));
        notifyListeners();
    }
}
