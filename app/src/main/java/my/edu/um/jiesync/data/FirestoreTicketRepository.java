package my.edu.um.jiesync.data;

import android.net.Uri;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.google.android.gms.tasks.Task;
import com.google.firebase.Timestamp;
import com.google.firebase.firestore.DocumentReference;
import com.google.firebase.firestore.DocumentSnapshot;
import com.google.firebase.firestore.FieldValue;
import com.google.firebase.firestore.FirebaseFirestore;
import com.google.firebase.firestore.ListenerRegistration;
import com.google.firebase.firestore.WriteBatch;
import com.google.firebase.storage.FirebaseStorage;
import com.google.firebase.storage.StorageMetadata;
import com.google.firebase.storage.StorageReference;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;


/**
 * Module 4 backend on Firebase:
 *  - Firestore "tickets" collection with live snapshot listeners (real-time status sync)
 *  - transactions so two staff members can't accept the same ticket at once
 *  - Cloud Storage for proof-of-repair photos (proof_photos/{ticketId}/...)
 *
 * Push notifications are NOT sent from here: a Cloud Function (functions/index.js) watches
 * tickets/{id} and notifies the reporter whenever "status" changes (FR4.3).
 */
public class FirestoreTicketRepository implements TicketRepository {

    private static final String PROOF_PHOTO_FOLDER = "proof_photos";

    private static final List<String> ACTIVE_STATUSES = Arrays.asList(
            TicketStatus.REPORTED.name(),
            TicketStatus.DISPATCHED.name(),
            TicketStatus.IN_REPAIR.name(),
            TicketStatus.PENDING_VERIFICATION.name());

    private final FirebaseFirestore db = FirebaseFirestore.getInstance();
    private final FirebaseStorage storage = FirebaseStorage.getInstance();

    public FirestoreTicketRepository() {
        storage.setMaxUploadRetryTimeMillis(4000L);
        storage.setMaxOperationRetryTimeMillis(4000L);
    }

    // ---- FR4.1: live queue -----------------------------------------------------------------

    @Override
    public Subscription listenToActiveTickets(@NonNull QueueListener listener) {
        // Simple "whereIn" query with no orderBy: needs no composite index.
        // Sorting is done on the phone (TicketSorter) so staff can switch order instantly.
        ListenerRegistration registration = db.collection(Ticket.COLLECTION)
                .whereIn(Ticket.FIELD_STATUS, ACTIVE_STATUSES)
                .addSnapshotListener((snapshot, error) -> {
                    if (error != null) {
                        listener.onError(error);
                        return;
                    }
                    if (snapshot == null) {
                        return;
                    }
                    List<Ticket> tickets = new ArrayList<>();
                    for (DocumentSnapshot doc : snapshot.getDocuments()) {
                        tickets.add(fromSnapshot(doc));
                    }
                    listener.onTicketsChanged(tickets);
                });
        return registration::remove;
    }

    @Override
    public Subscription listenToResolvedTodayCount(@NonNull CountListener listener) {
        Calendar startOfToday = Calendar.getInstance();
        startOfToday.set(Calendar.HOUR_OF_DAY, 0);
        startOfToday.set(Calendar.MINUTE, 0);
        startOfToday.set(Calendar.SECOND, 0);
        startOfToday.set(Calendar.MILLISECOND, 0);

        // Single-field range filter (auto-indexed). Status is checked on the phone in case a
        // ticket was reopened after being resolved.
        ListenerRegistration registration = db.collection(Ticket.COLLECTION)
                .whereGreaterThanOrEqualTo(Ticket.FIELD_RESOLVED_AT, new Timestamp(startOfToday.getTime()))
                .addSnapshotListener((snapshot, error) -> {
                    if (snapshot == null) {
                        return; // errors are already reported by the main queue listener
                    }
                    int count = 0;
                    for (DocumentSnapshot doc : snapshot.getDocuments()) {
                        if (TicketStatus.fromValue(asString(doc.get(Ticket.FIELD_STATUS))) == TicketStatus.RESOLVED) {
                            count++;
                        }
                    }
                    listener.onCountChanged(count);
                });
        return registration::remove;
    }

    // ---- FR4.2: status updates ---------------------------------------------------------------

