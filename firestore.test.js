const fs = require("node:fs");
const { describe, it, before, after, beforeEach } = require("node:test");
const assert = require("node:assert/strict");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");

const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const [EMU_HOST, EMU_PORT_STR] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const EMU_PORT = Number(EMU_PORT_STR || "8085");

const ALICE_UID = "user_alice_001";
const BOB_UID = "user_bob_002";

const validPastTime = () => new Date(Date.now() - 1000);
const futureTime = () => new Date(Date.now() + 60000);

function validVaultDoc(ts = validPastTime()) {
  return {
    keyCheckCiphertext: "v1:aGVsbG8=:d29ybGQ=",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validDeviceDoc(ts = validPastTime()) {
  return {
    name: "Pixel 9 (Primary SIM)",
    syncMode: "TWO_WAY",
    alertsEnabled: true,
    smsSyncEnabled: true,
    notifSyncEnabled: true,
    callLogSyncEnabled: true,
    liveSyncActive: true,
    platformModel: "Google Pixel 9",
    batteryPercent: 84,
    charging: false,
    ringerMode: "NORMAL",
    networkType: "Wi-Fi",
    lastSeenAt: ts,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validThreadDoc(ts = validPastTime(), overrides = {}) {
  return {
    phoneNumber: "+15551234567",
    encryptedContactName: "v1:bmFtZQ==:Y2lwaGVy",
    encryptedLastPreview: "v1:cHJldg==:Y2lwaGVy",
    lastMessageDirection: "INCOMING_SMS",
    lastSenderDeviceId: "dev_phone_b_01",
    lastSenderDeviceName: "Pixel 5",
    lastMessageAtMillis: Date.now() - 2000,
    unreadCount: 1,
    pendingReplyCount: 0,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function validMessageDoc(ts = validPastTime(), overrides = {}) {
  return {
    encryptedBody: "v1:Ym9keQ==:Y2lwaGVy",
    direction: "OUTGOING_REPLY",
    sourceDeviceId: "dev_phone_a_01",
    sourceDeviceName: "Galaxy S24+",
    targetDeviceId: "dev_phone_b_01",
    dispatchStatus: "PENDING_DISPATCH",
    statusNote: "",
    sentAtMillis: Date.now() - 2000,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function validNotificationDoc(ts = validPastTime()) {
  return {
    packageName: "com.whatsapp",
    appName: "WhatsApp",
    encryptedTitle: "v1:dGl0bGU=:Y2lwaGVy",
    encryptedBody: "v1:Ym9keQ==:Y2lwaGVy",
    sourceDeviceId: "dev_phone_b_01",
    sourceDeviceName: "Pixel 9 (Phone B)",
    read: false,
    postedAtMillis: Date.now() - 2000,
    postedAt: ts,
    updatedAt: ts,
  };
}

function validAppSyncRuleDoc(ts = validPastTime(), overrides = {}) {
  return {
    packageName: "com.whatsapp",
    appName: "WhatsApp",
    syncEnabled: true,
    alertMode: "ON",
    notificationCount: 1,
    lastNotifiedAt: ts,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

function validRemoteCommandDoc(ts = validPastTime(), commandType = "PING_RING") {
  return {
    targetDeviceId: "dev_phone_b_01",
    sourceDeviceId: "dev_phone_a_01",
    sourceDeviceName: "Galaxy S25",
    commandType,
    status: "PENDING",
    resultMessage: "",
    createdAt: ts,
    updatedAt: ts,
  };
}

function validCallLogDoc(ts = validPastTime(), overrides = {}) {
  return {
    encryptedPhoneNumber: "v1:bnVt:Y2lwaGVy",
    encryptedContactName: "v1:bmFtZQ==:Y2lwaGVy",
    callType: "MISSED",
    durationSeconds: 0,
    callTimestampMillis: Date.now() - 5000,
    sourceDeviceId: "dev_phone_b_01",
    sourceDeviceName: "Pixel 9",
    read: false,
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
}

describe("BridgeLine Firestore Security Rules", () => {
  let testEnv;

  before(async () => {
    testEnv = await initializeTestEnvironment({
      projectId: PROJECT_ID,
      firestore: {
        rules: fs.readFileSync("firestore.rules", "utf8"),
        host: EMU_HOST,
        port: EMU_PORT,
      },
    });
  });

  after(async () => {
    if (testEnv) {
      await testEnv.cleanup();
    }
  });

  beforeEach(async () => {
    await testEnv.clearFirestore();
  });

  async function seedAliceData() {
    await testEnv.withSecurityRulesDisabled(async (ctx) => {
      const db = ctx.firestore();
      const ts = validPastTime();
      const base = db.collection("users").doc(ALICE_UID);
      await base.collection("vault").doc("config").set(validVaultDoc(ts));
      await base.collection("devices").doc("dev_phone_b_01").set(validDeviceDoc(ts));
      await base.collection("threads").doc("num_15551234567").set(validThreadDoc(ts));
      await base
        .collection("threads")
        .doc("num_15551234567")
        .collection("messages")
        .doc("msg_001")
        .set(validMessageDoc(ts));
      await base.collection("notifications").doc("notif_001").set(validNotificationDoc(ts));
      await base.collection("appSyncRules").doc("app_com_whatsapp").set(validAppSyncRuleDoc(ts));
      await base.collection("remoteCommands").doc("cmd_001").set(validRemoteCommandDoc(ts));
      await base.collection("callLogs").doc("call_001").set(validCallLogDoc(ts));
    });
  }

  describe("Unauthenticated denial", () => {
    it("denies all reads and writes across every collection when unauthenticated", async () => {
      await seedAliceData();
      const db = testEnv.unauthenticatedContext().firestore();
      const base = db.collection("users").doc(ALICE_UID);

      await assertFails(base.collection("vault").doc("config").get());
      await assertFails(base.collection("vault").doc("config").set(validVaultDoc()));
      await assertFails(base.collection("devices").get());
      await assertFails(base.collection("devices").doc("dev_new").set(validDeviceDoc()));
      await assertFails(base.collection("threads").get());
      await assertFails(base.collection("threads").doc("num_999").set(validThreadDoc()));
      await assertFails(base.collection("threads").doc("num_15551234567").collection("messages").get());
      await assertFails(base.collection("notifications").get());
      await assertFails(base.collection("appSyncRules").get());
      await assertFails(base.collection("remoteCommands").get());
      await assertFails(base.collection("callLogs").get());
      await assertFails(base.collection("callLogs").doc("call_new").set(validCallLogDoc()));
      await assertFails(db.collection("randomCollection").doc("doc1").set({ hello: "world" }));
    });
  });

  describe("Cross-user isolation", () => {
    it("denies Bob from reading, listing, modifying, or deleting Alice's data", async () => {
      await seedAliceData();
      const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
      const aliceBase = bobDb.collection("users").doc(ALICE_UID);

      await assertFails(aliceBase.collection("vault").doc("config").get());
      await assertFails(aliceBase.collection("vault").doc("config").update({ keyCheckCiphertext: "v1:hack:hack", updatedAt: validPastTime() }));
      await assertFails(aliceBase.collection("devices").doc("dev_phone_b_01").get());
      await assertFails(aliceBase.collection("devices").get());
      await assertFails(aliceBase.collection("devices").doc("dev_phone_b_01").delete());
      await assertFails(aliceBase.collection("threads").doc("num_15551234567").get());
      await assertFails(aliceBase.collection("threads").get());
      await assertFails(aliceBase.collection("threads").doc("num_15551234567").collection("messages").get());
      await assertFails(aliceBase.collection("threads").doc("num_15551234567").collection("messages").doc("msg_001").delete());
      await assertFails(aliceBase.collection("notifications").get());
      await assertFails(aliceBase.collection("notifications").doc("notif_001").update({ read: true, updatedAt: validPastTime() }));
      await assertFails(aliceBase.collection("appSyncRules").get());
      await assertFails(aliceBase.collection("appSyncRules").doc("app_com_whatsapp").update({ syncEnabled: false, updatedAt: validPastTime() }));
      await assertFails(aliceBase.collection("remoteCommands").get());
      await assertFails(aliceBase.collection("remoteCommands").doc("cmd_001").set(validRemoteCommandDoc()));
      await assertFails(aliceBase.collection("callLogs").get());
      await assertFails(aliceBase.collection("callLogs").doc("call_001").update({ read: true, updatedAt: validPastTime() }));
    });
  });

  describe("Vault config rules", () => {
    it("allows owner to create, get, update, and delete vault/config, and blocks invalid mutations", async () => {
      const db = testEnv.authenticatedContext(ALICE_UID).firestore();
      const vaultRef = db.collection("users").doc(ALICE_UID).collection("vault").doc("config");

      // Wrong doc id blocked
      await assertFails(
        db.collection("users").doc(ALICE_UID).collection("vault").doc("other").set(validVaultDoc())
      );

      // Ghost 'id' field blocked
      await assertFails(vaultRef.set({ ...validVaultDoc(), id: "config" }));

      // Future timestamp blocked
      await assertFails(vaultRef.set(validVaultDoc(futureTime())));

      // Valid create & get
      await assertSucceeds(vaultRef.set(validVaultDoc()));
      await assertSucceeds(vaultRef.get());

      // Valid update
      await assertSucceeds(
        vaultRef.update({
          keyCheckCiphertext: "v1:bmV3:a2V5",
          updatedAt: validPastTime(),
        })
      );

      // Immutable createdAt cannot change
      await assertFails(
        vaultRef.update({
          createdAt: new Date(Date.now() - 50000),
          updatedAt: validPastTime(),
        })
      );

      await assertSucceeds(vaultRef.delete());
    });
  });

  describe("Device profiles & telemetry rules", () => {
    it("allows create, config update, telemetry heartbeat, ordered list, and delete; blocks bad payloads", async () => {
      const db = testEnv.authenticatedContext(ALICE_UID).firestore();
      const devicesCol = db.collection("users").doc(ALICE_UID).collection("devices");
      const devRef = devicesCol.doc("dev_phone_a_01");

      // Reject bad syncMode, battery > 100, and ghost id field
      await assertFails(devRef.set({ ...validDeviceDoc(), syncMode: "INVALID_MODE" }));
      await assertFails(devRef.set({ ...validDeviceDoc(), batteryPercent: 105 }));
      await assertFails(devRef.set({ ...validDeviceDoc(), id: "dev_phone_a_01" }));

      // Create
      await assertSucceeds(devRef.set(validDeviceDoc()));

      // Config update (matches BridgeLineRepository.registerOrUpdateDevice)
      await assertSucceeds(
        devRef.update({
          name: "My Primary Phone",
          syncMode: "RECEIVE_ONLY",
          alertsEnabled: true,
          smsSyncEnabled: true,
          notifSyncEnabled: false,
          callLogSyncEnabled: false,
          liveSyncActive: true,
          platformModel: "Google Pixel 9 Pro",
          batteryPercent: 72,
          charging: true,
          ringerMode: "VIBRATE",
          networkType: "5G",
          lastSeenAt: validPastTime(),
          updatedAt: validPastTime(),
        })
      );

      // Telemetry heartbeat (matches BridgeLineRepository.updateTelemetryHeartbeat)
      await assertSucceeds(
        devRef.update({
          liveSyncActive: false,
          batteryPercent: 70,
          charging: false,
          ringerMode: "SILENT",
          networkType: "Wi-Fi",
          lastSeenAt: validPastTime(),
          updatedAt: validPastTime(),
        })
      );

      // Immutable createdAt blocked
      await assertFails(
        devRef.update({
          createdAt: new Date(Date.now() - 100000),
          updatedAt: validPastTime(),
        })
      );

      // List query matching repository
      const snap = await assertSucceeds(devicesCol.orderBy("lastSeenAt", "desc").get());
      assert.equal(snap.size, 1);

      await assertSucceeds(devRef.delete());
    });
  });

  describe("Encrypted SMS threads & messages rules", () => {
    it("supports atomic batch thread+message create, dispatch status lock, queries, and cleanup", async () => {
      const db = testEnv.authenticatedContext(ALICE_UID).firestore();
      const base = db.collection("users").doc(ALICE_UID);
      const threadRef = base.collection("threads").doc("num_15559876543");
      const msgRef = threadRef.collection("messages").doc("msg_init_1");

      // Creating message without existing/batched parent thread fails (existsAfter)
      await assertFails(msgRef.set(validMessageDoc()));

      // Atomic batch creation (matches syncIncomingSms & sendEncryptedReply)
      const batch = db.batch();
      batch.set(threadRef, validThreadDoc());
      batch.set(msgRef, validMessageDoc());
      await assertSucceeds(batch.commit());

      // Mark thread read (matches markThreadRead)
      await assertSucceeds(
        threadRef.update({
          unreadCount: 0,
          updatedAt: validPastTime(),
        })
      );

      // Update pendingReplyCount + message dispatchStatus (matches updateMessageDispatchStatus transaction)
      await assertSucceeds(
        msgRef.update({
          dispatchStatus: "DISPATCHED",
          statusNote: "Sent via carrier SMS",
          updatedAt: validPastTime(),
        })
      );
      await assertSucceeds(
        threadRef.update({
          pendingReplyCount: 0,
          updatedAt: validPastTime(),
        })
      );

      // Terminal state lock: once DISPATCHED, message cannot be updated again
      await assertFails(
        msgRef.update({
          dispatchStatus: "FAILED",
          statusNote: "Attempt tamper",
          updatedAt: validPastTime(),
        })
      );

      // Mutating encryptedBody on a pending message is blocked
      const msg2Ref = threadRef.collection("messages").doc("msg_init_2");
      await assertSucceeds(msg2Ref.set(validMessageDoc()));
      await assertFails(
        msg2Ref.update({
          encryptedBody: "v1:dGFtcGVy:Y2lwaGVy",
          updatedAt: validPastTime(),
        })
      );

      // Queries matching repository
      await assertSucceeds(base.collection("threads").orderBy("updatedAt", "desc").get());
      await assertSucceeds(threadRef.collection("messages").orderBy("createdAt", "asc").get());
      await assertSucceeds(
        threadRef.collection("messages").where("dispatchStatus", "==", "PENDING_DISPATCH").get()
      );

      // Delete messages and thread
      const delBatch = db.batch();
      delBatch.delete(msgRef);
      delBatch.delete(msg2Ref);
      delBatch.delete(threadRef);
      await assertSucceeds(delBatch.commit());
    });
  });

  describe("Notification history & per-app sync rules", () => {
    it("supports atomic notification+rule batch, per-app toggle, read flag, queries, and immutability", async () => {
      const db = testEnv.authenticatedContext(ALICE_UID).firestore();
      const base = db.collection("users").doc(ALICE_UID);
      const notifRef = base.collection("notifications").doc("notif_101");
      const ruleRef = base.collection("appSyncRules").doc("app_com_whatsapp");

      // Atomic batch create (matches recordSyncedNotification)
      const batch = db.batch();
      batch.set(notifRef, validNotificationDoc());
      batch.set(ruleRef, validAppSyncRuleDoc());
      await assertSucceeds(batch.commit());

      // Mark notification read
      await assertSucceeds(
        notifRef.update({
          read: true,
          updatedAt: validPastTime(),
        })
      );

      // Cannot alter packageName or postedAt on notification
      await assertFails(
        notifRef.update({
          packageName: "com.other.app",
          updatedAt: validPastTime(),
        })
      );

      // Switch per-app alertMode to SILENT, OFF, and back to ON (matches setAppAlertMode)
      await assertSucceeds(
        ruleRef.update({
          alertMode: "SILENT",
          syncEnabled: true,
          updatedAt: validPastTime(),
        })
      );
      await assertSucceeds(
        ruleRef.update({
          alertMode: "OFF",
          syncEnabled: false,
          updatedAt: validPastTime(),
        })
      );
      await assertFails(
        ruleRef.update({
          alertMode: "LOUD_ONLY",
          updatedAt: validPastTime(),
        })
      );

      // Increment notification count (matches recordSyncedNotification)
      await assertSucceeds(
        ruleRef.update({
          appName: "WhatsApp Messenger",
          notificationCount: 2,
          lastNotifiedAt: validPastTime(),
          updatedAt: validPastTime(),
        })
      );

      // Cannot alter packageName on rule
      await assertFails(
        ruleRef.update({
          packageName: "com.spoofed",
          updatedAt: validPastTime(),
        })
      );

      // Negative postedAtMillis rejected
      await assertFails(
        base.collection("notifications").doc("notif_bad_ts").set({
          ...validNotificationDoc(),
          postedAtMillis: -1,
        })
      );

      // Queries matching repository (including retention cleanup range queries)
      await assertSucceeds(base.collection("notifications").orderBy("postedAt", "desc").limit(200).get());
      await assertSucceeds(
        base.collection("notifications").where("packageName", "==", "com.whatsapp").get()
      );
      await assertSucceeds(
        base.collection("notifications").where("postedAt", "<", new Date()).get()
      );
      await assertSucceeds(base.collection("appSyncRules").orderBy("appName", "asc").get());

      await assertSucceeds(notifRef.delete());
      await assertSucceeds(ruleRef.delete());
    });
  });

  describe("Remote control commands rules", () => {
    it("enforces PENDING creation, single transition to EXECUTED/FAILED, and blocks tampering", async () => {
      const db = testEnv.authenticatedContext(ALICE_UID).firestore();
      const cmdsCol = db.collection("users").doc(ALICE_UID).collection("remoteCommands");
      const cmdRef = cmdsCol.doc("cmd_ping_1");

      // Must start as PENDING
      await assertFails(cmdRef.set({ ...validRemoteCommandDoc(), status: "EXECUTED" }));
      // Reject unknown commandType
      await assertFails(cmdRef.set({ ...validRemoteCommandDoc(), commandType: "WIPE_PHONE" }));

      // Valid create
      await assertSucceeds(cmdRef.set(validRemoteCommandDoc()));

      // Valid transition PENDING -> EXECUTED
      await assertSucceeds(
        cmdRef.update({
          status: "EXECUTED",
          resultMessage: "Phone B rang loudly for 4s",
          updatedAt: validPastTime(),
        })
      );

      // Terminal state lock: cannot update once EXECUTED
      await assertFails(
        cmdRef.update({
          status: "FAILED",
          resultMessage: "Trying to overwrite",
          updatedAt: validPastTime(),
        })
      );

      // List query & retention cleanup range query matching repository
      const snap = await assertSucceeds(cmdsCol.orderBy("createdAt", "desc").limit(30).get());
      assert.equal(snap.size, 1);
      await assertSucceeds(cmdsCol.where("createdAt", "<", new Date()).get());

      // SYNC_CALL_LOG command type accepted
      const callCmdRef = cmdsCol.doc("cmd_calls_1");
      await assertSucceeds(callCmdRef.set(validRemoteCommandDoc(validPastTime(), "SYNC_CALL_LOG")));
      await assertSucceeds(callCmdRef.delete());

      await assertSucceeds(cmdRef.delete());
    });
  });

  describe("Synced call logs rules", () => {
    it("allows owner create, mark-read, ordered list, and delete; blocks tampering", async () => {
      const db = testEnv.authenticatedContext(ALICE_UID).firestore();
      const callsCol = db.collection("users").doc(ALICE_UID).collection("callLogs");
      const callRef = callsCol.doc("call_abc123");

      // Invalid callType or negative duration blocked
      await assertFails(callRef.set(validCallLogDoc(validPastTime(), { callType: "UNKNOWN" })));
      await assertFails(callRef.set(validCallLogDoc(validPastTime(), { durationSeconds: -5 })));

      // Valid create
      await assertSucceeds(callRef.set(validCallLogDoc()));

      // Mark missed call read
      await assertSucceeds(
        callRef.update({
          read: true,
          updatedAt: validPastTime(),
        })
      );

      // Immutable sourceDeviceId & callTimestampMillis cannot change
      await assertFails(
        callRef.update({
          sourceDeviceId: "dev_spoofed",
          updatedAt: validPastTime(),
        })
      );
      await assertFails(
        callRef.update({
          callTimestampMillis: 123456,
          updatedAt: validPastTime(),
        })
      );

      // Ordered query matching repository
      const snap = await assertSucceeds(callsCol.orderBy("callTimestampMillis", "desc").limit(200).get());
      assert.equal(snap.size, 1);

      await assertSucceeds(callRef.delete());
    });
  });
});
