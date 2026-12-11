package my.edu.um.jiesync.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Door / cubicle QR payloads (FR2.1, KI-05). */
public class DoorQrCodecTest {

    @Test
    public void entranceSticker_roundTrip_hasNoStall() {
        String payload = DoorQrCodec.encodePayload("KK10", "Block B", "Ground Floor");
        assertEquals("https://" + my.edu.um.jiesync.BuildConfig.DOOR_LINK_HOST
                + "/door?zone=KK10&block=Block%20B&floor=Ground%20Floor", payload);
        DoorQrCodec.ParsedDoorQr parsed = DoorQrCodec.parse(payload);
        assertNotNull(parsed);
        assertEquals("KK10", parsed.building);
        assertEquals("Block B", parsed.block);
        assertEquals("Ground Floor", parsed.floor);
        assertFalse(parsed.hasStall());
    }

    @Test
    public void cubicleSticker_roundTrip_fillsTheCubicle() {
        String payload = DoorQrCodec.encodePayload("KK8", "Block A", "Level 1", "Male Cubicle 2");
        DoorQrCodec.ParsedDoorQr parsed = DoorQrCodec.parse(payload);
        assertNotNull(parsed);
        assertTrue(parsed.hasStall());
        assertEquals("Male Cubicle 2", parsed.stall);
        assertEquals("KK8 • Block A • Level 1 • Male Cubicle 2", parsed.getDisplaySummary());
    }

    @Test
    public void specialCharacters_surviveEncoding() {
        String payload = DoorQrCodec.encodePayload("FSKTM", "Block A&B", "Level 2", "Washbasin / Sink Area");
        DoorQrCodec.ParsedDoorQr parsed = DoorQrCodec.parse(payload);
        assertNotNull(parsed);
        assertEquals("Block A&B", parsed.block);
        assertEquals("Washbasin / Sink Area", parsed.stall);
    }

    @Test
    public void legacyFormats_stillParse() {
        DoorQrCodec.ParsedDoorQr pipe = DoorQrCodec.parse("KK12|Block A|Level 2|OKU Restroom");
        assertNotNull(pipe);
        assertEquals("OKU Restroom", pipe.stall);
        DoorQrCodec.ParsedDoorQr plusSpaces = DoorQrCodec.parse("jiesync://door?building=KK4&block=Block+C&floor=Level+3&cubicle=Female+Cubicle+1");
        assertNotNull(plusSpaces);
        assertEquals("KK4", plusSpaces.building);
        assertEquals("Block C", plusSpaces.block);
        assertEquals("Female Cubicle 1", plusSpaces.stall);
    }

    @Test
    public void incompleteOrForeignCodes_areRejected() {
        assertNull(DoorQrCodec.parse(null));
        assertNull(DoorQrCodec.parse(""));
        assertNull(DoorQrCodec.parse("https://example.com/menu"));
        assertNull(DoorQrCodec.parse("jiesync://door?zone=KK10&block=Block%20B"));
        assertNull(DoorQrCodec.parse("https://example.com/doorbell?zone=KK10&block=B&floor=1"));
    }

    @Test
    public void webLinks_andOldAppLinks_bothParse() {
        DoorQrCodec.ParsedDoorQr web = DoorQrCodec.parse("https://jiesync-yz.web.app/door?zone=KK10&block=Block%20B&floor=Ground%20Floor");
        assertNotNull(web);
        assertEquals("KK10 • Block B • Ground Floor", web.getDisplaySummary());
        DoorQrCodec.ParsedDoorQr old = DoorQrCodec.parse("jiesync://door?zone=KK10&block=Block%20B&floor=Ground%20Floor");
        assertNotNull(old);
        assertEquals("Ground Floor", old.floor);
    }
}
