const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const ADMIN_UID = "admin_789";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validUserPayload(uid, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    userId: uid,
    displayName: "Ali Rezaei",
    email: "ali@example.com",
    plan: "free",
    role: "user",
    credits: 1500,
    dailyLimit: 25,
    dailyUsed: 0,
    totalConversions: 0,
    totalCharsProcessed: 0,
    lastUsageDate: "2026-12-22",
    blocked: false,
    preferredLang: "fa",
    createdAt: past,
    updatedAt: past,
    ...overrides,
  };
}

function validAudioRecordPayload(uid, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    userId: uid,
    title: "نمونه صدای فارسی",
    text: "سلام، به استودیوی هوشمند موگپ خوش آمدید.",
    detectedLanguage: "fa",
    voiceId: "young_male",
    voiceLabel: "مرد جوان",
    toneId: "friendly",
    speed: 1.0,
    pitch: 1.0,
    volume: 1.0,
    pauseMs: 350,
    provider: "gemini_tts",
    durationMs: 4200,
    fileSizeBytes: 201644,
    format: "wav",
    versionNumber: 1,
    localFileName: "clip_001.wav",
    status: "completed",
    createdAt: past,
    updatedAt: past,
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
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(db.collection("users").doc(ALICE_UID).set(validUserPayload(ALICE_UID)));
  await assertFails(db.collection("app_config").doc("global").get());
  await assertFails(db.collection("admin_secrets").doc("elevenlabs").get());
});

test("User registration enforces role, credits, plan, and blocks self-escalation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(validUserPayload(ALICE_UID)));

  // Reject self-assigned admin role
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).set(validUserPayload(BOB_UID, { role: "admin" }))
  );

  // Reject inflated initial credits
  await assertFails(
    testEnv.authenticatedContext("charlie_1").firestore()
      .collection("users").doc("charlie_1")
      .set(validUserPayload("charlie_1", { credits: 99999 }))
  );
});

test("Owner can update allowed profile prefs and deduct credits, but cannot inflate credits or escalate role", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(validUserPayload(ALICE_UID)));

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLang: "en",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      credits: 1450,
      dailyUsed: 1,
      totalConversions: 1,
      totalCharsProcessed: 120,
      lastUsageDate: "2026-12-22",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cannot raise own credits
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      credits: 5000,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cannot escalate role
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "admin",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cannot list all users
  await assertFails(aliceDb.collection("users").get());
});

test("Cross-user isolation on users and audio_records", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("users").doc(BOB_UID).set(validUserPayload(BOB_UID));
    await ctx.firestore().collection("users").doc(BOB_UID).collection("audio_records").doc("rec_1").set(validAudioRecordPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("audio_records").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("audio_records").doc("rec_1").delete());
});

test("Owner can CRUD own audio_records and cannot inject @DocumentId id field", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = aliceDb.collection("users").doc(ALICE_UID).collection("audio_records").doc("rec_a1");
  await assertSucceeds(ref.set(validAudioRecordPayload(ALICE_UID)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("audio_records").get());
  await assertSucceeds(ref.update({ title: "عنوان جدید", updatedAt: new Date(Date.now() - 1000) }));
  await assertSucceeds(ref.delete());

  // Reject extra `id` field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("audio_records").doc("rec_bad")
      .set(validAudioRecordPayload(ALICE_UID, { id: "rec_bad" }))
  );
});

test("Verified admin email can read users, manage app_config, secrets, and logs; spoofed unverified email denied", async () => {
  const adminDb = testEnv.authenticatedContext(ADMIN_UID, {
    email: "mijbgu8@gmail.com",
    email_verified: true,
  }).firestore();
  const spoofDb = testEnv.authenticatedContext("spoof_1", {
    email: "mijbgu8@gmail.com",
    email_verified: false,
  }).firestore();

  const past = new Date(Date.now() - 2000);
  const config = {
    defaultProvider: "gemini_tts",
    geminiTtsEnabled: true,
    smartDirectorEnabled: true,
    longTextSplitEnabled: true,
    multiVersionEnabled: true,
    mp3ExportEnabled: true,
    freePlanCredits: 1500,
    freeDailyLimit: 25,
    proPlanCredits: 25000,
    proDailyLimit: 200,
    studioPlanCredits: 120000,
    studioDailyLimit: 1000,
    creditsPer100Chars: 10,
    maintenanceMode: false,
    updatedAt: past,
  };

  await assertFails(spoofDb.collection("app_config").doc("global").set(config));
  await assertFails(spoofDb.collection("users").get());
  await assertFails(spoofDb.collection("admin_secrets").doc("elevenlabs").get());

  await assertSucceeds(adminDb.collection("app_config").doc("global").set(config));
  await assertSucceeds(adminDb.collection("users").get());
  await assertSucceeds(adminDb.collection("admin_secrets").doc("elevenlabs").set({
    providerId: "elevenlabs",
    apiKey: "test-key",
    baseUrl: "https://api.elevenlabs.io",
    modelName: "eleven_multilingual_v2",
    enabled: true,
    updatedAt: past,
  }));

  // Regular signed-in user can read app_config/global but NOT admin_secrets
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(aliceDb.collection("app_config").doc("global").get());
  await assertFails(aliceDb.collection("app_config").doc("global").update({ maintenanceMode: true, updatedAt: new Date(Date.now() - 1000) }));
  await assertFails(aliceDb.collection("admin_secrets").doc("elevenlabs").get());
});
