const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_student_1";
const BOB_UID = "bob_student_2";
const OWNER_UID = "owner_admin_uid";
const OWNER_EMAIL = "sianbirmaken.svkm@gmail.com";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function tsNowMinus(ms = 2000) {
  return new Date(Date.now() - ms);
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

test("Unauthenticated user: cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("channels").where("campusScope", "==", "campus_default").get());
  await assertFails(unauthDb.collection("users").where("campusScope", "==", "campus_default").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      name: "Alice",
      picture: "",
      status: "online",
      role: "student",
      muted: false,
      banned: false,
      campusScope: "campus_default",
      lastSeen: tsNowMinus(),
      createdAt: tsNowMinus(),
      updatedAt: tsNowMinus(),
    })
  );
});

test("User profile creation, PII isolation, and role escalation blocks", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@school.edu",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@school.edu",
    email_verified: true,
  }).firestore();

  const now = tsNowMinus(3000);

  // Student cannot self-assign admin role or ghost field
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      name: "Alice",
      picture: "",
      status: "online",
      role: "admin",
      muted: false,
      banned: false,
      campusScope: "campus_default",
      lastSeen: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      name: "Alice",
      picture: "",
      status: "online",
      role: "student",
      muted: false,
      banned: false,
      campusScope: "campus_default",
      extraGhost: true,
      lastSeen: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid student profile + private PII doc creation
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      name: "Alice",
      picture: "https://example.com/a.png",
      status: "online",
      role: "student",
      muted: false,
      banned: false,
      campusScope: "campus_default",
      lastSeen: now,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("private").doc("info").set({
      uid: ALICE_UID,
      email: "alice@school.edu",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Owner updates name/status cleanly, cannot escalate role or unmute self
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      name: "Alice K",
      status: "studying",
      updatedAt: tsNowMinus(500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      role: "moderator",
      updatedAt: tsNowMinus(500),
    })
  );

  // Classmates can query public profiles with campusScope filter, NOT Bob reading Alice's PII
  await assertSucceeds(bobDb.collection("users").where("campusScope", "==", "campus_default").get());
  await assertFails(bobDb.collection("users").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("private").doc("info").get()
  );
});

