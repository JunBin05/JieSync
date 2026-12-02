package my.edu.um.jiesync.model;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Single source of truth for all Universiti Malaya (UM) Hostels (KK1-KK13, IH),
 * Faculties / Landmarks, and Water Dispensers.
 *
 * Coordinates are verified against UM OpenStreetMap building features so every
 * reportable location appears accurately on the Campus Heatmap.
 */
public final class CampusDirectory {

    public static final String CATEGORY_HOSTEL = "HOSTEL";
    public static final String CATEGORY_ACADEMIC = "ACADEMIC";
    public static final String CATEGORY_WATER = "WATER";

    private static final String[] DEFAULT_HOSTEL_BLOCKS = {"Block A", "Block B", "Block C", "Block D"};
    private static final String[] DEFAULT_ACADEMIC_BLOCKS = {"Block A", "Block B", "Block C", "Main Wing"};
    private static final String[] DEFAULT_FLOORS = {"Ground Floor", "Level 1", "Level 2", "Level 3", "Level 4"};

    public static final class CampusZone {
        private final String id;
        private final String name;
        private final String reportableName;
        private final String category;
        private final String tag;
        private final int totalUnits;
        private final double lat;
        private final double lng;
        private final String[] blocks;
        private final String[] floors;

        public CampusZone(@NonNull String id,
                          @NonNull String name,
                          @NonNull String reportableName,
                          @NonNull String category,
                          @NonNull String tag,
                          int totalUnits,
                          double lat,
                          double lng,
                          @NonNull String[] blocks,
                          @NonNull String[] floors) {
            this.id = id;
            this.name = name;
            this.reportableName = reportableName;
            this.category = category;
            this.tag = tag;
            this.totalUnits = totalUnits;
            this.lat = lat;
            this.lng = lng;
            this.blocks = blocks.clone();
            this.floors = floors.clone();
        }

        public String getId() { return id; }
        public String getName() { return name; }
        public String getReportableName() { return reportableName; }
        public String getCategory() { return category; }
        public String getTag() { return tag; }
        public int getTotalUnits() { return totalUnits; }
        public double getLat() { return lat; }
        public double getLng() { return lng; }
        public String[] getBlocks() { return blocks.clone(); }
        public String[] getFloors() { return floors.clone(); }
    }

    private static final List<CampusZone> ZONES;

