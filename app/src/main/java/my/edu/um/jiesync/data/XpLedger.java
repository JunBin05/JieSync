package my.edu.um.jiesync.data;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.Transaction;
import com.google.firebase.firestore.WriteBatch;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import my.edu.um.jiesync.ui.LoginScreen;

/**
 * KI-06 / KI-07 / KI-13: XP and water-saved integrity without Cloud Functions.
 *
 * Every change to xp, waterSavedLiters, reportsCount, verificationsCount or unlockedBadges on
 * users/{uid} is written in the same batch or transaction as a new, immutable ledger document
 * xpEvents/{uid}_{type}_{ref}. firestore.rules then checks, with getAfter(), that
 *   - the ledger entry is new (so each ticket or badge can be claimed once),
 *   - it belongs to the signed-in user and has the fixed amount for its type
 *     (report +10, upvote +3, verify +5, badges 25/50/100, water = the ticket's own estimate),
 *   - the ticket really shows the action (reporter, upvoter, verifier, or resolved for water),
 *   - and the profile changed by exactly that amount.
 * Nobody can write to another user's profile any more, and a user cannot set their own XP freely.
 */
public final class XpLedger {

    public static final String TYPE_REPORT = "report";
    public static final String TYPE_UPVOTE = "upvote";
    public static final String TYPE_VERIFY = "verify";
    public static final String TYPE_WATER = "water";
    public static final String TYPE_BADGE = "badge";

    public static final int XP_REPORT = 10;
    public static final int XP_UPVOTE = 3;
    public static final int XP_VERIFY = 5;

    public static final String BADGE_FIRST_DROP = "first_drop";
    public static final String BADGE_QUICK_REPORTER = "quick_reporter";
    public static final String BADGE_WATER_SAVER = "water_saver";

    public static final String FIELD_UNLOCKED_BADGES = "unlockedBadges";
    public static final String FIELD_LAST_XP_EVENT = "lastXpEvent";

    private XpLedger() {
    }

    @NonNull
    public static String eventId(@NonNull String uid, @NonNull String type, @NonNull String ref) {
        return uid + "_" + type + "_" + ref;
    }

    @NonNull
    static DocumentReference eventRef(@NonNull FirebaseFirestore db, @NonNull String uid,
                                      @NonNull String type, @NonNull String ref) {
        return db.collection(DataManager.COLLECTION_XP_EVENTS).document(eventId(uid, type, ref));
    }

    public static int xpForBadge(@NonNull String badge) {
        switch (badge) {
            case BADGE_FIRST_DROP: return 25;
            case BADGE_QUICK_REPORTER: return 50;
            case BADGE_WATER_SAVER: return 100;
            default: return 0;
        }
    }

    /** The first badge the user has earned but not yet been given, or null. Same thresholds as the rules. */
    @Nullable
    public static String nextEarnedBadge(int reportsCount, double waterSavedLiters, @NonNull List<String> unlocked) {
        if (reportsCount >= 1 && !unlocked.contains(BADGE_FIRST_DROP)) return BADGE_FIRST_DROP;
        if (reportsCount >= 5 && !unlocked.contains(BADGE_QUICK_REPORTER)) return BADGE_QUICK_REPORTER;
        if (waterSavedLiters >= 500.0 && !unlocked.contains(BADGE_WATER_SAVER)) return BADGE_WATER_SAVER;
        return null;
    }

    @NonNull
    static Map<String, Object> eventData(@NonNull String uid, @NonNull String type, @NonNull String ref,
                                         int xp, double liters) {
        Map<String, Object> event = new HashMap<>();
        event.put("uid", uid);
        event.put("type", type);
        event.put("ref", ref);
        event.put("xp", xp);
        event.put("liters", liters);
        event.put("createdAt", FieldValue.serverTimestamp());
        return event;
    }

    /** The users/{uid} update that matches one ledger entry. */
    @NonNull
    static Map<String, Object> profileUpdate(@NonNull String uid, @NonNull String type, @NonNull String ref,
                                             int xp, double liters) {
        Map<String, Object> updates = new HashMap<>();
        updates.put(FIELD_LAST_XP_EVENT, eventId(uid, type, ref));
        if (xp != 0) updates.put(LoginScreen.KEY_XP, FieldValue.increment(xp));
        if (liters != 0.0) updates.put(LoginScreen.KEY_WATER_SAVED, FieldValue.increment(liters));
        if (TYPE_REPORT.equals(type)) updates.put(LoginScreen.KEY_REPORTS_COUNT, FieldValue.increment(1));
        if (TYPE_VERIFY.equals(type)) updates.put(LoginScreen.KEY_VERIFICATIONS_COUNT, FieldValue.increment(1));
        if (TYPE_BADGE.equals(type)) updates.put(FIELD_UNLOCKED_BADGES, FieldValue.arrayUnion(ref));
        return updates;
    }

    static void claim(@NonNull Transaction transaction, @NonNull FirebaseFirestore db, @NonNull String uid,
                      @NonNull String type, @NonNull String ref, int xp, double liters) {
        transaction.set(eventRef(db, uid, type, ref), eventData(uid, type, ref, xp, liters));
        transaction.update(db.collection("users").document(uid), profileUpdate(uid, type, ref, xp, liters));
    }

    static void claim(@NonNull WriteBatch batch, @NonNull FirebaseFirestore db, @NonNull String uid,
                      @NonNull String type, @NonNull String ref, int xp, double liters) {
        batch.set(eventRef(db, uid, type, ref), eventData(uid, type, ref, xp, liters));
        batch.update(db.collection("users").document(uid), profileUpdate(uid, type, ref, xp, liters));
    }
}