    @Override
    public void advanceStatus(@NonNull String ticketId, @NonNull TicketStatus expectedStatus,
                              @NonNull String staffUid, @NonNull String staffName,
                              @NonNull Callback callback) {
        advanceStatus(ticketId, expectedStatus, staffUid, staffName, false, callback);
    }

    @Override
    public void advanceStatus(@NonNull String ticketId, @NonNull TicketStatus expectedStatus,
                              @NonNull String staffUid, @NonNull String staffName, boolean isAdmin,
                              @NonNull Callback callback) {
        if (!expectedStatus.canStaffAdvance() || expectedStatus.requiresProofPhoto()) {
            callback.onFailure(new IllegalArgumentException(
                    "Staff can't move a ticket from " + expectedStatus.getLabel() + " without a proof photo."));
            return;
        }

        DocumentReference ticketRef = db.collection(Ticket.COLLECTION).document(ticketId);
        db.<Void>runTransaction(transaction -> {
                    DocumentSnapshot snapshot = transaction.get(ticketRef);
                    TicketStatus next = requireStatus(snapshot, expectedStatus).next();

                    if (expectedStatus == TicketStatus.DISPATCHED && !isAdmin) {
                        String assignedUid = asString(snapshot.get(Ticket.FIELD_ASSIGNED_STAFF_UID));
                        if (assignedUid != null && !assignedUid.trim().isEmpty() && !staffUid.equals(assignedUid)) {
                            throw new TicketUpdateException("This ticket is assigned to another technician.");
                        }
                    }

                    Map<String, Object> updates = statusChange(next, staffUid);
                    if (next == TicketStatus.DISPATCHED) {
                        updates.put(Ticket.FIELD_ASSIGNED_STAFF_UID, staffUid);
                        updates.put(Ticket.FIELD_ASSIGNED_STAFF_NAME, staffName);
                        updates.put(Ticket.FIELD_DISPATCHED_AT, FieldValue.serverTimestamp());
                    } else if (next == TicketStatus.IN_REPAIR) {
                        updates.put(Ticket.FIELD_REPAIR_STARTED_AT, FieldValue.serverTimestamp());
                    }
                    transaction.update(ticketRef, updates);
                    return null;
                })
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(callback::onFailure);
    }

    @Override
    public void completeWithProof(@NonNull String ticketId, @NonNull byte[] jpegBytes,
                                  @NonNull String staffUid, @NonNull String staffName,
                                  @NonNull Callback callback) {
        completeWithProof(ticketId, jpegBytes, staffUid, staffName, null, false, callback);
    }

    @Override
    public void completeWithProof(@NonNull String ticketId, @NonNull byte[] jpegBytes,
                                  @NonNull String staffUid, @NonNull String staffName,
                                  @Nullable String contractorNote, boolean isAdmin,
                                  @NonNull Callback callback) {
        DocumentReference ticketRef = db.collection(Ticket.COLLECTION).document(ticketId);
        StorageReference photoRef = storage.getReference()
                .child(PROOF_PHOTO_FOLDER)
                .child(ticketId)
                .child("proof_" + System.currentTimeMillis() + ".jpg");
        StorageMetadata metadata = new StorageMetadata.Builder()
                .setContentType("image/jpeg")
                .setCustomMetadata("ticketId", ticketId)
                .setCustomMetadata("uploadedBy", staffUid)
                .build();

        // 1) Try Cloud Storage -> 2) fallback to compact Firestore data-URI if Storage bucket isn't enabled -> 3) update ticket transaction
        photoRef.putBytes(jpegBytes, metadata)
                .continueWithTask(upload -> {
                    throwIfFailed(upload);
                    return photoRef.getDownloadUrl();
                })
                .addOnSuccessListener(downloadUrl -> commitProofTransaction(ticketRef, downloadUrl.toString(), staffUid, contractorNote, isAdmin, callback))
                .addOnFailureListener(storageErr -> {
                    // KI-03: keep the photo out of the ticket document (see PhotoStore)
                    String fallbackRef = PhotoStore.saveFallback(db, staffUid, jpegBytes);
                    if (fallbackRef.isEmpty()) {
                        callback.onFailure(storageErr);
                        return;
                    }
                    commitProofTransaction(ticketRef, fallbackRef, staffUid, contractorNote, isAdmin, callback);
                });
    }

