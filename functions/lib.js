const crypto = require("node:crypto");

const DEFAULT_STUN_SERVERS = [
  { urls: ["stun:stun.l.google.com:19302", "stun:stun1.l.google.com:19302"] },
];

/**
 * Validates whether an FCM connection alert should be dispatched for a newly created session.
 */
function validateSessionPushEligibility({ session, targetDevice, userId }) {
  if (!session || session.userId !== userId) {
    return { allowed: false, reason: "SESSION_OWNER_MISMATCH" };
  }
  if (session.status !== "REQUESTED") {
    return { allowed: false, reason: "SESSION_NOT_REQUESTED" };
  }
  if (!targetDevice) {
    return { allowed: false, reason: "TARGET_DEVICE_MISSING" };
  }
  if (targetDevice.pairingStatus !== "TRUSTED") {
    return { allowed: false, reason: "TARGET_DEVICE_REVOKED" };
  }
  if (!targetDevice.fcmToken || typeof targetDevice.fcmToken !== "string" || targetDevice.fcmToken.trim().length < 16) {
    return { allowed: false, reason: "MISSING_FCM_TOKEN" };
  }
  return { allowed: true, reason: "OK" };
}

/**
 * Generates short-lived Coturn REST API ephemeral HMAC-SHA1 TURN credentials.
 * Never embeds long-lived TURN secrets into the mobile client.
 */
function buildEphemeralIceServers({ uid, turnUrlsCsv, turnSharedSecret, ttlSeconds = 3600, nowEpochSec = Math.floor(Date.now() / 1000) }) {
  const iceServers = [...DEFAULT_STUN_SERVERS];
  const urls = String(turnUrlsCsv || "")
    .split(",")
    .map((u) => u.trim())
    .filter(Boolean);

  if (!urls.length || !turnSharedSecret) {
    return {
      iceServers,
      turnEnabled: false,
      ttlSeconds,
      expiresAtEpochSec: nowEpochSec + ttlSeconds,
    };
  }

  const expiry = nowEpochSec + ttlSeconds;
  const username = `${expiry}:${uid}`;
  const credential = crypto
    .createHmac("sha1", turnSharedSecret)
    .update(username)
    .digest("base64");

  iceServers.push({
    urls,
    username,
    credential,
  });

  return {
    iceServers,
    turnEnabled: true,
    ttlSeconds,
    expiresAtEpochSec: expiry,
  };
}

module.exports = {
  DEFAULT_STUN_SERVERS,
  validateSessionPushEligibility,
  buildEphemeralIceServers,
};
