package my.edu.um.jiesync.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Offline fallback classification of the resident's notes (KI-02 and the TC-22 sink/bidet observation). */
public class NoteFaultClassifierTest {

    @Test
    public void sinkTapLeak_isNotABidetLeak() {
        NoteFaultClassifier.Result r = NoteFaultClassifier.classify("Sink tap leaking continuously");
        assertNotNull(r);
        assertEquals(NoteFaultClassifier.OTHER, r.faultIndex);
        assertEquals("Leaking Sink Tap", r.issueTag);
    }

    @Test
    public void overflowAndBurst_areCritical() {
        assertEquals(NoteFaultClassifier.OVERFLOW, NoteFaultClassifier.classify("Toilet overflowing onto floor").faultIndex);
        assertEquals(NoteFaultClassifier.OVERFLOW, NoteFaultClassifier.classify("pipe burst under the sink").faultIndex);
        assertEquals("CRITICAL", NoteFaultClassifier.severityForIndex(NoteFaultClassifier.OVERFLOW));
    }

    @Test
    public void bidetHose_isBidetLeak() {
        NoteFaultClassifier.Result r = NoteFaultClassifier.classify("Bidet hose spraying water");
        assertEquals(NoteFaultClassifier.BIDET_LEAK, r.faultIndex);
        assertEquals("HIGH", NoteFaultClassifier.severityForIndex(r.faultIndex));
    }

    @Test
    public void clogAndNoWater() {
        assertEquals(NoteFaultClassifier.CLOGGED_SINK, NoteFaultClassifier.classify("basin drain blocked").faultIndex);
        assertEquals(NoteFaultClassifier.NO_WATER, NoteFaultClassifier.classify("No water in the shower").faultIndex);
        assertEquals("MEDIUM", NoteFaultClassifier.severityForIndex(NoteFaultClassifier.CLOGGED_SINK));
    }

    @Test
    public void genericLeak_isNotForcedIntoBidet() {
        NoteFaultClassifier.Result r = NoteFaultClassifier.classify("ceiling leak near cubicle 2");
        assertEquals(NoteFaultClassifier.OTHER, r.faultIndex);
        assertEquals("Water Leak", r.issueTag);
    }

    @Test
    public void emptyOrUnrelatedNotes_returnNull() {
        assertNull(NoteFaultClassifier.classify(null));
        assertNull(NoteFaultClassifier.classify("   "));
        assertNull(NoteFaultClassifier.classify("door lock broken"));
    }
}
