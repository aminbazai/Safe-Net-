const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const PARENT_UID = "parent_alice_01";
const CHILD_UID = "child_sam_02";
const STRANGER_UID = "stranger_eve_99";
const FAMILY_ID = "fam_alice_01";
const CODE_ID = "SN7K4Q9M2X8R";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function nowMinus(ms = 1000) {
  return new Date(Date.now() - ms);
}

function makeChildPayload(overrides = {}) {
  const ts = nowMinus(5000);
  return {
    childUid: CHILD_UID,
    parentUid: PARENT_UID,
    memberUids: [PARENT_UID, CHILD_UID],
    childName: "Sam",
    deviceName: "Pixel 8a",
    pairingCode: CODE_ID,
    locked: false,
    lockReason: "",
    dailyLimitMinutes: 120,
    usedTodayMinutes: 35,
    bedtimeEnabled: true,
    bedtimeStartHour: 21,
    bedtimeStartMinute: 30,
    bedtimeEndHour: 7,
    bedtimeEndMinute: 0,
    deviceAdminActive: false,
    supervisionVisible: true,
    locationSharingEnabled: true,
    batteryPercent: 82,
    onlineStatus: "ONLINE",
    createdAt: ts,
    updatedAt: ts,
    ...overrides,
  };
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

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(PARENT_UID).get());
  await assertFails(unauth.collection("families").doc(FAMILY_ID).get());
  await assertFails(unauth.collection("pairingCodes").doc(CODE_ID).get());
  await assertFails(
    unauth.collection("families").doc(FAMILY_ID).collection("children").doc(CHILD_UID).get()
  );
});