    private void commitProofTransaction(@NonNull DocumentReference ticketRef,
                                        @NonNull String proofUrlOrDataUri,
                                        @NonNull String staffUid,
                                        @Nullable String contractorNote,
                                        boolean isAdmin,
                                        @NonNull Callback callback) {
        db.<Void>runTransaction(transaction -> {
                    DocumentSnapshot snapshot = transaction.get(ticketRef);
                    requireStatus(snapshot, TicketStatus.IN_REPAIR);

                    if (!isAdmin) {
                        String assignedUid = asString(snapshot.get(Ticket.FIELD_ASSIGNED_STAFF_UID));
                        if (assignedUid != null && !assignedUid.trim().isEmpty() && !staffUid.equals(assignedUid)) {
                            throw new TicketUpdateException("Only the assigned technician can complete this repair.");
                        }
                    }

                    Map<String, Object> updates = statusChange(TicketStatus.PENDING_VERIFICATION, staffUid);
                    updates.put(Ticket.FIELD_PROOF_PHOTO_URL, proofUrlOrDataUri);
                    updates.put(Ticket.FIELD_COMPLETED_AT, FieldValue.serverTimestamp());
                    if (contractorNote != null && !contractorNote.trim().isEmpty()) {
                        updates.put(Ticket.FIELD_CONTRACTOR_NOTE, contractorNote.trim());
                    }
                    transaction.update(ticketRef, updates);
                    return null;
                })
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(callback::onFailure);
    }

    @Override
    public void assignToStaff(@NonNull String ticketId, @NonNull TicketStatus expectedStatus,
                              @NonNull String adminUid, @NonNull String assigneeUid,
                              @NonNull String assigneeName, @NonNull Callback callback) {
        if (expectedStatus != TicketStatus.REPORTED
                && expectedStatus != TicketStatus.DISPATCHED
                && expectedStatus != TicketStatus.IN_REPAIR) {
            callback.onFailure(new IllegalArgumentException(
                    "A " + expectedStatus.getLabel() + " ticket can't be assigned."));
            return;
        }
        DocumentReference ticketRef = db.collection(Ticket.COLLECTION).document(ticketId);
        db.<Void>runTransaction(transaction -> {
                    DocumentSnapshot snapshot = transaction.get(ticketRef);
                    requireStatus(snapshot, expectedStatus);

                    Map<String, Object> updates;
                    if (expectedStatus == TicketStatus.REPORTED) {
                        updates = statusChange(TicketStatus.DISPATCHED, adminUid);
                        updates.put(Ticket.FIELD_DISPATCHED_AT, FieldValue.serverTimestamp());
                    } else {
                        // Reassignment: same status, new technician (firestore.rules: isAdminReassign)
                        updates = new HashMap<>();
                        updates.put(Ticket.FIELD_UPDATED_AT, FieldValue.serverTimestamp());
                    }
                    updates.put(Ticket.FIELD_ASSIGNED_STAFF_UID, assigneeUid);
                    updates.put(Ticket.FIELD_ASSIGNED_STAFF_NAME, assigneeName);
                    transaction.update(ticketRef, updates);
                    return null;
                })
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(callback::onFailure);
    }

    @Override
    public void releaseTicket(@NonNull String ticketId, @NonNull String staffUid, boolean isAdmin,
                              @NonNull Callback callback) {
        DocumentReference ticketRef = db.collection(Ticket.COLLECTION).document(ticketId);
        db.<Void>runTransaction(transaction -> {
                    DocumentSnapshot snapshot = transaction.get(ticketRef);
                    requireStatus(snapshot, TicketStatus.DISPATCHED);

                    if (!isAdmin) {
                        String assignedUid = asString(snapshot.get(Ticket.FIELD_ASSIGNED_STAFF_UID));
                        if (assignedUid != null && !assignedUid.trim().isEmpty() && !staffUid.equals(assignedUid)) {
                            throw new TicketUpdateException("Only the assigned technician can release this ticket.");
                        }
                    }

                    Map<String, Object> updates = statusChange(TicketStatus.REPORTED, staffUid);
                    updates.put(Ticket.FIELD_ASSIGNED_STAFF_UID, null);
                    updates.put(Ticket.FIELD_ASSIGNED_STAFF_NAME, null);
                    updates.put(Ticket.FIELD_DISPATCHED_AT, null);
                    transaction.update(ticketRef, updates);
                    return null;
                })
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(callback::onFailure);
    }

