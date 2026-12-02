package my.edu.um.jiesync.model;

import androidx.annotation.Nullable;

import java.util.Date;
import java.util.Locale;

public class WaterSavingsCalculator {

    /**
     * Calculates total clean water saved in Liters.
     * Formula: Water Saved (Liters) = Average Leak Flow Rate (L/min) * 60 (min/hr) * Hours Saved by Rapid AI Dispatch
     *
     * @param flowRateLpm Average leak flow rate in Liters per minute (L/min)
     * @param hoursSaved  Response time saved in hours by Rapid AI Dispatch
     * @return Total volume of water saved in Liters
     */
    public static double calculateWaterSavedLiters(double flowRateLpm, double hoursSaved) {
        if (flowRateLpm < 0 || hoursSaved < 0) {
            return 0.0;
        }
        return flowRateLpm * 60.0 * hoursSaved;
    }

    /**
     * Returns the estimated leak flow rate (L/min) for a given issue type (FR5.2).
     * Dry / non-plumbing issues return 0.0 L/min.
     */
    public static double flowRateForIssue(@Nullable String issueType) {
        if (issueType == null || issueType.trim().isEmpty()) {
            return 0.0;
        }
        String norm = issueType.trim().toLowerCase(Locale.ROOT);
        if (norm.contains("dry") || norm.contains("no water") || norm.contains("no_water")) {
            return 0.0;
        }
        if (norm.contains("overflow")) {
            return 2.0;
        }
        if (norm.contains("bidet")) {
            return 1.2;
        }
        if (norm.contains("flush") || norm.contains("pipe") || norm.contains("tap") || norm.contains("leak") || norm.contains("dispenser")) {
            return 1.0;
        }
        if (norm.contains("clog") || norm.contains("sink")) {
            return 0.3;
        }
        return 0.0;
    }

    /**
     * Calculates hours saved vs. a 24-hour baseline manual repair SLA.
     * Defaults to 1.0 hour if either timestamp is missing.
     */
    public static double calculateHoursSaved(@Nullable Date createdAt, @Nullable Date completedAt) {
        if (createdAt == null || completedAt == null) {
            return 1.0;
        }
        double actualRepairHours = Math.max(0.0, (completedAt.getTime() - createdAt.getTime()) / 3_600_000.0);
        return Math.max(0.25, 24.0 - actualRepairHours);
    }

    /**
     * Fault-aware ticket water savings calculation (FR5.2).
     * Returns 0.0 if dismissed as invalid or if the issue is a dry/non-leak fault.
     */
    public static double calculateTicketWaterSaved(@Nullable String issueType,
                                                   @Nullable Date createdAt,
                                                   @Nullable Date completedAt,
                                                   @Nullable String resolutionType) {
        if ("DISMISSED_INVALID".equalsIgnoreCase(resolutionType)) {
            return 0.0;
        }
        double flowRate = flowRateForIssue(issueType);
        if (flowRate <= 0.0) {
            return 0.0;
        }
        double hoursSaved = calculateHoursSaved(createdAt, completedAt);
        return flowRate * 60.0 * hoursSaved;
    }

    /**
     * Formats water saved in Liters or Kiloliters for clean UI presentation.
     */
    public static String formatWaterSaved(double liters) {
        if (liters >= 1000.0) {
            return String.format(Locale.US, "%.1f kL", liters / 1000.0);
        } else {
            return String.format(Locale.US, "%.0f L", liters);
        }
    }
}