test("Email spoofing test: unverified owner email is denied admin privileges", async () => {
  const spoofedOwnerDb = testEnv.authenticatedContext(OWNER_UID, {
    email: OWNER_EMAIL,
    email_verified: false,
  }).firestore();
  const now = tsNowMinus(3000);

  await assertFails(
    spoofedOwnerDb.collection("users").doc(OWNER_UID).set({
      uid: OWNER_UID,
      name: "Spoofer",
      picture: "",
      status: "online",
      role: "admin",
      muted: false,
      banned: false,
      campusScope: "campus_default",
      lastSeen: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(
    spoofedOwnerDb.collection("broadcasts").doc("active").set({
      title: "Fake",
      message: "Should fail",
      priority: "urgent",
      active: true,
      campusScope: "campus_default",
      updatedByUid: OWNER_UID,
      updatedByName: "Spoofer",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Channels, channel messages, locks, mute, reactions, and Kotlin query parity", async () => {
  const now = tsNowMinus(5000);
  const ownerDb = testEnv.authenticatedContext(OWNER_UID, {
    email: OWNER_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@school.edu",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@school.edu",
    email_verified: true,
  }).firestore();

  // Seed users & #general channel
  await assertSucceeds(
    ownerDb.collection("users").doc(OWNER_UID).set({
      uid: OWNER_UID,
      name: "Admin Owner",
      picture: "",
      status: "online",
      role: "admin",
      muted: false,
      banned: false,
      campusScope: "campus_default",
      lastSeen: now,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      name: "Alice",
      picture: "",
      status: "online",
      role: "student",
      muted: false,
      banned: false,
      campusScope: "campus_default",
      lastSeen: now,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("channels").doc("general").set({
      slug: "general",
      name: "general",
      topic: "Campus life",
      icon: "#",
      locked: false,
      campusScope: "campus_default",
      createdBy: ALICE_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Student cannot create arbitrary custom channel slug
  await assertFails(
    aliceDb.collection("channels").doc("secret-club").set({
      slug: "secret-club",
      name: "secret-club",
      topic: "Unauthorized",
      icon: "#",
      locked: false,
      campusScope: "campus_default",
      createdBy: ALICE_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Valid channel message without @DocumentId "id" key
  await assertSucceeds(
    aliceDb.collection("channels").doc("general").collection("messages").doc("msg_1").set({
      roomId: "general",
      roomType: "channel",
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderPicture: "",
      senderRole: "student",
      content: "Hello campus!",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject message with "id" field or future timestamp
  await assertFails(
    aliceDb.collection("channels").doc("general").collection("messages").doc("msg_bad").set({
      id: "msg_bad",
      roomId: "general",
      roomType: "channel",
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderPicture: "",
      senderRole: "student",
      content: "Bad",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      createdAt: new Date(Date.now() + 60000),
      updatedAt: now,
    })
  );

  // Filtered Kotlin query succeeds, unfiltered list fails
  await assertSucceeds(
    bobDb.collection("channels").doc("general").collection("messages").where("roomType", "==", "channel").get()
  );
  await assertFails(bobDb.collection("channels").doc("general").collection("messages").get());

  // Reaction & seenBy updates succeed
  await assertSucceeds(
    bobDb.collection("channels").doc("general").collection("messages").doc("msg_1").update({
      reactions: { "👍": [BOB_UID] },
      updatedAt: tsNowMinus(500),
    })
  );

  // Admin locks channel -> student cannot post, admin can post
  await assertSucceeds(
    ownerDb.collection("channels").doc("general").update({
      locked: true,
      updatedAt: tsNowMinus(400),
    })
  );
  await assertFails(
    aliceDb.collection("channels").doc("general").collection("messages").doc("msg_2").set({
      roomId: "general",
      roomType: "channel",
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderPicture: "",
      senderRole: "student",
      content: "Locked!",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      createdAt: tsNowMinus(200),
      updatedAt: tsNowMinus(200),
    })
  );
  await assertSucceeds(
    ownerDb.collection("channels").doc("general").collection("messages").doc("msg_admin").set({
      roomId: "general",
      roomType: "channel",
      senderUid: OWNER_UID,
      senderName: "Admin Owner",
      senderPicture: "",
      senderRole: "admin",
      content: "Announcement inside locked channel",
      pinned: true,
      reactions: {},
      seenBy: [OWNER_UID],
      createdAt: tsNowMinus(200),
      updatedAt: tsNowMinus(200),
    })
  );
});

test("Direct messages: strict participant isolation", async () => {
  const now = tsNowMinus(4000);
  const dmId = `dm_${ALICE_UID}_${BOB_UID}`;
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const charlieDb = testEnv.authenticatedContext("charlie_outsider").firestore();

  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).set({
      participantUids: [ALICE_UID, BOB_UID],
      lastMessagePreview: "Hey Bob!",
      lastSenderUid: ALICE_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_msg_1").set({
      roomId: dmId,
      roomType: "dm",
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderPicture: "",
      senderRole: "student",
      content: "Hey Bob!",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      participantUids: [ALICE_UID, BOB_UID],
      createdAt: now,
      updatedAt: now,
    })
  );

  // Outsider Charlie cannot read thread, direct message doc, unfiltered list, or query Alice's DMs
  await assertFails(charlieDb.collection("dm_threads").doc(dmId).get());
  await assertFails(
    charlieDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_msg_1").get()
  );
  await assertFails(
    charlieDb.collection("dm_threads").doc(dmId).collection("messages").get()
  );
  await assertFails(
    charlieDb.collection("dm_threads").doc(dmId).collection("messages").where("participantUids", "array-contains", ALICE_UID).get()
  );

  // Alice can query her DM messages cleanly
  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).collection("messages").where("participantUids", "array-contains", ALICE_UID).get()
  );
});

test("Admin broadcasts and immutable audit logs", async () => {
  const now = tsNowMinus(3000);
  const ownerDb = testEnv.authenticatedContext(OWNER_UID, {
    email: OWNER_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  // Student cannot publish broadcast or write audit logs
  await assertFails(
    aliceDb.collection("broadcasts").doc("active").set({
      title: "Hack",
      message: "Nope",
      priority: "info",
      active: true,
      campusScope: "campus_default",
      updatedByUid: ALICE_UID,
      updatedByName: "Alice",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    ownerDb.collection("broadcasts").doc("active").set({
      title: "Assembly",
      message: "Meet at 2 PM",
      priority: "celebration",
      active: true,
      campusScope: "campus_default",
      updatedByUid: OWNER_UID,
      updatedByName: "Admin",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(aliceDb.collection("broadcasts").doc("active").get());

  await assertSucceeds(
    ownerDb.collection("audit_logs").doc("log_1").set({
      action: "Published Broadcast",
      targetName: "Assembly",
      details: "Meet at 2 PM",
      actorUid: OWNER_UID,
      actorName: "Admin",
      authorizedStaffUids: [OWNER_UID],
      createdAt: now,
    })
  );
  await assertFails(aliceDb.collection("audit_logs").doc("log_1").get());
  await assertFails(aliceDb.collection("audit_logs").get());
  await assertFails(aliceDb.collection("audit_logs").where("authorizedStaffUids", "array-contains", OWNER_UID).get());
  await assertSucceeds(ownerDb.collection("audit_logs").get());
  await assertFails(ownerDb.collection("audit_logs").doc("log_1").delete());
});