    static {
        List<CampusZone> list = new ArrayList<>();

        // ---- Existing 13 verified OSM coordinates (kept exact) ----
        list.add(new CampusZone("F-101", "KK10 — Tun Ahmad Zaidi", "KK10", CATEGORY_HOSTEL, "KK10", 12,
                3.13108, 101.65029,
                new String[]{"Block A", "Block B", "Block C", "Block D"},
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3", "Level 4"}));
        list.add(new CampusZone("F-102", "KK12 — Raja Dr. Nazrin Shah", "KK12", CATEGORY_HOSTEL, "KK12", 10,
                3.12540, 101.66071,
                new String[]{"Block A", "Block B", "Block C", "Block D"},
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3", "Level 4"}));
        list.add(new CampusZone("F-103", "FSKTM (Computer Science & IT)", "FSKTM", CATEGORY_ACADEMIC, "FSKTM", 15,
                3.12842, 101.65034,
                new String[]{"Block A", "Block B", "Main Wing"},
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3"}));
        list.add(new CampusZone("F-104", "Faculty of Engineering", "Faculty of Engineering", CATEGORY_ACADEMIC, "ENG", 20,
                3.11742, 101.65492,
                new String[]{"Block A", "Block B", "Block C", "Block D", "Block E"},
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3", "Level 4"}));
        list.add(new CampusZone("F-105", "KK1 — Tuanku Abdul Rahman", "KK1", CATEGORY_HOSTEL, "KK1", 8,
                3.11744, 101.65959,
                DEFAULT_HOSTEL_BLOCKS,
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3"}));
        list.add(new CampusZone("F-106", "Dewan Tunku Canselor (DTC)", "DTC", CATEGORY_ACADEMIC, "DTC", 14,
                3.12149, 101.65655,
                new String[]{"Main Wing", "East Wing", "West Wing"},
                new String[]{"Ground Floor", "Level 1", "Level 2"}));
        list.add(new CampusZone("F-107", "Water Dispenser — KK10", "Water Dispenser — KK10", CATEGORY_WATER, "WATER_KK10", 4,
                3.13035, 101.65145,
                new String[]{"Main Wing", "Block A", "Block B", "Block C"},
                new String[]{"Ground Floor", "Level 1"}));
        list.add(new CampusZone("F-108", "Faculty of Science", "Faculty of Science", CATEGORY_ACADEMIC, "SCIENCE", 18,
                3.12260, 101.65370,
                new String[]{"Block A", "Block B", "Block C", "Block D"},
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3"}));
        list.add(new CampusZone("F-109", "UM Main Library", "Main Library", CATEGORY_ACADEMIC, "LIBRARY", 12,
                3.12040, 101.65409,
                new String[]{"Main Wing", "Level Wing"},
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3", "Level 4"}));
        list.add(new CampusZone("F-110", "KK8 — Kinabalu", "KK8", CATEGORY_HOSTEL, "KK8", 12,
                3.12989, 101.64926,
                DEFAULT_HOSTEL_BLOCKS, DEFAULT_FLOORS));
        list.add(new CampusZone("F-111", "KK7 — Za'ba", "KK7", CATEGORY_HOSTEL, "KK7", 10,
                3.12622, 101.65064,
                DEFAULT_HOSTEL_BLOCKS, DEFAULT_FLOORS));
        list.add(new CampusZone("F-112", "KK6 — Ibnu Sina", "KK6", CATEGORY_HOSTEL, "KK6", 10,
                3.11510, 101.65506,
                DEFAULT_HOSTEL_BLOCKS,
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3"}));
        list.add(new CampusZone("F-113", "KK4 — Bestari", "KK4", CATEGORY_HOSTEL, "KK4", 10,
                3.12509, 101.64966,
                DEFAULT_HOSTEL_BLOCKS, DEFAULT_FLOORS));

        // ---- Newly added UM Residential Colleges (OSM UM campus coordinates) ----
        list.add(new CampusZone("F-114", "KK2 — Tuanku Bahiyah", "KK2", CATEGORY_HOSTEL, "KK2", 10,
                3.12105, 101.65975,
                DEFAULT_HOSTEL_BLOCKS,
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3"}));
        list.add(new CampusZone("F-115", "KK3 — Tuanku Kurshiah", "KK3", CATEGORY_HOSTEL, "KK3", 10,
                3.12270, 101.65960,
                DEFAULT_HOSTEL_BLOCKS,
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3"}));
        list.add(new CampusZone("F-116", "KK5 — Dayasari", "KK5", CATEGORY_HOSTEL, "KK5", 10,
                3.12685, 101.65180,
                DEFAULT_HOSTEL_BLOCKS, DEFAULT_FLOORS));
        list.add(new CampusZone("F-117", "KK9 — Tun Syed Zahiruddin", "KK9", CATEGORY_HOSTEL, "KK9", 10,
                3.13330, 101.64980,
                DEFAULT_HOSTEL_BLOCKS, DEFAULT_FLOORS));
        list.add(new CampusZone("F-118", "KK11 — Ungku Aziz", "KK11", CATEGORY_HOSTEL, "KK11", 10,
                3.12430, 101.65880,
                DEFAULT_HOSTEL_BLOCKS, DEFAULT_FLOORS));
        list.add(new CampusZone("F-119", "KK13 — Kolej Kediaman 13", "KK13", CATEGORY_HOSTEL, "KK13", 10,
                3.11950, 101.64720,
                DEFAULT_HOSTEL_BLOCKS, DEFAULT_FLOORS));
        list.add(new CampusZone("F-120", "International House (IH)", "International House (IH)", CATEGORY_HOSTEL, "IH", 8,
                3.12490, 101.65510,
                new String[]{"Block A", "Block B", "Main Wing"},
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3"}));

        // ---- Newly added UM Faculties (OSM UM campus coordinates) ----
        list.add(new CampusZone("F-121", "Faculty of Business & Economics (FPE)", "FPE", CATEGORY_ACADEMIC, "FPE", 14,
                3.11960, 101.65260,
                DEFAULT_ACADEMIC_BLOCKS,
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3"}));
        list.add(new CampusZone("F-122", "Faculty of Medicine (MED)", "Faculty of Medicine", CATEGORY_ACADEMIC, "MED", 16,
                3.11260, 101.65310,
                new String[]{"Block A", "Block B", "Main Wing", "Clinical Wing"},
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3", "Level 4"}));
        list.add(new CampusZone("F-123", "Faculty of Law (LAW)", "Faculty of Law", CATEGORY_ACADEMIC, "LAW", 10,
                3.12190, 101.65020,
                new String[]{"Block A", "Block B", "Main Wing"},
                new String[]{"Ground Floor", "Level 1", "Level 2"}));
        list.add(new CampusZone("F-124", "Faculty of Arts & Social Sciences (FASS)", "FASS", CATEGORY_ACADEMIC, "FASS", 14,
                3.12020, 101.65120,
                DEFAULT_ACADEMIC_BLOCKS,
                new String[]{"Ground Floor", "Level 1", "Level 2", "Level 3"}));

        ZONES = Collections.unmodifiableList(list);
    }

    private CampusDirectory() {}

    @NonNull
    public static List<CampusZone> getAllZones() {
        return ZONES;
    }

    @Nullable
    public static CampusZone findByTagOrName(@Nullable String query) {
        if (query == null || query.trim().isEmpty()) {
            return null;
        }
        String trimmed = query.trim();
        String normalized = normalizeZoneKey(trimmed);

        for (CampusZone z : ZONES) {
            if (z.getTag().equalsIgnoreCase(normalized)
                    || z.getTag().equalsIgnoreCase(trimmed)
                    || z.getName().equalsIgnoreCase(trimmed)
                    || z.getReportableName().equalsIgnoreCase(trimmed)) {
                return z;
            }
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        for (CampusZone z : ZONES) {
            if (z.getName().toLowerCase(Locale.ROOT).contains(lower)
                    || z.getReportableName().toLowerCase(Locale.ROOT).contains(lower)) {
                return z;
            }
        }
        return null;
    }

    /**
     * Normalizes free-text building names or tags into canonical zone tags (e.g. "WATER_KK10", "KK12", "FSKTM").
     * Checks WATER_KK10 before KK10, and KK10-KK13 before KK1 to avoid substring collisions.
     */
    @NonNull
    public static String normalizeZoneKey(@Nullable String rawZone) {
        if (rawZone == null) return "";
        String upper = rawZone.trim().toUpperCase(Locale.ROOT);
        if (upper.isEmpty()) return "";

        if ((upper.contains("WATER") || upper.contains("DISPENSER")) && upper.contains("KK10")) {
            return "WATER_KK10";
        }
        // Check double-digit KKs before single-digit KKs (especially KK10-KK13 before KK1)
        if (upper.contains("KK13")) return "KK13";
        if (upper.contains("KK12")) return "KK12";
        if (upper.contains("KK11")) return "KK11";
        if (upper.contains("KK10")) return "KK10";
        if (upper.contains("KK9")) return "KK9";
        if (upper.contains("KK8")) return "KK8";
        if (upper.contains("KK7")) return "KK7";
        if (upper.contains("KK6")) return "KK6";
        if (upper.contains("KK5")) return "KK5";
        if (upper.contains("KK4")) return "KK4";
        if (upper.contains("KK3")) return "KK3";
        if (upper.contains("KK2")) return "KK2";
        if (upper.contains("KK1")) return "KK1";
        if (upper.equals("IH") || upper.contains("INTERNATIONAL HOUSE") || upper.contains("(IH)")) return "IH";
        if (upper.contains("FSKTM") || upper.contains("COMPUTER SCIENCE")) return "FSKTM";
        if (upper.contains("ENG") || upper.contains("ENGINEERING")) return "ENG";
        if (upper.contains("SCIENCE")) return "SCIENCE";
        if (upper.contains("FPE") || upper.contains("BUSINESS") || upper.contains("ECONOMICS")) return "FPE";
        if (upper.contains("MED") || upper.contains("MEDICINE")) return "MED";
        if (upper.contains("LAW")) return "LAW";
        if (upper.contains("FASS") || upper.contains("ARTS")) return "FASS";
        if (upper.contains("LIBRARY")) return "LIBRARY";
        if (upper.contains("DTC") || upper.contains("DEWAN TUNKU CANSELOR")) return "DTC";
        return upper;
    }

    @NonNull
    public static String[] getReportableBuildingNames() {
        String[] names = new String[ZONES.size()];
        for (int i = 0; i < ZONES.size(); i++) {
            names[i] = ZONES.get(i).getReportableName();
        }
        return names;
    }

    @NonNull
    public static String[] getBlocksFor(@Nullable String zoneTagOrName) {
        CampusZone zone = findByTagOrName(zoneTagOrName);
        if (zone != null) {
            return zone.getBlocks();
        }
        return new String[]{"Block A", "Block B", "Block C", "Block D", "Main Wing"};
    }

    @NonNull
    public static String[] getFloorsFor(@Nullable String zoneTagOrName) {
        CampusZone zone = findByTagOrName(zoneTagOrName);
        if (zone != null) {
            return zone.getFloors();
        }
        return DEFAULT_FLOORS.clone();
    }

    public static boolean isWaterDispenser(@Nullable String zoneTagOrName) {
        if (zoneTagOrName == null) return false;
        CampusZone zone = findByTagOrName(zoneTagOrName);
        if (zone != null) {
            return CATEGORY_WATER.equalsIgnoreCase(zone.getCategory());
        }
        String upper = zoneTagOrName.trim().toUpperCase(Locale.ROOT);
        return upper.startsWith("WATER_") || upper.contains("DISPENSER");
    }

    @NonNull
    public static String tagToBuildingName(@Nullable String tagOrName) {
        if (tagOrName == null) return "";
        CampusZone zone = findByTagOrName(tagOrName);
        return zone != null ? zone.getReportableName() : tagOrName.trim();
    }

    /**
     * Produces a canonical unit key ("BLOCK|FLOOR|STALL") so seeded/QR/manual formats
     * such as ("B", "G", "2") and ("Block B", "Ground Floor", "Cubicle 2") match identically
     * for duplicate-ticket detection and Heatmap distinct-broken-unit counting.
     */
    @NonNull
    public static String canonicalUnitKey(@Nullable String block,
                                          @Nullable String floor,
                                          @Nullable String stallId) {
        return canonicalBlock(block) + "|" + canonicalFloor(floor) + "|" + canonicalStall(stallId);
    }

    @NonNull
    private static String canonicalBlock(@Nullable String block) {
        if (block == null) return "";
        String b = block.trim().toUpperCase(Locale.ROOT);
        if (b.startsWith("BLOCK ")) {
            b = b.substring(6).trim();
        }
        return b;
    }

    @NonNull
    private static String canonicalFloor(@Nullable String floor) {
        if (floor == null) return "";
        String f = floor.trim().toUpperCase(Locale.ROOT);
        if (f.isEmpty()) return "";
        if (f.equals("G") || f.equals("GF") || f.equals("0") || f.startsWith("GROUND")) {
            return "0";
        }
        if (f.startsWith("LEVEL ")) {
            f = f.substring(6).trim();
        } else if (f.endsWith(" FLOOR")) {
            f = f.substring(0, f.length() - 6).trim();
            f = f.replaceAll("(ST|ND|RD|TH)$", "").trim();
        }
        return f;
    }

    @NonNull
    private static String canonicalStall(@Nullable String stallId) {
        if (stallId == null) return "";
        String s = stallId.trim().toUpperCase(Locale.ROOT);
        if (s.matches("\\d+")) {
            return "CUBICLE " + s;
        }
        if (s.startsWith("STALL ")) {
            String rest = s.substring(6).trim();
            if (rest.matches("\\d+")) {
                return "CUBICLE " + rest;
            }
        }
        return s;
    }
}
