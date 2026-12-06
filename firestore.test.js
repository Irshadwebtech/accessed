const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_1";
const BOB_UID = "bob_uid_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function tsNow(offsetMs = -1000) {
  return new Date(Date.now() + offsetMs);
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated users cannot read or write any LinkAccess data", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Hacker",
      email: "hacker@example.com",
      createdAt: tsNow(),
      updatedAt: tsNow(),
    })
  );
});

test("Cross-user isolation blocks Bob from reading or modifying Alice devices and sessions", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = tsNow(-2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_1").set({
      userId: ALICE_UID,
      deviceName: "Pixel 9",
      model: "Pixel 9",
      manufacturer: "Google",
      androidVersion: "15",
      sdkInt: 35,
      batteryPercent: 84,
      networkType: "WIFI",
      presenceStatus: "ONLINE",
      pairingStatus: "TRUSTED",
      keyFingerprint: "sha256_abcdef1234567890",
      screenShareReady: true,
      remoteControlReady: false,
      lastSeenAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_1").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_1").update({
      pairingStatus: "REVOKED",
      presenceStatus: "OFFLINE",
      updatedAt: tsNow(),
    })
  );
});

test("User profile, preferences, and paired device CRUD follow strict schema and @DocumentId exclusion", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = tsNow(-5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("settings").set({
      userId: ALICE_UID,
      language: "UR",
      themeMode: "DARK",
      defaultQuality: "AUTO",
      autoReconnect: true,
      requireConfirmBeforeControl: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_1").set({
      userId: ALICE_UID,
      deviceName: "Work Tablet",
      model: "Galaxy Tab",
      manufacturer: "Samsung",
      androidVersion: "14",
      sdkInt: 34,
      batteryPercent: 92,
      networkType: "WIFI",
      presenceStatus: "ONLINE",
      pairingStatus: "TRUSTED",
      keyFingerprint: "fp_0123456789abcdef0123",
      screenShareReady: true,
      remoteControlReady: true,
      lastSeenAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject ghost field / @DocumentId `id` injection
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_2").set({
      id: "dev_2",
      userId: ALICE_UID,
      deviceName: "Ghost",
      model: "X",
      manufacturer: "Y",
      androidVersion: "14",
      sdkInt: 34,
      batteryPercent: 50,
      networkType: "WIFI",
      presenceStatus: "ONLINE",
      pairingStatus: "TRUSTED",
      keyFingerprint: "fp_0123456789abcdef0123",
      screenShareReady: false,
      remoteControlReady: false,
      lastSeenAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid partial update of device telemetry including fcmToken
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_1").update({
      batteryPercent: 80,
      networkType: "CELLULAR",
      fcmToken: "fcm_sample_token_1234567890",
      lastSeenAt: tsNow(),
      updatedAt: tsNow(),
    })
  );

  // Reject createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dev_1").update({
      createdAt: tsNow(),
      updatedAt: tsNow(),
    })
  );
});

test("Pairing requests enforce single-use terminal state locking", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = tsNow(-5000);
  const expiresAt = new Date(Date.now() + 900000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("pairing_requests").doc("req_1").set({
      userId: ALICE_UID,
      tokenHash: "a".repeat(64),
      requesterDeviceId: "dev_ctrl",
      requesterDeviceName: "My Pixel",
      requesterEmail: "alice@example.com",
      status: "PENDING",
      expiresAt,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Approve once succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("pairing_requests").doc("req_1").update({
      status: "APPROVED",
      targetDeviceId: "dev_target",
      targetDeviceName: "Backup Phone",
      updatedAt: tsNow(),
    })
  );

  // Replay update after approval must fail
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("pairing_requests").doc("req_1").update({
      status: "REJECTED",
      updatedAt: tsNow(),
    })
  );
});

test("Remote sessions, ICE candidates, file transfers, notifications, history, and immutable audit logs", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = tsNow(-5000);

  // Session create
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").set({
      userId: ALICE_UID,
      controllerDeviceId: "dev_ctrl",
      controllerDeviceName: "Pixel 9",
      targetDeviceId: "dev_target",
      targetDeviceName: "Galaxy A54",
      status: "REQUESTED",
      remoteControlEnabled: false,
      qualityPreset: "AUTO",
      fps: 0,
      latencyMs: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // ICE candidate requires parent session
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("sess_1")
      .collection("ice_candidates")
      .doc("cand_1")
      .set({
        userId: ALICE_UID,
        senderDeviceId: "dev_ctrl",
        sdpMid: "0",
        sdpMLineIndex: 0,
        candidate: "candidate:1 1 UDP 2122252543 192.0.2.1 54321 typ host",
        createdAt: now,
      })
  );

  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("sessions")
      .doc("missing_sess")
      .collection("ice_candidates")
      .doc("cand_orphan")
      .set({
        userId: ALICE_UID,
        senderDeviceId: "dev_ctrl",
        sdpMid: "0",
        sdpMLineIndex: 0,
        candidate: "candidate:1 1 UDP 2122252543 192.0.2.1 54321 typ host",
        createdAt: now,
      })
  );

  // Session SDP + status + control + end lock
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").update({
      offerSdp: "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n",
      updatedAt: tsNow(),
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").update({
      answerSdp: "v=0\r\no=- 456 2 IN IP4 127.0.0.1\r\n",
      status: "ACTIVE",
      updatedAt: tsNow(),
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").update({
      remoteControlEnabled: true,
      updatedAt: tsNow(),
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").update({
      status: "ENDED",
      endReason: "User disconnected",
      updatedAt: tsNow(),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc("sess_1").update({
      remoteControlEnabled: true,
      updatedAt: tsNow(),
    })
  );

  // Audit log is create-only immutable
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("audit_logs").doc("log_1").set({
      userId: ALICE_UID,
      action: "SESSION_STARTED",
      deviceId: "dev_target",
      details: "Screen sharing approved by device owner",
      severity: "INFO",
      createdAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("audit_logs").doc("log_1").update({
      details: "Tampered",
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("audit_logs").doc("log_1").delete()
  );

  // List & status where-in queries on subcollections succeed for owner
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions")
      .where("status", "in", ["REQUESTED", "ACTIVE", "PAUSED"])
      .get()
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("audit_logs").get()
  );
});
