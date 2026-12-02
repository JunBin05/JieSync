package my.edu.um.jiesync.data;

import android.util.Log;

import com.google.firebase.Timestamp;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.firestore.WriteBatch;

import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;

import my.edu.um.jiesync.BuildConfig;
import my.edu.um.jiesync.ui.LoginScreen;

/**
 * Idempotent one-time seeder for realistic UM JieSync community data in Firestore (`um-jiesync`).
 * Uses deterministic document IDs so running across multiple sessions/devices never creates duplicates.
 */
public final class UmDemoSeeder {

    private static final String TAG = "UmDemoSeeder";
    private static final String SENTINEL_USER_ID = "demo_um_alex";
    private static boolean checkedThisSession = false;

    private UmDemoSeeder() {}

    public static void seedIfNeeded(FirebaseFirestore db) {
        if (!BuildConfig.DEBUG || checkedThisSession || db == null) return;
        checkedThisSession = true;

        db.collection("users").document(SENTINEL_USER_ID).get()
                .addOnSuccessListener(doc -> {
                    if (doc != null && doc.exists()) {
                        return; // Already seeded
                    }
                    runBatchSeed(db);
                })
                .addOnFailureListener(e -> {
                    checkedThisSession = false;
                    Log.w(TAG, "Demo seed check failed: " + e.getMessage());
                });
    }

    private static void runBatchSeed(FirebaseFirestore db) {
        WriteBatch batch = db.batch();
        long now = System.currentTimeMillis();

        // ---- 1. Realistic UM Student Profiles (KKs, Faculties, and Off-Campus NR) ----
        putDemoUser(batch, db, "demo_um_alex", "Alex Tan Wei Ming", "alex.tan@siswa.um.edu.my",
                "FSKTM", "KK12", "KK12", 520, 1540.0, 22, 16, now - 12L * 86400000L);
        putDemoUser(batch, db, "demo_um_sarah", "Sarah Lim Jia Xin", "sarah.lim@siswa.um.edu.my",
                "ENG", "KK10", "KK10", 410, 1210.0, 18, 12, now - 10L * 86400000L);
        putDemoUser(batch, db, "demo_um_aiman", "Aiman Hakim", "aiman.hakim@siswa.um.edu.my",
                "SCIENCE", "KK8", "KK8", 345, 980.0, 15, 9, now - 9L * 86400000L);
        putDemoUser(batch, db, "demo_um_meiling", "Chong Mei Ling", "meiling@siswa.um.edu.my",
                "FSKTM", LoginScreen.COLLEGE_OFF_CAMPUS, "FSKTM", 310, 870.0, 14, 8, now - 8L * 86400000L);
        putDemoUser(batch, db, "demo_um_daniel", "Daniel Raj", "daniel.raj@siswa.um.edu.my",
                "FPE", "KK7", "KK7", 275, 740.0, 11, 7, now - 7L * 86400000L);
        putDemoUser(batch, db, "demo_um_nurul", "Nurul Izzah", "nurul.izzah@siswa.um.edu.my",
                "MED", "KK4", "KK4", 230, 620.0, 9, 6, now - 6L * 86400000L);
        putDemoUser(batch, db, "demo_um_jason", "Jason Chong", "jason.chong@siswa.um.edu.my",
                "LAW", "KK1", "KK1", 185, 490.0, 8, 5, now - 5L * 86400000L);
        putDemoUser(batch, db, "demo_um_farah", "Farah Nadia", "farah.nadia@siswa.um.edu.my",
                "ENG", "KK6", "KK6", 120, 340.0, 5, 4, now - 4L * 86400000L);
        putDemoUser(batch, db, "demo_um_kevin", "Kevin Wong", "kevin.wong@siswa.um.edu.my",
                "SCIENCE", LoginScreen.COLLEGE_OFF_CAMPUS, "SCIENCE", 75, 210.0, 3, 2, now - 3L * 86400000L);

        // ---- 2. Realistic UM Campus Tickets (covers all 5 statuses for Heatmap, Verify Fix & Ops Queue) ----
        putDemoTicket(batch, db, "demo_ticket_01", "demo_um_sarah",
                "KK10", "B", "G", "2", "Toilet Overflow",
                "Flush valve jammed causing continuous overflow in Cubicle 2.",
                "CRITICAL", 5, true, "PENDING_VERIFICATION", 180.0,
                "JPPHB Plumbing Team A", now - 3 * 3600000L, now - 15 * 60000L);

        putDemoTicket(batch, db, "demo_ticket_02", "demo_um_alex",
                "FSKTM", "A", "1", "3", "Broken Bidet",
                "Bidet spray hose burst and spraying water onto cubicle floor.",
                "HIGH", 4, true, "PENDING_VERIFICATION", 120.0,
                "JPPHB Contractor B", now - 5 * 3600000L, now - 35 * 60000L);

        putDemoTicket(batch, db, "demo_ticket_03", "demo_um_aiman",
                "ENG", "E", "2", "1", "No Water Supply",
                "Main water inlet pressure dropped to zero in male washroom.",
                "CRITICAL", 5, true, "IN_REPAIR", 240.0,
                "JPPHB Rapid Response", now - 2 * 3600000L, now - 25 * 60000L);

        putDemoTicket(batch, db, "demo_ticket_04", "demo_um_daniel",
                "KK12", "A", "2", "4", "Sink Tap Leak",
                "Left washbasin faucet dripping continuously even when closed.",
                "MEDIUM", 3, false, "DISPATCHED", 90.0,
                "JPPHB Plumbing Team A", now - 4 * 3600000L, now - 40 * 60000L);

        putDemoTicket(batch, db, "demo_ticket_05", "demo_um_jason",
                "KK1", "C", "1", "2", "Clogged Sink",
                "Washbasin drain completely blocked with standing water.",
                "MEDIUM", 3, false, "REPORTED", 60.0,
                null, now - 50 * 60000L, now - 50 * 60000L);

        putDemoTicket(batch, db, "demo_ticket_06", "demo_um_meiling",
                "SCIENCE", "B", "G", "1", "Running Flush Valve",
                "Cistern continuously running after flush; repaired and verified.",
                "HIGH", 4, false, "RESOLVED", 150.0,
                "JPPHB Contractor B", now - 26 * 3600000L, now - 18 * 3600000L);

        batch.commit()
                .addOnSuccessListener(unused -> Log.i(TAG, "Seeded realistic UM demo users & tickets into Firestore"))
                .addOnFailureListener(e -> {
                    checkedThisSession = false;
                    Log.w(TAG, "Failed to seed UM demo data: " + e.getMessage());
                });
    }

