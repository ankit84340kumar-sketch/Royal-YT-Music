const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_google_uid_123";
const ALICE_EMAIL = "alice.verified@gmail.com";
const BOB_UID = "bob_google_uid_456";
const BOB_EMAIL = "bob.verified@gmail.com";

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

test("Unauthenticated user cannot read, list, or write /users profiles", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      channelHandle: "@alice",
      authMethod: "GOOGLE_CREDENTIAL",
      biometricLockEnabled: false,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Verified Google owner can create, get, and partially update own profile", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const created = new Date(Date.now() - 10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice Royal",
      channelHandle: "@aliceroyal",
      authMethod: "GOOGLE_CREDENTIAL",
      biometricLockEnabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      authMethod: "GOOGLE_AND_WEB",
      biometricLockEnabled: false,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Rejects unverified Gmail, fake/spoofed Gmail, duplicate/extra fields, and immutable mutations", async () => {
  const unverifiedDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: false })
    .firestore();
  const ts = new Date(Date.now() - 5000);

  // Email spoofing / unverified email rejected
  await assertFails(
    unverifiedDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Spoofer",
      channelHandle: "@spoofer",
      authMethod: "GOOGLE_CREDENTIAL",
      biometricLockEnabled: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Mismatched Gmail from verified token rejected (no arbitrary/fake Gmail writes)
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: "fake.duplicate@gmail.com",
      displayName: "Fake Gmail",
      channelHandle: "@fakegmail",
      authMethod: "GOOGLE_CREDENTIAL",
      biometricLockEnabled: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Ghost field / @DocumentId id field rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      id: ALICE_UID,
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      channelHandle: "@alice",
      authMethod: "GOOGLE_CREDENTIAL",
      biometricLockEnabled: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      channelHandle: "@alice",
      authMethod: "GOOGLE_CREDENTIAL",
      biometricLockEnabled: false,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: ts,
    })
  );

  // Valid create, then immutable field update attempt rejected
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      channelHandle: "@alice",
      authMethod: "GOOGLE_CREDENTIAL",
      biometricLockEnabled: false,
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      email: "changed@gmail.com",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Cross-user isolation and list enumeration denial on /users", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      email: BOB_EMAIL,
      displayName: "Bob",
      channelHandle: "@bob",
      authMethod: "GOOGLE_CREDENTIAL",
      biometricLockEnabled: true,
      createdAt: new Date(Date.now() - 10000),
      updatedAt: new Date(Date.now() - 10000),
    });
  });

  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();

  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).update({
      displayName: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).delete());
  await assertFails(aliceDb.collection("users").get());
});

test("Allows bounded synced categories/subscriptions/watch lists (<=25) and rejects oversized (>25) arrays", async () => {
  const aliceDb = testEnv
    .authenticatedContext(ALICE_UID, { email: ALICE_EMAIL, email_verified: true })
    .firestore();
  const ts = new Date(Date.now() - 5000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice Royal",
      channelHandle: "@aliceroyal",
      authMethod: "GOOGLE_CREDENTIAL",
      biometricLockEnabled: false,
      preferredCategories: ["Movies", "Comedy", "Songs"],
      subscribedChannelNames: ["T-Series", "BB Ki Vines"],
      recentWatchTitles: ["Comedy Night Special"],
      createdAt: ts,
      updatedAt: ts,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredCategories: ["Comedy", "Shorts", "Videos"],
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  const oversized = Array.from({ length: 26 }, (_, i) => `item_${i}`);
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      recentWatchTitles: oversized,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
