package my.edu.um.jiesync.model;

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
