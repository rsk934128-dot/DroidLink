const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const DEVICE_ID = "dl_abc12345";
const REC_ID = "rec_101";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated user cannot read or write devices or recordings", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("devices").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("recordings").get());

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("devices").doc(DEVICE_ID).set({
      userId: ALICE_UID,
      deviceName: "Pixel 9",
      deviceModel: "Google Pixel 9",
      androidVersion: "Android 16",
      online: true,
      batteryPercent: 85,
      accessibilityReady: true,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Authenticated owner can create, list, partially update, and delete device record", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const devRef = aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc(DEVICE_ID);

  // Create without @DocumentId `id` field
  await assertSucceeds(
    devRef.set({
      userId: ALICE_UID,
      deviceName: "Work Phone",
      deviceModel: "Realme 12",
      androidVersion: "Android 15",
      online: true,
      batteryPercent: 90,
      accessibilityReady: false,
      vercelUrl: "https://droidlink.vercel.app",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );

  // Partial update
  await assertSucceeds(
    devRef.update({
      deviceName: "Primary Phone",
      accessibilityReady: true,
      batteryPercent: 82,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    devRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field / @DocumentId field on create
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dl_ghost").set({
      id: "dl_ghost",
      userId: ALICE_UID,
      deviceName: "Ghost",
      deviceModel: "Model",
      androidVersion: "Android 15",
      online: true,
      batteryPercent: 50,
      accessibilityReady: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc("dl_future").set({
      userId: ALICE_UID,
      deviceName: "Future",
      deviceModel: "Model",
      androidVersion: "Android 15",
      online: true,
      batteryPercent: 50,
      accessibilityReady: false,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertSucceeds(devRef.delete());
});

test("Authenticated owner can create, update, and list recording logs; invalid enums fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const recRef = aliceDb.collection("users").doc(ALICE_UID).collection("recordings").doc(REC_ID);

  await assertSucceeds(
    recRef.set({
      userId: ALICE_UID,
      deviceId: DEVICE_ID,
      deviceName: "Primary Phone",
      title: "Client Call #1",
      callMode: "OFFLINE_GSM",
      durationMs: 42000,
      fileSizeBytes: 128400,
      syncStatus: "PENDING",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("recordings").get()
  );

  await assertSucceeds(
    recRef.update({
      syncStatus: "SYNCED",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Invalid callMode enum rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("recordings").doc("rec_bad").set({
      userId: ALICE_UID,
      deviceId: DEVICE_ID,
      deviceName: "Primary Phone",
      title: "Invalid",
      callMode: "UNKNOWN_MODE",
      durationMs: 1000,
      fileSizeBytes: 1000,
      syncStatus: "PENDING",
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Cross-user isolation: Alice cannot read or write Bob's devices or recordings", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await db.collection("users").doc(BOB_UID).collection("devices").doc(DEVICE_ID).set({
      userId: BOB_UID,
      deviceName: "Bob Phone",
      deviceModel: "Pixel 8",
      androidVersion: "Android 15",
      online: true,
      batteryPercent: 75,
      accessibilityReady: true,
      createdAt: created,
      updatedAt: created,
    });
    await db.collection("users").doc(BOB_UID).collection("recordings").doc(REC_ID).set({
      userId: BOB_UID,
      deviceId: DEVICE_ID,
      deviceName: "Bob Phone",
      title: "Bob Call",
      callMode: "ONLINE_VOIP",
      durationMs: 15000,
      fileSizeBytes: 64000,
      syncStatus: "SYNCED",
      createdAt: created,
      updatedAt: created,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("devices").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("devices").doc(DEVICE_ID).get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("devices").doc(DEVICE_ID).update({
      deviceName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("recordings").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("recordings").doc(REC_ID).delete());
});
