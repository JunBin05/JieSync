package my.edu.um.jiesync.data;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

/** Display text shown on the ticket cards. */
public class TicketTest {

    @Test
    public void locationTitle_matchesTheCardDesign() {
        Ticket t = new Ticket("abc123xyz").setZone("KK10").setBlock("B").setFloor("G").setStallId("2");

        assertEquals("KK10 • Block B (Ground Floor)", t.getLocationTitle());
        assertEquals("KK10 • Block B (Ground Floor) • Cubicle 2", t.getFullLocation());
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
        assertEquals("Cubicle 4 • Clogged Sink", new Ticket("a").setStallId("4").setIssueType("CLOGGED_SINK").getStallAndIssue());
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

    @Test
    public void newFields_photoUrlsUpvotesVerificationNotesAndEqualityWork() {
        Ticket original = new Ticket("id2")
                .setPhotoUrls(Arrays.asList(" https://a.jpg ", "https://b.jpg", "https://c.jpg", "https://d.jpg"))
                .setUpvoteCount(-3)
                .setUpvoterUids(Arrays.asList("u1", "u2"))
                .setVerifierUids(Arrays.asList("v1"))
                .setRequiredConfirmations(0)
                .setContractorNote("Replaced valve")
                .setResolutionType(Ticket.RESOLUTION_VERIFIED_FIX);

        assertEquals(3, original.getPhotoUrls().size());
        assertEquals("https://a.jpg", original.getPhotoUrl());
        assertEquals(0, original.getUpvoteCount());
        assertEquals(1, original.getRequiredConfirmations());
        assertEquals("Replaced valve", original.getContractorNote());
        assertEquals(Ticket.RESOLUTION_VERIFIED_FIX, original.getResolutionType());

        List<String> upvoters = original.getUpvoterUids();
        upvoters.add("mutated");
        assertEquals(2, original.getUpvoterUids().size());

        original.setUpvoteCount(4);
        Ticket copy = original.copy();
        assertNotSame(original, copy);
        assertEquals(original, copy);
        assertEquals(original.hashCode(), copy.hashCode());

        copy.setContractorNote("Different note");
        assertNotEquals(original, copy);
        assertTrue(Ticket.RESOLUTION_DISMISSED_INVALID.equals("DISMISSED_INVALID"));
    }
}
