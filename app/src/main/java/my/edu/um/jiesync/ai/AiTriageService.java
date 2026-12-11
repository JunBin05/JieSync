package my.edu.um.jiesync.ai;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.content.ContextCompat;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.FirebaseApp;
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
import java.security.MessageDigest;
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
 * Uses live Gemini Vision (GEMINI_MODELS, newest first) (when GEMINI_API_KEY is configured in local.properties)
 * to inspect the captured restroom photo and determine issue category, severity, urgency score,
 * SLA target, routing rationale, and concise maintenance notes. Falls back seamlessly to an
 * on-device Bitmap pixel analyzer when offline or when using demo sample artwork.
 */
public final class AiTriageService {

    private static final String TAG = "AiTriageService";
    /**
     * The triage Cloud Function of the Firebase project this build uses (from google-services.json),
     * so the user's ID token is only ever sent to our own project.
     */
    @Nullable
    private static String cloudProxyUrl() {
        try {
            String projectId = FirebaseApp.getInstance().getOptions().getProjectId();
            if (projectId == null || projectId.isEmpty()) return null;
            return "https://asia-southeast1-" + projectId + ".cloudfunctions.net/triageRestroomPhoto";
        } catch (IllegalStateException e) {
            return null; // Firebase not initialised
        }
    }
    static final String OFFLINE_ENGINE_LABEL = "On-device estimate (photo not verified)";
    static final int OFFLINE_MAX_CONFIDENCE = 60;
    /**
     * Tried in order. Google retires model names for new keys (gemini-2.5-flash returns 404 "no longer
     * available to new users"), so a retired or failing model falls through to the next one.
     */
    static final String[] GEMINI_MODELS = {"gemini-3.5-flash", "gemini-3.5-flash-lite"};
    private static volatile boolean cloudProxyUnavailableThisSession = false;
    /** Set when Google rejects the configured key, so later photos skip straight to the fallback. */
    private static volatile boolean geminiKeyRejectedThisSession = false;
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
        /** True only when Gemini looked at the photo; false for the offline estimate (KI-02). */
        public final boolean photoVerified;

        public AiTriageResult(int faultIndex, String issueTag, String severity, int severityScore,
                              boolean urgentDispatch, int confidencePercent,
                              String slaText, String routingNote,
                              String suggestedNote, String engineLabel) {
            this(faultIndex, issueTag, severity, severityScore, urgentDispatch, confidencePercent,
                    slaText, routingNote, suggestedNote, engineLabel, true, "", true);
        }

        public AiTriageResult(int faultIndex, String issueTag, String severity, int severityScore,
                              boolean urgentDispatch, int confidencePercent,
                              String slaText, String routingNote,
                              String suggestedNote, String engineLabel,
                              boolean isValidFacilityPhoto, String rejectionReason,
                              boolean photoVerified) {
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
            this.photoVerified = photoVerified;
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
                        for (String model : GEMINI_MODELS) {
                            if (apiKey.isEmpty() || geminiKeyRejectedThisSession) break;
                            result = tryGeminiVisionCloud(appCtx, base64, apiKey, model, loc, notes);
                            if (result != null) break;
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
            String proxyUrl = cloudProxyUrl();
            if (proxyUrl == null) return null;
            conn = (HttpURLConnection) new URL(proxyUrl).openConnection();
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
            // Unreachable (not deployed, connection reset): skip it for the rest of this session so later
            // reports go straight to the next engine instead of waiting on the same failure again
            cloudProxyUnavailableThisSession = true;
            Log.w(TAG, "Cloud Function proxy unavailable, falling back: " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** SHA-1 of this APK's signing certificate, upper-case hex without colons, or null. */
    @Nullable
    @SuppressWarnings("deprecation")
    private static String signingCertSha1(Context ctx) {
        try {
            PackageManager pm = ctx.getPackageManager();
            Signature[] sigs;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                PackageInfo pi = pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNING_CERTIFICATES);
                sigs = pi.signingInfo != null ? pi.signingInfo.getApkContentsSigners() : null;
            } else {
                PackageInfo pi = pm.getPackageInfo(ctx.getPackageName(), PackageManager.GET_SIGNATURES);
                sigs = pi.signatures;
            }
            if (sigs == null || sigs.length == 0) return null;
            byte[] digest = MessageDigest.getInstance("SHA-1").digest(sigs[0].toByteArray());
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) sb.append(String.format(Locale.ROOT, "%02X", b));
            return sb.toString();
        } catch (Exception e) {
            Log.w(TAG, "Could not read signing certificate: " + e.getMessage());
            return null;
        }
    }

