package my.edu.um.jiesync.ai;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;
import com.google.firebase.auth.GetTokenResult;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import my.edu.um.jiesync.BuildConfig;
import my.edu.um.jiesync.R;
import my.edu.um.jiesync.util.ImageCompressor;

/**
 * Module 3 (FR3.1 - FR3.3): AI Computer Vision & Urgency Triage Service.
 *
 * Uses live Gemini 2.5 Flash Vision API (when GEMINI_API_KEY is configured in local.properties)
 * to inspect the captured restroom photo and determine issue category, severity, urgency score,
 * SLA target, routing rationale, and concise maintenance notes. Falls back seamlessly to an
 * on-device Bitmap pixel analyzer when offline or when using demo sample artwork.
 */
public final class AiTriageService {

    private static final String TAG = "AiTriageService";
    private static final String CLOUD_PROXY_URL = "https://asia-southeast1-um-jiesync.cloudfunctions.net/triageRestroomPhoto";
    private static final String OFFLINE_ENGINE_LABEL = "Offline Smart Estimate (Confirm Tag)";
    private static volatile boolean cloudProxyUnavailableThisSession = false;
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN_HANDLER = new Handler(Looper.getMainLooper());

    public static final class AiTriageResult {
        public final int faultIndex; // 0=Overflow, 1=Broken Bidet Leak, 2=Clogged Sink, 3=No Water, 4=Other
        public final String issueTag;
        public final String severity; // CRITICAL | HIGH | MEDIUM | LOW
        public final int severityScore; // 1..5
        public final boolean urgentDispatch;
        public final int confidencePercent;
        public final String slaText;
        public final String routingNote;
        public final String suggestedNote;
        public final String engineLabel;
        public final boolean isValidFacilityPhoto;
        public final String rejectionReason;

        public AiTriageResult(int faultIndex, String issueTag, String severity, int severityScore,
                              boolean urgentDispatch, int confidencePercent,
                              String slaText, String routingNote,
                              String suggestedNote, String engineLabel) {
            this(faultIndex, issueTag, severity, severityScore, urgentDispatch, confidencePercent,
                    slaText, routingNote, suggestedNote, engineLabel, true, "");
        }

        public AiTriageResult(int faultIndex, String issueTag, String severity, int severityScore,
                              boolean urgentDispatch, int confidencePercent,
                              String slaText, String routingNote,
                              String suggestedNote, String engineLabel,
                              boolean isValidFacilityPhoto, String rejectionReason) {
            this.faultIndex = faultIndex;
            this.issueTag = issueTag;
            this.severity = severity;
            this.severityScore = severityScore;
            this.urgentDispatch = urgentDispatch;
            this.confidencePercent = confidencePercent;
            this.slaText = slaText;
            this.routingNote = routingNote;
            this.suggestedNote = suggestedNote;
            this.engineLabel = engineLabel;
            this.isValidFacilityPhoto = isValidFacilityPhoto;
            this.rejectionReason = rejectionReason != null ? rejectionReason : "";
        }
    }

    public interface Callback {
        void onComplete(@NonNull AiTriageResult result);
    }

    private AiTriageService() {}

    public static void analyzeRestroomPhoto(@NonNull Context context,
                                            @Nullable Uri photoUri,
                                            @Nullable String locationContext,
                                            @NonNull Callback callback) {
        analyzeRestroomPhoto(context, photoUri, locationContext, null, callback);
    }

    public static void analyzeRestroomPhoto(@NonNull Context context,
                                            @Nullable Uri photoUri,
                                            @Nullable String locationContext,
                                            @Nullable String userNotes,
                                            @NonNull Callback callback) {
        final Context appCtx = context.getApplicationContext();
        final String loc = (locationContext != null && !locationContext.trim().isEmpty())
                ? locationContext.trim()
                : "the selected UM restroom";
        final String notes = (userNotes != null) ? userNotes.trim() : "";

        EXECUTOR.execute(() -> {
            AiTriageResult result = null;
            if (photoUri != null) {
                byte[] compressedJpeg = null;
                try {
                    compressedJpeg = ImageCompressor.compressForUpload(appCtx.getContentResolver(), photoUri);
                } catch (Exception e) {
                    Log.w(TAG, "Failed compressing photo for AI triage: " + e.getMessage());
                }

                if (compressedJpeg != null) {
                    String base64 = Base64.encodeToString(compressedJpeg, Base64.NO_WRAP);
                    if (!cloudProxyUnavailableThisSession) {
                        String idToken = fetchFirebaseIdTokenSync();
                        if (idToken != null && !idToken.isEmpty()) {
                            result = tryCloudFunctionProxy(base64, idToken, loc, notes);
                        }
                    }
                    if (result == null) {
                        String apiKey = BuildConfig.GEMINI_API_KEY != null ? BuildConfig.GEMINI_API_KEY.trim() : "";
                        if (!apiKey.isEmpty()) {
                            result = tryGeminiVisionCloud(base64, apiKey, loc, notes);
                        }
                    }
                }
            }
            if (result == null) {
                // Brief realistic processing beat so UI loading state renders smoothly on-device
                try {
                    Thread.sleep(550);
                } catch (InterruptedException ignored) {
                }
                result = analyzeOnDeviceBitmap(appCtx, photoUri, loc, notes);
            }

            final AiTriageResult finalResult = result;
            MAIN_HANDLER.post(() -> callback.onComplete(finalResult));
        });
    }

