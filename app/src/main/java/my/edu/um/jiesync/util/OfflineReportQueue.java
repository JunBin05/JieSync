package my.edu.um.jiesync.util;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import my.edu.um.jiesync.data.DataManager;

/**
 * FR2.3 — Real Multi-Draft Offline Queue.
 *
 * Persists a JSON array of queued offline reports in SharedPreferences ("jiesync_offline_queue")
 * and copies up to 3 compressed JPEG photos per draft into app-private storage
 * (context.getFilesDir()/offline_reports/) so photos survive app restarts and cache clears.
 */
public final class OfflineReportQueue {

    private static final String TAG = "OfflineReportQueue";
    private static final String PREFS_NAME = "jiesync_offline_queue";
    private static final String KEY_QUEUE_JSON = "queued_reports_json";
    private static final String PHOTO_DIR_NAME = "offline_reports";
    private static final int MAX_PHOTOS_PER_DRAFT = 3;

    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean IS_FLUSHING = new AtomicBoolean(false);
    private static final AtomicBoolean GLOBAL_SYNC_REGISTERED = new AtomicBoolean(false);

    public interface FlushCallback {
        void onComplete(int syncedCount);
    }

    public static final class QueuedDraft {
        public final String draftId;
        public final String building;
        public final String block;
        public final String floor;
        public final String stall;
        public final int faultIndex;
        public final String issueTag;
        public final String notes;
        public final String severity;
        public final int severityScore;
        public final boolean urgentDispatch;
        public final List<String> photoPaths;
        public final long createdAtMs;

        public QueuedDraft(@NonNull String draftId,
                           @NonNull String building,
                           @NonNull String block,
                           @NonNull String floor,
                           @NonNull String stall,
                           int faultIndex,
                           @NonNull String issueTag,
                           @NonNull String notes,
                           @NonNull String severity,
                           int severityScore,
                           boolean urgentDispatch,
                           @NonNull List<String> photoPaths,
                           long createdAtMs) {
            this.draftId = draftId;
            this.building = building;
            this.block = block;
            this.floor = floor;
            this.stall = stall;
            this.faultIndex = faultIndex;
            this.issueTag = issueTag;
            this.notes = notes;
            this.severity = severity;
            this.severityScore = severityScore;
            this.urgentDispatch = urgentDispatch;
            this.photoPaths = Collections.unmodifiableList(new ArrayList<>(photoPaths));
            this.createdAtMs = createdAtMs;
        }

        @NonNull
        public List<Uri> getPhotoUris() {
            List<Uri> uris = new ArrayList<>();
            for (String path : photoPaths) {
                if (path == null || path.trim().isEmpty()) continue;
                File file = new File(path);
                if (file.exists()) {
                    uris.add(Uri.fromFile(file));
                }
            }
            return uris;
        }

        @NonNull
        JSONObject toJson() {
            JSONObject obj = new JSONObject();
            try {
                obj.put("draftId", draftId);
                obj.put("building", building);
                obj.put("block", block);
                obj.put("floor", floor);
                obj.put("stall", stall);
                obj.put("faultIndex", faultIndex);
                obj.put("issueTag", issueTag);
                obj.put("notes", notes);
                obj.put("severity", severity);
                obj.put("severityScore", severityScore);
                obj.put("urgentDispatch", urgentDispatch);
                obj.put("createdAtMs", createdAtMs);
                JSONArray arr = new JSONArray();
                for (String p : photoPaths) {
                    arr.put(p);
                }
                obj.put("photoPaths", arr);
            } catch (Exception e) {
                Log.w(TAG, "Failed to serialize draft", e);
            }
            return obj;
        }

        @Nullable
        static QueuedDraft fromJson(@Nullable JSONObject obj) {
            if (obj == null) return null;
            String draftId = obj.optString("draftId", "").trim();
            if (draftId.isEmpty()) return null;

            List<String> paths = new ArrayList<>();
            JSONArray arr = obj.optJSONArray("photoPaths");
            if (arr != null) {
                for (int i = 0; i < arr.length() && paths.size() < MAX_PHOTOS_PER_DRAFT; i++) {
                    String p = arr.optString(i, "").trim();
                    if (!p.isEmpty()) {
                        paths.add(p);
                    }
                }
            }

            return new QueuedDraft(
                    draftId,
                    obj.optString("building", ""),
                    obj.optString("block", ""),
                    obj.optString("floor", ""),
                    obj.optString("stall", ""),
                    obj.optInt("faultIndex", 0),
                    obj.optString("issueTag", "Restroom Issue"),
                    obj.optString("notes", ""),
                    obj.optString("severity", "MEDIUM"),
                    obj.optInt("severityScore", 3),
                    obj.optBoolean("urgentDispatch", false),
                    paths,
                    obj.optLong("createdAtMs", System.currentTimeMillis())
            );
        }
    }

