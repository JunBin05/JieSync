package my.edu.um.jiesync.ai;

import androidx.annotation.Nullable;

import java.util.Locale;

/**
 * Maps a resident's own words ("sink tap leaking", "toilet overflowing") to one of the triage faults.
 * Used by the offline fallback in {@link AiTriageService}. Plain Java so it can be unit-tested.
 *
 * Fixture words are checked before the generic word "leak", so "sink tap leaking" is a sink problem
 * and not a bidet leak (QA observation in TC-22).
 */
public final class NoteFaultClassifier {

    public static final int OVERFLOW = 0;
    public static final int BIDET_LEAK = 1;
    public static final int CLOGGED_SINK = 2;
    public static final int NO_WATER = 3;
    public static final int OTHER = 4;

    public static final class Result {
        public final int faultIndex;
        public final String issueTag;

        Result(int faultIndex, String issueTag) {
            this.faultIndex = faultIndex;
            this.issueTag = issueTag;
        }
    }

    private NoteFaultClassifier() {
    }

    public static String issueTagForIndex(int index) {
        switch (index) {
            case OVERFLOW: return "Toilet Overflow";
            case BIDET_LEAK: return "Broken Bidet Leak";
            case CLOGGED_SINK: return "Clogged Sink";
            case NO_WATER: return "Dry Shower / No Water";
            default: return "Other Restroom Issue";
        }
    }

    public static String severityForIndex(int index) {
        switch (index) {
            case OVERFLOW: return "CRITICAL";
            case BIDET_LEAK:
            case NO_WATER: return "HIGH";
            default: return "MEDIUM";
        }
    }

    /** The fault named in the notes, or null when the notes do not name one. */
    @Nullable
    public static Result classify(@Nullable String notes) {
        if (notes == null || notes.trim().isEmpty()) return null;
        String n = notes.toLowerCase(Locale.ROOT);
        if (containsAny(n, "overflow", "flood", "burst")) return of(OVERFLOW);
        if (containsAny(n, "no water", "dry", "no pressure", "low pressure", "not running")) return of(NO_WATER);
        boolean sinkArea = containsAny(n, "sink", "basin", "tap", "faucet");
        if (containsAny(n, "clog", "choke", "blocked", "drain", "standing water")) return of(CLOGGED_SINK);
        if (sinkArea && containsAny(n, "leak", "drip")) return new Result(OTHER, "Leaking Sink Tap");
        if (containsAny(n, "bidet", "hose", "spray")) return of(BIDET_LEAK);
        if (containsAny(n, "leak", "drip", "pipe")) return new Result(OTHER, "Water Leak");
        if (sinkArea) return of(CLOGGED_SINK);
        return null;
    }

    private static Result of(int index) {
        return new Result(index, issueTagForIndex(index));
    }

    private static boolean containsAny(String haystack, String... needles) {
        for (String needle : needles) {
            if (haystack.contains(needle)) return true;
        }
        return false;
    }
}