test("User profiles are strictly isolated per user", async () => {
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();
  const ts = nowMinus(2000);

  await assertSucceeds(
    parentDb.collection("users").doc(PARENT_UID).set({
      userId: PARENT_UID,
      role: "PARENT",
      displayName: "Alice",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    parentDb.collection("users").doc(PARENT_UID).update({
      familyId: FAMILY_ID,
      updatedAt: nowMinus(500),
    })
  );

  await assertFails(strangerDb.collection("users").doc(PARENT_UID).get());
  await assertFails(
    strangerDb.collection("users").doc(PARENT_UID).update({
      displayName: "Hacked",
      updatedAt: nowMinus(500),
    })
  );
});

test("Atomic one-time QR pairing code redemption links child and blocks reuse", async () => {
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const childDb = testEnv.authenticatedContext(CHILD_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();
  const ts = nowMinus(5000);

  // Parent creates family
  await assertSucceeds(
    parentDb.collection("families").doc(FAMILY_ID).set({
      parentUid: PARENT_UID,
      familyName: "Alice's Family",
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Parent creates one-time pairing code
  await assertSucceeds(
    parentDb.collection("pairingCodes").doc(CODE_ID).set({
      parentUid: PARENT_UID,
      familyId: FAMILY_ID,
      code: CODE_ID,
      childName: "Sam",
      status: "PENDING",
      expiresAtMillis: Date.now() + 15 * 60 * 1000,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Stranger cannot list pairing codes
  await assertFails(strangerDb.collection("pairingCodes").get());

  // Child cannot create child device WITHOUT atomically redeeming pairing code
  await assertFails(
    childDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .set(makeChildPayload())
  );

  // Child redeems pairing code atomically with child device creation
  const batch = childDb.batch();
  batch.update(childDb.collection("pairingCodes").doc(CODE_ID), {
    status: "REDEEMED",
    redeemedByUid: CHILD_UID,
    updatedAt: nowMinus(500),
  });
  batch.set(
    childDb.collection("families").doc(FAMILY_ID).collection("children").doc(CHILD_UID),
    makeChildPayload()
  );
  await assertSucceeds(batch.commit());

  // Reusing the same pairing code must fail
  await assertFails(
    strangerDb.collection("pairingCodes").doc(CODE_ID).update({
      status: "REDEEMED",
      redeemedByUid: STRANGER_UID,
      updatedAt: nowMinus(200),
    })
  );

  // Parent can query children using matching memberUids filter
  await assertSucceeds(
    parentDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .where("memberUids", "array-contains", PARENT_UID)
      .get()
  );

  // Unfiltered list on children must fail
  await assertFails(
    parentDb.collection("families").doc(FAMILY_ID).collection("children").get()
  );
});

test("Hidden mode forbidden; parent & child update tiers strictly enforced", async () => {
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const childDb = testEnv.authenticatedContext(CHILD_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();
  const ts = nowMinus(5000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("families").doc(FAMILY_ID).set({
      parentUid: PARENT_UID,
      familyName: "Family",
      createdAt: ts,
      updatedAt: ts,
    });
    await adminDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .set(makeChildPayload());
  });

  const childRefParent = parentDb
    .collection("families")
    .doc(FAMILY_ID)
    .collection("children")
    .doc(CHILD_UID);
  const childRefChild = childDb
    .collection("families")
    .doc(FAMILY_ID)
    .collection("children")
    .doc(CHILD_UID);

  // Parent can lock device & change schedule
  await assertSucceeds(
    childRefParent.update({
      locked: true,
      lockReason: "Homework time",
      updatedAt: nowMinus(500),
    })
  );

  // Parent cannot spoof hidden mode (supervisionVisible == false)
  await assertFails(
    childRefParent.update({
      supervisionVisible: false,
      updatedAt: nowMinus(400),
    })
  );

  // Child can update telemetry & location
  await assertSucceeds(
    childRefChild.update({
      batteryPercent: 77,
      lastLatitude: 37.7749,
      lastLongitude: -122.4194,
      lastAccuracyMeters: 12.5,
      lastLocationLabel: "Home area",
      lastSeenAt: nowMinus(300),
      updatedAt: nowMinus(300),
    })
  );

  // Child cannot unlock itself
  await assertFails(
    childRefChild.update({
      locked: false,
      updatedAt: nowMinus(200),
    })
  );

  // Parent can sync salted SHA-256 Parent PIN hash & salt to protect Child controls
  await assertSucceeds(
    childRefParent.update({
      parentPinHash: "a3f5c8e1b9d2a3f5c8e1b9d2a3f5c8e1b9d2a3f5c8e1b9d2a3f5c8e1b9d20001",
      parentPinSalt: "0123456789abcdef0123456789abcdef",
      updatedAt: nowMinus(150),
    })
  );

  // Child cannot overwrite or clear Parent PIN hash
  await assertFails(
    childRefChild.update({
      parentPinHash: "0000000000000000000000000000000000000000000000000000000000000000",
      updatedAt: nowMinus(100),
    })
  );

  // Stranger cannot read child device
  await assertFails(
    strangerDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .get()
  );
});

test("Location history, safe zones, and alerts respect ownership and 30-day fields", async () => {
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const childDb = testEnv.authenticatedContext(CHILD_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();
  const ts = nowMinus(5000);
  const expires30d = Date.now() + 30 * 24 * 60 * 60 * 1000;

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("families").doc(FAMILY_ID).set({
      parentUid: PARENT_UID,
      familyName: "Family",
      createdAt: ts,
      updatedAt: ts,
    });
    await adminDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .set(makeChildPayload());
  });

  // Child writes location history point
  await assertSucceeds(
    childDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .collection("locationHistory")
      .doc("loc_1")
      .set({
        parentUid: PARENT_UID,
        childUid: CHILD_UID,
        memberUids: [PARENT_UID, CHILD_UID],
        latitude: 37.7749,
        longitude: -122.4194,
        accuracyMeters: 15,
        label: "School",
        source: "GPS",
        recordedAt: nowMinus(500),
        expiresAtMillis: expires30d,
      })
  );

  // Location history is immutable (update denied)
  await assertFails(
    childDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .collection("locationHistory")
      .doc("loc_1")
      .update({ label: "Tampered" })
  );

  // Parent creates safe zone
  await assertSucceeds(
    parentDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .collection("safeZones")
      .doc("zone_home")
      .set({
        parentUid: PARENT_UID,
        childUid: CHILD_UID,
        memberUids: [PARENT_UID, CHILD_UID],
        name: "Home",
        latitude: 37.7749,
        longitude: -122.4194,
        radiusMeters: 200,
        notifyOnEnter: true,
        notifyOnExit: true,
        active: true,
        createdAt: ts,
        updatedAt: ts,
      })
  );

  // Child cannot create or modify safe zone
  await assertFails(
    childDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .collection("safeZones")
      .doc("zone_fake")
      .set({
        parentUid: PARENT_UID,
        childUid: CHILD_UID,
        memberUids: [PARENT_UID, CHILD_UID],
        name: "Fake",
        latitude: 37.7,
        longitude: -122.4,
        radiusMeters: 200,
        notifyOnEnter: true,
        notifyOnExit: true,
        active: true,
        createdAt: ts,
        updatedAt: ts,
      })
  );

  // Alert created by child, acknowledged by parent
  await assertSucceeds(
    childDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .collection("alerts")
      .doc("alert_1")
      .set({
        parentUid: PARENT_UID,
        childUid: CHILD_UID,
        memberUids: [PARENT_UID, CHILD_UID],
        type: "ZONE_ENTER",
        title: "Arrived at Home",
        message: "Sam entered the Home safe zone.",
        zoneName: "Home",
        acknowledged: false,
        createdAt: nowMinus(500),
        expiresAtMillis: expires30d,
      })
  );

  await assertSucceeds(
    parentDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .collection("alerts")
      .doc("alert_1")
      .update({ acknowledged: true })
  );

  // Stranger cannot read history or alerts
  await assertFails(
    strangerDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .collection("locationHistory")
      .doc("loc_1")
      .get()
  );
  await assertFails(
    strangerDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .collection("alerts")
      .doc("alert_1")
      .get()
  );

  // Future timestamp rejected
  await assertFails(
    childDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .collection("locationHistory")
      .doc("loc_future")
      .set({
        parentUid: PARENT_UID,
        childUid: CHILD_UID,
        memberUids: [PARENT_UID, CHILD_UID],
        latitude: 37.7749,
        longitude: -122.4194,
        accuracyMeters: 15,
        label: "Future",
        source: "GPS",
        recordedAt: new Date(Date.now() + 120000),
        expiresAtMillis: expires30d,
      })
  );
});

test("App rules and Device Owner password reset actions enforce role isolation", async () => {
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const childDb = testEnv.authenticatedContext(CHILD_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();
  const ts = nowMinus(5000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("families").doc(FAMILY_ID).set({
      parentUid: PARENT_UID,
      familyName: "Family",
      createdAt: ts,
      updatedAt: ts,
    });
    await adminDb
      .collection("families")
      .doc(FAMILY_ID)
      .collection("children")
      .doc(CHILD_UID)
      .set(makeChildPayload());
  });

  const ruleRefChild = childDb
    .collection("families").doc(FAMILY_ID)
    .collection("children").doc(CHILD_UID)
    .collection("appRules").doc("com_example_game");
  const ruleRefParent = parentDb
    .collection("families").doc(FAMILY_ID)
    .collection("children").doc(CHILD_UID)
    .collection("appRules").doc("com_example_game");

  // Child syncs app usage
  await assertSucceeds(
    ruleRefChild.set({
      parentUid: PARENT_UID,
      childUid: CHILD_UID,
      memberUids: [PARENT_UID, CHILD_UID],
      packageName: "com.example.game",
      appLabel: "Fun Game",
      usageMinutesToday: 42,
      blocked: false,
      updatedAt: nowMinus(500),
    })
  );

  // Parent blocks app
  await assertSucceeds(
    ruleRefParent.update({ blocked: true, updatedAt: nowMinus(300) })
  );

  // Child cannot self-unblock once parent blocked it
  await assertFails(
    ruleRefChild.update({ blocked: false, updatedAt: nowMinus(200) })
  );

  // Parent creates password reset action; child executes and clears tempPasscode
  const actionRefParent = parentDb
    .collection("families").doc(FAMILY_ID)
    .collection("children").doc(CHILD_UID)
    .collection("securityActions").doc("act_1");
  const actionRefChild = childDb
    .collection("families").doc(FAMILY_ID)
    .collection("children").doc(CHILD_UID)
    .collection("securityActions").doc("act_1");

  await assertSucceeds(
    actionRefParent.set({
      parentUid: PARENT_UID,
      childUid: CHILD_UID,
      memberUids: [PARENT_UID, CHILD_UID],
      actionType: "RESET_PASSWORD",
      status: "PENDING",
      tempPasscode: "482910",
      resultNote: "Requested by parent",
      createdAt: nowMinus(400),
      updatedAt: nowMinus(400),
    })
  );

  await assertFails(
    strangerDb
      .collection("families").doc(FAMILY_ID)
      .collection("children").doc(CHILD_UID)
      .collection("securityActions").doc("act_1")
      .get()
  );

  await assertSucceeds(
    actionRefChild.update({
      status: "COMPLETED",
      tempPasscode: "",
      resultNote: "Password updated via Device Owner token",
      updatedAt: nowMinus(100),
    })
  );

  // Terminal action cannot be re-opened
  await assertFails(
    actionRefChild.update({
      status: "FAILED",
      updatedAt: nowMinus(50),
    })
  );
});

test("Child can check missing own child doc while strangers are denied", async () => {
  const childDb = testEnv.authenticatedContext(CHILD_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();

  // Child checking own missing doc succeeds and reports exists === false
  const missingSnap = await assertSucceeds(
    childDb
      .collection("families").doc(FAMILY_ID)
      .collection("children").doc(CHILD_UID)
      .get()
  );
  if (missingSnap.exists) {
    throw new Error("Expected missing child doc snapshot to have exists === false");
  }

  // Stranger cannot check child's missing doc
  await assertFails(
    strangerDb
      .collection("families").doc(FAMILY_ID)
      .collection("children").doc(CHILD_UID)
      .get()
  );

  // Child cannot check someone else's missing doc
  await assertFails(
    childDb
      .collection("families").doc(FAMILY_ID)
      .collection("children").doc(STRANGER_UID)
      .get()
  );
});

test("School Mode, per-app daily limits, SOS/new alerts, timeRequests, and screenRequests enforce strict roles", async () => {
  const parentDb = testEnv.authenticatedContext(PARENT_UID).firestore();
  const childDb = testEnv.authenticatedContext(CHILD_UID).firestore();
  const strangerDb = testEnv.authenticatedContext(STRANGER_UID).firestore();
  const ts = nowMinus(5000);
  const expires30d = Date.now() + 30 * 24 * 60 * 60 * 1000;

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    await adminDb.collection("families").doc(FAMILY_ID).set({
      parentUid: PARENT_UID,
      familyName: "Family",
      createdAt: ts,
      updatedAt: ts,
    });
    await adminDb
      .collection("families").doc(FAMILY_ID)
      .collection("children").doc(CHILD_UID)
      .set(makeChildPayload());
    await adminDb
      .collection("families").doc(FAMILY_ID)
      .collection("children").doc(CHILD_UID)
      .collection("appRules").doc("com_example_video")
      .set({
        parentUid: PARENT_UID,
        childUid: CHILD_UID,
        memberUids: [PARENT_UID, CHILD_UID],
        packageName: "com.example.video",
        appLabel: "Video App",
        usageMinutesToday: 25,
        blocked: false,
        updatedAt: ts,
      });
  });

  const childRefParent = parentDb
    .collection("families").doc(FAMILY_ID)
    .collection("children").doc(CHILD_UID);
  const childRefChild = childDb
    .collection("families").doc(FAMILY_ID)
    .collection("children").doc(CHILD_UID);

  // Parent can configure School Mode
  await assertSucceeds(
    childRefParent.update({
      schoolModeEnabled: true,
      schoolStartHour: 8,
      schoolStartMinute: 0,
      schoolEndHour: 13,
      schoolEndMinute: 30,
      updatedAt: nowMinus(500),
    })
  );

  // Child cannot disable School Mode
  await assertFails(
    childRefChild.update({
      schoolModeEnabled: false,
      updatedAt: nowMinus(400),
    })
  );

  // Parent can set per-app dailyLimitMinutes; child cannot
  const ruleRefParent = childRefParent.collection("appRules").doc("com_example_video");
  const ruleRefChild = childRefChild.collection("appRules").doc("com_example_video");
  await assertSucceeds(
    ruleRefParent.update({ dailyLimitMinutes: 45, updatedAt: nowMinus(400) })
  );
  await assertFails(
    ruleRefChild.update({ dailyLimitMinutes: 120, updatedAt: nowMinus(300) })
  );

  // SOS, TIME_REQUEST, and SCREEN_SHARE alerts are accepted
  for (const [id, type] of [["a_sos", "SOS"], ["a_time", "TIME_REQUEST"], ["a_screen", "SCREEN_SHARE"]]) {
    await assertSucceeds(
      childRefChild.collection("alerts").doc(id).set({
        parentUid: PARENT_UID,
        childUid: CHILD_UID,
        memberUids: [PARENT_UID, CHILD_UID],
        type,
        title: `Test ${type}`,
        message: `Triggered ${type} alert`,
        acknowledged: false,
        createdAt: nowMinus(300),
        expiresAtMillis: expires30d,
      })
    );
  }

  // timeRequests: child creates PENDING, parent approves, child cannot self-approve, stranger denied
  const reqRefChild = childRefChild.collection("timeRequests").doc("tr_1");
  const reqRefParent = childRefParent.collection("timeRequests").doc("tr_1");
  const reqRefStranger = strangerDb
    .collection("families").doc(FAMILY_ID)
    .collection("children").doc(CHILD_UID)
    .collection("timeRequests").doc("tr_1");

  await assertSucceeds(
    reqRefChild.set({
      parentUid: PARENT_UID,
      childUid: CHILD_UID,
      memberUids: [PARENT_UID, CHILD_UID],
      requestedMinutes: 15,
      reason: "Finishing homework",
      status: "PENDING",
      createdAt: nowMinus(400),
      updatedAt: nowMinus(400),
      expiresAtMillis: expires30d,
    })
  );
  await assertFails(reqRefStranger.get());
  await assertFails(reqRefChild.update({ status: "APPROVED", updatedAt: nowMinus(300) }));
  await assertSucceeds(reqRefParent.update({ status: "APPROVED", updatedAt: nowMinus(200) }));
  // Terminal time request cannot be modified again
  await assertFails(reqRefParent.update({ status: "DENIED", updatedAt: nowMinus(100) }));

  // screenRequests: parent creates PENDING, child accepts, parent cannot self-accept, either member ends
  const srRefParent = childRefParent.collection("screenRequests").doc("sr_1");
  const srRefChild = childRefChild.collection("screenRequests").doc("sr_1");
  const srRefStranger = strangerDb
    .collection("families").doc(FAMILY_ID)
    .collection("children").doc(CHILD_UID)
    .collection("screenRequests").doc("sr_1");

  await assertSucceeds(
    srRefParent.set({
      parentUid: PARENT_UID,
      childUid: CHILD_UID,
      memberUids: [PARENT_UID, CHILD_UID],
      status: "PENDING",
      note: "Checking homework app",
      createdAt: nowMinus(400),
      updatedAt: nowMinus(400),
      expiresAtMillis: expires30d,
    })
  );
  await assertFails(srRefStranger.get());
  await assertFails(srRefParent.update({ status: "ACCEPTED", updatedAt: nowMinus(300) }));
  await assertSucceeds(
    srRefChild.update({ status: "ACCEPTED", note: "Consent granted", updatedAt: nowMinus(200) })
  );
  await assertSucceeds(
    srRefParent.update({ status: "ENDED", note: "Session ended", updatedAt: nowMinus(100) })
  );
});