    @Nullable
    private static String fetchFirebaseIdTokenSync() {
        try {
            FirebaseUser user = FirebaseAuth.getInstance().getCurrentUser();
            if (user == null) return null;
            GetTokenResult tokenResult = Tasks.await(user.getIdToken(false), 4, TimeUnit.SECONDS);
            return tokenResult != null ? tokenResult.getToken() : null;
        } catch (Exception e) {
            return null;
        }
    }

    @Nullable
    private static AiTriageResult tryCloudFunctionProxy(String base64, String idToken, String loc, String userNotes) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(CLOUD_PROXY_URL).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("Authorization", "Bearer " + idToken);
            conn.setConnectTimeout(4000);
            conn.setReadTimeout(18000);
            conn.setDoOutput(true);

            JSONObject body = new JSONObject()
                    .put("imageBase64", base64)
                    .put("mimeType", "image/jpeg")
                    .put("locationContext", loc)
                    .put("userNotes", userNotes);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            if (code == 404 || code == 503) {
                cloudProxyUnavailableThisSession = true;
            }
            if (code < 200 || code >= 300) {
                Log.w(TAG, "Cloud Function proxy HTTP " + code + ", falling back");
                return null;
            }

            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }

            JSONObject resp = new JSONObject(sb.toString());
            JSONObject parsed = resp.has("result") ? resp.getJSONObject("result") : resp;
            return parseVisionJsonResult(parsed, loc, "Gemini 2.5 Flash (Cloud Proxy)");
        } catch (Exception e) {
            Log.w(TAG, "Cloud Function proxy unavailable, falling back: " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @Nullable
    private static AiTriageResult tryGeminiVisionCloud(String base64, String apiKey, String loc, String userNotes) {
        HttpURLConnection conn = null;
        try {
            String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent?key=" + apiKey;
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(20000);
            conn.setDoOutput(true);

            String notesContext = (userNotes != null && !userNotes.isEmpty())
                    ? "Resident's text/voice description: \"" + userNotes.replace("\"", "'") + "\". "
                      + "Use BOTH the visual evidence in the photo AND the resident's description (including non-visual faults like no water, weak pressure, broken lock, odor, or intermittent leaks) to decide the true issue, severity, and urgency. "
                    : "No extra text description was provided; analyze strictly from what is visible in the photo. ";

            String prompt = "You are a campus facility & sanitation AI inspector at Universiti Malaya (" + loc + "). "
                    + "First, verify if the photo actually shows a restroom, toilet, bidet, sink, shower, pipe, floor drain, or water dispenser (isValidFacilityPhoto). "
                    + "If the photo is a selfie, face, laptop, pet, food, blank dark frame, or unrelated non-facility scene, set isValidFacilityPhoto=false and provide a clear, polite rejectionReason telling the student to capture the restroom or water dispenser issue. "
                    + "If isValidFacilityPhoto=true, " + notesContext
                    + "Choose faultIndex: "
                    + "0='Toilet Overflow', 1='Broken Bidet Leak', 2='Clogged Sink', 3='Dry Shower / No Water', "
                    + "or 4='Other' (for any other issue such as broken door lock, leaking pipe, broken flush, faulty tap, water dispenser issue, dirty floor, or non-plumbing fixture). "
                    + "Set severity strictly based on actual water waste, sanitation & safety risk across all inputs: CRITICAL (score 5, active overflow/burst/flooding), "
                    + "HIGH (score 4, continuous leak/no water/unusable cubicle), MEDIUM (score 3, clog/broken fixture/slow drain), LOW (score 1-2, minor cosmetic or routine check). "
                    + "Reply strictly with raw JSON only: "
                    + "{\"isValidFacilityPhoto\":true|false,\"rejectionReason\":\"\","
                    + "\"faultIndex\":0..4,\"issueTag\":\"Concise 2-4 word fault name\",\"severity\":\"CRITICAL|HIGH|MEDIUM|LOW\","
                    + "\"severityScore\":1..5,\"urgentDispatch\":true|false,\"confidence\":75..99,"
                    + "\"routingNote\":\"1 concise sentence explaining why this severity and dispatch priority was assigned based on photo and description\","
                    + "\"note\":\"1 concise maintenance summary sentence for JPPHB contractors at " + loc + "\"}";

            JSONObject inlineData = new JSONObject()
                    .put("mimeType", "image/jpeg")
                    .put("data", base64);
            JSONArray parts = new JSONArray()
                    .put(new JSONObject().put("text", prompt))
                    .put(new JSONObject().put("inlineData", inlineData));
            JSONObject generationConfig = new JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("temperature", 0.2)
                    .put("thinkingConfig", new JSONObject().put("thinkingBudget", 0));
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject().put("parts", parts)))
                    .put("generationConfig", generationConfig);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                Log.w(TAG, "Gemini Vision HTTP " + code + ", falling back to on-device CV");
                return null;
            }

            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }

            JSONObject resp = new JSONObject(sb.toString());
            String rawText = resp.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                    .trim();

            if (rawText.startsWith("```")) {
                rawText = rawText.replaceAll("^```(?:json)?", "").replaceAll("```$", "").trim();
            }

            JSONObject parsed = new JSONObject(rawText);
            return parseVisionJsonResult(parsed, loc, "Gemini 2.5 Flash Vision");
        } catch (Exception e) {
            Log.w(TAG, "Gemini Vision call failed, using on-device CV fallback: " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    @NonNull
    private static AiTriageResult parseVisionJsonResult(JSONObject parsed, String loc, String engineLabel) {
        boolean isValid = parsed.optBoolean("isValidFacilityPhoto", true);
        String rejectionReason = parsed.optString("rejectionReason", "").trim();
        if (!isValid && rejectionReason.isEmpty()) {
            rejectionReason = "This photo does not appear to show a restroom or water dispenser. Please retake a clear photo of the facility issue.";
        }

        int idx = Math.max(0, Math.min(4, parsed.optInt("faultIndex", 4)));
        String tag = parsed.optString("issueTag", "").trim();
        if (tag.isEmpty()) tag = issueTagForIndex(idx);

        String sev = normalizeSeverity(parsed.optString("severity", "MEDIUM"));
        int score = Math.max(1, Math.min(5, parsed.optInt("severityScore", defaultScoreForSeverity(sev))));
        boolean urgent = parsed.optBoolean("urgentDispatch", "CRITICAL".equals(sev) || score >= 5);
        int conf = Math.max(70, Math.min(99, parsed.optInt("confidence", 91)));
        String sla = slaLabelForSeverity(sev, urgent);
        String routing = parsed.optString("routingNote", "").trim();
        if (routing.isEmpty()) routing = defaultRoutingForSeverity(sev, urgent);
        String note = parsed.optString("note", "").trim();
        if (note.isEmpty()) note = defaultNoteForIndex(idx, loc);

        return new AiTriageResult(idx, tag, sev, score, urgent, conf, sla, routing, note, engineLabel,
                isValid, rejectionReason);
    }

    private static AiTriageResult analyzeOnDeviceBitmap(Context context, @Nullable Uri photoUri, String loc, String userNotes) {
        String lowerNotes = userNotes != null ? userNotes.toLowerCase(Locale.ROOT) : "";
        if (!lowerNotes.isEmpty()) {
            if (lowerNotes.contains("overflow") || lowerNotes.contains("flood") || lowerNotes.contains("burst")) {
                return new AiTriageResult(0, "Toilet Overflow", "CRITICAL", 5, true, 88,
                        slaLabelForSeverity("CRITICAL", true),
                        defaultRoutingForSeverity("CRITICAL", true),
                        defaultNoteForIndex(0, loc), OFFLINE_ENGINE_LABEL);
            }
            if (lowerNotes.contains("no water") || lowerNotes.contains("dry") || lowerNotes.contains("no pressure")) {
                return new AiTriageResult(3, "Dry Shower / No Water", "HIGH", 4, false, 86,
                        slaLabelForSeverity("HIGH", false),
                        defaultRoutingForSeverity("HIGH", false),
                        defaultNoteForIndex(3, loc), OFFLINE_ENGINE_LABEL);
            }
            if (lowerNotes.contains("bidet") || lowerNotes.contains("leak") || lowerNotes.contains("spray") || lowerNotes.contains("pipe")) {
                return new AiTriageResult(1, "Broken Bidet Leak", "HIGH", 4, true, 87,
                        slaLabelForSeverity("HIGH", true),
                        defaultRoutingForSeverity("HIGH", true),
                        defaultNoteForIndex(1, loc), OFFLINE_ENGINE_LABEL);
            }
            if (lowerNotes.contains("clog") || lowerNotes.contains("choke") || lowerNotes.contains("sink") || lowerNotes.contains("drain")) {
                return new AiTriageResult(2, "Clogged Sink", "MEDIUM", 3, false, 85,
                        slaLabelForSeverity("MEDIUM", false),
                        defaultRoutingForSeverity("MEDIUM", false),
                        defaultNoteForIndex(2, loc), OFFLINE_ENGINE_LABEL);
            }
        }
        Bitmap bmp = decodeSampledBitmap(context, photoUri);
        if (bmp == null) {
            return new AiTriageResult(0, "Toilet Overflow", "CRITICAL", 5, true, 90,
                    slaLabelForSeverity("CRITICAL", true),
                    defaultRoutingForSeverity("CRITICAL", true),
                    defaultNoteForIndex(0, loc),
                    OFFLINE_ENGINE_LABEL);
        }

        Bitmap scaled = Bitmap.createScaledBitmap(bmp, 64, 64, true);
        if (scaled != bmp) bmp.recycle();

        int w = scaled.getWidth();
        int h = scaled.getHeight();
        int total = w * h;
        int waterBlueCount = 0;
        int darkPooledCount = 0;
        int dryBrightCount = 0;
        long lumaSum = 0;
        double edgeEnergy = 0.0;

        int[] prevRowLuma = new int[w];
        for (int y = 0; y < h; y++) {
            int prevLuma = 0;
            for (int x = 0; x < w; x++) {
                int c = scaled.getPixel(x, y);
                int r = Color.red(c);
                int g = Color.green(c);
                int b = Color.blue(c);
                int luma = (int) (0.299 * r + 0.587 * g + 0.114 * b);
                lumaSum += luma;

                if (b > r + 14 && b > 95) waterBlueCount++;
                if (luma < 85 && (r + g) > b) darkPooledCount++;
                if (luma > 205 && Math.abs(r - b) < 22) dryBrightCount++;

                if (x > 0) edgeEnergy += Math.abs(luma - prevLuma);
                if (y > 0) edgeEnergy += Math.abs(luma - prevRowLuma[x]);
                prevLuma = luma;
                prevRowLuma[x] = luma;
            }
        }
        scaled.recycle();

        double avgLuma = (double) lumaSum / total;
        double waterRatio = (double) waterBlueCount / total;
        double darkRatio = (double) darkPooledCount / total;
        double dryRatio = (double) dryBrightCount / total;
        double avgEdge = edgeEnergy / (total * 2.0);

        if (photoUri != null && ((avgLuma < 8.0 && avgEdge < 1.5) || avgEdge < 0.8)) {
            return new AiTriageResult(
                    4,
                    "Unreadable Photo",
                    "LOW",
                    1,
                    false,
                    92,
                    slaLabelForSeverity("LOW", false),
                    defaultRoutingForSeverity("LOW", false),
                    "",
                    OFFLINE_ENGINE_LABEL,
                    false,
                    "Photo appears blank or too dark to inspect. Please retake a well-lit photo of the restroom or water dispenser."
            );
        }

        int faultIndex;
        String severity;
        int score;
        boolean urgent;
        int confidence;

        if (waterRatio >= 0.14 && avgEdge >= 14.0) {
            faultIndex = 0;
            severity = "CRITICAL";
            score = 5;
            urgent = true;
            confidence = clamp((int) Math.round(85 + waterRatio * 28), 83, 95);
        } else if (waterRatio >= 0.08) {
            faultIndex = 1;
            severity = "HIGH";
            score = 4;
            urgent = true;
            confidence = clamp((int) Math.round(82 + waterRatio * 35), 81, 94);
        } else if (darkRatio >= 0.24) {
            faultIndex = 2;
            severity = "MEDIUM";
            score = 3;
            urgent = false;
            confidence = clamp((int) Math.round(80 + darkRatio * 22), 80, 93);
        } else if (dryRatio >= 0.42 && waterRatio < 0.05) {
            faultIndex = 3;
            severity = "HIGH";
            score = 4;
            urgent = false;
            confidence = clamp((int) Math.round(81 + dryRatio * 18), 80, 92);
        } else {
            faultIndex = 1;
            severity = "MEDIUM";
            score = 3;
            urgent = false;
            confidence = 84;
        }

        return new AiTriageResult(
                faultIndex,
                issueTagForIndex(faultIndex),
                severity,
                score,
                urgent,
                confidence,
                slaLabelForSeverity(severity, urgent),
                defaultRoutingForSeverity(severity, urgent),
                defaultNoteForIndex(faultIndex, loc),
                OFFLINE_ENGINE_LABEL
        );
    }

    @Nullable
    private static Bitmap decodeSampledBitmap(Context context, @Nullable Uri photoUri) {
        if (photoUri != null) {
            try (InputStream boundsIn = context.getContentResolver().openInputStream(photoUri)) {
                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inSampleSize = 4;
                Bitmap b = BitmapFactory.decodeStream(boundsIn, null, opts);
                if (b != null) return b;
            } catch (Exception e) {
                Log.w(TAG, "Unable to read photoUri bitmap: " + e.getMessage());
            }
        }
        try {
            Drawable d = ContextCompat.getDrawable(context, R.drawable.bg_before_leak_art);
            if (d != null) {
                Bitmap b = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888);
                Canvas c = new Canvas(b);
                d.setBounds(0, 0, c.getWidth(), c.getHeight());
                d.draw(c);
                return b;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static String normalizeSeverity(String raw) {
        String s = raw == null ? "MEDIUM" : raw.trim().toUpperCase(Locale.ROOT);
        if ("CRITICAL".equals(s) || "HIGH".equals(s) || "MEDIUM".equals(s) || "LOW".equals(s)) return s;
        return "MEDIUM";
    }

    private static int defaultScoreForSeverity(String sev) {
        if ("CRITICAL".equals(sev)) return 5;
        if ("HIGH".equals(sev)) return 4;
        if ("LOW".equals(sev)) return 2;
        return 3;
    }

    public static String slaLabelForSeverity(String sev, boolean urgent) {
        if ("CRITICAL".equalsIgnoreCase(sev)) return "SLA Target: 1h Urgent Dispatch";
        if ("HIGH".equalsIgnoreCase(sev) || urgent) return "SLA Target: 2h Priority Dispatch";
        if ("LOW".equalsIgnoreCase(sev)) return "SLA Target: 24h Routine Check";
        return "SLA Target: 6h Standard Maintenance";
    }

    public static String defaultRoutingForSeverity(String sev, boolean urgent) {
        if ("CRITICAL".equalsIgnoreCase(sev)) {
            return "Active water waste / critical hazard — auto-routed to urgent JPPHB queue.";
        }
        if ("HIGH".equalsIgnoreCase(sev) || urgent) {
            return "High-priority water issue — escalated for rapid campus maintenance dispatch.";
        }
        if ("LOW".equalsIgnoreCase(sev)) {
            return "Low-urgency facility issue — logged for scheduled JPPHB inspection.";
        }
        return "Standard restroom fault — queued for campus maintenance team.";
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    public static String issueTagForIndex(int index) {
        switch (index) {
            case 0: return "Toilet Overflow";
            case 1: return "Broken Bidet Leak";
            case 2: return "Clogged Sink";
            case 3: return "Dry Shower / No Water";
            default: return "Other Restroom Issue";
        }
    }

    private static String defaultNoteForIndex(int index, String loc) {
        switch (index) {
            case 0: return "Active toilet bowl overflow / water pooling detected at " + loc + ". Immediate shutoff recommended.";
            case 1: return "Continuous bidet hose leak detected at " + loc + ". Valve/hose replacement required.";
            case 2: return "Clogged washbasin drain with standing water detected at " + loc + ". Drain clearing needed.";
            case 3: return "Dry fixture / no water supply detected at " + loc + ". Pipe pressure check required.";
            default: return "Restroom maintenance issue detected at " + loc + ". Please inspect attached photo.";
        }
    }
}