    private OfflineReportQueue() {}

    @NonNull
    public static synchronized QueuedDraft enqueue(@NonNull Context context,
                                                   @Nullable String building,
                                                   @Nullable String block,
                                                   @Nullable String floor,
                                                   @Nullable String stall,
                                                   int faultIndex,
                                                   @Nullable String issueTag,
                                                   @Nullable String notes,
                                                   @Nullable String severity,
                                                   int severityScore,
                                                   boolean urgentDispatch,
                                                   @Nullable List<Uri> photoUris) {
        Context appCtx = context.getApplicationContext();
        String draftId = UUID.randomUUID().toString();
        List<String> storedPaths = persistPhotos(appCtx, draftId, photoUris);

        QueuedDraft draft = new QueuedDraft(
                draftId,
                safeStr(building),
                safeStr(block),
                safeStr(floor),
                safeStr(stall),
                faultIndex,
                issueTag != null && !issueTag.trim().isEmpty() ? issueTag.trim() : "Restroom Issue",
                safeStr(notes),
                severity != null && !severity.trim().isEmpty() ? severity.trim() : "MEDIUM",
                severityScore,
                urgentDispatch,
                storedPaths,
                System.currentTimeMillis()
        );

        List<QueuedDraft> queue = loadQueue(appCtx);
        queue.add(draft);
        saveQueue(appCtx, queue);
        return draft;
    }

    public static synchronized int getPendingCount(@NonNull Context context) {
        return loadQueue(context.getApplicationContext()).size();
    }

    @Nullable
    public static synchronized QueuedDraft getLatestDraft(@NonNull Context context) {
        List<QueuedDraft> queue = loadQueue(context.getApplicationContext());
        if (queue.isEmpty()) return null;
        return queue.get(queue.size() - 1);
    }

    public static synchronized void removeDraft(@NonNull Context context, @Nullable String draftId) {
        if (draftId == null || draftId.trim().isEmpty()) return;
        Context appCtx = context.getApplicationContext();
        List<QueuedDraft> queue = loadQueue(appCtx);
        List<QueuedDraft> remaining = new ArrayList<>();
        for (QueuedDraft draft : queue) {
            if (draftId.equals(draft.draftId)) {
                deleteDraftPhotos(draft);
            } else {
                remaining.add(draft);
            }
        }
        saveQueue(appCtx, remaining);
    }

    public static void flushPending(@NonNull Context context, @Nullable FlushCallback callback) {
        Context appCtx = context.getApplicationContext();
        if (!IS_FLUSHING.compareAndSet(false, true)) {
            if (callback != null) {
                MAIN_HANDLER.post(() -> callback.onComplete(0));
            }
            return;
        }

        List<QueuedDraft> snapshot;
        synchronized (OfflineReportQueue.class) {
            snapshot = new ArrayList<>(loadQueue(appCtx));
        }

        if (snapshot.isEmpty()) {
            IS_FLUSHING.set(false);
            if (callback != null) {
                MAIN_HANDLER.post(() -> callback.onComplete(0));
            }
            return;
        }

        flushNext(appCtx, snapshot, 0, 0, callback);
    }

