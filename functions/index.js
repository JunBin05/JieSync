/**
 * UM JieSync Cloud Functions
 *
 * 1. notifyReporterOnStatusChange (FR4.3): FCM push notification on ticket status change.
 * 2. triageRestroomPhoto (FR3.1-FR3.3): Authenticated Gemini 2.5 Flash Vision proxy.
 * 3. autoResolveStaleVerifications (FR5.1-FR5.2): 48h TTL auto-resolution + water savings credit.
 */
const { onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onRequest } = require("firebase-functions/v2/https");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const logger = require("firebase-functions/logger");
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, FieldValue, Timestamp } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

const GEMINI_MODEL = "gemini-2.5-flash";
const STALE_VERIFICATION_MS = 48 * 60 * 60 * 1000;

function flowRateForIssue(issueType) {
  if (!issueType || typeof issueType !== "string") return 0.0;
  const norm = issueType.trim().toLowerCase();
  if (!norm) return 0.0;
  if (norm.includes("dry") || norm.includes("no water") || norm.includes("no_water")) return 0.0;
  if (norm.includes("overflow")) return 2.0;
  if (norm.includes("bidet")) return 1.2;
  if (norm.includes("flush") || norm.includes("pipe") || norm.includes("tap") || norm.includes("leak") || norm.includes("dispenser")) return 1.0;
  if (norm.includes("clog") || norm.includes("sink")) return 0.3;
  return 0.0;
}

function calculateWaterSavedLiters(issueType, createdAt, completedAt) {
  const flowRate = flowRateForIssue(issueType);
  if (flowRate <= 0.0) return 0.0;
  let hoursSaved = 1.0;
  if (createdAt && completedAt && typeof createdAt.toMillis === "function" && typeof completedAt.toMillis === "function") {
    const actualRepairHours = Math.max(0.0, (completedAt.toMillis() - createdAt.toMillis()) / 3600000.0);
    hoursSaved = Math.max(0.25, 24.0 - actualRepairHours);
  }
  return flowRate * 60.0 * hoursSaved;
}

exports.notifyReporterOnStatusChange = onDocumentUpdated("tickets/{ticketId}", async (event) => {
  const before = event.data?.before?.data();
  const after = event.data?.after?.data();
  if (!before || !after || before.status === after.status) {
    return; // not a status change
  }

  const reporterUid = after.reporterUid;
  if (!reporterUid) {
    return;
  }

  const tokenRef = getFirestore().collection("pushTokens").doc(reporterUid);
  const tokenDoc = await tokenRef.get();
  const token = tokenDoc.exists ? tokenDoc.get("token") : null;
  if (!token) {
    logger.info(`No push token saved for reporter ${reporterUid}`);
    return;
  }

  // Same format as Ticket.formatShortLocation() in the app, e.g. "KK10 Block B"
  const block = after.block ? String(after.block).trim() : "";
  const blockLabel = !block ? null : /^block\b/i.test(block) ? block : `Block ${block}`;
  const location = [after.zone, blockLabel].filter(Boolean).join(" ");

  try {
    // Data-only message: the app writes the notification text itself (NotificationHelper.java).
    await getMessaging().send({
      token,
      data: {
        ticketId: event.params.ticketId,
        status: String(after.status),
        location,
      },
      android: { priority: "high" },
    });
    logger.info(`Notified ${reporterUid}: ticket ${event.params.ticketId} ${before.status} -> ${after.status}`);
  } catch (err) {
    if (err.code === "messaging/registration-token-not-registered" ||
        err.code === "messaging/invalid-registration-token") {
      await tokenRef.delete(); // app was uninstalled or token expired
    } else {
      throw err;
    }
  }
});

