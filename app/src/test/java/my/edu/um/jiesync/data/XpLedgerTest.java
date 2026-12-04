package my.edu.um.jiesync.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** XP amounts and badge thresholds that firestore.rules also enforces (KI-06, KI-13). */
public class XpLedgerTest {

    @Test
    public void eventId_isUidTypeRef() {
        assertEquals("u1_report_t9", XpLedger.eventId("u1", XpLedger.TYPE_REPORT, "t9"));
        assertEquals("u1_badge_water_saver", XpLedger.eventId("u1", XpLedger.TYPE_BADGE, XpLedger.BADGE_WATER_SAVER));
    }

    @Test
    public void fixedAmounts_matchTheRules() {
        assertEquals(10, XpLedger.XP_REPORT);
        assertEquals(3, XpLedger.XP_UPVOTE);
        assertEquals(5, XpLedger.XP_VERIFY);
        assertEquals(25, XpLedger.xpForBadge(XpLedger.BADGE_FIRST_DROP));
        assertEquals(50, XpLedger.xpForBadge(XpLedger.BADGE_QUICK_REPORTER));
        assertEquals(100, XpLedger.xpForBadge(XpLedger.BADGE_WATER_SAVER));
        assertEquals(0, XpLedger.xpForBadge("made_up"));
    }

    @Test
    public void badges_awardedOneAtATimeInOrder() {
        assertNull(XpLedger.nextEarnedBadge(0, 0, Collections.emptyList()));
        assertEquals(XpLedger.BADGE_FIRST_DROP, XpLedger.nextEarnedBadge(1, 0, Collections.emptyList()));
        assertEquals(XpLedger.BADGE_QUICK_REPORTER,
                XpLedger.nextEarnedBadge(5, 0, Collections.singletonList(XpLedger.BADGE_FIRST_DROP)));
        assertNull(XpLedger.nextEarnedBadge(4, 499.9, Collections.singletonList(XpLedger.BADGE_FIRST_DROP)));
    }

    @Test
    public void waterSaverBadge_reachedByReporterCredit() {
        // KI-13: a reporter with 2.9 kL credited must get the Water Saver badge
        assertEquals(XpLedger.BADGE_WATER_SAVER, XpLedger.nextEarnedBadge(2, 2880,
                Arrays.asList(XpLedger.BADGE_FIRST_DROP)));
        assertNull(XpLedger.nextEarnedBadge(2, 2880,
                Arrays.asList(XpLedger.BADGE_FIRST_DROP, XpLedger.BADGE_WATER_SAVER)));
    }
}