    private static void flushNext(@NonNull Context appCtx,
                                  @NonNull List<QueuedDraft> drafts,
                                  int index,
                                  int syncedCount,
                                  @Nullable FlushCallback callback) {
        if (index >= drafts.size()) {
            IS_FLUSHING.set(false);
            if (callback != null) {
                MAIN_HANDLER.post(() -> callback.onComplete(syncedCount));
            }
            return;
        }

        QueuedDraft draft = drafts.get(index);
        List<Uri> photoUris = draft.getPhotoUris();
        String zone = draft.building.isEmpty() ? "UM Campus" : draft.building;

        DataManager.getInstance().submitIncidentReport(
                appCtx,
                zone,
                draft.block,
                draft.floor,
                draft.stall,
                draft.issueTag,
                draft.notes,
                draft.severity,
                draft.severityScore,
                draft.urgentDispatch,
                photoUris,
                new DataManager.OnSubmitCallback() {
                    @Override
                    public void onSuccess(String ticketId, int xpAwarded, double waterSavedLiters) {
                        removeDraft(appCtx, draft.draftId);
                        flushNext(appCtx, drafts, index + 1, syncedCount + 1, callback);
                    }

                    @Override
                    public void onFailure(String errorMessage) {
                        Log.w(TAG, "Deferred offline draft " + draft.draftId + ": " + errorMessage);
                        flushNext(appCtx, drafts, index + 1, syncedCount, callback);
                    }
                }
        );
    }

    public static void registerGlobalAutoSync(@NonNull Context context) {
        if (!GLOBAL_SYNC_REGISTERED.compareAndSet(false, true)) {
            return;
        }
        Context appCtx = context.getApplicationContext();
        ConnectivityManager cm = (ConnectivityManager) appCtx.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            GLOBAL_SYNC_REGISTERED.set(false);
            return;
        }

        ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(@NonNull Network network) {
                MAIN_HANDLER.post(() -> {
                    if (getPendingCount(appCtx) > 0) {
                        flushPending(appCtx, synced -> {
                            if (synced > 0) {
                                Log.i(TAG, "Auto-synced " + synced + " offline report(s).");
                            }
                        });
                    }
                });
            }
        };

        try {
            cm.registerDefaultNetworkCallback(callback);
        } catch (Exception e) {
            GLOBAL_SYNC_REGISTERED.set(false);
            Log.w(TAG, "Unable to register global auto-sync network callback", e);
        }
    }

    @NonNull
    private static List<String> persistPhotos(@NonNull Context appCtx,
                                              @NonNull String draftId,
                                              @Nullable List<Uri> photoUris) {
        List<String> paths = new ArrayList<>();
        if (photoUris == null || photoUris.isEmpty()) return paths;

        File dir = new File(appCtx.getFilesDir(), PHOTO_DIR_NAME);
        if (!dir.exists() && !dir.mkdirs()) {
            Log.w(TAG, "Could not create offline_reports directory");
            return paths;
        }

        int idx = 0;
        for (Uri uri : photoUris) {
            if (uri == null || paths.size() >= MAX_PHOTOS_PER_DRAFT) continue;
            try {
                byte[] jpeg = ImageCompressor.compressForUpload(appCtx.getContentResolver(), uri);
                File outFile = new File(dir, draftId + "_" + idx + ".jpg");
                try (FileOutputStream fos = new FileOutputStream(outFile)) {
                    fos.write(jpeg);
                }
                paths.add(outFile.getAbsolutePath());
                idx++;
            } catch (Exception e) {
                Log.w(TAG, "Failed to persist offline photo " + uri, e);
            }
        }
        return paths;
    }

    private static void deleteDraftPhotos(@NonNull QueuedDraft draft) {
        for (String path : draft.photoPaths) {
            if (path == null || path.isEmpty()) continue;
            File f = new File(path);
            if (f.exists() && !f.delete()) {
                Log.w(TAG, "Could not delete synced offline photo: " + path);
            }
        }
    }

    @NonNull
    private static List<QueuedDraft> loadQueue(@NonNull Context appCtx) {
        SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_QUEUE_JSON, "[]");
        List<QueuedDraft> list = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                QueuedDraft draft = QueuedDraft.fromJson(arr.optJSONObject(i));
                if (draft != null) {
                    list.add(draft);
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "Corrupt offline queue JSON, resetting", e);
        }
        return list;
    }

    private static void saveQueue(@NonNull Context appCtx, @NonNull List<QueuedDraft> queue) {
        JSONArray arr = new JSONArray();
        for (QueuedDraft draft : queue) {
            arr.put(draft.toJson());
        }
        SharedPreferences prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_QUEUE_JSON, arr.toString()).apply();
    }

    @NonNull
    private static String safeStr(@Nullable String s) {
        return s == null ? "" : s.trim();
    }
}