    @Override
    public void dismissInvalidTicket(@NonNull String ticketId, @NonNull String staffUid,
                                     @NonNull String staffName, @NonNull String reason,
                                     @NonNull Callback callback) {
        DocumentReference ticketRef = db.collection(Ticket.COLLECTION).document(ticketId);
        db.<Void>runTransaction(transaction -> {
                    DocumentSnapshot snapshot = transaction.get(ticketRef);
                    if (!snapshot.exists()) {
                        throw new TicketUpdateException("This ticket no longer exists.");
                    }
                    TicketStatus current = TicketStatus.fromValue(asString(snapshot.get(Ticket.FIELD_STATUS)));
                    if (current == TicketStatus.RESOLVED) {
                        throw new TicketUpdateException("This ticket is already resolved.");
                    }
                    Map<String, Object> updates = statusChange(TicketStatus.RESOLVED, staffUid);
                    updates.put(Ticket.FIELD_RESOLUTION_TYPE, Ticket.RESOLUTION_DISMISSED_INVALID);
                    updates.put(Ticket.FIELD_CONTRACTOR_NOTE, reason != null ? reason.trim() : "");
                    updates.put(Ticket.FIELD_RESOLVED_AT, FieldValue.serverTimestamp());
                    updates.put(Ticket.FIELD_ASSIGNED_STAFF_UID, staffUid);
                    updates.put(Ticket.FIELD_ASSIGNED_STAFF_NAME, staffName);
                    transaction.update(ticketRef, updates);
                    return null;
                })
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(callback::onFailure);
    }

    // ---- Testing helper ----------------------------------------------------------------------

    @Override
    public void addSampleTickets(@NonNull String reporterUid, @NonNull List<byte[]> photos,
                                 @NonNull Callback callback) {
        WriteBatch batch = db.batch();
        List<Ticket> samples = SampleTickets.createForFirestore(reporterUid);
        for (int i = 0; i < samples.size(); i++) {
            Ticket sample = samples.get(i);
            byte[] jpeg = i < photos.size() ? photos.get(i) : null;
            if (jpeg != null && jpeg.length > 0) {
                // Same photo path as a real report without Firebase Storage: a ticketPhotos document
                String ref = PhotoStore.saveFallback(db, reporterUid, jpeg);
                if (!ref.isEmpty()) {
                    sample.setPhotoUrl(ref).setPhotoUrls(Collections.singletonList(ref));
                }
            }
            batch.set(db.collection(Ticket.COLLECTION).document(), toNewTicketMap(sample));
        }
        batch.commit()
                .addOnSuccessListener(unused -> callback.onSuccess())
                .addOnFailureListener(callback::onFailure);
    }

    // ---- Mapping helpers ---------------------------------------------------------------------