    private static void putDemoUser(WriteBatch batch, FirebaseFirestore db, String uid,
                                    String fullName, String email, String faculty,
                                    String college, String defaultZone, int xp,
                                    double waterSaved, int reports, int verifications, long createdMs) {
        Map<String, Object> doc = new HashMap<>();
        doc.put(LoginScreen.KEY_UID, uid);
        doc.put(LoginScreen.KEY_FULL_NAME, fullName);
        doc.put(LoginScreen.KEY_EMAIL, email);
        doc.put(LoginScreen.KEY_ROLE, LoginScreen.ROLE_STUDENT);
        doc.put(LoginScreen.KEY_FACULTY, faculty);
        doc.put(LoginScreen.KEY_RESIDENTIAL_COLLEGE, college);
        doc.put(LoginScreen.KEY_DEFAULT_ZONE, defaultZone);
        doc.put(LoginScreen.KEY_XP, xp);
        doc.put(LoginScreen.KEY_WATER_SAVED, waterSaved);
        doc.put(LoginScreen.KEY_REPORTS_COUNT, reports);
        doc.put(LoginScreen.KEY_VERIFICATIONS_COUNT, verifications);
        doc.put("createdAt", new Timestamp(new Date(createdMs)));
        batch.set(db.collection("users").document(uid), doc, SetOptions.merge());
    }

    private static void putDemoTicket(WriteBatch batch, FirebaseFirestore db, String id,
                                      String reporterUid, String zone, String block, String floor,
                                      String stallId, String issueType, String description,
                                      String severity, int severityScore, boolean urgentDispatch,
                                      String status, double waterSaved, String staffName,
                                      long createdMs, long updatedMs) {
        Timestamp createdTs = new Timestamp(new Date(createdMs));
        Timestamp updatedTs = new Timestamp(new Date(updatedMs));

        Map<String, Object> history = new HashMap<>();
        history.put("status", status);
        history.put("changedBy", staffName != null ? staffName : reporterUid);
        history.put("changedAt", updatedTs);

        Map<String, Object> doc = new HashMap<>();
        doc.put(Ticket.FIELD_REPORTER_UID, reporterUid);
        doc.put(Ticket.FIELD_ZONE, zone);
        doc.put(Ticket.FIELD_BLOCK, block);
        doc.put(Ticket.FIELD_FLOOR, floor);
        doc.put(Ticket.FIELD_STALL_ID, stallId);
        doc.put(Ticket.FIELD_ISSUE_TYPE, issueType);
        doc.put(Ticket.FIELD_DESCRIPTION, description);
        doc.put(Ticket.FIELD_PHOTO_URL, "");
        doc.put(Ticket.FIELD_SEVERITY, severity);
        doc.put(Ticket.FIELD_SEVERITY_SCORE, severityScore);
        doc.put(Ticket.FIELD_URGENT_DISPATCH, urgentDispatch);
        doc.put(Ticket.FIELD_STATUS, status);
        doc.put("estimatedWaterSavedLiters", waterSaved);
        doc.put(Ticket.FIELD_CREATED_AT, createdTs);
        doc.put(Ticket.FIELD_UPDATED_AT, updatedTs);
        doc.put(Ticket.FIELD_STATUS_HISTORY, Collections.singletonList(history));
        if (staffName != null) {
            doc.put(Ticket.FIELD_ASSIGNED_STAFF_NAME, staffName);
        }
        if ("PENDING_VERIFICATION".equals(status) || "RESOLVED".equals(status)) {
            doc.put(Ticket.FIELD_COMPLETED_AT, updatedTs);
        }
        if ("RESOLVED".equals(status)) {
            doc.put(Ticket.FIELD_RESOLVED_AT, updatedTs);
        }

        batch.set(db.collection(Ticket.COLLECTION).document(id), doc, SetOptions.merge());
    }
}
