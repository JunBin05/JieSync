package my.edu.um.jiesync.data;

import com.google.firebase.storage.StorageException;
import com.google.firebase.firestore.WriteBatch;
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
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.Query;
import com.google.firebase.firestore.SetOptions;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageMetadata;
import com.google.firebase.storage.StorageReference;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import my.edu.um.jiesync.BuildConfig;
import my.edu.um.jiesync.model.CampusDirectory;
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

    /**
     * Set when Cloud Storage reports that the bucket or upload location does not exist (Storage not
     * enabled for the project). Later photos in this session go straight to ticketPhotos instead of
     * waiting about 2 s per photo for the same failure (NFR 1, TC-46).
     */
    private static volatile boolean storageUnavailableThisSession = false;
    private static final String COLLECTION_USERS = "users";
    private static final String COLLECTION_TICKETS = "tickets";
    /** KI-06/07/13: append-only XP ledger; every XP / water-saved change on users/{uid} must cite one. */
    static final String COLLECTION_XP_EVENTS = "xpEvents";
    /** KI-03: cap on the live active-ticket query so the dashboard cost stays bounded. */
    static final int ACTIVE_TICKETS_LIMIT = 200;
    private static final List<String> ACTIVE_STATUSES = Arrays.asList(
            TicketStatus.REPORTED.name(),
            TicketStatus.DISPATCHED.name(),
            TicketStatus.IN_REPAIR.name(),
            TicketStatus.PENDING_VERIFICATION.name());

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
        default void onSuccessResult(boolean confirmed, boolean ticketResolved, int xpAwarded) {
            onSuccess(confirmed, xpAwarded);
        }
        void onFailure(String errorMessage);
    }

    private final List<OnDataChangeListener> listeners = new ArrayList<>();
    private final FirebaseFirestore db = FirebaseFirestore.getInstance();
    private final FirebaseStorage storage = FirebaseStorage.getInstance();
    private final ExecutorService ioExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ListenerRegistration userProfileListener;
    private ListenerRegistration leaderboardListener;
    private ListenerRegistration activeTicketsListener;
    private ListenerRegistration personalTicketsListener;
    private String listeningUid = "";
    /** Tickets whose water-saved credit this session already tried to claim (KI-13). */
    private final Set<String> waterClaimAttempted = new HashSet<>();

    private final List<DocumentSnapshot> activeTicketDocs = new ArrayList<>();
    private final List<DocumentSnapshot> personalTicketDocs = new ArrayList<>();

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
        storage.setMaxUploadRetryTimeMillis(4000L);
        storage.setMaxOperationRetryTimeMillis(4000L);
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

    /**
     * Coalesces bursts of updates (the four live listeners often fire together) into one UI refresh
     * on the main thread, so screens rebuild once instead of several times in a row.
     */
    private void notifyListeners() {
        if (notifyPending.compareAndSet(false, true)) {
            mainHandler.postDelayed(dispatchDataChanged, NOTIFY_COALESCE_MS);
        }
    }

    private static final long NOTIFY_COALESCE_MS = 120L;
    private final AtomicBoolean notifyPending = new AtomicBoolean(false);
    private final Runnable dispatchDataChanged = () -> {
        notifyPending.set(false);
        for (OnDataChangeListener listener : new ArrayList<>(listeners)) {
            if (listener != null) {
                listener.onDataChanged();
            }
        }
    };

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

        if (uid.equals(listeningUid) && userProfileListener != null && leaderboardListener != null
                && activeTicketsListener != null && personalTicketsListener != null) {
            notifyListeners();
            return;
        }

        detachListenersOnly();
        listeningUid = uid;

        // Demo data is no longer seeded from the app: writing other users' profiles is (rightly)
        // refused by the security rules. Use scripts/seed-emulator.mjs against the emulator instead.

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
                        if (snapshot.getLong(LoginScreen.KEY_XP) == null) {
                            Map<String, Object> xpBackfill = new HashMap<>();
                            xpBackfill.put(LoginScreen.KEY_XP, currentUser.getTotalXp());
                            db.collection(COLLECTION_USERS).document(uid).set(xpBackfill, SetOptions.merge());
                        }
                        notifyListeners();
                    }
                });

        // 2. Bounded live campus leaderboard: top 60 users by XP (zero composite index)
        leaderboardListener = db.collection(COLLECTION_USERS)
                .orderBy(LoginScreen.KEY_XP, Query.Direction.DESCENDING)
                .limit(60)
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

        // 3a. Bounded active campus tickets: drives Heatmap, Verify Fix, and duplicate detection
        activeTicketsListener = db.collection(COLLECTION_TICKETS)
                .whereIn(Ticket.FIELD_STATUS, ACTIVE_STATUSES)
                .limit(ACTIVE_TICKETS_LIMIT)
                .addSnapshotListener((querySnapshot, error) -> {
                    if (error != null) {
                        Log.w(TAG, "active tickets listener error: " + error.getMessage());
                        return;
                    }
                    if (querySnapshot != null) {
                        activeTicketDocs.clear();
                        activeTicketDocs.addAll(querySnapshot.getDocuments());
                        mergeAndRebuildTickets();
                    }
                });

        // 3b. Bounded personal submission history: latest 30 reports for current user
        personalTicketsListener = db.collection(COLLECTION_TICKETS)
                .whereEqualTo(Ticket.FIELD_REPORTER_UID, uid)
                .limit(30)
                .addSnapshotListener((querySnapshot, error) -> {
                    if (error != null) {
                        Log.w(TAG, "personal tickets listener error: " + error.getMessage());
                        return;
                    }
                    if (querySnapshot != null) {
                        personalTicketDocs.clear();
                        personalTicketDocs.addAll(querySnapshot.getDocuments());
                        mergeAndRebuildTickets();
                        claimPendingWaterCredits(uid, querySnapshot.getDocuments());
                    }
                });
    }

    private void mergeAndRebuildTickets() {
        Map<String, DocumentSnapshot> merged = new LinkedHashMap<>();
        for (DocumentSnapshot doc : activeTicketDocs) {
            merged.put(doc.getId(), doc);
        }
        for (DocumentSnapshot doc : personalTicketDocs) {
            merged.put(doc.getId(), doc);
        }
        List<DocumentSnapshot> mergedDocs = new ArrayList<>(merged.values());
        rebuildAllTickets(mergedDocs);
        rebuildUserSubmissions(mergedDocs, listeningUid);
        rebuildFacilitiesFromTickets(mergedDocs);
        notifyListeners();
    }

    public synchronized void stopListening() {
        detachListenersOnly();
        listeningUid = "";
        waterClaimAttempted.clear();
        currentUserCampusRank = 0;
        pendingVerificationCount = 0;
        overallEntries.clear();
        hostelEntries.clear();
        facultyEntries.clear();
        userSubmissions.clear();
        allTickets.clear();
        activeTicketDocs.clear();
        personalTicketDocs.clear();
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
        if (activeTicketsListener != null) {
            activeTicketsListener.remove();
            activeTicketsListener = null;
        }
        if (personalTicketsListener != null) {
            personalTicketsListener.remove();
            personalTicketsListener = null;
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
        boolean foundMeInDocs = false;
        for (DocumentSnapshot doc : userDocs) {
            UserProfile p = parseUserProfile(doc, doc.getId());
            // Rank UM Residents (Students) only — exclude Staff and System Admin accounts
            if (!LoginScreen.ROLE_STAFF.equalsIgnoreCase(p.getRole())
                    && !LoginScreen.ROLE_ADMIN.equalsIgnoreCase(p.getRole())) {
                profiles.add(p);
                if (!myUid.isEmpty() && myUid.equals(p.getUid())) {
                    foundMeInDocs = true;
                }
            }
        }
        // If current student has a missing/0 XP doc not yet returned by top-60 query, include them cleanly
        if (!foundMeInDocs && !myUid.isEmpty() && currentUser != null
                && !LoginScreen.ROLE_STAFF.equalsIgnoreCase(currentUser.getRole())
                && !LoginScreen.ROLE_ADMIN.equalsIgnoreCase(currentUser.getRole())
                && userDocs.size() < 60) {
            profiles.add(currentUser);
            foundMeInDocs = true;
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
        currentUserCampusRank = (!foundMeInDocs && userDocs.size() >= 60) ? -1 : 0;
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

        // 2. Hostels (KK) Leaderboard — average XP per active resident (excludes OFF_CAMPUS & blank colleges)
        Map<String, int[]> hostelXpAndCount = new LinkedHashMap<>();
        Map<String, Double> hostelWaterMap = new LinkedHashMap<>();
        for (UserProfile p : profiles) {
            String col = p.getCollege();
            if (col == null || col.trim().isEmpty() || p.isOffCampus()) continue;
            String key = col.trim().toUpperCase(Locale.ROOT);
            int[] agg = hostelXpAndCount.computeIfAbsent(key, k -> new int[]{0, 0});
            agg[0] += p.getTotalXp();
            agg[1] += 1;
            hostelWaterMap.put(key, hostelWaterMap.getOrDefault(key, 0.0) + p.getWaterSavedLiters());
        }
        String myCollegeKey = (currentUser != null && !currentUser.isOffCampus() && currentUser.getCollege() != null)
                ? currentUser.getCollege().trim().toUpperCase(Locale.ROOT) : "";
        hostelEntries.clear();
        List<String> sortedHostels = new ArrayList<>(hostelXpAndCount.keySet());
        sortedHostels.sort((a, b) -> {
            int[] aa = hostelXpAndCount.get(a);
            int[] bb = hostelXpAndCount.get(b);
            int avgA = aa[1] > 0 ? Math.round((float) aa[0] / aa[1]) : 0;
            int avgB = bb[1] > 0 ? Math.round((float) bb[0] / bb[1]) : 0;
            int cmp = Integer.compare(avgB, avgA);
            if (cmp != 0) return cmp;
            return Double.compare(hostelWaterMap.getOrDefault(b, 0.0), hostelWaterMap.getOrDefault(a, 0.0));
        });
        for (int i = 0; i < sortedHostels.size(); i++) {
            String code = sortedHostels.get(i);
            int[] agg = hostelXpAndCount.get(code);
            int avgXp = agg[1] > 0 ? Math.round((float) agg[0] / agg[1]) : 0;
            boolean isMine = !myCollegeKey.isEmpty() && myCollegeKey.equals(code);
            String label = isMine ? (code + " (Your College)") : code;
            hostelEntries.add(new LeaderboardEntry(
                    i + 1, label, code, "HOSTEL",
                    avgXp, hostelWaterMap.getOrDefault(code, 0.0), isMine));
        }

        // 3. Faculties Leaderboard — average XP per active resident (includes on-campus and Off-Campus)
        Map<String, int[]> facultyXpAndCount = new LinkedHashMap<>();
        Map<String, Double> facultyWaterMap = new LinkedHashMap<>();
        for (UserProfile p : profiles) {
            String fac = p.getFaculty();
            if (fac == null || fac.trim().isEmpty()) continue;
            String key = fac.trim().toUpperCase(Locale.ROOT);
            int[] agg = facultyXpAndCount.computeIfAbsent(key, k -> new int[]{0, 0});
            agg[0] += p.getTotalXp();
            agg[1] += 1;
            facultyWaterMap.put(key, facultyWaterMap.getOrDefault(key, 0.0) + p.getWaterSavedLiters());
        }
        String myFacultyKey = (currentUser != null && currentUser.getFaculty() != null)
                ? currentUser.getFaculty().trim().toUpperCase(Locale.ROOT) : "";
        facultyEntries.clear();
        List<String> sortedFaculties = new ArrayList<>(facultyXpAndCount.keySet());
        sortedFaculties.sort((a, b) -> {
            int[] aa = facultyXpAndCount.get(a);
            int[] bb = facultyXpAndCount.get(b);
            int avgA = aa[1] > 0 ? Math.round((float) aa[0] / aa[1]) : 0;
            int avgB = bb[1] > 0 ? Math.round((float) bb[0] / bb[1]) : 0;
            int cmp = Integer.compare(avgB, avgA);
            if (cmp != 0) return cmp;
            return Double.compare(facultyWaterMap.getOrDefault(b, 0.0), facultyWaterMap.getOrDefault(a, 0.0));
        });
        for (int i = 0; i < sortedFaculties.size(); i++) {
            String code = sortedFaculties.get(i);
            int[] agg = facultyXpAndCount.get(code);
            int avgXp = agg[1] > 0 ? Math.round((float) agg[0] / agg[1]) : 0;
            boolean isMine = !myFacultyKey.isEmpty() && myFacultyKey.equals(code);
            String label = isMine ? (code + " (Your Faculty)") : code;
            facultyEntries.add(new LeaderboardEntry(
                    i + 1, label, code, "FACULTY",
                    avgXp, facultyWaterMap.getOrDefault(code, 0.0), isMine));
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
                    .setPhotoUrls(getStrList(doc, Ticket.FIELD_PHOTO_URLS))
                    .setUpvoteCount(getInt(doc, Ticket.FIELD_UPVOTE_COUNT, 0))
                    .setUpvoterUids(getStrList(doc, Ticket.FIELD_UPVOTER_UIDS))
                    .setVerifierUids(getStrList(doc, Ticket.FIELD_VERIFIER_UIDS))
                    .setRequiredConfirmations(Math.max(1, getInt(doc, Ticket.FIELD_REQUIRED_CONFIRMATIONS, 2)))
                    .setContractorNote(getStr(doc, Ticket.FIELD_CONTRACTOR_NOTE, ""))
                    .setResolutionType(getStr(doc, Ticket.FIELD_RESOLUTION_TYPE, ""))
                    .setSeverity(Severity.resolve(getStr(doc, Ticket.FIELD_SEVERITY, "MEDIUM"), getInt(doc, Ticket.FIELD_SEVERITY_SCORE, 3)))
                    .setSeverityScore(getInt(doc, Ticket.FIELD_SEVERITY_SCORE, 3))
                    .setUrgentDispatch(Boolean.TRUE.equals(doc.getBoolean(Ticket.FIELD_URGENT_DISPATCH)))
                    .setStatus(TicketStatus.fromValue(getStr(doc, Ticket.FIELD_STATUS, "REPORTED")))
                    .setAssignedStaffUid(getStr(doc, Ticket.FIELD_ASSIGNED_STAFF_UID, ""))
                    .setAssignedStaffName(getStr(doc, Ticket.FIELD_ASSIGNED_STAFF_NAME, ""))
                    .setProofPhotoUrl(getStr(doc, Ticket.FIELD_PROOF_PHOTO_URL, ""));
            Timestamp created = doc.getTimestamp(Ticket.FIELD_CREATED_AT);
            Timestamp dispatched = doc.getTimestamp(Ticket.FIELD_DISPATCHED_AT);
            Timestamp repairStarted = doc.getTimestamp(Ticket.FIELD_REPAIR_STARTED_AT);
            Timestamp completed = doc.getTimestamp(Ticket.FIELD_COMPLETED_AT);
            Timestamp resolved = doc.getTimestamp(Ticket.FIELD_RESOLVED_AT);
            if (created != null) t.setCreatedAt(created.toDate());
            if (dispatched != null) t.setDispatchedAt(dispatched.toDate());
            if (repairStarted != null) t.setRepairStartedAt(repairStarted.toDate());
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

    /**
     * Pending repairs the signed-in user can still act on: leaves out repairs they already confirmed
     * and repairs assigned to them as staff, so the home banner does not keep asking for a vote
     * that has been cast.
     */
    public List<Ticket> getPendingVerificationTicketsToReview() {
        List<Ticket> result = new ArrayList<>();
        String uid = listeningUid;
        for (Ticket t : getPendingVerificationTickets()) {
            if (uid != null && (t.getVerifierUids().contains(uid) || uid.equals(t.getAssignedStaffUid()))) {
                continue;
            }
            result.add(t);
        }
        return result;
    }

    /** Returns all tickets submitted by the currently signed-in resident (newest first). */
    public List<Ticket> getCurrentUserTickets() {
        List<Ticket> result = new ArrayList<>();
        if (listeningUid == null || listeningUid.isEmpty()) return result;
        for (Ticket t : allTickets) {
            if (listeningUid.equals(t.getReporterUid())) {
                result.add(t);
            }
        }
        return result;
    }

    /** Returns active (non-resolved) tickets submitted by the currently signed-in resident. */
    public List<Ticket> getCurrentUserActiveTickets() {
        List<Ticket> result = new ArrayList<>();
        for (Ticket t : getCurrentUserTickets()) {
            if (t.getStatus() != TicketStatus.RESOLVED) {
                result.add(t);
            }
        }
        return result;
    }

    public List<Ticket> getActiveTicketsForZone(String zoneTag) {
        List<Ticket> result = new ArrayList<>();
        if (zoneTag == null || zoneTag.isEmpty()) return result;
        String target = CampusDirectory.normalizeZoneKey(zoneTag.toUpperCase(Locale.ROOT));
        for (Ticket t : allTickets) {
            if (t.getStatus() == TicketStatus.RESOLVED) continue;
            String z = t.getZone() != null ? CampusDirectory.normalizeZoneKey(t.getZone().toUpperCase(Locale.ROOT)) : "";
            if (target.equals(z)) {
                result.add(t);
            }
        }
        return result;
    }

    /**
     * Finds an existing open (non-RESOLVED) ticket for the same location so students can
     * upvote/append photos instead of creating duplicate tickets. Reports are per floor (one QR
     * per floor), so with no stall this matches any open ticket on that Building/Block/Floor.
     */
    @Nullable
    public Ticket findOpenTicketForStall(@Nullable String zone,
                                         @Nullable String block,
                                         @Nullable String floor,
                                         @Nullable String stallId) {
        if (zone == null || zone.trim().isEmpty()) {
            return null;
        }
        boolean perFloor = stallId == null || stallId.trim().isEmpty();
        String targetZone = CampusDirectory.normalizeZoneKey(zone);
        String targetUnit = CampusDirectory.canonicalUnitKey(block, floor, perFloor ? null : stallId);

        for (Ticket t : allTickets) {
            if (t.getStatus() == TicketStatus.RESOLVED) continue;
            String tz = CampusDirectory.normalizeZoneKey(t.getZone());
            String tUnit = CampusDirectory.canonicalUnitKey(t.getBlock(), t.getFloor(), perFloor ? null : t.getStallId());
            if (targetZone.equalsIgnoreCase(tz) && targetUnit.equals(tUnit)) {
                return t;
            }
        }
        return null;
    }

    /**
     * Upvotes an existing open ticket (+3 XP once per UID, blocked for original reporter),
     * auto-escalates to urgentDispatch at >= 3 upvotes, and optionally appends an extra photo or note.
     */
    public void upvoteTicket(@NonNull Context context,
                             @NonNull String ticketId,
                             @Nullable Uri optionalPhotoUri,
                             @Nullable OnSubmitCallback callback) {
        upvoteTicket(context, ticketId, optionalPhotoUri, null, callback);
    }

    public void upvoteTicket(@NonNull Context context,
                             @NonNull String ticketId,
                             @Nullable Uri optionalPhotoUri,
                             @Nullable String optionalAddOnNote,
                             @Nullable OnSubmitCallback callback) {
        ensureListening(context);
        FirebaseUser fbUser = FirebaseAuth.getInstance().getCurrentUser();
        String uid = (fbUser != null) ? fbUser.getUid() : LoginScreen.getCurrentUserId(context);
        if (uid == null || uid.isEmpty()) {
            if (callback != null) callback.onFailure("Please sign in first.");
            return;
        }

        if (optionalPhotoUri != null) {
            Context appCtx = context.getApplicationContext();
            ioExecutor.execute(() -> {
                try {
                    byte[] jpeg = ImageCompressor.compressForUpload(appCtx.getContentResolver(), optionalPhotoUri);
                    String path = "incident_photos/" + uid + "/" + System.currentTimeMillis() + ".jpg";
                    StorageReference ref = storage.getReference().child(path);
                    StorageMetadata meta = new StorageMetadata.Builder().setContentType("image/jpeg").build();
                    ref.putBytes(jpeg, meta)
                            .continueWithTask(task -> {
                                if (!task.isSuccessful()) throw task.getException();
                                return ref.getDownloadUrl();
                            })
                            .addOnSuccessListener(uri -> commitUpvoteTransaction(
                                    uid, ticketId, uri != null ? uri.toString() : null, optionalAddOnNote, callback))
                            .addOnFailureListener(err -> {
                                String fallbackRef = PhotoStore.saveFallback(db, uid, jpeg);
                                commitUpvoteTransaction(uid, ticketId,
                                        fallbackRef.isEmpty() ? null : fallbackRef, optionalAddOnNote, callback);
                            });
                } catch (Exception e) {
                    mainHandler.post(() -> commitUpvoteTransaction(uid, ticketId, null, optionalAddOnNote, callback));
                }
            });
        } else {
            commitUpvoteTransaction(uid, ticketId, null, optionalAddOnNote, callback);
        }
    }

    private void commitUpvoteTransaction(@NonNull String uid,
                                         @NonNull String ticketId,
                                         @Nullable String uploadedPhotoUrl,
                                         @Nullable String optionalAddOnNote,
                                         @Nullable OnSubmitCallback callback) {
        DocumentReference ticketRef = db.collection(COLLECTION_TICKETS).document(ticketId);
        db.<Void>runTransaction(transaction -> {
                    DocumentSnapshot snap = transaction.get(ticketRef);
                    if (!snap.exists()) {
                        throw new IllegalStateException("Ticket no longer exists.");
                    }
                    String status = getStr(snap, Ticket.FIELD_STATUS, "REPORTED");
                    if (TicketStatus.RESOLVED.name().equalsIgnoreCase(status)) {
                        throw new IllegalStateException("This ticket is already resolved.");
                    }
                    String reporterUid = getStr(snap, Ticket.FIELD_REPORTER_UID, "");
                    if (uid.equals(reporterUid)) {
                        throw new IllegalStateException("You reported this ticket — other residents can upvote to boost priority.");
                    }
                    List<String> upvoters = getStrList(snap, Ticket.FIELD_UPVOTER_UIDS);
                    if (upvoters.contains(uid)) {
                        throw new IllegalStateException("You have already upvoted this report.");
                    }
                    upvoters.add(uid);
                    int newCount = getInt(snap, Ticket.FIELD_UPVOTE_COUNT, 0) + 1;

                    Map<String, Object> updates = new HashMap<>();
                    updates.put(Ticket.FIELD_UPVOTER_UIDS, upvoters);
                    updates.put(Ticket.FIELD_UPVOTE_COUNT, newCount);
                    updates.put(Ticket.FIELD_UPDATED_AT, Timestamp.now());
                    if (newCount >= 3) {
                        updates.put(Ticket.FIELD_URGENT_DISPATCH, true);
                    }

                    if (optionalAddOnNote != null && !optionalAddOnNote.trim().isEmpty()) {
                        String existingDesc = getStr(snap, Ticket.FIELD_DESCRIPTION, "");
                        String addon = "• Resident update: " + optionalAddOnNote.trim();
                        String merged = existingDesc.isEmpty() ? addon : (existingDesc + "\n" + addon);
                        if (merged.length() > 800) {
                            merged = merged.substring(0, 800);
                        }
                        updates.put(Ticket.FIELD_DESCRIPTION, merged);
                    }

                    if (uploadedPhotoUrl != null && !uploadedPhotoUrl.trim().isEmpty()) {
                        List<String> photoUrls = getStrList(snap, Ticket.FIELD_PHOTO_URLS);
                        String primary = getStr(snap, Ticket.FIELD_PHOTO_URL, "");
                        if (photoUrls.isEmpty() && !primary.isEmpty()) {
                            photoUrls.add(primary);
                        }
                        if (photoUrls.size() < 3) {
                            photoUrls.add(uploadedPhotoUrl.trim());
                            updates.put(Ticket.FIELD_PHOTO_URLS, photoUrls);
                            if (primary.isEmpty()) {
                                updates.put(Ticket.FIELD_PHOTO_URL, photoUrls.get(0));
                            }
                        }
                    }

                    transaction.update(ticketRef, updates);
                    // KI-06: the +3 XP is written in the same transaction and cites this upvote
                    XpLedger.claim(transaction, db, uid, XpLedger.TYPE_UPVOTE, ticketId, XpLedger.XP_UPVOTE, 0.0);
                    return null;
                })
                .addOnSuccessListener(unused -> {
                    final int xpAward = XpLedger.XP_UPVOTE;
                    if (callback != null) {
                        callback.onSuccess(ticketId, xpAward, 0.0);
                    }
                })
                .addOnFailureListener(e -> {
                    if (callback != null) {
                        callback.onFailure(e.getLocalizedMessage() != null ? e.getLocalizedMessage() : "Could not upvote ticket.");
                    }
                });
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
     * Crowd verification (FR5.1):
     * - Blocks contractor self-verification and duplicate votes from the same UID.
     * - Smart 2-step verification: closes immediately to RESOLVED if the original reporter
     *   confirms OR if verifierUids.size() reaches requiredConfirmations (default 2).
     *   Otherwise stays PENDING_VERIFICATION while recording the vote (1/2 confirmed).
     * - Awards +5 XP to verifier on confirmation and credits real waterSavedLiters to the
     *   reporter when transitioning to RESOLVED (VERIFIED_FIX).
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

        DocumentReference ticketRef = db.collection(COLLECTION_TICKETS).document(ticketId);
        db.runTransaction(transaction -> {
                    DocumentSnapshot snap = transaction.get(ticketRef);
                    if (!snap.exists()) {
                        throw new IllegalStateException("This ticket no longer exists.");
                    }
                    String statusStr = getStr(snap, Ticket.FIELD_STATUS, "REPORTED");
                    if (!TicketStatus.PENDING_VERIFICATION.name().equalsIgnoreCase(statusStr)) {
                        throw new IllegalStateException("This repair is no longer pending verification.");
                    }
                    String assignedStaffUid = getStr(snap, Ticket.FIELD_ASSIGNED_STAFF_UID, "");
                    if (uid.equals(assignedStaffUid)) {
                        throw new IllegalStateException("Contractors cannot verify their own repair.");
                    }
                    List<String> verifierUids = getStrList(snap, Ticket.FIELD_VERIFIER_UIDS);
                    if (verifierUids.contains(uid)) {
                        throw new IllegalStateException("You have already verified this repair.");
                    }

                    Timestamp now = Timestamp.now();
                    String reporterUid = getStr(snap, Ticket.FIELD_REPORTER_UID, "");
                    int requiredConfirmations = Math.max(1, getInt(snap, Ticket.FIELD_REQUIRED_CONFIRMATIONS, 2));

                    if (confirmedFixed) {
                        verifierUids.add(uid);
                        boolean shouldResolve = uid.equals(reporterUid)
                                || verifierUids.size() >= requiredConfirmations;
                        String newStatus = shouldResolve
                                ? TicketStatus.RESOLVED.name()
                                : TicketStatus.PENDING_VERIFICATION.name();

                        Map<String, Object> historyEntry = new HashMap<>();
                        historyEntry.put("status", newStatus);
                        historyEntry.put("changedBy", uid);
                        historyEntry.put("changedAt", now);
                        historyEntry.put("note", shouldResolve
                                ? "Verified fixed by UM Resident"
                                : "Confirmed fixed (" + verifierUids.size() + "/" + requiredConfirmations + ")");

                        Map<String, Object> updates = new HashMap<>();
                        updates.put(Ticket.FIELD_STATUS, newStatus);
                        updates.put(Ticket.FIELD_VERIFIER_UIDS, verifierUids);
                        updates.put(Ticket.FIELD_UPDATED_AT, now);
                        updates.put(Ticket.FIELD_STATUS_HISTORY, FieldValue.arrayUnion(historyEntry));

                        double waterSaved = 0.0;
                        if (shouldResolve) {
                            String issueType = getStr(snap, Ticket.FIELD_ISSUE_TYPE, "");
                            Timestamp createdTs = snap.getTimestamp(Ticket.FIELD_CREATED_AT);
                            Timestamp completedTs = snap.getTimestamp(Ticket.FIELD_COMPLETED_AT);
                            waterSaved = WaterSavingsCalculator.calculateTicketWaterSaved(
                                    issueType,
                                    createdTs != null ? createdTs.toDate() : null,
                                    completedTs != null ? completedTs.toDate() : null,
                                    Ticket.RESOLUTION_VERIFIED_FIX);
                            updates.put(Ticket.FIELD_RESOLUTION_TYPE, Ticket.RESOLUTION_VERIFIED_FIX);
                            updates.put(Ticket.FIELD_RESOLVED_AT, now);
                            updates.put("estimatedWaterSavedLiters", waterSaved);
                        }
                        transaction.update(ticketRef, updates);
                        // KI-06: +5 XP and verificationsCount+1 in the same transaction, citing this vote
                        XpLedger.claim(transaction, db, uid, XpLedger.TYPE_VERIFY, ticketId, XpLedger.XP_VERIFY, 0.0);
                        return new VerifyOutcome(true, shouldResolve, reporterUid, waterSaved);
                    } else {
                        Map<String, Object> historyEntry = new HashMap<>();
                        historyEntry.put("status", TicketStatus.REPORTED.name());
                        historyEntry.put("changedBy", uid);
                        historyEntry.put("changedAt", now);
                        historyEntry.put("note", "Reopened by UM Resident: Still broken");

                        Map<String, Object> updates = new HashMap<>();
                        updates.put(Ticket.FIELD_STATUS, TicketStatus.REPORTED.name());
                        updates.put(Ticket.FIELD_VERIFIER_UIDS, Collections.emptyList());
                        updates.put(Ticket.FIELD_UPDATED_AT, now);
                        updates.put(Ticket.FIELD_URGENT_DISPATCH, true);
                        updates.put("reopenCount", FieldValue.increment(1));
                        // QA observation (TC-41): a reopened ticket goes back to the shared queue
                        // instead of staying with the technician whose fix did not hold.
                        updates.put(Ticket.FIELD_ASSIGNED_STAFF_UID, null);
                        updates.put(Ticket.FIELD_ASSIGNED_STAFF_NAME, null);
                        updates.put(Ticket.FIELD_DISPATCHED_AT, null);
                        updates.put(Ticket.FIELD_STATUS_HISTORY, FieldValue.arrayUnion(historyEntry));
                        transaction.update(ticketRef, updates);
                        return new VerifyOutcome(false, false, reporterUid, 0.0);
                    }
                })
                .addOnSuccessListener(outcome -> {
                    final int xpAward = outcome.confirmed ? XpLedger.XP_VERIFY : 0;
                    if (outcome.confirmed) {
                        checkAndAwardMilestoneBadges(uid);
                        // KI-07/KI-13: nobody writes to another user's profile any more. When the
                        // reporter is the one closing the ticket, claim the water credit now; otherwise
                        // the reporter's own app claims it (and the Water Saver badge) when it sees the
                        // ticket resolved, see claimPendingWaterCredits().
                        if (outcome.resolved && uid.equals(outcome.reporterUid)) {
                            claimWaterCredit(uid, ticketId);
                        }
                    }
                    if (callback != null) {
                        callback.onSuccessResult(outcome.confirmed, outcome.resolved, xpAward);
                    }
                })
                .addOnFailureListener(e -> {
                    if (callback != null) {
                        callback.onFailure(e.getLocalizedMessage() != null ? e.getLocalizedMessage() : "Could not update ticket.");
                    }
                });
    }

    private static final class VerifyOutcome {
        final boolean confirmed;
        final boolean resolved;
        final String reporterUid;
        final double waterSaved;

        VerifyOutcome(boolean confirmed, boolean resolved, String reporterUid, double waterSaved) {
            this.confirmed = confirmed;
            this.resolved = resolved;
            this.reporterUid = reporterUid;
            this.waterSaved = waterSaved;
        }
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
                locBuilder.append(" • ").append(Ticket.formatStallLabel(stall));
            }
            String location = locBuilder.toString();

            Timestamp createdTs = doc.getTimestamp("createdAt");
            long createdMs = (createdTs != null) ? createdTs.toDate().getTime() : 0L;
            String relativeTime = (createdMs > 0)
                    ? DateUtils.getRelativeTimeSpanString(createdMs, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()
                    : "Just now";

            // +10 for the report, +5 more only if the reporter confirmed the fix themselves
            int xp = XpLedger.XP_REPORT
                    + (getStrList(doc, Ticket.FIELD_VERIFIER_UIDS).contains(myUid) ? XpLedger.XP_VERIFY : 0);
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
        Map<String, Set<String>> distinctBrokenUnitsByZone = new HashMap<>();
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

            String normalizedKey = CampusDirectory.normalizeZoneKey(zone);
            activeCounts.put(normalizedKey, activeCounts.getOrDefault(normalizedKey, 0) + 1);

            String unitKey = CampusDirectory.canonicalUnitKey(
                    getStr(doc, Ticket.FIELD_BLOCK, ""),
                    getStr(doc, Ticket.FIELD_FLOOR, ""),
                    getStr(doc, Ticket.FIELD_STALL_ID, ""));
            distinctBrokenUnitsByZone.computeIfAbsent(normalizedKey, k -> new HashSet<>()).add(unitKey);

            boolean urgent = Boolean.TRUE.equals(doc.getBoolean("urgentDispatch"))
                    || "CRITICAL".equalsIgnoreCase(getStr(doc, "severity", ""));
            if (urgent) {
                urgentByZone.put(normalizedKey, true);
            }
        }
        this.pendingVerificationCount = pendingVerif;

        facilities.clear();
        for (CampusDirectory.CampusZone z : CampusDirectory.getAllZones()) {
            Set<String> brokenUnits = distinctBrokenUnitsByZone.get(z.getTag());
            int distinctBroken = brokenUnits != null ? brokenUnits.size() : 0;
            facilities.add(buildFacility(
                    z.getId(), z.getName(), z.getCategory(), z.getTag(), z.getTotalUnits(),
                    activeCounts, distinctBroken, urgentByZone, z.getLat(), z.getLng()));
        }
    }

    private RestroomFacility buildFacility(String id, String name, String category, String tag, int total,
                                           Map<String, Integer> activeCounts, int distinctBrokenUnits,
                                           Map<String, Boolean> urgentByZone, double lat, double lng) {
        int active = activeCounts.getOrDefault(tag, 0);
        int operational = Math.max(0, total - distinctBrokenUnits);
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
                severity, severityScore, urgentDispatch, (List<Uri>) null, callback);
    }

    /**
     * Backward-compatible single-photo overload.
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
        List<Uri> uris = primaryPhotoUri != null ? Collections.singletonList(primaryPhotoUri) : null;
        submitIncidentReport(context, zone, block, floor, stallId, issueType, description,
                severity, severityScore, urgentDispatch, uris, callback);
    }

    /**
     * Submits a restroom incident report to Firestore `tickets` with up to 3 compressed photos,
     * awards +10 XP & increments `reportsCount` on submission, and stores `estimatedWaterSavedLiters`
     * using fault-aware flow rates (actual `waterSavedLiters` is credited to the reporter when RESOLVED).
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
                                     @Nullable List<Uri> photoUris,
                                     @Nullable OnSubmitCallback callback) {
        submitIncidentReport(context, zone, block, floor, stallId, issueType, description,
                severity, severityScore, urgentDispatch, photoUris, null, callback);
    }

    /**
     * As above, plus optional extra ticket fields such as the AI engine and whether Gemini actually
     * checked the photo ("aiEngine", "aiPhotoVerified", "aiConfidence"; KI-02).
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
                                     @Nullable List<Uri> photoUris,
                                     @Nullable Map<String, Object> extraFields,
                                     @Nullable OnSubmitCallback callback) {
        ensureListening(context);

        FirebaseUser fbUser = FirebaseAuth.getInstance().getCurrentUser();
        String uid = (fbUser != null) ? fbUser.getUid() : LoginScreen.getCurrentUserId(context);
        if (uid == null || uid.isEmpty()) {
            if (callback != null) callback.onFailure("Please sign in first to submit a report.");
            return;
        }

        List<Uri> boundedUris = new ArrayList<>();
        if (photoUris != null) {
            for (Uri u : photoUris) {
                if (u != null && boundedUris.size() < 3) {
                    boundedUris.add(u);
                }
            }
        }

        if (!boundedUris.isEmpty()) {
            Context appCtx = context.getApplicationContext();
            List<String> uploadedUrls = new ArrayList<>();
            uploadPhotoAtIndex(appCtx, uid, boundedUris, 0, uploadedUrls, () ->
                    writeIncidentTicketToFirestore(
                            uid, zone, block, floor, stallId, issueType, description,
                            severity, severityScore, urgentDispatch, uploadedUrls, extraFields, callback));
        } else {
            writeIncidentTicketToFirestore(
                    uid, zone, block, floor, stallId, issueType, description,
                    severity, severityScore, urgentDispatch, Collections.emptyList(), extraFields, callback);
        }
    }

    private void uploadPhotoAtIndex(@NonNull Context appCtx,
                                    @NonNull String uid,
                                    @NonNull List<Uri> uris,
                                    int index,
                                    @NonNull List<String> uploadedUrls,
                                    @NonNull Runnable onAllFinished) {
        if (index >= uris.size()) {
            mainHandler.post(onAllFinished);
            return;
        }
        Uri uri = uris.get(index);
        ioExecutor.execute(() -> {
            try {
                byte[] jpeg = ImageCompressor.compressForUpload(appCtx.getContentResolver(), uri);
                if (storageUnavailableThisSession) {
                    String fallbackRef = PhotoStore.saveFallback(db, uid, jpeg);
                    if (!fallbackRef.isEmpty()) {
                        uploadedUrls.add(fallbackRef);
                    }
                    uploadPhotoAtIndex(appCtx, uid, uris, index + 1, uploadedUrls, onAllFinished);
                    return;
                }
                String path = "incident_photos/" + uid + "/" + System.currentTimeMillis() + "_" + index + ".jpg";
                StorageReference ref = storage.getReference().child(path);
                StorageMetadata meta = new StorageMetadata.Builder().setContentType("image/jpeg").build();
                ref.putBytes(jpeg, meta)
                        .continueWithTask(task -> {
                            if (!task.isSuccessful()) throw task.getException();
                            return ref.getDownloadUrl();
                        })
                        .addOnSuccessListener(downloadUri -> {
                            if (downloadUri != null) {
                                uploadedUrls.add(downloadUri.toString());
                            }
                            uploadPhotoAtIndex(appCtx, uid, uris, index + 1, uploadedUrls, onAllFinished);
                        })
                        .addOnFailureListener(e -> {
                            // KI-03: every photo (not only the first) goes to its own ticketPhotos
                            // document; the ticket keeps a short reference instead of ~17 KB of base64.
                            Log.w(TAG, "Storage unavailable, saving photo to ticketPhotos: " + e.getMessage());
                            if (isStorageMissing(e)) {
                                storageUnavailableThisSession = true;
                            }
                            String fallbackRef = PhotoStore.saveFallback(db, uid, jpeg);
                            if (!fallbackRef.isEmpty()) {
                                uploadedUrls.add(fallbackRef);
                            }
                            uploadPhotoAtIndex(appCtx, uid, uris, index + 1, uploadedUrls, onAllFinished);
                        });
            } catch (Exception e) {
                Log.w(TAG, "Photo compression failed at index " + index + ": " + e.getMessage());
                uploadPhotoAtIndex(appCtx, uid, uris, index + 1, uploadedUrls, onAllFinished);
            }
        });
    }

    private static boolean isStorageMissing(@Nullable Exception e) {
        if (!(e instanceof StorageException)) return false;
        int code = ((StorageException) e).getErrorCode();
        return code == StorageException.ERROR_OBJECT_NOT_FOUND
                || code == StorageException.ERROR_BUCKET_NOT_FOUND
                || code == StorageException.ERROR_PROJECT_NOT_FOUND;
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
                                                List<String> photoUrls,
                                                @Nullable Map<String, Object> extraFields,
                                                @Nullable OnSubmitCallback callback) {
        double flowRateLpm = WaterSavingsCalculator.flowRateForIssue(issueType);
        double estimatedWaterSaved = WaterSavingsCalculator.calculateWaterSavedLiters(flowRateLpm, 1.0);
        final int xpAward = XpLedger.XP_REPORT;

        String primaryPhotoUrl = (photoUrls != null && !photoUrls.isEmpty()) ? photoUrls.get(0) : "";
        List<String> safePhotoUrls = photoUrls != null ? new ArrayList<>(photoUrls) : new ArrayList<>();

        Timestamp now = Timestamp.now();
        Map<String, Object> initialHistory = new HashMap<>();
        initialHistory.put("status", "REPORTED");
        initialHistory.put("changedBy", uid);
        initialHistory.put("changedAt", now);

        Map<String, Object> ticketData = new HashMap<>();
        ticketData.put(Ticket.FIELD_REPORTER_UID, uid);
        ticketData.put(Ticket.FIELD_ZONE, zone);
        ticketData.put(Ticket.FIELD_BLOCK, block);
        ticketData.put(Ticket.FIELD_FLOOR, floor);
        ticketData.put(Ticket.FIELD_STALL_ID, stallId);
        ticketData.put(Ticket.FIELD_ISSUE_TYPE, issueType);
        ticketData.put(Ticket.FIELD_DESCRIPTION, description);
        ticketData.put(Ticket.FIELD_PHOTO_URL, primaryPhotoUrl);
        ticketData.put(Ticket.FIELD_PHOTO_URLS, safePhotoUrls);
        ticketData.put(Ticket.FIELD_UPVOTE_COUNT, 0);
        ticketData.put(Ticket.FIELD_UPVOTER_UIDS, Collections.emptyList());
        ticketData.put(Ticket.FIELD_VERIFIER_UIDS, Collections.emptyList());
        ticketData.put(Ticket.FIELD_REQUIRED_CONFIRMATIONS, 2);
        ticketData.put(Ticket.FIELD_SEVERITY, severity);
        ticketData.put(Ticket.FIELD_SEVERITY_SCORE, severityScore);
        ticketData.put(Ticket.FIELD_URGENT_DISPATCH, urgentDispatch);
        ticketData.put(Ticket.FIELD_STATUS, "REPORTED");
        ticketData.put("estimatedWaterSavedLiters", estimatedWaterSaved);
        ticketData.put(Ticket.FIELD_CREATED_AT, now);
        ticketData.put(Ticket.FIELD_UPDATED_AT, now);
        ticketData.put(Ticket.FIELD_STATUS_HISTORY, Collections.singletonList(initialHistory));
        if (extraFields != null) {
            for (Map.Entry<String, Object> extra : extraFields.entrySet()) {
                if (!ticketData.containsKey(extra.getKey())) {
                    ticketData.put(extra.getKey(), extra.getValue());
                }
            }
        }

        // KI-06: the ticket, its +10 XP ledger entry and reportsCount+1 are one atomic batch,
        // so the security rules can check that the XP really belongs to this new ticket.
        DocumentReference docRef = db.collection(COLLECTION_TICKETS).document();
        WriteBatch batch = db.batch();
        batch.set(docRef, ticketData);
        XpLedger.claim(batch, db, uid, XpLedger.TYPE_REPORT, docRef.getId(), xpAward, 0.0);
        batch.commit()
                .addOnSuccessListener(unused -> {
                    checkAndAwardMilestoneBadges(uid);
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

    /**
     * Awards milestone badges to the signed-in user, one ledger entry per badge (KI-06/KI-13):
     * - first_drop (+25 XP at >= 1 report)
     * - quick_reporter (+50 XP at >= 5 reports)
     * - water_saver (+100 XP at >= 500 L water saved)
     * Each badge is its own transaction, so the rules can check its single XP amount and condition.
     * Only ever called for the current user: the rules refuse writes to anyone else's profile.
     */
    private void checkAndAwardMilestoneBadges(@NonNull String uid) {
        if (uid.isEmpty()) return;
        FirebaseUser fbUser = FirebaseAuth.getInstance().getCurrentUser();
        if (fbUser == null || !uid.equals(fbUser.getUid())) return;
        DocumentReference userRef = db.collection(COLLECTION_USERS).document(uid);
        userRef.get().addOnSuccessListener(snap -> {
            if (snap == null || !snap.exists()) return;
            String badge = XpLedger.nextEarnedBadge(
                    getInt(snap, LoginScreen.KEY_REPORTS_COUNT, 0),
                    getDouble(snap, LoginScreen.KEY_WATER_SAVED, 0.0),
                    getStrList(snap, XpLedger.FIELD_UNLOCKED_BADGES));
            if (badge == null) return;
            db.<Boolean>runTransaction(transaction -> {
                        DocumentSnapshot fresh = transaction.get(userRef);
                        DocumentSnapshot event = transaction.get(XpLedger.eventRef(db, uid, XpLedger.TYPE_BADGE, badge));
                        if (event.exists() || getStrList(fresh, XpLedger.FIELD_UNLOCKED_BADGES).contains(badge)) {
                            return false;
                        }
                        XpLedger.claim(transaction, db, uid, XpLedger.TYPE_BADGE, badge, XpLedger.xpForBadge(badge), 0.0);
                        return true;
                    })
                    // one badge per round; check again for the next one only if this one was granted
                    // (otherwise an already-logged badge would make this loop forever)
                    .addOnSuccessListener(granted -> {
                        if (Boolean.TRUE.equals(granted)) checkAndAwardMilestoneBadges(uid);
                    })
                    .addOnFailureListener(e -> Log.w(TAG, "Milestone badge " + badge + " failed: " + e.getMessage()));
        });
    }

    /**
     * KI-13: when one of my tickets has been verified as fixed by other residents, credit its water
     * saved to my own profile (and then check the Water Saver badge). The closing resident can no
     * longer write to my profile, so the reporter's app does it, once per ticket.
     */
    private void claimPendingWaterCredits(@NonNull String uid, @NonNull List<DocumentSnapshot> myTickets) {
        FirebaseUser fbUser = FirebaseAuth.getInstance().getCurrentUser();
        if (fbUser == null || !uid.equals(fbUser.getUid())) return;
        for (DocumentSnapshot doc : myTickets) {
            if (doc.getMetadata().hasPendingWrites()) continue;
            if (!TicketStatus.RESOLVED.name().equalsIgnoreCase(getStr(doc, Ticket.FIELD_STATUS, ""))) continue;
            if (!Ticket.RESOLUTION_VERIFIED_FIX.equalsIgnoreCase(getStr(doc, Ticket.FIELD_RESOLUTION_TYPE, ""))) continue;
            if (getDouble(doc, "estimatedWaterSavedLiters", 0.0) <= 0.0) continue;
            if (!uid.equals(getStr(doc, Ticket.FIELD_REPORTER_UID, ""))) continue;
            claimWaterCredit(uid, doc.getId());
        }
    }

    private void claimWaterCredit(@NonNull String uid, @NonNull String ticketId) {
        synchronized (waterClaimAttempted) {
            if (!waterClaimAttempted.add(ticketId)) return;
        }
        DocumentReference ticketRef = db.collection(COLLECTION_TICKETS).document(ticketId);
        DocumentReference eventRef = XpLedger.eventRef(db, uid, XpLedger.TYPE_WATER, ticketId);
        db.<Boolean>runTransaction(transaction -> {
                    DocumentSnapshot event = transaction.get(eventRef);
                    if (event.exists()) return false;
                    DocumentSnapshot ticket = transaction.get(ticketRef);
                    double liters = getDouble(ticket, "estimatedWaterSavedLiters", 0.0);
                    if (liters <= 0.0) return false;
                    XpLedger.claim(transaction, db, uid, XpLedger.TYPE_WATER, ticketId, 0, liters);
                    return true;
                })
                .addOnSuccessListener(credited -> {
                    if (Boolean.TRUE.equals(credited)) {
                        Log.i(TAG, "Credited water saved for ticket " + ticketId);
                        checkAndAwardMilestoneBadges(uid);
                    }
                })
                .addOnFailureListener(e -> Log.w(TAG, "Water credit for " + ticketId + " failed: " + e.getMessage()));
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
            boolean matchesCategory;
            if (categoryFilter == null || categoryFilter.isEmpty() || "ALL".equalsIgnoreCase(categoryFilter)) {
                matchesCategory = true;
            } else if ("ISSUES".equalsIgnoreCase(categoryFilter)) {
                matchesCategory = f.getReportCount() > 0 || !"OPERATIONAL".equalsIgnoreCase(f.getStatus());
            } else {
                matchesCategory = f.getCategory().equalsIgnoreCase(categoryFilter);
            }

            boolean matchesQuery = q.isEmpty()
                    || f.getName().toLowerCase(Locale.ROOT).contains(q)
                    || f.getLocationTag().toLowerCase(Locale.ROOT).contains(q);

            if (matchesCategory && matchesQuery) {
                filtered.add(f);
            }
        }

        // Always bubble Urgent issues first, then Active issues, then Healthy zones
        filtered.sort((a, b) -> {
            int pa = facilityStatusPriority(a.getStatus());
            int pb = facilityStatusPriority(b.getStatus());
            if (pa != pb) return Integer.compare(pa, pb);
            return Integer.compare(b.getReportCount(), a.getReportCount());
        });
        return filtered;
    }

    private int facilityStatusPriority(String status) {
        if ("URGENT_OVERFLOW".equalsIgnoreCase(status)) return 0;
        if ("MINOR_LEAK".equalsIgnoreCase(status)) return 1;
        return 2;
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

    private List<String> getStrList(DocumentSnapshot doc, String key) {
        List<String> result = new ArrayList<>();
        Object raw = doc.get(key);
        if (raw instanceof List<?>) {
            for (Object item : (List<?>) raw) {
                if (item != null) {
                    String s = item.toString().trim();
                    if (!s.isEmpty()) result.add(s);
                }
            }
        }
        return result;
    }
}
