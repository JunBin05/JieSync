package my.edu.um.jiesync.data;

import java.util.Locale;

/**
 * AI severity tag assigned by Module 3 (FR3.2). Declared from most to least urgent,
 * so the natural enum order is also the dispatch priority order.
 *
 * Each level has a target repair time (SLA) shown on the operations queue.
 * The values are team assumptions; change them here if JPPHB gives real targets.
 */
public enum Severity {
    CRITICAL("Critical", 60),
    HIGH("High", 4 * 60),
    MEDIUM("Medium", 24 * 60),
    LOW("Low", 72 * 60);

    private final String label;
    private final int slaMinutes;

    Severity(String label, int slaMinutes) {
        this.label = label;
        this.slaMinutes = slaMinutes;
    }

    public String getLabel() {
        return label;
    }

    public long getSlaMillis() {
        return slaMinutes * 60_000L;
    }

    /** Parses "CRITICAL" / "Critical" etc. Returns null if the value is missing or unknown. */
    public static Severity fromValue(String value) {
        if (value == null) {
            return null;
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        for (Severity severity : values()) {
            if (severity.name().equals(normalized)) {
                return severity;
            }
        }
        return null;
    }

    /** Maps the AI's 1-5 visual severity score to a tag. Returns null for scores outside 1-5. */
    public static Severity fromScore(int score) {
        switch (score) {
            case 5: return CRITICAL;
            case 4: return HIGH;
            case 3: return MEDIUM;
            case 2:
            case 1: return LOW;
            default: return null;
        }
    }

    /** Uses the stored tag, falls back to the score, and finally to MEDIUM so nothing is buried. */
    public static Severity resolve(String value, int score) {
        Severity fromTag = fromValue(value);
        if (fromTag != null) {
            return fromTag;
        }
        Severity fromScore = fromScore(score);
        return fromScore != null ? fromScore : MEDIUM;
    }
}
