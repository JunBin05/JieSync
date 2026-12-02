package my.edu.um.jiesync.model;

import org.junit.Test;

import java.util.Date;

import static org.junit.Assert.assertEquals;

/** Unit tests for fault-aware water savings calculations (FR5.2). */
public class WaterSavingsCalculatorTest {

    private static final double EPS = 1e-6;

    @Test
    public void flowRateForIssue_returnsExpectedRatesByFaultType() {
        assertEquals(2.0, WaterSavingsCalculator.flowRateForIssue("Toilet Overflow"), EPS);
        assertEquals(1.2, WaterSavingsCalculator.flowRateForIssue("Broken Bidet Leak"), EPS);
        assertEquals(0.3, WaterSavingsCalculator.flowRateForIssue("Clogged Sink"), EPS);
        assertEquals(1.0, WaterSavingsCalculator.flowRateForIssue("Leaking Pipe"), EPS);
        assertEquals(1.0, WaterSavingsCalculator.flowRateForIssue("Water Dispenser Leak"), EPS);
        assertEquals(0.0, WaterSavingsCalculator.flowRateForIssue("Dry Shower / No Water"), EPS);
        assertEquals(0.0, WaterSavingsCalculator.flowRateForIssue("Other"), EPS);
        assertEquals(0.0, WaterSavingsCalculator.flowRateForIssue(null), EPS);
        assertEquals(0.0, WaterSavingsCalculator.flowRateForIssue("   "), EPS);
    }

    @Test
    public void calculateHoursSaved_clampsToMinimumQuarterHourAndHandlesNulls() {
        assertEquals(1.0, WaterSavingsCalculator.calculateHoursSaved(null, new Date()), EPS);
        assertEquals(1.0, WaterSavingsCalculator.calculateHoursSaved(new Date(), null), EPS);

        long now = 1_700_000_000_000L;
        Date created = new Date(now);
        Date fastCompleted = new Date(now + 2L * 3_600_000L);
        assertEquals(22.0, WaterSavingsCalculator.calculateHoursSaved(created, fastCompleted), EPS);

        Date slowCompleted = new Date(now + 30L * 3_600_000L);
        assertEquals(0.25, WaterSavingsCalculator.calculateHoursSaved(created, slowCompleted), EPS);
    }

    @Test
    public void calculateTicketWaterSaved_returnsZeroWhenDismissedInvalidOrDry() {
        long now = 1_700_000_000_000L;
        Date created = new Date(now);
        Date completed = new Date(now + 2L * 3_600_000L);

        assertEquals(0.0, WaterSavingsCalculator.calculateTicketWaterSaved(
                "Toilet Overflow", created, completed, "DISMISSED_INVALID"), EPS);
        assertEquals(0.0, WaterSavingsCalculator.calculateTicketWaterSaved(
                "Dry Shower / No Water", created, completed, "VERIFIED_FIX"), EPS);
        assertEquals(2640.0, WaterSavingsCalculator.calculateTicketWaterSaved(
                "Toilet Overflow", created, completed, "VERIFIED_FIX"), EPS);
    }

    @Test
    public void formatWaterSaved_formatsLitersAndKiloliters() {
        assertEquals("0 L", WaterSavingsCalculator.formatWaterSaved(0.0));
        assertEquals("540 L", WaterSavingsCalculator.formatWaterSaved(540.0));
        assertEquals("1.0 kL", WaterSavingsCalculator.formatWaterSaved(1000.0));
        assertEquals("2.6 kL", WaterSavingsCalculator.formatWaterSaved(2640.0));
    }
}