    /** Reads a ticket defensively: teammates may store numbers as strings or vice versa. */
    static Ticket fromSnapshot(DocumentSnapshot doc) {
        int score = asInt(doc.get(Ticket.FIELD_SEVERITY_SCORE));
        int reqConfirmations = asInt(doc.get(Ticket.FIELD_REQUIRED_CONFIRMATIONS));
        DocumentSnapshot.ServerTimestampBehavior estimate = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE;
        return new Ticket(doc.getId())
                .setReporterUid(asString(doc.get(Ticket.FIELD_REPORTER_UID)))
                .setZone(asString(doc.get(Ticket.FIELD_ZONE)))
                .setBlock(asString(doc.get(Ticket.FIELD_BLOCK)))
                .setFloor(asString(doc.get(Ticket.FIELD_FLOOR)))
                .setStallId(asString(doc.get(Ticket.FIELD_STALL_ID)))
                .setIssueType(asString(doc.get(Ticket.FIELD_ISSUE_TYPE)))
                .setDescription(asString(doc.get(Ticket.FIELD_DESCRIPTION)))
                .setPhotoUrl(asString(doc.get(Ticket.FIELD_PHOTO_URL)))
                .setPhotoUrls(asStringList(doc.get(Ticket.FIELD_PHOTO_URLS)))
                .setUpvoteCount(asInt(doc.get(Ticket.FIELD_UPVOTE_COUNT)))
                .setUpvoterUids(asStringList(doc.get(Ticket.FIELD_UPVOTER_UIDS)))
                .setVerifierUids(asStringList(doc.get(Ticket.FIELD_VERIFIER_UIDS)))
                .setRequiredConfirmations(reqConfirmations > 0 ? reqConfirmations : 2)
                .setContractorNote(asString(doc.get(Ticket.FIELD_CONTRACTOR_NOTE)))
                .setResolutionType(asString(doc.get(Ticket.FIELD_RESOLUTION_TYPE)))
                .setSeverity(Severity.resolve(asString(doc.get(Ticket.FIELD_SEVERITY)), score))
                .setSeverityScore(score)
                .setUrgentDispatch(Boolean.TRUE.equals(doc.get(Ticket.FIELD_URGENT_DISPATCH)))
                .setStatus(TicketStatus.fromValue(asString(doc.get(Ticket.FIELD_STATUS))))
                .setAssignedStaffUid(asString(doc.get(Ticket.FIELD_ASSIGNED_STAFF_UID)))
                .setAssignedStaffName(asString(doc.get(Ticket.FIELD_ASSIGNED_STAFF_NAME)))
                .setProofPhotoUrl(asString(doc.get(Ticket.FIELD_PROOF_PHOTO_URL)))
                .setCreatedAt(asDate(doc.get(Ticket.FIELD_CREATED_AT, estimate)))
                .setDispatchedAt(asDate(doc.get(Ticket.FIELD_DISPATCHED_AT, estimate)))
                .setRepairStartedAt(asDate(doc.get(Ticket.FIELD_REPAIR_STARTED_AT, estimate)))
                .setCompletedAt(asDate(doc.get(Ticket.FIELD_COMPLETED_AT, estimate)))
                .setResolvedAt(asDate(doc.get(Ticket.FIELD_RESOLVED_AT, estimate)));
    }

    /** Full document for a brand-new ticket (same shape Module 2 should write). */
    static Map<String, Object> toNewTicketMap(Ticket t) {
        Map<String, Object> map = new HashMap<>();
        map.put(Ticket.FIELD_REPORTER_UID, t.getReporterUid());
        map.put(Ticket.FIELD_ZONE, t.getZone());
        map.put(Ticket.FIELD_BLOCK, t.getBlock());
        map.put(Ticket.FIELD_FLOOR, t.getFloor());
        map.put(Ticket.FIELD_STALL_ID, t.getStallId());
        map.put(Ticket.FIELD_ISSUE_TYPE, t.getIssueType());
        map.put(Ticket.FIELD_DESCRIPTION, t.getDescription());
        map.put(Ticket.FIELD_PHOTO_URL, t.getPhotoUrl());
        map.put(Ticket.FIELD_PHOTO_URLS, t.getPhotoUrls());
        map.put(Ticket.FIELD_UPVOTE_COUNT, t.getUpvoteCount());
        map.put(Ticket.FIELD_UPVOTER_UIDS, t.getUpvoterUids());
        map.put(Ticket.FIELD_VERIFIER_UIDS, t.getVerifierUids());
        map.put(Ticket.FIELD_REQUIRED_CONFIRMATIONS, t.getRequiredConfirmations());
        map.put(Ticket.FIELD_CONTRACTOR_NOTE, t.getContractorNote());
        // A new ticket must not carry resolutionType at all (the rules check the key, even when null)
        if (t.getResolutionType() != null && !t.getResolutionType().isEmpty()) {
            map.put(Ticket.FIELD_RESOLUTION_TYPE, t.getResolutionType());
        }
        map.put(Ticket.FIELD_SEVERITY, t.getSeverity().name());
        map.put(Ticket.FIELD_SEVERITY_SCORE, t.getSeverityScore());
        map.put(Ticket.FIELD_URGENT_DISPATCH, t.isUrgentDispatch());
        map.put(Ticket.FIELD_STATUS, t.getStatus().name());
        map.put(Ticket.FIELD_ASSIGNED_STAFF_UID, t.getAssignedStaffUid());
        map.put(Ticket.FIELD_ASSIGNED_STAFF_NAME, t.getAssignedStaffName());
        map.put(Ticket.FIELD_PROOF_PHOTO_URL, t.getProofPhotoUrl());
        map.put(Ticket.FIELD_CREATED_AT, toTimestamp(t.getCreatedAt()));
        map.put(Ticket.FIELD_DISPATCHED_AT, toTimestamp(t.getDispatchedAt()));
        map.put(Ticket.FIELD_REPAIR_STARTED_AT, toTimestamp(t.getRepairStartedAt()));
        map.put(Ticket.FIELD_COMPLETED_AT, toTimestamp(t.getCompletedAt()));
        map.put(Ticket.FIELD_RESOLVED_AT, toTimestamp(t.getResolvedAt()));
        map.put(Ticket.FIELD_UPDATED_AT, FieldValue.serverTimestamp());
        map.put(Ticket.FIELD_STATUS_HISTORY, Collections.singletonList(
                historyEntry(t.getStatus(), t.getReporterUid())));
        map.put("isSample", true); // lets the team find and delete test data later
        return map;
    }

