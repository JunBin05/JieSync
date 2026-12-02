package my.edu.um.jiesync.model;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Unit tests for the UM CampusDirectory single source of truth. */
public class CampusDirectoryTest {

    @Test
    public void all24ZonesExist_withinValidUmCoordinateBounds() {
        List<CampusDirectory.CampusZone> zones = CampusDirectory.getAllZones();
        assertEquals(24, zones.size());

        for (CampusDirectory.CampusZone z : zones) {
            assertTrue("Latitude out of UM bounds for " + z.getId(),
                    z.getLat() >= 3.10 && z.getLat() <= 3.15);
            assertTrue("Longitude out of UM bounds for " + z.getId(),
                    z.getLng() >= 101.64 && z.getLng() <= 101.67);
        }
    }

    @Test
    public void normalizeZoneKey_prioritizesWaterKk10AndDoubleDigitKks() {
        assertEquals("WATER_KK10", CampusDirectory.normalizeZoneKey("Water Dispenser — KK10"));
        assertEquals("WATER_KK10", CampusDirectory.normalizeZoneKey("WATER_KK10"));
        assertEquals("KK10", CampusDirectory.normalizeZoneKey("KK10"));
        assertEquals("KK12", CampusDirectory.normalizeZoneKey("KK12 — Raja Dr. Nazrin Shah"));
        assertEquals("KK1", CampusDirectory.normalizeZoneKey("KK1"));
        assertEquals("FSKTM", CampusDirectory.normalizeZoneKey("Computer Science (FSKTM)"));
        assertEquals("", CampusDirectory.normalizeZoneKey(null));
    }

    @Test
    public void isWaterDispenser_identifiesWaterZonesOnly() {
        assertTrue(CampusDirectory.isWaterDispenser("WATER_KK10"));
        assertTrue(CampusDirectory.isWaterDispenser("Water Dispenser — KK10"));
        assertFalse(CampusDirectory.isWaterDispenser("KK10"));
        assertFalse(CampusDirectory.isWaterDispenser("FSKTM"));
        assertFalse(CampusDirectory.isWaterDispenser(null));
    }

    @Test
    public void tagToBuildingName_resolvesCanonicalNames() {
        assertEquals("KK10", CampusDirectory.tagToBuildingName("KK10"));
        assertEquals("Faculty of Engineering", CampusDirectory.tagToBuildingName("ENG"));
        assertEquals("Water Dispenser — KK10", CampusDirectory.tagToBuildingName("WATER_KK10"));
        assertEquals("", CampusDirectory.tagToBuildingName(null));
    }

    @Test
    public void getBlocksForAndGetFloorsFor_returnZoneSpecificAndFallbackArrays() {
        String[] kk10Blocks = CampusDirectory.getBlocksFor("KK10");
        assertEquals(4, kk10Blocks.length);
        assertEquals("Block A", kk10Blocks[0]);

        String[] waterFloors = CampusDirectory.getFloorsFor("WATER_KK10");
        assertEquals(2, waterFloors.length);
        assertEquals("Ground Floor", waterFloors[0]);

        String[] fallbackBlocks = CampusDirectory.getBlocksFor("UNKNOWN_BUILDING");
        assertTrue(fallbackBlocks.length >= 4);
        String[] fallbackFloors = CampusDirectory.getFloorsFor("UNKNOWN_BUILDING");
        assertEquals(5, fallbackFloors.length);
    }

    @Test
    public void canonicalUnitKey_matchesShortAndVerboseLocationFormats() {
        assertEquals(
                CampusDirectory.canonicalUnitKey("B", "G", "2"),
                CampusDirectory.canonicalUnitKey("Block B", "Ground Floor", "Cubicle 2")
        );
        assertEquals(
                CampusDirectory.canonicalUnitKey("A", "1", "3"),
                CampusDirectory.canonicalUnitKey("Block A", "Level 1", "Stall 3")
        );
        assertEquals(
                CampusDirectory.canonicalUnitKey("C", "2nd Floor", "Male Cubicle 1"),
                CampusDirectory.canonicalUnitKey("block c", "Level 2", "male cubicle 1")
        );
    }
}
