const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, FieldValue } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { onRequest } = require("firebase-functions/v2/https");
const { defineSecret } = require("firebase-functions/params");
const { validateSessionPushEligibility, buildEphemeralIceServers } = require("./lib");

initializeApp();

const DATABASE_ID = "ai-studio-android-linkacce-bee30a7b-5f2d-436e-89a2-ed16fbd322b4";
const TURN_SHARED_SECRET = defineSecret("TURN_SHARED_SECRET");

/**
 * Authenticated Firestore trigger: sends a high-priority data-only FCM notification
 * to the target paired device when an owner-initiated session is created.
 * Never starts screen sharing or remote control automatically; target user must approve in-app.
 */
exports.onRemoteSessionRequested = onDocumentCreated(
  {
    document: "users/{userId}/sessions/{sessionId}",
    database: DATABASE_ID,
    region: "us-central1",
  },
  async (event) => {
    const snapshot = event.data;
    if (!snapshot) return;

    const { userId, sessionId } = event.params;
    const session = snapshot.data();
    const db = getFirestore(DATABASE_ID);

    const deviceRef = db
      .collection("users")
      .doc(userId)
      .collection("devices")
      .doc(session.targetDeviceId);
    const deviceSnap = await deviceRef.get();
    const targetDevice = deviceSnap.exists ? deviceSnap.data() : null;

    const check = validateSessionPushEligibility({ session, targetDevice, userId });
    if (!check.allowed) {
      console.log(`Skipping FCM for session ${sessionId}: ${check.reason}`);
      return;
    }

    const expiresAtEpochMs = String(Date.now() + 120_000);
    const message = {
      token: targetDevice.fcmToken,
      data: {
        type: "SESSION_REQUEST",
        userId,
        sessionId,
        targetDeviceId: session.targetDeviceId,
        controllerDeviceName: String(session.controllerDeviceName || "Controller Device"),
        expiresAtEpochMs,
        title: "LinkAccess Connection Request",
        body: `${session.controllerDeviceName || "Your device"} is requesting live screen sharing. Tap Accept to review.`,
      },
      android: {
        priority: "high",
        ttl: 120_000,
        collapseKey: `session_${sessionId}`,
      },
    };

    try {
      await getMessaging().send(message);
    } catch (err) {
      const code = err && err.code;
      console.error(`FCM send failed for session ${sessionId}:`, code || err);
      if (
        code === "messaging/registration-token-not-registered" ||
        code === "messaging/invalid-registration-token"
      ) {
        await deviceRef.update({
          fcmToken: FieldValue.delete(),
          updatedAt: FieldValue.serverTimestamp(),
        });
      }
    }
  }
);

/**
 * HTTPS endpoint issuing short-lived STUN + TURN REST credentials for authenticated users.
 */
exports.getIceServers = onRequest(
  {
    region: "us-central1",
    secrets: [TURN_SHARED_SECRET],
    cors: false,
  },
  async (req, res) => {
    if (req.method !== "POST" && req.method !== "GET") {
      res.status(405).json({ error: "Method not allowed" });
      return;
    }

    const authHeader = req.headers.authorization || "";
    const match = authHeader.match(/^Bearer\s+(.+)$/i);
    if (!match) {
      res.status(401).json({ error: "Missing Firebase ID token" });
      return;
    }

    try {
      const decoded = await getAuth().verifyIdToken(match[1]);
      const db = getFirestore(DATABASE_ID);
      const devicesSnap = await db
        .collection("users")
        .doc(decoded.uid)
        .collection("devices")
        .where("pairingStatus", "==", "TRUSTED")
        .limit(1)
        .get();

      if (devicesSnap.empty) {
        res.status(403).json({ error: "No trusted devices registered for account" });
        return;
      }

      const payload = buildEphemeralIceServers({
        uid: decoded.uid,
        turnUrlsCsv: process.env.TURN_URLS || "",
        turnSharedSecret: TURN_SHARED_SECRET.value() || "",
        ttlSeconds: 3600,
      });

      res.status(200).json(payload);
    } catch (err) {
      console.error("getIceServers failed:", err);
      res.status(401).json({ error: "Invalid or expired authorization token" });
    }
  }
);
