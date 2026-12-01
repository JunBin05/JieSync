package my.edu.um.jiesync.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateUtils;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.Timestamp;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageMetadata;
import com.google.firebase.storage.StorageReference;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import my.edu.um.jiesync.model.LeaderboardEntry;
import my.edu.um.jiesync.model.RestroomFacility;
import my.edu.um.jiesync.model.UserProfile;
import my.edu.um.jiesync.model.UserSubmission;
import my.edu.um.jiesync.model.WaterSavingsCalculator;
import my.edu.um.jiesync.ui.LoginScreen;
import my.edu.um.jiesync.util.ImageCompressor;

/**
 * Live Firestore-backed DataManager for UM JieSync.
 * Connects Profile, Leaderboard, Recent Reports, Incident Reporting, and Heatmap directly
 * to Cloud Firestore collections:
 *   - users/{uid}
 *   - tickets/{ticketId}  (aligned with Kean Hong's Ticket.FIELD_* schema)
 */
public class DataManager {

    private static final String TAG = "JieSyncDataManager";
    private static final String COLLECTION_USERS = "users";
    private static final String COLLECTION_TICKETS = "tickets";

    private static DataManager instance;

    public interface OnDataChangeListener {
        void onDataChanged();
    }

    public interface OnSubmitCallback {
        void onSuccess(String ticketId, int xpAwarded, double waterSavedLiters);
        void onFailure(String errorMessage);
    }

    public interface OnVerifyCallback {
        void onSuccess(boolean confirmed, int xpAwarded);
        void onFailure(String errorMessage);
    }

    private final List<OnDataChangeListener> listeners = new ArrayList<>();
    private final FirebaseFirestore db = FirebaseFirestore.getInstance();
    private final FirebaseStorage storage = FirebaseStorage.getInstance();
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ListenerRegistration userProfileListener;
    private ListenerRegistration leaderboardListener;
    private ListenerRegistration ticketsListener;
    private String listeningUid = "";

    private UserProfile currentUser;
    private int currentUserCampusRank = 0;
    private int pendingVerificationCount = 0;

    private final List<RestroomFacility> facilities = new ArrayList<>();
    private final List<LeaderboardEntry> overallEntries = new ArrayList<>();
    private final List<LeaderboardEntry> hostelEntries = new ArrayList<>();
    private final List<LeaderboardEntry> facultyEntries = new ArrayList<>();
    private final List<UserSubmission> userSubmissions = new ArrayList<>();
    private final List<Ticket> allTickets = new ArrayList<>();

    private Context appContext;

    private DataManager() {
        currentUser = new UserProfile("", "UM Resident", "", "STUDENT", "", "", "", 0, 0.0, 0, 0);
        rebuildFacilitiesFromTickets(Collections.emptyList());
    }

    public static synchronized DataManager getInstance() {
        if (instance == null) {
            instance = new DataManager();
        }
        return instance;
    }

    public void addListener(OnDataChangeListener listener) {
        if (listener != null && !listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public void removeListener(OnDataChangeListener listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        for (OnDataChangeListener listener : new ArrayList<>(listeners)) {
            if (listener != null) {
                listener.onDataChanged();
            }
        }
    }

    /**
     * Immediately hydrates from JieSyncSession SharedPreferences (0ms) and attaches
     * real-time Firestore snapshot listeners for the signed-in user.
     */
    public synchronized void ensureListening(@NonNull Context context) {
        this.appContext = context.getApplicationContext();

        FirebaseUser fbUser = FirebaseAuth.getInstance().getCurrentUser();
        SharedPreferences prefs = appContext.getSharedPreferences(LoginScreen.PREFS_NAME, Context.MODE_PRIVATE);
        String uid = (fbUser != null) ? fbUser.getUid() : prefs.getString(LoginScreen.KEY_UID, "");

        hydrateCurrentUserFromPrefs(prefs, uid, fbUser != null ? fbUser.getEmail() : null);

        if (uid == null || uid.isEmpty()) {
            stopListening();
            return;
        }

        if (uid.equals(listeningUid) && userProfileListener != null && leaderboardListener != null && ticketsListener != null) {
            notifyListeners();
            return;
        }

        detachListenersOnly();
        listeningUid = uid;

        // Idempotently seed realistic UM community profiles & tickets if Firestore is empty
        UmDemoSeeder.seedIfNeeded(db);

        // 1. Live current user profile: users/{uid}
        userProfileListener = db.collection(COLLECTION_USERS).document(uid)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        Log.w(TAG, "users/{uid} listener error: " + error.getMessage());
                        return;
                    }
                    if (snapshot != null && snapshot.exists()) {
                        currentUser = parseUserProfile(snapshot, uid);
                        syncUserToPrefs(currentUser);
                        notifyListeners();
                    }
                });

        // 2. Live campus leaderboard: users collection
        leaderboardListener = db.collection(COLLECTION_USERS)
                .addSnapshotListener((querySnapshot, error) -> {
                    if (error != null) {
                        Log.w(TAG, "users leaderboard listener error: " + error.getMessage());
                        return;
                    }
                    if (querySnapshot != null) {
                        rebuildLeaderboards(querySnapshot.getDocuments(), listeningUid);
                        notifyListeners();
                    }
                });