    @Nullable
    private static AiTriageResult tryGeminiVisionCloud(Context ctx, String base64, String apiKey, String model,
                                                       String loc, String userNotes) {
        HttpURLConnection conn = null;
        try {
            // The key goes in a header, not the URL, so it never shows up in logged or cached URLs
            String endpoint = "https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent";
            conn = (HttpURLConnection) new URL(endpoint).openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            conn.setRequestProperty("x-goog-api-key", apiKey);
            // App identity headers: they let the key be restricted to this app (package + signing SHA-1)
            // in Google Cloud Console, so a key pulled out of the APK does not work anywhere else
            conn.setRequestProperty("X-Android-Package", ctx.getPackageName());
            String certSha1 = signingCertSha1(ctx);
            if (certSha1 != null) conn.setRequestProperty("X-Android-Cert", certSha1);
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
                    .put("temperature", 0.2);
            if (!model.contains("lite")) {
                // Faster answers; the Flash-Lite models reject thinkingBudget with HTTP 400
                generationConfig.put("thinkingConfig", new JSONObject().put("thinkingBudget", 0));
            }
            JSONObject body = new JSONObject()
                    .put("contents", new JSONArray().put(new JSONObject().put("parts", parts)))
                    .put("generationConfig", generationConfig);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String err = readErrorBody(conn);
                boolean keyProblem = code == 401 || code == 403
                        || (code == 400 && err.toLowerCase(Locale.ROOT).contains("api key"));
                if (keyProblem) {
                    // KI-01: an invalid or restricted key fails the same way every time
                    geminiKeyRejectedThisSession = true;
                    Log.e(TAG, "Gemini rejected GEMINI_API_KEY (HTTP " + code + "). Put a valid Google AI Studio key "
                            + "in local.properties and rebuild. Using the on-device estimate.");
                } else {
                    // e.g. 404 model retired, 400 unsupported option, 429 quota: try the next model
                    Log.w(TAG, "Gemini " + model + " HTTP " + code + ": " + err);
                }
                return null;
            }

            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null) sb.append(line);
            }

            JSONObject resp = new JSONObject(sb.toString());
            // Newer models can return several parts (e.g. a thought part first): keep the answer text only
            JSONArray respParts = resp.getJSONArray("candidates")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts");
            StringBuilder answer = new StringBuilder();
            for (int i = 0; i < respParts.length(); i++) {
                JSONObject p = respParts.getJSONObject(i);
                if (!p.optBoolean("thought", false)) answer.append(p.optString("text", ""));
            }
            String rawText = answer.toString().trim();

            if (rawText.startsWith("```")) {
                rawText = rawText.replaceAll("^```(?:json)?", "").replaceAll("```$", "").trim();
            }

            JSONObject parsed = new JSONObject(rawText);
            return parseVisionJsonResult(parsed, loc, engineLabelFor(model));
        } catch (Exception e) {
            Log.w(TAG, "Gemini " + model + " call failed: " + e.getMessage());
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** "gemini-3.5-flash-lite" -> "Gemini 3.5 Flash Lite Vision", shown on the result card and ticket. */
    @NonNull
    static String engineLabelFor(@NonNull String model) {
        StringBuilder sb = new StringBuilder();
        for (String w : model.split("-")) {
            if (w.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return sb.append(" Vision").toString();
    }

    @NonNull
    private static String readErrorBody(@NonNull HttpURLConnection conn) {
        try (InputStream es = conn.getErrorStream()) {
            if (es == null) return "";
            StringBuilder sb = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(es, StandardCharsets.UTF_8))) {
                String line;
                while ((line = br.readLine()) != null && sb.length() < 600) sb.append(line);
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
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
        int conf = Math.max(1, Math.min(99, parsed.optInt("confidence", 85)));
        String sla = slaLabelForSeverity(sev, urgent);
        String routing = parsed.optString("routingNote", "").trim();
        if (routing.isEmpty()) routing = defaultRoutingForSeverity(sev, urgent);
        String note = parsed.optString("note", "").trim();
        if (note.isEmpty()) note = defaultNoteForIndex(idx, loc);

        return new AiTriageResult(idx, tag, sev, score, urgent, conf, sla, routing, note, engineLabel,
                isValid, rejectionReason, true);
    }

    /**
     * Offline fallback, used only when Gemini cannot be reached.
     *
     * KI-02: the old version trusted fault words in the notes before looking at the photo (so a black
     * photo was accepted once the notes said "leak"), reported 85-94% confidence, and wrote notes that
     * claimed things it had not seen. Now:
     *   1. the blank / dark / unreadable photo check always runs first, whatever the notes say;
     *   2. the fault is taken from the resident's own words when they name one, otherwise from
     *      simple colour cues, and is labelled as an unverified estimate;
     *   3. confidence is capped at {@link #OFFLINE_MAX_CONFIDENCE} and no maintenance note is
     *      invented, so staff see the resident's words and the photo, not a made-up description.
     * A pixel heuristic cannot tell a restroom from a swimming pool; that check needs Gemini, which
     * is why offline results are marked "photo not verified" on the ticket.
     */
    static AiTriageResult analyzeOnDeviceBitmap(Context context, @Nullable Uri photoUri, String loc, String userNotes) {
        String lowerNotes = userNotes != null ? userNotes.toLowerCase(Locale.ROOT) : "";

        Bitmap bmp = decodeSampledBitmap(context, photoUri);
        if (bmp == null && photoUri != null) {
            return unreadablePhotoResult("We could not open this photo. Please retake it or pick another photo.");
        }

        PixelStats stats = bmp != null ? PixelStats.of(bmp) : null;
        if (bmp != null) bmp.recycle();

        if (photoUri != null && stats != null && stats.looksBlankOrDark()) {
            return unreadablePhotoResult("Photo appears blank or too dark to inspect. Please retake a well-lit photo of the restroom or water dispenser.");
        }

        NoteFaultClassifier.Result fromNotes = NoteFaultClassifier.classify(lowerNotes);
        int faultIndex;
        String tag;
        int confidence;
        if (fromNotes != null) {
            faultIndex = fromNotes.faultIndex;
            tag = fromNotes.issueTag;
            confidence = OFFLINE_MAX_CONFIDENCE;
        } else if (stats != null) {
            faultIndex = stats.guessFaultIndex();
            tag = issueTagForIndex(faultIndex);
            confidence = 45;
        } else {
            faultIndex = 4;
            tag = issueTagForIndex(4);
            confidence = 35;
        }

        String severity = NoteFaultClassifier.severityForIndex(faultIndex);
        int score = defaultScoreForSeverity(severity);
        boolean urgent = "CRITICAL".equals(severity);
        String routing = defaultRoutingForSeverity(severity, urgent)
                + " Offline estimate: staff should confirm the fault from the photo.";
        return new AiTriageResult(faultIndex, tag, severity, score, urgent,
                Math.min(confidence, OFFLINE_MAX_CONFIDENCE),
                slaLabelForSeverity(severity, urgent), routing,
                "", OFFLINE_ENGINE_LABEL, true, "", false);
    }

    private static AiTriageResult unreadablePhotoResult(String reason) {
        return new AiTriageResult(4, "Unreadable Photo", "LOW", 1, false, 0,
                slaLabelForSeverity("LOW", false), defaultRoutingForSeverity("LOW", false),
                "", OFFLINE_ENGINE_LABEL, false, reason, false);
    }

    /** Colour and edge statistics of a 64x64 thumbnail. */
    static final class PixelStats {
        double avgLuma;
        double avgEdge;
        double waterRatio;
        double darkRatio;
        double dryRatio;

        static PixelStats of(@NonNull Bitmap source) {
            Bitmap scaled = Bitmap.createScaledBitmap(source, 64, 64, true);
            int w = scaled.getWidth();
            int h = scaled.getHeight();
            int total = w * h;
            int waterBlue = 0;
            int darkPooled = 0;
            int dryBright = 0;
            long lumaSum = 0;
            double edgeEnergy = 0.0;
            int[] prevRow = new int[w];
            for (int y = 0; y < h; y++) {
                int prev = 0;
                for (int x = 0; x < w; x++) {
                    int c = scaled.getPixel(x, y);
                    int r = Color.red(c);
                    int g = Color.green(c);
                    int b = Color.blue(c);
                    int luma = (int) (0.299 * r + 0.587 * g + 0.114 * b);
                    lumaSum += luma;
                    if (b > r + 14 && b > 95) waterBlue++;
                    if (luma < 85 && (r + g) > b) darkPooled++;
                    if (luma > 205 && Math.abs(r - b) < 22) dryBright++;
                    if (x > 0) edgeEnergy += Math.abs(luma - prev);
                    if (y > 0) edgeEnergy += Math.abs(luma - prevRow[x]);
                    prev = luma;
                    prevRow[x] = luma;
                }
            }
            if (scaled != source) scaled.recycle();
            PixelStats s = new PixelStats();
            s.avgLuma = (double) lumaSum / total;
            s.avgEdge = edgeEnergy / (total * 2.0);
            s.waterRatio = (double) waterBlue / total;
            s.darkRatio = (double) darkPooled / total;
            s.dryRatio = (double) dryBright / total;
            return s;
        }

        boolean looksBlankOrDark() {
            return (avgLuma < 18.0 && avgEdge < 3.0) || avgEdge < 0.8;
        }

        int guessFaultIndex() {
            if (waterRatio >= 0.14 && avgEdge >= 14.0) return 0;
            if (waterRatio >= 0.08) return 1;
            if (darkRatio >= 0.24) return 2;
            if (dryRatio >= 0.42 && waterRatio < 0.05) return 3;
            return 4;
        }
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
        if (photoUri != null) {
            return null; // a photo that cannot be read is rejected, never replaced by artwork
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

    static int defaultScoreForSeverity(String sev) {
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
        return NoteFaultClassifier.issueTagForIndex(index);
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
