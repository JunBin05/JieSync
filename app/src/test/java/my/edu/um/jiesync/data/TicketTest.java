package my.edu.um.jiesync.data;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;

/** Display text shown on the ticket cards. */
public class TicketTest {

    @Test
    public void locationTitle_matchesTheCardDesign() {
        Ticket t = new Ticket("abc123xyz").setZone("KK10").setBlock("B").setFloor("G").setStallId("2");

        assertEquals("KK10 • Block B (Ground Floor)", t.getLocationTitle());
        assertEquals("KK10 • Block B (Ground Floor) • Stall 2", t.getFullLocation());
    }

    @Test
    public void floor_isFormattedAsOrdinal() {
        assertEquals("1st Floor", Ticket.formatFloor("1"));
        assertEquals("2nd Floor", Ticket.formatFloor("2"));
        assertEquals("3rd Floor", Ticket.formatFloor("3"));
        assertEquals("11th Floor", Ticket.formatFloor("11"));
        assertEquals("Ground Floor", Ticket.formatFloor("gf"));
        assertEquals("Level 3", Ticket.formatFloor("Level 3"));
        assertEquals("", Ticket.formatFloor(null));
    }

    @Test
    public void issueType_constantsBecomeReadable_freeTextIsKept() {
        assertEquals("Clogged Sink", new Ticket("a").setIssueType("CLOGGED_SINK").getIssueLabel());
        assertEquals("Broken bidet hose", new Ticket("a").setIssueType("Broken bidet hose").getIssueLabel());
        assertEquals("Unclassified issue", new Ticket("a").getIssueLabel());
        assertEquals("Stall 4 • Clogged Sink", new Ticket("a").setStallId("4").setIssueType("CLOGGED_SINK").getStallAndIssue());
    }

    @Test
    public void shortLocation_doesNotRepeatTheWordBlock() {
        assertEquals("KK12 Block A", Ticket.formatShortLocation("KK12", "A"));
        assertEquals("KK12 Block A", Ticket.formatShortLocation("KK12", "Block A"));
        assertEquals("FSKTM", Ticket.formatShortLocation("FSKTM", null));
    }

    @Test
    public void displayCode_usesFirstSixCharacters() {
        assertEquals("JS-8F3K2A", new Ticket("8f3k2aQWERTY").getDisplayCode());
    }

    @Test
    public void copy_isEqualButNotTheSameObject() {
        Ticket original = new Ticket("id1").setZone("KK8").setStatus(TicketStatus.IN_REPAIR).setUrgentDispatch(true);
        Ticket copy = original.copy();

        assertNotSame(original, copy);
        assertEquals(original, copy);
    }
}
