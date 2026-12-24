const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const crypto = require("node:crypto");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_123";
const BOB_UID = "bob_uid_456";
const EVE_UID = "eve_uid_789";
const DEVICE_ID = "dl_abc12345";
const REC_ID = "rec_101";
const CMD_ID = "cmd_001";
const PIN_HASH = crypto.createHash("sha256").update("droidlink-pair:482910").digest("hex");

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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("devices").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("recordings").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("commands").get());
  await assertFails(unauthDb.collection("pairLinks").doc(PIN_HASH).get());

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

test("Owner can create, list, partially update, and delete device record with telemetry", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const devRef = aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc(DEVICE_ID);

  await assertSucceeds(
    devRef.set({
      userId: ALICE_UID,
      deviceName: "Work Phone",
      deviceModel: "Realme 12",
      androidVersion: "Android 15",
      online: true,
      batteryPercent: 90,
      accessibilityReady: false,
      controllerUids: [],
      localIp: "192.168.1.50",
      sirenActive: false,
      cameraStreaming: false,
      screenMonitoring: false,
      micActive: false,
      emiLocked: false,
      shizukuReady: true,
      gpsLat: 23.8103,
      gpsLon: 90.4125,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").get()
  );

  await assertSucceeds(
    devRef.update({
      deviceName: "Primary Phone",
      batteryPercent: 82,
      controllerUids: [BOB_UID],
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

test("PairLinks prevent enumeration, allow get by exact hash, and allow atomic controller join only", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const now = new Date(Date.now() - 5000);
  const linkRefAlice = aliceDb.collection("pairLinks").doc(PIN_HASH);

  // Alice publishes her hashed PIN
  await assertSucceeds(
    linkRefAlice.set({
      ownerUid: ALICE_UID,
      ownerEmail: "alice@gmail.com",
      ownerName: "Alice Phone",
      pinHash: PIN_HASH,
      controllerUids: [],
      active: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Listing /pairLinks MUST fail (no PIN scraping)
  await assertFails(bobDb.collection("pairLinks").get());
  await assertFails(aliceDb.collection("pairLinks").get());

  // Bob can get by exact SHA-256 hash
  await assertSucceeds(bobDb.collection("pairLinks").doc(PIN_HASH).get());

  // Bob CANNOT hijack ownerUid or active
  await assertFails(
    bobDb.collection("pairLinks").doc(PIN_HASH).update({
      active: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob CANNOT add Eve instead of himself
  await assertFails(
    bobDb.collection("pairLinks").doc(PIN_HASH).update({
      controllerUids: [EVE_UID],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Bob CAN join with his own UID
  await assertSucceeds(
    bobDb.collection("pairLinks").doc(PIN_HASH).update({
      controllerUids: [BOB_UID],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Eve CANNOT remove Bob while joining
  await assertFails(
    eveDb.collection("pairLinks").doc(PIN_HASH).update({
      controllerUids: [EVE_UID],
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob CANNOT delete Alice's pairLink
  await assertFails(bobDb.collection("pairLinks").doc(PIN_HASH).delete());

  // Owner Alice CAN revoke all controllers
  await assertSucceeds(
    linkRefAlice.update({
      controllerUids: [],
      active: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Inactive link blocks new join
  await assertFails(
    eveDb.collection("pairLinks").doc(PIN_HASH).update({
      controllerUids: [EVE_UID],
      updatedAt: new Date(Date.now() - 200),
    })
  );
});

test("Cross-account paired controller can read shared device and queue commands, revoked instantly", async () => {
  const now = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("pairLinks").doc(PIN_HASH).set({
      ownerUid: ALICE_UID,
      ownerName: "Alice Host",
      pinHash: PIN_HASH,
      controllerUids: [BOB_UID],
      active: true,
      createdAt: now,
      updatedAt: now,
    });
    await db.collection("users").doc(ALICE_UID).collection("devices").doc(DEVICE_ID).set({
      userId: ALICE_UID,
      deviceName: "Alice Phone",
      deviceModel: "Pixel 8",
      androidVersion: "Android 15",
      online: true,
      batteryPercent: 75,
      accessibilityReady: true,
      controllerUids: [BOB_UID],
      createdAt: now,
      updatedAt: now,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();

  // Bob can query shared device via array-contains
  await assertSucceeds(
    bobDb.collection("users").doc(ALICE_UID).collection("devices")
      .where("controllerUids", "array-contains", BOB_UID)
      .get()
  );

  // Eve's filtered query is proven safe by rules and returns 0 docs (zero data leaked); direct/unfiltered reads fail
  const eveFilteredSnap = await assertSucceeds(
    eveDb.collection("users").doc(ALICE_UID).collection("devices")
      .where("controllerUids", "array-contains", EVE_UID)
      .get()
  );
  if (eveFilteredSnap.size !== 0) {
    throw new Error(`Expected 0 docs for Eve, got ${eveFilteredSnap.size}`);
  }
  await assertFails(eveDb.collection("users").doc(ALICE_UID).collection("devices").doc(DEVICE_ID).get());
  await assertFails(eveDb.collection("users").doc(ALICE_UID).collection("devices").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("devices").get());

  // Bob CAN queue a command on Alice's phone with valid active pinHash
  await assertSucceeds(
    bobDb.collection("users").doc(ALICE_UID).collection("commands").doc(CMD_ID).set({
      hostUid: ALICE_UID,
      senderUid: BOB_UID,
      senderEmail: "bob@gmail.com",
      deviceId: DEVICE_ID,
      pinHash: PIN_HASH,
      type: "siren_on",
      status: "PENDING",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Eve CANNOT queue a command even knowing pinHash
  await assertFails(
    eveDb.collection("users").doc(ALICE_UID).collection("commands").doc("cmd_eve").set({
      hostUid: ALICE_UID,
      senderUid: EVE_UID,
      deviceId: DEVICE_ID,
      pinHash: PIN_HASH,
      type: "siren_on",
      status: "PENDING",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob can read his own sent commands, NOT mutate status
  await assertSucceeds(
    bobDb.collection("users").doc(ALICE_UID).collection("commands")
      .where("senderUid", "==", BOB_UID)
      .get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("commands").doc(CMD_ID).update({
      status: "DONE",
      result: "Spoofed",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Host Alice CAN list PENDING commands and mark DONE
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("commands")
      .where("status", "==", "PENDING")
      .get()
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("commands").doc(CMD_ID).update({
      status: "DONE",
      result: "Alarm started",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Alice revokes pairLink -> Bob is blocked from creating new commands instantly
  await assertSucceeds(
    aliceDb.collection("pairLinks").doc(PIN_HASH).update({
      controllerUids: [],
      active: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("commands").doc("cmd_after_revoke").set({
      hostUid: ALICE_UID,
      senderUid: BOB_UID,
      deviceId: DEVICE_ID,
      pinHash: PIN_HASH,
      type: "siren_on",
      status: "PENDING",
      createdAt: new Date(Date.now() - 400),
      updatedAt: new Date(Date.now() - 400),
    })
  );
});

test("Recordings and pairedHosts remain strictly owner-only", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("recordings").doc(REC_ID).set({
      userId: ALICE_UID,
      deviceId: DEVICE_ID,
      deviceName: "Primary",
      title: "Call 1",
      callMode: "OFFLINE_GSM",
      durationMs: 12000,
      fileSizeBytes: 50000,
      syncStatus: "PENDING",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("recordings").get());

  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).collection("pairedHosts").doc(ALICE_UID).set({
      userId: BOB_UID,
      hostUid: ALICE_UID,
      hostName: "Alice Phone",
      hostEmail: "alice@gmail.com",
      pinHash: PIN_HASH,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("pairedHosts").get());
});

test("Live frames allow owner write, paired controller get, instant revoke, and block list/strangers", async () => {
  const now = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).collection("devices").doc(DEVICE_ID).set({
      userId: ALICE_UID,
      deviceName: "Alice Phone",
      deviceModel: "Pixel 8",
      androidVersion: "Android 15",
      online: true,
      batteryPercent: 80,
      accessibilityReady: true,
      controllerUids: [BOB_UID],
      createdAt: now,
      updatedAt: now,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const screenRefAlice = aliceDb.collection("users").doc(ALICE_UID)
    .collection("devices").doc(DEVICE_ID)
    .collection("live").doc("screen");

  await assertSucceeds(
    screenRefAlice.set({
      channel: "screen",
      frameBase64: "AAAA",
      width: 540,
      height: 960,
      seq: 1,
      ts: Date.now() - 1000,
      lens: "",
      source: "screen_share",
      active: true,
      updatedAt: now,
    })
  );

  // Paired controller Bob can get the screen frame
  await assertSucceeds(
    bobDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("live").doc("screen").get()
  );

  // Bob CANNOT write or list live frames
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("live").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("live").doc("screen").set({
        channel: "screen",
        frameBase64: "BBBB",
        width: 540,
        height: 960,
        seq: 2,
        ts: Date.now(),
        lens: "",
        source: "screen_share",
        active: true,
        updatedAt: now,
      })
  );

  // Eve and unauthenticated user CANNOT read
  await assertFails(
    eveDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("live").doc("screen").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("live").doc("screen").get()
  );

  // Invalid channel blocked
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("live").doc("audio").set({
        channel: "audio",
        frameBase64: "",
        width: 0,
        height: 0,
        seq: 1,
        ts: Date.now(),
        lens: "",
        source: "mic",
        active: true,
        updatedAt: now,
      })
  );

  // Revoking Bob from device controllerUids blocks reads immediately
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("devices").doc(DEVICE_ID).update({
      controllerUids: [],
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("live").doc("screen").get()
  );
});

test("Mic live channel and alerts subcollection enforce owner write and paired controller read", async () => {
  const now = new Date(Date.now() - 5000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).collection("devices").doc(DEVICE_ID).set({
      userId: ALICE_UID,
      deviceName: "Alice Phone",
      deviceModel: "Pixel 8",
      androidVersion: "Android 15",
      online: true,
      batteryPercent: 18,
      accessibilityReady: true,
      controllerUids: [BOB_UID],
      createdAt: now,
      updatedAt: now,
    });
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const eveDb = testEnv.authenticatedContext(EVE_UID).firestore();

  // Owner Alice can write mic audio frame with sample rate in height
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("live").doc("mic").set({
        channel: "mic",
        frameBase64: "AAAA",
        width: 35,
        height: 8000,
        seq: 1,
        ts: Date.now() - 500,
        lens: "",
        source: "mic_pcm8k",
        active: true,
        updatedAt: now,
      })
  );

  // Paired controller Bob can read mic channel; Eve cannot
  await assertSucceeds(
    bobDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("live").doc("mic").get()
  );
  await assertFails(
    eveDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("live").doc("mic").get()
  );

  // Owner Alice can list alerts even when empty (matches Kotlin observeAlerts snapshot listener)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("alerts").get()
  );
  // Paired controller Bob can also list alerts when empty
  await assertSucceeds(
    bobDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("alerts").get()
  );

  // Owner Alice can push an alert; Alice and Bob can read/list; Bob and Eve cannot write
  const alertRef = aliceDb.collection("users").doc(ALICE_UID)
    .collection("devices").doc(DEVICE_ID)
    .collection("alerts").doc("battery_low_1");
  await assertSucceeds(
    alertRef.set({
      category: "battery",
      severity: "warning",
      title: "Low Battery",
      message: "Battery dropped to 18%",
      ts: Date.now() - 500,
      updatedAt: now,
    })
  );
  await assertSucceeds(alertRef.get());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("alerts").get()
  );
  await assertSucceeds(
    bobDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("alerts").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("alerts").doc("fake").set({
        category: "system",
        severity: "critical",
        title: "Spoof",
        message: "Spoofed alert",
        ts: Date.now() - 200,
        updatedAt: now,
      })
  );
  await assertFails(
    eveDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("alerts").get()
  );
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID)
      .collection("devices").doc(DEVICE_ID)
      .collection("alerts").get()
  );
});

test("Owner can back up call recording audio chunks privately; other users cannot read or write them", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  const recRef = aliceDb.collection("users").doc(ALICE_UID).collection("recordings").doc("rec_audio_1");
  await assertSucceeds(
    recRef.set({
      userId: ALICE_UID,
      deviceId: DEVICE_ID,
      deviceName: "Primary Phone",
      title: "Phone Call (10:15 AM)",
      callMode: "OFFLINE_GSM",
      durationMs: 12000,
      fileSizeBytes: 64000,
      syncStatus: "PENDING",
      hasCloudAudio: false,
      audioChunkCount: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  const chunkRef = recRef.collection("audioChunks").doc("0");
  await assertSucceeds(
    chunkRef.set({
      userId: ALICE_UID,
      index: 0,
      totalChunks: 1,
      dataBase64: "AAAAGGZ0eXBNNEEg",
      updatedAt: now,
    })
  );

  await assertSucceeds(
    recRef.update({
      hasCloudAudio: true,
      audioChunkCount: 1,
      syncStatus: "SYNCED",
      updatedAt: now,
    })
  );

  await assertSucceeds(chunkRef.get());
  await assertSucceeds(recRef.collection("audioChunks").get());

  // Cross-user and unauthenticated access must fail
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("recordings").doc("rec_audio_1").collection("audioChunks").doc("0").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("recordings").doc("rec_audio_1").collection("audioChunks").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("recordings").doc("rec_audio_1").collection("audioChunks").doc("1").set({
      userId: BOB_UID,
      index: 1,
      totalChunks: 2,
      dataBase64: "AAAA",
      updatedAt: now,
    })
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("recordings").doc("rec_audio_1").collection("audioChunks").get()
  );

  // Oversized/invalid chunk index rejected
  await assertFails(
    recRef.collection("audioChunks").doc("101").set({
      userId: ALICE_UID,
      index: 101,
      totalChunks: 102,
      dataBase64: "AAAA",
      updatedAt: now,
    })
  );

  // Owner can clean up chunk and recording
  await assertSucceeds(chunkRef.delete());
  await assertSucceeds(recRef.delete());
});