    /** Fields every status change writes, including an audit trail entry for the report. */
    private static Map<String, Object> statusChange(TicketStatus next, String staffUid) {
        Map<String, Object> updates = new HashMap<>();
        updates.put(Ticket.FIELD_STATUS, next.name());
        updates.put(Ticket.FIELD_UPDATED_AT, FieldValue.serverTimestamp());
        updates.put(Ticket.FIELD_STATUS_HISTORY, FieldValue.arrayUnion(historyEntry(next, staffUid)));
        return updates;
    }

    private static Map<String, Object> historyEntry(TicketStatus status, String byUid) {
        Map<String, Object> entry = new HashMap<>();
        entry.put("status", status.name());
        entry.put("changedBy", byUid);
        entry.put("changedAt", Timestamp.now()); // serverTimestamp() isn't allowed inside arrays
        return entry;
    }

    /** Inside a transaction: make sure nobody else changed the ticket first. */
    private static TicketStatus requireStatus(DocumentSnapshot snapshot, TicketStatus expected) {
        if (!snapshot.exists()) {
            throw new TicketUpdateException("This ticket no longer exists.");
        }
        TicketStatus current = TicketStatus.fromValue(asString(snapshot.get(Ticket.FIELD_STATUS)));
        if (current != expected) {
            throw new TicketUpdateException("Someone already moved this ticket to \""
                    + current.getLabel() + "\". The list will refresh.");
        }
        return current;
    }

    private static void throwIfFailed(Task<?> task) throws Exception {
        if (!task.isSuccessful()) {
            Exception e = task.getException();
            throw e != null ? e : new IllegalStateException("Upload was cancelled.");
        }
    }

    private static String asString(Object value) {
        return value == null ? null : value.toString();
    }

    private static List<String> asStringList(Object value) {
        List<String> list = new ArrayList<>();
        if (value instanceof List<?>) {
            for (Object item : (List<?>) value) {
                if (item != null) {
                    String s = item.toString().trim();
                    if (!s.isEmpty()) list.add(s);
                }
            }
        }
        return list;
    }

    private static int asInt(Object value) {
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        if (value instanceof String) {
            try {
                return Integer.parseInt(((String) value).trim());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }

    private static Date asDate(Object value) {
        if (value instanceof Timestamp) return ((Timestamp) value).toDate();
        if (value instanceof Date) return (Date) value;
        if (value instanceof Number) return new Date(((Number) value).longValue());
        return null;
    }

    private static Timestamp toTimestamp(Date date) {
        return date == null ? null : new Timestamp(date);
    }

    /**
     * Plain (non-Firebase) exception so Firestore does not retry the transaction:
     * the status check failing is a real conflict, not a temporary error.
     */
    static class TicketUpdateException extends RuntimeException {
        TicketUpdateException(String message) {
            super(message);
        }
    }
}
