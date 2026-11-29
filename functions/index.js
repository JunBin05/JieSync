/**
 * UM JieSync - Module 4, FR4.3 (Member 5)
 *
 * Sends a push notification to the student who reported a ticket whenever
 * maintenance staff (or crowd verification) change the ticket's status.
 *
 * Flow: app updates tickets/{ticketId}.status
 *       -> this function runs on Firebase's servers
 *       -> looks up the reporter's device token in pushTokens/{reporterUid}
 *       -> sends an FCM message
 *       -> JieSyncMessagingService.java shows the notification on the phone.
 *
 * Needs the Firebase Blaze plan. Deploy with:  firebase deploy --only functions
 */
const { onDocumentUpdated } = require("firebase-functions/v2/firestore");
const logger = require("firebase-functions/logger");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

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