        // 3. Live tickets: drives Recent Reports (reporterUid == uid) + Heatmap active counts
        ticketsListener = db.collection(COLLECTION_TICKETS)
                .addSnapshotListener((querySnapshot, error) -> {
                    if (error != null) {
                        Log.w(TAG, "tickets listener error: " + error.getMessage());
                        return;
                    }
                    if (querySnapshot != null) {
                        List<DocumentSnapshot> docs = querySnapshot.getDocuments();
                        rebuildAllTickets(docs);
                        rebuildUserSubmissions(docs, listeningUid);
                        rebuildFacilitiesFromTickets(docs);
                        notifyListeners();
                    }
                });
    }

    public synchronized void stopListening() {
        detachListenersOnly();
        listeningUid = "";
        currentUserCampusRank = 0;
        pendingVerificationCount = 0;
        overallEntries.clear();
        hostelEntries.clear();
        facultyEntries.clear();
        userSubmissions.clear();
        allTickets.clear();
        currentUser = new UserProfile("", "UM Resident", "", "STUDENT", "", "", "", 0, 0.0, 0, 0);
        rebuildFacilitiesFromTickets(Collections.emptyList());
        notifyListeners();
    }

    private void detachListenersOnly() {
        if (userProfileListener != null) {
            userProfileListener.remove();
            userProfileListener = null;
        }
        if (leaderboardListener != null) {
            leaderboardListener.remove();
            leaderboardListener = null;
        }
        if (ticketsListener != null) {
            ticketsListener.remove();
            ticketsListener = null;
        }
    }

    private void hydrateCurrentUserFromPrefs(SharedPreferences prefs, @Nullable String uid, @Nullable String fallbackEmail) {
        String name = prefs.getString(LoginScreen.KEY_FULL_NAME, "");
        if (name.isEmpty()) name = "UM Resident";
        String email = prefs.getString(LoginScreen.KEY_EMAIL, fallbackEmail != null ? fallbackEmail : "");
        String role = prefs.getString(LoginScreen.KEY_ROLE, LoginScreen.ROLE_STUDENT);
        String faculty = prefs.getString(LoginScreen.KEY_FACULTY, "");
        String defaultZone = prefs.getString(LoginScreen.KEY_DEFAULT_ZONE, "");
        String college = prefs.getString(LoginScreen.KEY_RESIDENTIAL_COLLEGE, defaultZone);
        float waterSaved = prefs.getFloat(LoginScreen.KEY_WATER_SAVED, 0f);
        int reports = prefs.getInt(LoginScreen.KEY_REPORTS_COUNT, 0);
        int verifications = prefs.getInt(LoginScreen.KEY_VERIFICATIONS_COUNT, 0);
        int xp = prefs.getInt(LoginScreen.KEY_XP, reports * 10 + verifications * 5);

        currentUser = new UserProfile(uid != null ? uid : "", name, email, role,
                college, faculty, defaultZone, xp, waterSaved, reports, verifications);
        notifyListeners();
    }

    private void syncUserToPrefs(UserProfile profile) {
        if (appContext == null || profile == null) return;
        appContext.getSharedPreferences(LoginScreen.PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(LoginScreen.KEY_UID, profile.getUid())
                .putString(LoginScreen.KEY_EMAIL, profile.getEmail())
                .putString(LoginScreen.KEY_FULL_NAME, profile.getName())
                .putString(LoginScreen.KEY_ROLE, profile.getRole())
                .putString(LoginScreen.KEY_FACULTY, profile.getFaculty())
                .putString(LoginScreen.KEY_RESIDENTIAL_COLLEGE, profile.getCollege())
                .putString(LoginScreen.KEY_DEFAULT_ZONE, profile.getDefaultZone())
                .putInt(LoginScreen.KEY_XP, profile.getTotalXp())
                .putFloat(LoginScreen.KEY_WATER_SAVED, (float) profile.getWaterSavedLiters())
                .putInt(LoginScreen.KEY_REPORTS_COUNT, profile.getReportsCount())
                .putInt(LoginScreen.KEY_VERIFICATIONS_COUNT, profile.getVerificationsCount())
                .apply();
    }

    private UserProfile parseUserProfile(DocumentSnapshot doc, String fallbackUid) {
        String uid = getStr(doc, LoginScreen.KEY_UID, fallbackUid);
        String name = getStr(doc, LoginScreen.KEY_FULL_NAME, "UM Resident");
        String email = getStr(doc, LoginScreen.KEY_EMAIL, "");
        String role = getStr(doc, LoginScreen.KEY_ROLE, LoginScreen.ROLE_STUDENT);
        String defaultZone = getStr(doc, LoginScreen.KEY_DEFAULT_ZONE, "");
        String faculty = getStr(doc, LoginScreen.KEY_FACULTY, "");
        String college = getStr(doc, LoginScreen.KEY_RESIDENTIAL_COLLEGE, defaultZone);

        double waterSaved = getDouble(doc, LoginScreen.KEY_WATER_SAVED, 0.0);
        int reports = getInt(doc, LoginScreen.KEY_REPORTS_COUNT, 0);
        int verifications = getInt(doc, LoginScreen.KEY_VERIFICATIONS_COUNT, 0);

        Long xpLong = doc.getLong(LoginScreen.KEY_XP);
        int xp = (xpLong != null) ? xpLong.intValue() : (reports * 10 + verifications * 5);

        return new UserProfile(uid, name, email, role, college, faculty, defaultZone,
                xp, waterSaved, reports, verifications);
    }

    private void rebuildLeaderboards(List<DocumentSnapshot> userDocs, String myUid) {
        List<UserProfile> profiles = new ArrayList<>();
        for (DocumentSnapshot doc : userDocs) {
            UserProfile p = parseUserProfile(doc, doc.getId());
            // Rank UM Residents (Students) only — exclude Staff and System Admin accounts
            if (!LoginScreen.ROLE_STAFF.equalsIgnoreCase(p.getRole())
                    && !LoginScreen.ROLE_ADMIN.equalsIgnoreCase(p.getRole())) {
                profiles.add(p);
            }
        }

        // 1. Overall Individual Leaderboard
        profiles.sort((a, b) -> {
            int cmp = Integer.compare(b.getTotalXp(), a.getTotalXp());
            if (cmp != 0) return cmp;
            cmp = Double.compare(b.getWaterSavedLiters(), a.getWaterSavedLiters());
            if (cmp != 0) return cmp;
            return a.getName().compareToIgnoreCase(b.getName());
        });

        overallEntries.clear();
        currentUserCampusRank = 0;
        for (int i = 0; i < profiles.size(); i++) {
            UserProfile p = profiles.get(i);
            boolean isMe = !myUid.isEmpty() && myUid.equals(p.getUid());
            if (isMe) {
                currentUserCampusRank = i + 1;
            }
            String tag = !p.getCollegeDisplayLabel().isEmpty()
                    ? p.getCollegeDisplayLabel()
                    : p.getFaculty();
            String displayName = isMe
                    ? (p.getName() + " (You)")
                    : (tag.isEmpty() ? p.getName() : p.getName() + " (" + tag + ")");
            overallEntries.add(new LeaderboardEntry(
                    i + 1, displayName, tag, "OVERALL",
                    p.getTotalXp(), p.getWaterSavedLiters(), isMe));
        }

        // 2. Hostels (KK) Leaderboard — excludes OFF_CAMPUS & blank colleges
        Map<String, int[]> hostelXpMap = new LinkedHashMap<>();
        Map<String, Double> hostelWaterMap = new LinkedHashMap<>();
        for (UserProfile p : profiles) {
            String col = p.getCollege();
            if (col == null || col.trim().isEmpty() || p.isOffCampus()) continue;
            String key = col.trim().toUpperCase(Locale.ROOT);
            hostelXpMap.computeIfAbsent(key, k -> new int[]{0})[0] += p.getTotalXp();
            hostelWaterMap.put(key, hostelWaterMap.getOrDefault(key, 0.0) + p.getWaterSavedLiters());
        }
        String myCollegeKey = (currentUser != null && !currentUser.isOffCampus() && currentUser.getCollege() != null)
                ? currentUser.getCollege().trim().toUpperCase(Locale.ROOT) : "";
        hostelEntries.clear();
        List<String> sortedHostels = new ArrayList<>(hostelXpMap.keySet());
        sortedHostels.sort((a, b) -> {
            int cmp = Integer.compare(hostelXpMap.get(b)[0], hostelXpMap.get(a)[0]);
            if (cmp != 0) return cmp;
            return Double.compare(hostelWaterMap.getOrDefault(b, 0.0), hostelWaterMap.getOrDefault(a, 0.0));
        });
        for (int i = 0; i < sortedHostels.size(); i++) {
            String code = sortedHostels.get(i);
            boolean isMine = !myCollegeKey.isEmpty() && myCollegeKey.equals(code);
            String label = isMine ? (code + " (Your College)") : code;
            hostelEntries.add(new LeaderboardEntry(
                    i + 1, label, code, "HOSTEL",
                    hostelXpMap.get(code)[0], hostelWaterMap.getOrDefault(code, 0.0), isMine));
        }

        // 3. Faculties Leaderboard — includes all students (both on-campus and Off-Campus!)
        Map<String, int[]> facultyXpMap = new LinkedHashMap<>();
        Map<String, Double> facultyWaterMap = new LinkedHashMap<>();
        for (UserProfile p : profiles) {
            String fac = p.getFaculty();
            if (fac == null || fac.trim().isEmpty()) continue;
            String key = fac.trim().toUpperCase(Locale.ROOT);
            facultyXpMap.computeIfAbsent(key, k -> new int[]{0})[0] += p.getTotalXp();
            facultyWaterMap.put(key, facultyWaterMap.getOrDefault(key, 0.0) + p.getWaterSavedLiters());
        }
        String myFacultyKey = (currentUser != null && currentUser.getFaculty() != null)
                ? currentUser.getFaculty().trim().toUpperCase(Locale.ROOT) : "";
        facultyEntries.clear();
        List<String> sortedFaculties = new ArrayList<>(facultyXpMap.keySet());
        sortedFaculties.sort((a, b) -> {
            int cmp = Integer.compare(facultyXpMap.get(b)[0], facultyXpMap.get(a)[0]);
            if (cmp != 0) return cmp;
            return Double.compare(facultyWaterMap.getOrDefault(b, 0.0), facultyWaterMap.getOrDefault(a, 0.0));
        });
        for (int i = 0; i < sortedFaculties.size(); i++) {
            String code = sortedFaculties.get(i);
            boolean isMine = !myFacultyKey.isEmpty() && myFacultyKey.equals(code);
            String label = isMine ? (code + " (Your Faculty)") : code;
            facultyEntries.add(new LeaderboardEntry(
                    i + 1, label, code, "FACULTY",
                    facultyXpMap.get(code)[0], facultyWaterMap.getOrDefault(code, 0.0), isMine));
        }
    }

    private void rebuildAllTickets(List<DocumentSnapshot> ticketDocs) {
        allTickets.clear();
        for (DocumentSnapshot doc : ticketDocs) {
            Ticket t = new Ticket(doc.getId())
                    .setReporterUid(getStr(doc, Ticket.FIELD_REPORTER_UID, ""))
                    .setZone(getStr(doc, Ticket.FIELD_ZONE, ""))
                    .setBlock(getStr(doc, Ticket.FIELD_BLOCK, ""))
                    .setFloor(getStr(doc, Ticket.FIELD_FLOOR, ""))
                    .setStallId(getStr(doc, Ticket.FIELD_STALL_ID, ""))
                    .setIssueType(getStr(doc, Ticket.FIELD_ISSUE_TYPE, "Restroom Issue"))
                    .setDescription(getStr(doc, Ticket.FIELD_DESCRIPTION, ""))
                    .setPhotoUrl(getStr(doc, Ticket.FIELD_PHOTO_URL, ""))
                    .setSeverity(Severity.resolve(getStr(doc, Ticket.FIELD_SEVERITY, "MEDIUM"), getInt(doc, Ticket.FIELD_SEVERITY_SCORE, 3)))
                    .setSeverityScore(getInt(doc, Ticket.FIELD_SEVERITY_SCORE, 3))
                    .setUrgentDispatch(Boolean.TRUE.equals(doc.getBoolean(Ticket.FIELD_URGENT_DISPATCH)))
                    .setStatus(TicketStatus.fromValue(getStr(doc, Ticket.FIELD_STATUS, "REPORTED")))
                    .setAssignedStaffUid(getStr(doc, Ticket.FIELD_ASSIGNED_STAFF_UID, ""))
                    .setAssignedStaffName(getStr(doc, Ticket.FIELD_ASSIGNED_STAFF_NAME, ""))
                    .setProofPhotoUrl(getStr(doc, Ticket.FIELD_PROOF_PHOTO_URL, ""));
            Timestamp created = doc.getTimestamp(Ticket.FIELD_CREATED_AT);
            Timestamp completed = doc.getTimestamp(Ticket.FIELD_COMPLETED_AT);
            Timestamp resolved = doc.getTimestamp(Ticket.FIELD_RESOLVED_AT);
            if (created != null) t.setCreatedAt(created.toDate());
            if (completed != null) t.setCompletedAt(completed.toDate());
            if (resolved != null) t.setResolvedAt(resolved.toDate());
            allTickets.add(t);
        }
        allTickets.sort((a, b) -> {
            long ta = a.getCreatedAt() != null ? a.getCreatedAt().getTime() : 0L;
            long tb = b.getCreatedAt() != null ? b.getCreatedAt().getTime() : 0L;
            return Long.compare(tb, ta);
        });
    }

    public List<Ticket> getPendingVerificationTickets() {
        List<Ticket> result = new ArrayList<>();
        for (Ticket t : allTickets) {
            if (t.getStatus() == TicketStatus.PENDING_VERIFICATION) {
                result.add(t);
            }
        }
        return result;
    }

    public List<Ticket> getActiveTicketsForZone(String zoneTag) {
        List<Ticket> result = new ArrayList<>();
        if (zoneTag == null || zoneTag.isEmpty()) return result;
        String target = normalizeZoneKey(zoneTag.toUpperCase(Locale.ROOT));
        for (Ticket t : allTickets) {
            if (t.getStatus() == TicketStatus.RESOLVED) continue;
            String z = t.getZone() != null ? normalizeZoneKey(t.getZone().toUpperCase(Locale.ROOT)) : "";
            if (target.equals(z)) {
                result.add(t);
            }
        }
        return result;
    }

    @Nullable
    public Ticket findTicketById(@Nullable String ticketId) {
        if (ticketId == null || ticketId.isEmpty()) return null;
        for (Ticket t : allTickets) {
            if (ticketId.equals(t.getId())) return t;
        }
        return null;
    }

    /**
     * Crowd verification (FR5.1): marks a PENDING_VERIFICATION ticket as RESOLVED (+5 XP)
     * or reopens it to REPORTED with urgentDispatch=true if still broken.
     */
    public void verifyTicket(@NonNull Context context,
                             @NonNull String ticketId,
                             boolean confirmedFixed,
                             @Nullable OnVerifyCallback callback) {
        ensureListening(context);
        FirebaseUser fbUser = FirebaseAuth.getInstance().getCurrentUser();
        String uid = (fbUser != null) ? fbUser.getUid() : LoginScreen.getCurrentUserId(context);
        if (uid == null || uid.isEmpty()) {
            if (callback != null) callback.onFailure("Please sign in first.");
            return;
        }

        Timestamp now = Timestamp.now();
        String newStatus = confirmedFixed ? TicketStatus.RESOLVED.name() : TicketStatus.REPORTED.name();

        Map<String, Object> historyEntry = new HashMap<>();
        historyEntry.put("status", newStatus);
        historyEntry.put("changedBy", uid);
        historyEntry.put("changedAt", now);
        historyEntry.put("note", confirmedFixed
                ? "Verified fixed by UM Resident"
                : "Reopened by UM Resident: Still broken");

        Map<String, Object> updates = new HashMap<>();
        updates.put(Ticket.FIELD_STATUS, newStatus);
        updates.put(Ticket.FIELD_UPDATED_AT, now);
        updates.put(Ticket.FIELD_STATUS_HISTORY, FieldValue.arrayUnion(historyEntry));
        if (confirmedFixed) {
            updates.put(Ticket.FIELD_RESOLVED_AT, now);
        } else {
            updates.put(Ticket.FIELD_URGENT_DISPATCH, true);
            updates.put("reopenCount", FieldValue.increment(1));
        }

        db.collection(COLLECTION_TICKETS).document(ticketId)
                .update(updates)
                .addOnSuccessListener(unused -> {
                    final int xpAward = confirmedFixed ? 5 : 0;
                    if (confirmedFixed) {
                        Map<String, Object> userUpdates = new HashMap<>();
                        userUpdates.put(LoginScreen.KEY_VERIFICATIONS_COUNT, FieldValue.increment(1));
                        userUpdates.put(LoginScreen.KEY_XP, FieldValue.increment(xpAward));
                        userUpdates.put(LoginScreen.KEY_WATER_SAVED, FieldValue.increment(120.0));
                        db.collection(COLLECTION_USERS).document(uid)
                                .set(userUpdates, SetOptions.merge())
                                .addOnFailureListener(e -> Log.w(TAG, "Failed updating verify XP: " + e.getMessage()));
                    }
                    if (callback != null) {
                        callback.onSuccess(confirmedFixed, xpAward);
                    }
                })
                .addOnFailureListener(e -> {
                    if (callback != null) {
                        callback.onFailure(e.getLocalizedMessage() != null ? e.getLocalizedMessage() : "Could not update ticket.");
                    }
                });
    }

    private void rebuildUserSubmissions(List<DocumentSnapshot> ticketDocs, String myUid) {
        userSubmissions.clear();
        if (myUid == null || myUid.isEmpty()) return;

        for (DocumentSnapshot doc : ticketDocs) {
            String reporterUid = doc.getString("reporterUid");
            if (!myUid.equals(reporterUid)) continue;

            String zone = getStr(doc, "zone", "UM Campus");
            String block = getStr(doc, "block", "");
            String floor = getStr(doc, "floor", "");
            String stall = getStr(doc, "stallId", "");
            String issueType = getStr(doc, "issueType", "Restroom Issue");
            String status = getStr(doc, "status", "REPORTED");
            double waterSaved = getDouble(doc, "estimatedWaterSavedLiters", 0.0);

            StringBuilder locBuilder = new StringBuilder(zone);
            if (!block.isEmpty()) {
                locBuilder.append(block.toLowerCase(Locale.ROOT).startsWith("block") ? (" " + block) : (" Block " + block));
            }
            if (!floor.isEmpty()) {
                locBuilder.append(" • ").append(formatFloorLabel(floor));
            }
            if (!stall.isEmpty()) {
                locBuilder.append(" • ").append(stall.toLowerCase(Locale.ROOT).contains("stall") ? stall : ("Stall " + stall));
            }
            String location = locBuilder.toString();

            Timestamp createdTs = doc.getTimestamp("createdAt");
            long createdMs = (createdTs != null) ? createdTs.toDate().getTime() : 0L;
            String relativeTime = (createdMs > 0)
                    ? DateUtils.getRelativeTimeSpanString(createdMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
                    : "Just now";

            int xp = "RESOLVED".equalsIgnoreCase(status) ? 15 : 10;
            userSubmissions.add(new UserSubmission(
                    doc.getId(),
                    location + " • " + issueType,
                    location,
                    relativeTime,
                    xp,
                    waterSaved,
                    status,
                    createdMs
            ));
        }

        // Sort newest-first client-side (avoids needing Firestore composite index)
        userSubmissions.sort((a, b) -> Long.compare(b.getCreatedAtMillis(), a.getCreatedAtMillis()));
    }

    private void rebuildFacilitiesFromTickets(List<DocumentSnapshot> ticketDocs) {
        Map<String, Integer> activeCounts = new HashMap<>();
        Map<String, Boolean> urgentByZone = new HashMap<>();
        int pendingVerif = 0;

        for (DocumentSnapshot doc : ticketDocs) {
            String status = getStr(doc, "status", "REPORTED").toUpperCase(Locale.ROOT);
            if ("PENDING_VERIFICATION".equals(status)) {
                pendingVerif++;
            }
            if ("RESOLVED".equals(status)) continue;

            String zone = getStr(doc, "zone", "").toUpperCase(Locale.ROOT);
            if (zone.isEmpty()) continue;

            String normalizedKey = normalizeZoneKey(zone);
            activeCounts.put(normalizedKey, activeCounts.getOrDefault(normalizedKey, 0) + 1);

            boolean urgent = Boolean.TRUE.equals(doc.getBoolean("urgentDispatch"))
                    || "CRITICAL".equalsIgnoreCase(getStr(doc, "severity", ""));
            if (urgent) {
                urgentByZone.put(normalizedKey, true);
            }
        }
        this.pendingVerificationCount = pendingVerif;

        facilities.clear();
        // Geographically verified Universiti Malaya (UM) campus landmarks & coordinates
        facilities.add(buildFacility("F-101", "KK10 — Tun Ahmad Zaidi", "HOSTEL", "KK10", 12, activeCounts, urgentByZone, 3.1249, 101.6528));
        facilities.add(buildFacility("F-102", "KK12 — Raja Dr. Nazrin Shah", "HOSTEL", "KK12", 10, activeCounts, urgentByZone, 3.1249, 101.6608));
        facilities.add(buildFacility("F-103", "FSKTM (Computer Science & IT)", "ACADEMIC", "FSKTM", 15, activeCounts, urgentByZone, 3.1284, 101.6505));
        facilities.add(buildFacility("F-104", "Faculty of Engineering", "ACADEMIC", "ENG", 20, activeCounts, urgentByZone, 3.1179, 101.6553));
        facilities.add(buildFacility("F-105", "KK1 — Tuanku Abdul Rahman", "HOSTEL", "KK1", 8, activeCounts, urgentByZone, 3.1205, 101.6500));
        facilities.add(buildFacility("F-106", "Dewan Tunku Canselor (DTC)", "ACADEMIC", "DTC", 14, activeCounts, urgentByZone, 3.1220, 101.6566));
        facilities.add(buildFacility("F-107", "Water Dispenser — KK10", "WATER", "WATER_KK10", 4, activeCounts, urgentByZone, 3.1244, 101.6534));
        facilities.add(buildFacility("F-108", "Faculty of Science", "ACADEMIC", "SCIENCE", 18, activeCounts, urgentByZone, 3.1228, 101.6542));
        facilities.add(buildFacility("F-109", "UM Main Library", "ACADEMIC", "LIBRARY", 12, activeCounts, urgentByZone, 3.1215, 101.6531));
        facilities.add(buildFacility("F-110", "KK8 — Kinabalu", "HOSTEL", "KK8", 12, activeCounts, urgentByZone, 3.1299, 101.6494));
        facilities.add(buildFacility("F-111", "KK7 — Za'ba", "HOSTEL", "KK7", 10, activeCounts, urgentByZone, 3.1253, 101.6508));
        facilities.add(buildFacility("F-112", "KK6 — Ibnu Sina", "HOSTEL", "KK6", 10, activeCounts, urgentByZone, 3.1155, 101.6557));
        facilities.add(buildFacility("F-113", "KK4 — Bestari", "HOSTEL", "KK4", 10, activeCounts, urgentByZone, 3.1253, 101.6498));
    }

    private RestroomFacility buildFacility(String id, String name, String category, String tag, int total,
                                           Map<String, Integer> activeCounts, Map<String, Boolean> urgentByZone,
                                           double lat, double lng) {
        int active = activeCounts.getOrDefault(tag, 0);
        int operational = Math.max(0, total - active);
        boolean urgent = Boolean.TRUE.equals(urgentByZone.get(tag));
        String status;
        if (urgent) {
            status = "URGENT_OVERFLOW";
        } else if (active > 0) {
            status = "MINOR_LEAK";
        } else {
            status = "OPERATIONAL";
        }
        double flowRate = urgent ? 1.5 : (active > 0 ? 0.6 : 0.0);
        double hoursSaved = active > 0 ? active * 1.5 : 0.0;
        String lastUpdate = active > 0 ? (active + " active ticket" + (active > 1 ? "s" : "")) : "All operational";
        return new RestroomFacility(id, name, category, tag, total, operational, status,
                active, flowRate, hoursSaved, lastUpdate, lat, lng);
    }

    private String formatFloorLabel(String floor) {
        String f = floor.trim();
        if (f.equalsIgnoreCase("G") || f.equalsIgnoreCase("GF")) return "Ground Floor";
        if (f.matches("\\d+")) return "Level " + f;
        return f;
    }

    private String normalizeZoneKey(String rawZone) {
        if (rawZone.contains("KK10")) return "KK10";
        if (rawZone.contains("KK12")) return "KK12";
        if (rawZone.contains("KK8")) return "KK8";
        if (rawZone.contains("KK7")) return "KK7";
        if (rawZone.contains("KK6")) return "KK6";
        if (rawZone.contains("KK4")) return "KK4";
        if (rawZone.contains("KK1")) return "KK1";
        if (rawZone.contains("FSKTM")) return "FSKTM";
        if (rawZone.contains("ENG")) return "ENG";
        if (rawZone.contains("SCIENCE")) return "SCIENCE";
        if (rawZone.contains("LIBRARY")) return "LIBRARY";
        if (rawZone.contains("DTC")) return "DTC";
        return rawZone;
    }

    public void submitIncidentReport(@NonNull Context context,
                                     @NonNull String zone,
                                     @NonNull String block,
                                     @NonNull String floor,
                                     @NonNull String stallId,
                                     @NonNull String issueType,
                                     @NonNull String description,
                                     @NonNull String severity,
                                     int severityScore,
                                     boolean urgentDispatch,
                                     @Nullable OnSubmitCallback callback) {
        submitIncidentReport(context, zone, block, floor, stallId, issueType, description,
                severity, severityScore, urgentDispatch, null, callback);
    }

    /**
     * Submits a real restroom incident report to Firestore `tickets` (Kean Hong's schema),
     * optionally compresses and uploads the primary incident photo to Cloud Storage,
     * and atomically increments the reporter's `reportsCount`, `xp`, and `waterSavedLiters`.
     */
    public void submitIncidentReport(@NonNull Context context,
                                     @NonNull String zone,
                                     @NonNull String block,
                                     @NonNull String floor,
                                     @NonNull String stallId,
                                     @NonNull String issueType,
                                     @NonNull String description,
                                     @NonNull String severity,
                                     int severityScore,
                                     boolean urgentDispatch,
                                     @Nullable Uri primaryPhotoUri,
                                     @Nullable OnSubmitCallback callback) {
        ensureListening(context);

        FirebaseUser fbUser = FirebaseAuth.getInstance().getCurrentUser();
        String uid = (fbUser != null) ? fbUser.getUid() : LoginScreen.getCurrentUserId(context);
        if (uid == null || uid.isEmpty()) {
            if (callback != null) callback.onFailure("Please sign in first to submit a report.");
            return;
        }

        if (primaryPhotoUri != null) {
            Context appCtx = context.getApplicationContext();
            ioExecutor.execute(() -> {
                try {
                    byte[] jpeg = ImageCompressor.compressForUpload(appCtx.getContentResolver(), primaryPhotoUri);
                    String path = "incident_photos/" + uid + "/" + System.currentTimeMillis() + ".jpg";
                    StorageReference ref = storage.getReference().child(path);
                    StorageMetadata meta = new StorageMetadata.Builder().setContentType("image/jpeg").build();
                    ref.putBytes(jpeg, meta)
                            .continueWithTask(task -> {
                                if (!task.isSuccessful()) throw task.getException();
                                return ref.getDownloadUrl();
                            })
                            .addOnSuccessListener(downloadUri -> writeIncidentTicketToFirestore(
                                    uid, zone, block, floor, stallId, issueType, description,
                                    severity, severityScore, urgentDispatch,
                                    downloadUri != null ? downloadUri.toString() : "", callback))
                            .addOnFailureListener(e -> {
                                Log.w(TAG, "Photo upload skipped, saving ticket directly: " + e.getMessage());
                                writeIncidentTicketToFirestore(
                                        uid, zone, block, floor, stallId, issueType, description,
                                        severity, severityScore, urgentDispatch, "", callback);
                            });
                } catch (Exception e) {
                    Log.w(TAG, "Photo compression failed, saving ticket without photoUrl: " + e.getMessage());
                    mainHandler.post(() -> writeIncidentTicketToFirestore(
                            uid, zone, block, floor, stallId, issueType, description,
                            severity, severityScore, urgentDispatch, "", callback));
                }
            });
        } else {
            writeIncidentTicketToFirestore(
                    uid, zone, block, floor, stallId, issueType, description,
                    severity, severityScore, urgentDispatch, "", callback);
        }
    }

    private void writeIncidentTicketToFirestore(String uid,
                                                String zone,
                                                String block,
                                                String floor,
                                                String stallId,
                                                String issueType,
                                                String description,
                                                String severity,
                                                int severityScore,
                                                boolean urgentDispatch,
                                                String photoUrl,
                                                @Nullable OnSubmitCallback callback) {
        double flowRateLpm = urgentDispatch ? 1.5 : (severityScore >= 4 ? 0.8 : 0.2);
        double hoursSaved = urgentDispatch ? 2.0 : (severityScore >= 4 ? 1.5 : 1.0);
        double estimatedWaterSaved = WaterSavingsCalculator.calculateWaterSavedLiters(flowRateLpm, hoursSaved);
        final int xpAward = 10;

        Timestamp now = Timestamp.now();
        Map<String, Object> initialHistory = new HashMap<>();
        initialHistory.put("status", "REPORTED");
        initialHistory.put("changedBy", uid);
        initialHistory.put("changedAt", now);

        Map<String, Object> ticketData = new HashMap<>();
        ticketData.put("reporterUid", uid);
        ticketData.put("zone", zone);
        ticketData.put("block", block);
        ticketData.put("floor", floor);
        ticketData.put("stallId", stallId);
        ticketData.put("issueType", issueType);
        ticketData.put("description", description);
        ticketData.put("photoUrl", photoUrl != null ? photoUrl : "");
        ticketData.put("severity", severity);
        ticketData.put("severityScore", severityScore);
        ticketData.put("urgentDispatch", urgentDispatch);
        ticketData.put("status", "REPORTED");
        ticketData.put("estimatedWaterSavedLiters", estimatedWaterSaved);
        ticketData.put("createdAt", now);
        ticketData.put("updatedAt", now);
        ticketData.put("statusHistory", Collections.singletonList(initialHistory));

        db.collection(COLLECTION_TICKETS)
                .add(ticketData)
                .addOnSuccessListener(docRef -> {
                    Map<String, Object> userUpdates = new HashMap<>();
                    userUpdates.put(LoginScreen.KEY_REPORTS_COUNT, FieldValue.increment(1));
                    userUpdates.put(LoginScreen.KEY_XP, FieldValue.increment(xpAward));
                    userUpdates.put(LoginScreen.KEY_WATER_SAVED, FieldValue.increment(estimatedWaterSaved));

                    db.collection(COLLECTION_USERS).document(uid)
                            .set(userUpdates, SetOptions.merge())
                            .addOnFailureListener(e -> Log.w(TAG, "Failed updating user XP stats: " + e.getMessage()));

                    if (callback != null) {
                        callback.onSuccess(docRef.getId(), xpAward, estimatedWaterSaved);
                    }
                })
                .addOnFailureListener(e -> {
                    if (callback != null) {
                        callback.onFailure(e.getLocalizedMessage() != null ? e.getLocalizedMessage() : "Could not submit report.");
                    }
                });
    }

    // ---- Getters (compatible with Edrian's API) ----

    public UserProfile getCurrentUser() {
        return currentUser;
    }

    public int getCurrentUserCampusRank() {
        return currentUserCampusRank;
    }

    public int getPendingVerificationCount() {
        return pendingVerificationCount;
    }

    public List<RestroomFacility> getFacilities(String categoryFilter, String searchQuery) {
        List<RestroomFacility> filtered = new ArrayList<>();
        String q = (searchQuery != null) ? searchQuery.trim().toLowerCase(Locale.ROOT) : "";

        for (RestroomFacility f : facilities) {
            boolean matchesCategory = categoryFilter == null
                    || categoryFilter.isEmpty()
                    || "ALL".equalsIgnoreCase(categoryFilter)
                    || f.getCategory().equalsIgnoreCase(categoryFilter);

            boolean matchesQuery = q.isEmpty()
                    || f.getName().toLowerCase(Locale.ROOT).contains(q)
                    || f.getLocationTag().toLowerCase(Locale.ROOT).contains(q);

            if (matchesCategory && matchesQuery) {
                filtered.add(f);
            }
        }
        return filtered;
    }

    public double getTotalCampusWaterSavedLiters() {
        double total = 0.0;
        for (LeaderboardEntry entry : overallEntries) {
            total += entry.getWaterSavedLiters();
        }
        if (total <= 0.0 && currentUser != null) {
            total = currentUser.getWaterSavedLiters();
        }
        return total;
    }

    public List<LeaderboardEntry> getLeaderboard(String scope) {
        if ("HOSTEL".equalsIgnoreCase(scope)) {
            return new ArrayList<>(hostelEntries);
        } else if ("FACULTY".equalsIgnoreCase(scope)) {
            return new ArrayList<>(facultyEntries);
        }
        return new ArrayList<>(overallEntries);
    }

    public List<UserSubmission> getUserSubmissions() {
        return new ArrayList<>(userSubmissions);
    }

    private String getStr(DocumentSnapshot doc, String key, String def) {
        String v = doc.getString(key);
        return (v != null && !v.trim().isEmpty()) ? v.trim() : def;
    }

    private double getDouble(DocumentSnapshot doc, String key, double def) {
        Double v = doc.getDouble(key);
        return v != null ? v : def;
    }

    private int getInt(DocumentSnapshot doc, String key, int def) {
        Long v = doc.getLong(key);
        return v != null ? v.intValue() : def;
    }
}