exports.triageRestroomPhoto = onRequest({ region: "asia-southeast1", cors: true }, async (req, res) => {
  if (req.method !== "POST") {
    res.status(405).json({ error: "Method Not Allowed" });
    return;
  }

  const authHeader = req.headers.authorization || "";
  const match = /^Bearer\s+(.+)$/i.exec(authHeader);
  if (!match) {
    res.status(401).json({ error: "Missing Bearer token" });
    return;
  }

  let decodedToken;
  try {
    decodedToken = await getAuth().verifyIdToken(match[1].trim());
  } catch (err) {
    logger.warn("Invalid Firebase ID token", err);
    res.status(401).json({ error: "Unauthorized" });
    return;
  }

  const { imageBase64, mimeType = "image/jpeg", locationContext = "the selected UM restroom", userNotes = "" } = req.body || {};
  if (!imageBase64 || typeof imageBase64 !== "string") {
    res.status(400).json({ error: "imageBase64 is required" });
    return;
  }

  const apiKey = (process.env.GEMINI_API_KEY || "").trim();
  if (!apiKey) {
    logger.error("GEMINI_API_KEY is not configured in Cloud Functions environment");
    res.status(503).json({ error: "AI triage service unavailable" });
    return;
  }

  const loc = String(locationContext || "the selected UM restroom").trim() || "the selected UM restroom";
  const cleanNotes = String(userNotes || "").trim().replace(/"/g, "'");
  const notesClause = cleanNotes
    ? `Resident's text/voice description: "${cleanNotes}". Combine BOTH the visual evidence in the photo AND the resident's description to determine the true issue, severity, and urgency. `
    : "No extra text description was provided; analyze strictly from what is visible in the photo. ";
  const prompt =
    `You are a campus facility & sanitation AI inspector at Universiti Malaya (${loc}). ` +
    "First, verify if the photo actually shows a restroom, toilet, bidet, sink, shower, pipe, floor drain, or water dispenser (isValidFacilityPhoto). " +
    "If the photo is a selfie, face, laptop, pet, food, blank dark frame, or unrelated non-facility scene, set isValidFacilityPhoto=false and provide a clear, polite rejectionReason telling the student to capture the restroom or water dispenser issue. " +
    `If isValidFacilityPhoto=true, ${notesClause}` +
    "Choose faultIndex: 0='Toilet Overflow', 1='Broken Bidet Leak', 2='Clogged Sink', 3='Dry Shower / No Water', or 4='Other'. " +
    "Set severity strictly based on actual water waste, sanitation & safety risk across all inputs: CRITICAL (score 5, active overflow/burst/flooding), HIGH (score 4, continuous leak/no water/unusable stall), MEDIUM (score 3, clog/broken fixture), LOW (score 1-2, minor cosmetic or no active damage). " +
    "Reply strictly with raw JSON only: " +
    '{"isValidFacilityPhoto":true|false,"rejectionReason":"",' +
    '"faultIndex":0..4,"issueTag":"Concise 2-4 word fault name","severity":"CRITICAL|HIGH|MEDIUM|LOW",' +
    '"severityScore":1..5,"urgentDispatch":true|false,"confidence":75..99,' +
    '"routingNote":"1 concise sentence explaining why this severity and dispatch priority was assigned",' +
    `"note":"1 concise maintenance instruction sentence describing the issue at ${loc}"}`;

  try {
    const endpoint = `https://generativelanguage.googleapis.com/v1beta/models/${GEMINI_MODEL}:generateContent?key=${encodeURIComponent(apiKey)}`;
    const geminiResp = await fetch(endpoint, {
      method: "POST",
      headers: { "Content-Type": "application/json; charset=UTF-8" },
      body: JSON.stringify({
        contents: [
          {
            parts: [
              { text: prompt },
              { inlineData: { mimeType: String(mimeType || "image/jpeg"), data: imageBase64 } },
            ],
          },
        ],
        generationConfig: {
          responseMimeType: "application/json",
          temperature: 0.2,
          thinkingConfig: { thinkingBudget: 0 },
        },
      }),
    });

    if (!geminiResp.ok) {
      const errBody = await geminiResp.text();
      logger.error(`Gemini API HTTP ${geminiResp.status}: ${errBody}`);
      res.status(502).json({ error: "Upstream AI provider error" });
      return;
    }

    const data = await geminiResp.json();
    let rawText = data?.candidates?.[0]?.content?.parts?.[0]?.text || "";
    rawText = rawText.trim().replace(/^```(?:json)?/i, "").replace(/```$/i, "").trim();

    const parsed = JSON.parse(rawText);
    const faultIndex = Math.max(0, Math.min(4, Number.isFinite(Number(parsed.faultIndex)) ? Number(parsed.faultIndex) : 4));
    const severityRaw = String(parsed.severity || "MEDIUM").trim().toUpperCase();
    const severity = ["CRITICAL", "HIGH", "MEDIUM", "LOW"].includes(severityRaw) ? severityRaw : "MEDIUM";
    const defaultScore = severity === "CRITICAL" ? 5 : severity === "HIGH" ? 4 : severity === "MEDIUM" ? 3 : 2;
    const severityScore = Math.max(1, Math.min(5, Number.isFinite(Number(parsed.severityScore)) ? Number(parsed.severityScore) : defaultScore));

    const cleanResult = {
      isValidFacilityPhoto: parsed.isValidFacilityPhoto !== false,
      rejectionReason: String(parsed.rejectionReason || "").trim(),
      faultIndex,
      issueTag: String(parsed.issueTag || "").trim(),
      severity,
      severityScore,
      urgentDispatch: typeof parsed.urgentDispatch === "boolean" ? parsed.urgentDispatch : (severity === "CRITICAL" || severityScore >= 5),
      confidence: Math.max(70, Math.min(99, Number.isFinite(Number(parsed.confidence)) ? Number(parsed.confidence) : 90)),
      routingNote: String(parsed.routingNote || "").trim(),
      note: String(parsed.note || "").trim(),
    };

    logger.info(`Triage completed for uid=${decodedToken.uid} loc="${loc}" severity=${cleanResult.severity}`);
    res.status(200).json(cleanResult);
  } catch (err) {
    logger.error("triageRestroomPhoto failed", err);
    res.status(500).json({ error: "Failed to analyze photo" });
  }
});

exports.autoResolveStaleVerifications = onSchedule(
  { schedule: "every 12 hours", region: "asia-southeast1" },
  async () => {
    const db = getFirestore();
    const now = Timestamp.now();
    const cutoff = Timestamp.fromMillis(now.toMillis() - STALE_VERIFICATION_MS);

    const snapshot = await db
      .collection("tickets")
      .where("status", "==", "PENDING_VERIFICATION")
      .where("completedAt", "<=", cutoff)
      .get();

    if (snapshot.empty) {
      logger.info("No stale PENDING_VERIFICATION tickets found.");
      return;
    }

    let resolvedCount = 0;
    for (const docSnap of snapshot.docs) {
      const data = docSnap.data() || {};
      const waterSavedLiters = calculateWaterSavedLiters(data.issueType, data.createdAt, data.completedAt);

      await db.runTransaction(async (tx) => {
        const fresh = await tx.get(docSnap.ref);
        if (!fresh.exists || fresh.get("status") !== "PENDING_VERIFICATION") {
          return;
        }

        const ticketUpdates = {
          status: "RESOLVED",
          resolutionType: "AUTO_VERIFIED_TTL",
          resolvedAt: now,
          updatedAt: now,
          statusHistory: FieldValue.arrayUnion({
            status: "RESOLVED",
            changedBy: "SYSTEM_TTL",
            changedAt: now,
            note: "Auto-verified after 48h without resident dispute",
          }),
        };
        if (waterSavedLiters > 0.0) {
          ticketUpdates.estimatedWaterSavedLiters = waterSavedLiters;
        }
        tx.update(docSnap.ref, ticketUpdates);

        const reporterUid = fresh.get("reporterUid");
        if (reporterUid && waterSavedLiters > 0.0) {
          const userRef = db.collection("users").doc(reporterUid);
          tx.set(userRef, { waterSavedLiters: FieldValue.increment(waterSavedLiters) }, { merge: true });
        }
        resolvedCount += 1;
      });
    }

    logger.info(`autoResolveStaleVerifications resolved ${resolvedCount} stale ticket(s).`);
  }
);
