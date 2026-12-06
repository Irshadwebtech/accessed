const { test } = require("node:test");
const assert = require("node:assert/strict");
const crypto = require("node:crypto");
const { validateSessionPushEligibility, buildEphemeralIceServers } = require("./lib");

test("validateSessionPushEligibility allows trusted device on REQUESTED session", () => {
  const res = validateSessionPushEligibility({
    userId: "uid_1",
    session: { userId: "uid_1", status: "REQUESTED", targetDeviceId: "dev_2" },
    targetDevice: { pairingStatus: "TRUSTED", fcmToken: "fcm_valid_token_1234567890" },
  });
  assert.equal(res.allowed, true);
});

test("validateSessionPushEligibility blocks revoked or cross-user devices", () => {
  const revoked = validateSessionPushEligibility({
    userId: "uid_1",
    session: { userId: "uid_1", status: "REQUESTED" },
    targetDevice: { pairingStatus: "REVOKED", fcmToken: "fcm_valid_token_1234567890" },
  });
  assert.equal(revoked.allowed, false);
  assert.equal(revoked.reason, "TARGET_DEVICE_REVOKED");

  const crossUser = validateSessionPushEligibility({
    userId: "uid_1",
    session: { userId: "uid_2", status: "REQUESTED" },
    targetDevice: { pairingStatus: "TRUSTED", fcmToken: "fcm_valid_token_1234567890" },
  });
  assert.equal(crossUser.allowed, false);
  assert.equal(crossUser.reason, "SESSION_OWNER_MISMATCH");
});

test("buildEphemeralIceServers generates valid RFC HMAC-SHA1 TURN credentials", () => {
  const result = buildEphemeralIceServers({
    uid: "uid_1",
    turnUrlsCsv: "turn:turn.example.com:3478,turns:turn.example.com:5349",
    turnSharedSecret: "super-secret-coturn-key",
    ttlSeconds: 3600,
    nowEpochSec: 1700000000,
  });

  assert.equal(result.turnEnabled, true);
  assert.equal(result.iceServers.length, 2);
  const turnServer = result.iceServers[1];
  assert.equal(turnServer.username, "1700003600:uid_1");
  const expected = crypto
    .createHmac("sha1", "super-secret-coturn-key")
    .update("1700003600:uid_1")
    .digest("base64");
  assert.equal(turnServer.credential, expected);
});

test("buildEphemeralIceServers falls back cleanly to STUN-only when secret is unset", () => {
  const result = buildEphemeralIceServers({
    uid: "uid_1",
    turnUrlsCsv: "",
    turnSharedSecret: "",
  });
  assert.equal(result.turnEnabled, false);
  assert.equal(result.iceServers.length, 1);
  assert.ok(result.iceServers[0].urls[0].startsWith("stun:"));
});
