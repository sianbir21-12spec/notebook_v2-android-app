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

async function seedActiveSession(db, uid, sessionId, now = tsNowMinus(5000)) {
  await assertSucceeds(
    db.collection("users").doc(uid).collection("sessions").doc(sessionId).set({
      sessionId,
      uid,
      deviceName: `Device ${sessionId}`,
      platform: "android",
      appVersion: "2.0",
      revoked: false,
      lastActiveAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );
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
  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      name: "Bob",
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
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      name: "Bob",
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

  const sidOwner = "sess_owner_1";
  const sidAlice = "sess_alice_1";
  const sidBob = "sess_bob_1";
  await seedActiveSession(ownerDb, OWNER_UID, sidOwner, now);
  await seedActiveSession(aliceDb, ALICE_UID, sidAlice, now);
  await seedActiveSession(bobDb, BOB_UID, sidBob, now);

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

  // Valid channel message with active sessionId and without @DocumentId "id" key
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
      sessionId: sidAlice,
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
      sessionId: sidAlice,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: now,
    })
  );

  // Filtered Kotlin query succeeds, unfiltered list fails
  await assertSucceeds(
    bobDb.collection("channels").doc("general").collection("messages").where("roomType", "==", "channel").get()
  );
  await assertFails(bobDb.collection("channels").doc("general").collection("messages").get());

  // Reaction map mutation on message doc itself is now rejected; reactions live in subcollection
  await assertFails(
    bobDb.collection("channels").doc("general").collection("messages").doc("msg_1").update({
      reactions: { "👍": [BOB_UID] },
      sessionId: sidBob,
      updatedAt: tsNowMinus(500),
    })
  );
  await assertSucceeds(
    bobDb.collection("channels").doc("general").collection("messages").doc("msg_1")
      .collection("reactions").doc(BOB_UID).set({
        uid: BOB_UID,
        emojis: ["👍"],
        sessionId: sidBob,
        updatedAt: tsNowMinus(500),
      })
  );

  // Monotonic seenBy: Bob can append himself, cannot remove Alice or forge another UID
  await assertFails(
    bobDb.collection("channels").doc("general").collection("messages").doc("msg_1").update({
      seenBy: [BOB_UID],
      sessionId: sidBob,
      updatedAt: tsNowMinus(480),
    })
  );
  await assertFails(
    bobDb.collection("channels").doc("general").collection("messages").doc("msg_1").update({
      seenBy: [ALICE_UID, BOB_UID, "forged_uid"],
      sessionId: sidBob,
      updatedAt: tsNowMinus(480),
    })
  );
  await assertSucceeds(
    bobDb.collection("channels").doc("general").collection("messages").doc("msg_1").update({
      seenBy: [ALICE_UID, BOB_UID],
      sessionId: sidBob,
      updatedAt: tsNowMinus(480),
    })
  );

  // Sender impersonation (wrong senderName or senderRole) is rejected
  await assertFails(
    aliceDb.collection("channels").doc("general").collection("messages").doc("msg_impersonate").set({
      roomId: "general",
      roomType: "channel",
      senderUid: ALICE_UID,
      senderName: "Principal Skinner",
      senderPicture: "",
      senderRole: "admin",
      content: "Fake admin",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      sessionId: sidAlice,
      createdAt: tsNowMinus(450),
      updatedAt: tsNowMinus(450),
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
      sessionId: sidAlice,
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
      sessionId: sidOwner,
      createdAt: tsNowMinus(200),
      updatedAt: tsNowMinus(200),
    })
  );
});

test("Direct messages: full creation, existence check, reply, seenBy, and outsider isolation", async () => {
  const now = tsNowMinus(4000);
  const dmId = `dm_${ALICE_UID}_${BOB_UID}`;
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext("charlie_outsider").firestore();

  const sidAlice = "sess_alice_dm";
  const sidBob = "sess_bob_dm";
  await seedActiveSession(aliceDb, ALICE_UID, sidAlice, now);
  await seedActiveSession(bobDb, BOB_UID, sidBob, now);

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
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      name: "Bob",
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

  // Mirror ChatRepository.sendDmMessage: check threadRef.get() BEFORE thread exists
  const preCheck = await assertSucceeds(aliceDb.collection("dm_threads").doc(dmId).get());
  if (preCheck.exists) throw new Error("Expected dm_thread not to exist yet");

  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).set({
      participantUids: [ALICE_UID, BOB_UID],
      lastMessagePreview: "Hey Bob!",
      lastSenderUid: ALICE_UID,
      lastMessageId: "dm_msg_1",
      sessionId: sidAlice,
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
      sessionId: sidAlice,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob reads existing thread, replies, reacts in subcollection, and Alice marks seenBy
  await assertSucceeds(bobDb.collection("dm_threads").doc(dmId).get());
  await assertSucceeds(
    bobDb.collection("dm_threads").doc(dmId).update({
      lastMessagePreview: "Hey Alice!",
      lastSenderUid: BOB_UID,
      lastMessageId: "dm_msg_2",
      sessionId: sidBob,
      updatedAt: tsNowMinus(1500),
    })
  );
  await assertSucceeds(
    bobDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_msg_2").set({
      roomId: dmId,
      roomType: "dm",
      senderUid: BOB_UID,
      senderName: "Bob",
      senderPicture: "",
      senderRole: "student",
      content: "Hey Alice!",
      pinned: false,
      reactions: {},
      seenBy: [BOB_UID],
      participantUids: [ALICE_UID, BOB_UID],
      sessionId: sidBob,
      createdAt: tsNowMinus(1500),
      updatedAt: tsNowMinus(1500),
    })
  );
  await assertSucceeds(
    bobDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_msg_1")
      .collection("reactions").doc(BOB_UID).set({
        uid: BOB_UID,
        emojis: ["❤️"],
        sessionId: sidBob,
        updatedAt: tsNowMinus(1200),
      })
  );
  await assertFails(
    charlieDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_msg_1")
      .collection("reactions").get()
  );
  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_msg_2").update({
      seenBy: [BOB_UID, ALICE_UID],
      sessionId: sidAlice,
      updatedAt: tsNowMinus(500),
    })
  );

  // Outsider Charlie cannot read existing thread, direct message doc, unfiltered list, or query Alice's DMs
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

  await assertSucceeds(
    ownerDb.collection("users").doc(OWNER_UID).set({
      uid: OWNER_UID,
      name: "Admin",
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

  // Pre-existence checks on non-existent broadcast and custom channel must succeed cleanly
  await assertSucceeds(aliceDb.collection("broadcasts").doc("active").get());
  await assertSucceeds(ownerDb.collection("channels").doc("study-lab").get());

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

// =========================================================================
// CAMPUSCONNECT 10X SECURITY, PRIVACY, PRESENCE, SESSION & ARCADE TESTS
// =========================================================================

test("Physically separated privacy: PII, preferences, hidden presence, and hidden last_seen (get & list)", async () => {
  const now = tsNowMinus(4000);
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@school.edu",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@school.edu",
    email_verified: true,
  }).firestore();

  // Alice writes public profile, private info, private preferences, hidden presence, hidden last_seen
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
      bio: "CS Junior",
      classYear: "2027",
      major: "Computer Science",
      studyGroup: "CS-101",
      availability: "studying",
      availabilityNote: "Algorithms lab",
      lastSeen: now,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      name: "Bob",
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
    aliceDb.collection("users").doc(ALICE_UID).collection("private").doc("info").set({
      uid: ALICE_UID,
      email: "alice@school.edu",
      phoneNumber: "+15551234567",
      phoneVerified: true,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("private").doc("preferences").set({
      uid: ALICE_UID,
      showOnlineStatus: false,
      showLastSeen: false,
      allowDmFromClassmates: true,
      notifyInactiveChannels: true,
      notifyDirectMessages: true,
      notifyBroadcasts: true,
      notifyArcade: true,
      notifySecurity: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  const sidAlice = "sess_alice_priv";
  const sidBob = "sess_bob_priv";
  await seedActiveSession(aliceDb, ALICE_UID, sidAlice, now);
  await seedActiveSession(bobDb, BOB_UID, sidBob, now);

  // Alice sets presence visibility = "hidden" and last_seen visibleToCampus = false
  await assertSucceeds(
    aliceDb.collection("presence").doc(ALICE_UID).set({
      uid: ALICE_UID,
      campusScope: "campus_default",
      state: "offline",
      availability: "studying",
      visibility: "hidden",
      activeConnectionCount: 0,
      sessionId: sidAlice,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("last_seen").doc(ALICE_UID).set({
      uid: ALICE_UID,
      campusScope: "campus_default",
      visibleToCampus: false,
      lastActiveAt: now,
      sessionId: sidAlice,
      updatedAt: now,
    })
  );

  // Bob writes visible presence + visible last_seen
  await assertSucceeds(
    bobDb.collection("presence").doc(BOB_UID).set({
      uid: BOB_UID,
      campusScope: "campus_default",
      state: "online",
      availability: "available",
      visibility: "campus",
      activeConnectionCount: 1,
      sessionId: sidBob,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    bobDb.collection("last_seen").doc(BOB_UID).set({
      uid: BOB_UID,
      campusScope: "campus_default",
      visibleToCampus: true,
      lastActiveAt: now,
      sessionId: sidBob,
      updatedAt: now,
    })
  );

  // Bob CANNOT read Alice's PII or preferences (get or list)
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("private").doc("info").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("private").doc("preferences").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("private").get());
  await assertFails(aliceDb.collection("users").doc(ALICE_UID).collection("private").get());

  // Bob CANNOT directly read Alice's hidden presence or hidden last_seen
  await assertFails(bobDb.collection("presence").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("last_seen").doc(ALICE_UID).get());

  // Unfiltered presence/last_seen list queries FAIL because hidden docs fail rules
  await assertFails(bobDb.collection("presence").where("campusScope", "==", "campus_default").get());
  await assertFails(bobDb.collection("last_seen").where("campusScope", "==", "campus_default").get());

  // Scoped Kotlin directory queries (visibility == "campus" and visibleToCampus == true) SUCCEED cleanly
  const visiblePresence = await assertSucceeds(
    bobDb.collection("presence")
      .where("campusScope", "==", "campus_default")
      .where("visibility", "==", "campus")
      .get()
  );
  if (visiblePresence.docs.some((d) => d.id === ALICE_UID)) {
    throw new Error("Hidden user leaked into campus presence query");
  }

  const visibleLastSeen = await assertSucceeds(
    bobDb.collection("last_seen")
      .where("campusScope", "==", "campus_default")
      .where("visibleToCampus", "==", true)
      .get()
  );
  if (visibleLastSeen.docs.some((d) => d.id === ALICE_UID)) {
    throw new Error("Hidden last_seen leaked into campus query");
  }

  // Alice can still read her own hidden docs, preferences, and private PII
  await assertSucceeds(aliceDb.collection("presence").doc(ALICE_UID).get());
  await assertSucceeds(aliceDb.collection("last_seen").doc(ALICE_UID).get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("private").doc("preferences").get());
});

test("Multi-device presence connections and irreversible session revocation enforcement", async () => {
  const now = tsNowMinus(5000);
  const sid1 = "sess_pixel_1";
  const sid2 = "sess_tablet_2";
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@school.edu",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@school.edu",
    email_verified: true,
  }).firestore();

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
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      name: "Bob",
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
      topic: "Campus",
      icon: "#",
      locked: false,
      campusScope: "campus_default",
      createdBy: ALICE_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Register two valid sessions for Alice (Pixel & Tablet)
  for (const sid of [sid1, sid2]) {
    await assertSucceeds(
      aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc(sid).set({
        sessionId: sid,
        uid: ALICE_UID,
        deviceName: `Device ${sid}`,
        platform: "android",
        appVersion: "2.0",
        revoked: false,
        lastActiveAt: now,
        createdAt: now,
        updatedAt: now,
      })
    );
    await assertSucceeds(
      aliceDb.collection("presence").doc(ALICE_UID).collection("connections").doc(sid).set({
        sessionId: sid,
        uid: ALICE_UID,
        state: sid === sid1 ? "online" : "away",
        lastHeartbeatAt: now,
        updatedAt: now,
      })
    );
  }

  // Classmate Bob cannot read or hijack Alice's sessions or connection leases
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("sessions").get());
  await assertFails(bobDb.collection("presence").doc(ALICE_UID).collection("connections").get());

  // Unrevoked sid1 can write presence, channel messages, and arcade score
  await assertSucceeds(
    aliceDb.collection("presence").doc(ALICE_UID).set({
      uid: ALICE_UID,
      campusScope: "campus_default",
      state: "online",
      availability: "available",
      visibility: "campus",
      activeConnectionCount: 2,
      sessionId: sid1,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("channels").doc("general").collection("messages").doc("msg_s1").set({
      roomId: "general",
      roomType: "channel",
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderPicture: "",
      senderRole: "student",
      content: "Active session message",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      sessionId: sid1,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice revokes sid1 (false -> true)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc(sid1).update({
      revoked: true,
      revokedAt: tsNowMinus(1000),
      fcmToken: "",
      updatedAt: tsNowMinus(1000),
    })
  );

  // Irreversible: cannot flip revoked back from true -> false, and cannot delete revoked session to recreate it
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc(sid1).update({
      revoked: false,
      updatedAt: tsNowMinus(500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc(sid1).delete()
  );

  // Revoked sid1 is BLOCKED at Firestore Rules on protected writes:
  await assertFails(
    aliceDb.collection("channels").doc("general").collection("messages").doc("msg_revoked").set({
      roomId: "general",
      roomType: "channel",
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderPicture: "",
      senderRole: "student",
      content: "Should be blocked because sid1 is revoked",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      sessionId: sid1,
      createdAt: tsNowMinus(400),
      updatedAt: tsNowMinus(400),
    })
  );
  await assertFails(
    aliceDb.collection("presence").doc(ALICE_UID).collection("connections").doc(sid1).set({
      sessionId: sid1,
      uid: ALICE_UID,
      state: "online",
      lastHeartbeatAt: tsNowMinus(400),
      updatedAt: tsNowMinus(400),
    })
  );
  await assertFails(
    aliceDb.collection("presence").doc(ALICE_UID).update({
      state: "online",
      availability: "available",
      visibility: "campus",
      activeConnectionCount: 2,
      sessionId: sid1,
      updatedAt: tsNowMinus(400),
    })
  );
  await assertFails(
    aliceDb.collection("arcade_scores").doc(`snake_${ALICE_UID}`).set({
      uid: ALICE_UID,
      playerName: "Alice",
      playerPicture: "",
      gameKey: "snake",
      score: 50,
      durationMs: 25000,
      campusScope: "campus_default",
      sessionId: sid1,
      achievedAt: tsNowMinus(400),
      updatedAt: tsNowMinus(400),
    })
  );

  // Bob needs an active sessionId to react to Alice's earlier message in reactions subcollection
  const sidBob = "sess_bob_react";
  await seedActiveSession(bobDb, BOB_UID, sidBob, now);
  await assertFails(
    bobDb.collection("channels").doc("general").collection("messages").doc("msg_s1")
      .collection("reactions").doc(BOB_UID).set({
        uid: BOB_UID,
        emojis: ["🔥"],
        updatedAt: tsNowMinus(200),
      })
  );
  await assertSucceeds(
    bobDb.collection("channels").doc("general").collection("messages").doc("msg_s1")
      .collection("reactions").doc(BOB_UID).set({
        uid: BOB_UID,
        emojis: ["🔥"],
        sessionId: sidBob,
        updatedAt: tsNowMinus(200),
      })
  );

  // Alice's other active device sid2 continues working normally
  await assertSucceeds(
    aliceDb.collection("channels").doc("general").collection("messages").doc("msg_s2").set({
      roomId: "general",
      roomType: "channel",
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderPicture: "",
      senderRole: "student",
      content: "Sent from sid2",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      sessionId: sid2,
      createdAt: tsNowMinus(100),
      updatedAt: tsNowMinus(100),
    })
  );
});

test("Messaging 10X: replies, sender-only edits, DM typing indicators, and notification inbox", async () => {
  const now = tsNowMinus(5000);
  const dmId = `dm_${ALICE_UID}_${BOB_UID}`;
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext("charlie_outsider").firestore();

  const sidAlice = "sess_alice_10x";
  const sidBob = "sess_bob_10x";
  await seedActiveSession(aliceDb, ALICE_UID, sidAlice, now);
  await seedActiveSession(bobDb, BOB_UID, sidBob, now);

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
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      name: "Bob",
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
    aliceDb.collection("dm_threads").doc(dmId).set({
      participantUids: [ALICE_UID, BOB_UID],
      lastMessagePreview: "Original",
      lastSenderUid: ALICE_UID,
      sessionId: sidAlice,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice sends message 1, Bob sends quoted reply message 2
  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_m1").set({
      roomId: dmId,
      roomType: "dm",
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderPicture: "",
      senderRole: "student",
      content: "See you at the library at 3?",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      participantUids: [ALICE_UID, BOB_UID],
      sessionId: sidAlice,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    bobDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_m2").set({
      roomId: dmId,
      roomType: "dm",
      senderUid: BOB_UID,
      senderName: "Bob",
      senderPicture: "",
      senderRole: "student",
      content: "Actually 4 PM works better!",
      pinned: false,
      reactions: {},
      seenBy: [BOB_UID],
      participantUids: [ALICE_UID, BOB_UID],
      replyToId: "dm_m1",
      replyToSenderName: "Alice",
      replyToPreview: "See you at the library at 3?",
      sessionId: sidBob,
      createdAt: tsNowMinus(2000),
      updatedAt: tsNowMinus(2000),
    })
  );

  // Alice can edit her own message with editedAt + active sessionId; Bob CANNOT edit Alice's message
  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_m1").update({
      content: "See you at the library at 4?",
      editedAt: tsNowMinus(1000),
      sessionId: sidAlice,
      updatedAt: tsNowMinus(1000),
    })
  );
  await assertFails(
    bobDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_m1").update({
      content: "Hijacked edit",
      editedAt: tsNowMinus(900),
      sessionId: sidBob,
      updatedAt: tsNowMinus(900),
    })
  );

  // DM typing indicator: Alice writes with active sessionId, Bob reads/queries, Charlie denied
  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).collection("typing").doc(ALICE_UID).set({
      uid: ALICE_UID,
      name: "Alice",
      active: true,
      participantUids: [ALICE_UID, BOB_UID],
      sessionId: sidAlice,
      updatedAt: tsNowMinus(500),
    })
  );
  await assertSucceeds(
    bobDb.collection("dm_threads").doc(dmId).collection("typing")
      .where("participantUids", "array-contains", BOB_UID)
      .get()
  );
  await assertFails(
    charlieDb.collection("dm_threads").doc(dmId).collection("typing").doc(ALICE_UID).get()
  );
  await assertFails(
    charlieDb.collection("dm_threads").doc(dmId).collection("typing").doc("charlie_outsider").set({
      uid: "charlie_outsider",
      name: "Charlie",
      active: true,
      participantUids: [ALICE_UID, BOB_UID],
      sessionId: "fake_sess",
      updatedAt: tsNowMinus(500),
    })
  );

  // Notification center inbox: owner-only CRUD
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("n_dm_1").set({
      uid: ALICE_UID,
      category: "dm",
      title: "DM • Bob",
      body: "Actually 4 PM works better!",
      deepLinkType: "dm",
      deepLinkRoomId: BOB_UID,
      read: false,
      createdAt: tsNowMinus(400),
      updatedAt: tsNowMinus(400),
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("n_dm_1").update({
      read: true,
      updatedAt: tsNowMinus(200),
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("notifications").get()
  );
});

test("Global Arcade leaderboards: plausible run bounds, monotonic high score, and anti-spoofing", async () => {
  const now = tsNowMinus(2000);
  const sid = "sess_arcade_1";
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();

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
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      name: "Bob",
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
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc(sid).set({
      sessionId: sid,
      uid: ALICE_UID,
      deviceName: "Pixel 8",
      platform: "android",
      appVersion: "2.0",
      revoked: false,
      lastActiveAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Plausible Snake run (duration 30s, score 120) succeeds
  await assertSucceeds(
    aliceDb.collection("arcade_scores").doc(`snake_${ALICE_UID}`).set({
      uid: ALICE_UID,
      playerName: "Alice",
      playerPicture: "",
      gameKey: "snake",
      score: 120,
      durationMs: 30000,
      campusScope: "campus_default",
      sessionId: sid,
      achievedAt: now,
      updatedAt: now,
    })
  );

  // Monotonic improvement succeeds (120 -> 240 over 45s)
  await assertSucceeds(
    aliceDb.collection("arcade_scores").doc(`snake_${ALICE_UID}`).update({
      uid: ALICE_UID,
      playerName: "Alice",
      playerPicture: "",
      gameKey: "snake",
      score: 240,
      durationMs: 45000,
      campusScope: "campus_default",
      sessionId: sid,
      achievedAt: tsNowMinus(1000),
      updatedAt: tsNowMinus(1000),
    })
  );

  // Score downgrade (240 -> 180) is rejected
  await assertFails(
    aliceDb.collection("arcade_scores").doc(`snake_${ALICE_UID}`).update({
      uid: ALICE_UID,
      playerName: "Alice",
      playerPicture: "",
      gameKey: "snake",
      score: 180,
      durationMs: 45000,
      campusScope: "campus_default",
      sessionId: sid,
      achievedAt: tsNowMinus(500),
      updatedAt: tsNowMinus(500),
    })
  );

  // Sub-3-second run (< 3000ms) is rejected
  await assertFails(
    aliceDb.collection("arcade_scores").doc(`flappy_${ALICE_UID}`).set({
      uid: ALICE_UID,
      playerName: "Alice",
      playerPicture: "",
      gameKey: "flappy",
      score: 5,
      durationMs: 1200,
      campusScope: "campus_default",
      sessionId: sid,
      achievedAt: now,
      updatedAt: now,
    })
  );

  // Implausible Flappy score (500 pts in 5 seconds) is rejected
  await assertFails(
    aliceDb.collection("arcade_scores").doc(`flappy_${ALICE_UID}`).set({
      uid: ALICE_UID,
      playerName: "Alice",
      playerPicture: "",
      gameKey: "flappy",
      score: 500,
      durationMs: 5000,
      campusScope: "campus_default",
      sessionId: sid,
      achievedAt: now,
      updatedAt: now,
    })
  );

  // External / non-classic game key is rejected
  await assertFails(
    aliceDb.collection("arcade_scores").doc(`external_${ALICE_UID}`).set({
      uid: ALICE_UID,
      playerName: "Alice",
      playerPicture: "",
      gameKey: "external_webgl",
      score: 50,
      durationMs: 20000,
      campusScope: "campus_default",
      sessionId: sid,
      achievedAt: now,
      updatedAt: now,
    })
  );

  // Bob can query global leaderboard, cannot overwrite Alice's score doc
  await assertSucceeds(
    bobDb.collection("arcade_scores").where("campusScope", "==", "campus_default").get()
  );
  await assertFails(
    bobDb.collection("arcade_scores").doc(`snake_${ALICE_UID}`).delete()
  );
});

test("Hardened enforcement: banned lockout, DM opt-out policy with staff override, sessionId enforcement, and scoped audit logs", async () => {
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
  const modUid = "mod_staff_3";
  const modDb = testEnv.authenticatedContext(modUid, {
    email: "mod@school.edu",
    email_verified: true,
  }).firestore();

  const sidOwner = "sess_owner_hard";
  const sidAlice = "sess_alice_hard";
  const sidBob = "sess_bob_hard";
  await seedActiveSession(ownerDb, OWNER_UID, sidOwner, now);
  await seedActiveSession(aliceDb, ALICE_UID, sidAlice, now);
  await seedActiveSession(bobDb, BOB_UID, sidBob, now);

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
    bobDb.collection("users").doc(BOB_UID).set({
      uid: BOB_UID,
      name: "Bob",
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
    modDb.collection("users").doc(modUid).set({
      uid: modUid,
      name: "Mod",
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
    ownerDb.collection("admins").doc(modUid).set({
      uid: modUid,
      role: "moderator",
      assignedBy: OWNER_UID,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    ownerDb.collection("channels").doc("general").set({
      slug: "general",
      name: "general",
      topic: "Campus",
      icon: "#",
      locked: false,
      campusScope: "campus_default",
      createdBy: OWNER_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  // 1. DM opt-out policy: Alice sets allowDmFromClassmates = false
  await assertSucceeds(
    aliceDb.collection("dm_policies").doc(ALICE_UID).set({
      uid: ALICE_UID,
      allowDmFromClassmates: false,
      campusScope: "campus_default",
      sessionId: sidAlice,
      updatedAt: now,
    })
  );

  // Classmate Bob CANNOT create DM thread to Alice when DMs are disabled
  const dmBobAlice = `dm_${ALICE_UID}_${BOB_UID}`;
  await assertFails(
    bobDb.collection("dm_threads").doc(dmBobAlice).set({
      participantUids: [ALICE_UID, BOB_UID],
      lastMessagePreview: "Unwanted DM",
      lastSenderUid: BOB_UID,
      sessionId: sidBob,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Staff (Owner Admin) CAN still open DM thread to Alice (staff override)
  const dmOwnerAlice = `dm_${ALICE_UID}_${OWNER_UID}`;
  await assertSucceeds(
    ownerDb.collection("dm_threads").doc(dmOwnerAlice).set({
      participantUids: [ALICE_UID, OWNER_UID],
      lastMessagePreview: "Staff check-in",
      lastSenderUid: OWNER_UID,
      sessionId: sidOwner,
      createdAt: now,
      updatedAt: now,
    })
  );

  // 2. Scoped audit logs: moderator reads via authorizedStaffUids query or isStaff(), Bob student denied
  await assertSucceeds(
    ownerDb.collection("audit_logs").doc("audit_scoped").set({
      action: "Test",
      targetName: "Target",
      details: "Details",
      actorUid: OWNER_UID,
      actorName: "Admin Owner",
      authorizedStaffUids: [OWNER_UID, modUid],
      createdAt: now,
    })
  );
  await assertSucceeds(
    modDb.collection("audit_logs").where("authorizedStaffUids", "array-contains", modUid).get()
  );
  await assertFails(
    bobDb.collection("audit_logs").where("authorizedStaffUids", "array-contains", BOB_UID).get()
  );

  // 3. Missing sessionId rejected on typing & dm_policies
  await assertFails(
    bobDb.collection("channels").doc("general").collection("typing").doc(BOB_UID).set({
      uid: BOB_UID,
      name: "Bob",
      active: true,
      updatedAt: now,
    })
  );
  await assertFails(
    bobDb.collection("dm_policies").doc(BOB_UID).set({
      uid: BOB_UID,
      allowDmFromClassmates: true,
      campusScope: "campus_default",
      updatedAt: now,
    })
  );

  // 4. Banned user lockout: Owner bans Bob -> Bob blocked from reads & writes
  await assertSucceeds(
    ownerDb.collection("users").doc(BOB_UID).update({
      banned: true,
      updatedAt: tsNowMinus(1000),
    })
  );
  // Bob can still read his own user profile (to detect ban screen), NOT campus directory/channels/messages
  await assertSucceeds(bobDb.collection("users").doc(BOB_UID).get());
  await assertFails(bobDb.collection("users").where("campusScope", "==", "campus_default").get());
  await assertFails(bobDb.collection("channels").where("campusScope", "==", "campus_default").get());
  await assertFails(
    bobDb.collection("channels").doc("general").collection("messages").doc("msg_banned").set({
      roomId: "general",
      roomType: "channel",
      senderUid: BOB_UID,
      senderName: "Bob",
      senderPicture: "",
      senderRole: "student",
      content: "I am banned",
      pinned: false,
      reactions: {},
      seenBy: [BOB_UID],
      sessionId: sidBob,
      createdAt: tsNowMinus(500),
      updatedAt: tsNowMinus(500),
    })
  );
  await assertFails(
    bobDb.collection("arcade_scores").doc(`snake_${BOB_UID}`).set({
      uid: BOB_UID,
      playerName: "Bob",
      playerPicture: "",
      gameKey: "snake",
      score: 50,
      durationMs: 25000,
      campusScope: "campus_default",
      sessionId: sidBob,
      achievedAt: tsNowMinus(500),
      updatedAt: tsNowMinus(500),
    })
  );
});

test("Fail-closed userNotBanned, owner admin protection, and slimmed message senderPicture", async () => {
  const now = tsNowMinus(5000);
  const ownerDb = testEnv.authenticatedContext(OWNER_UID, {
    email: OWNER_EMAIL,
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@school.edu",
    email_verified: true,
  }).firestore();
  const unprovisionedUid = "unprovisioned_user_99";
  const unprovisionedDb = testEnv.authenticatedContext(unprovisionedUid, {
    email: "ghost@school.edu",
    email_verified: true,
  }).firestore();

  await assertSucceeds(
    ownerDb.collection("users").doc(OWNER_UID).set({
      uid: OWNER_UID,
      name: "Owner",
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
    ownerDb.collection("admins").doc(OWNER_UID).set({
      uid: OWNER_UID,
      role: "admin",
      assignedBy: OWNER_UID,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      uid: ALICE_UID,
      name: "Alice",
      picture: "data:image/jpeg;base64,AAAA",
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
  const sidAlice = "sess_alice_new";
  await seedActiveSession(aliceDb, ALICE_UID, sidAlice, now);
  await assertSucceeds(
    aliceDb.collection("channels").doc("general").set({
      slug: "general",
      name: "general",
      topic: "Campus",
      icon: "#",
      locked: false,
      campusScope: "campus_default",
      createdBy: ALICE_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  // 1. Unprovisioned user (no /users/{uid} doc) fails CLOSED on campus reads & writes
  await assertSucceeds(unprovisionedDb.collection("users").doc(unprovisionedUid).get());
  await assertFails(unprovisionedDb.collection("users").where("campusScope", "==", "campus_default").get());
  await assertFails(unprovisionedDb.collection("channels").where("campusScope", "==", "campus_default").get());
  await assertFails(unprovisionedDb.collection("broadcasts").doc("active").get());
  await assertFails(
    unprovisionedDb.collection("channels").doc("general").collection("messages").where("roomType", "==", "channel").get()
  );

  // 2. Owner promotes Alice to admin; Alice CANNOT ban, demote, or delete Owner or /admins/{OWNER_UID}
  await assertSucceeds(
    ownerDb.collection("users").doc(ALICE_UID).update({
      role: "admin",
      updatedAt: tsNowMinus(1000),
    })
  );
  await assertSucceeds(
    ownerDb.collection("admins").doc(ALICE_UID).set({
      uid: ALICE_UID,
      role: "admin",
      assignedBy: OWNER_UID,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(OWNER_UID).update({
      banned: true,
      role: "student",
      updatedAt: tsNowMinus(500),
    })
  );
  await assertFails(aliceDb.collection("users").doc(OWNER_UID).delete());
  await assertFails(aliceDb.collection("admins").doc(OWNER_UID).delete());
  await assertFails(
    aliceDb.collection("admins").doc(OWNER_UID).update({
      uid: OWNER_UID,
      role: "moderator",
      assignedBy: ALICE_UID,
      createdAt: now,
      updatedAt: tsNowMinus(500),
    })
  );

  // Owner CAN still demote secondary admin Alice
  await assertSucceeds(
    ownerDb.collection("users").doc(ALICE_UID).update({
      role: "student",
      updatedAt: tsNowMinus(400),
    })
  );

  // 3. Message with empty senderPicture succeeds even when user profile has Base64 avatar; oversized >512 fails
  await assertSucceeds(
    aliceDb.collection("channels").doc("general").collection("messages").doc("msg_slim").set({
      roomId: "general",
      roomType: "channel",
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderPicture: "",
      senderRole: "student",
      content: "Slim avatar message",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      sessionId: sidAlice,
      createdAt: tsNowMinus(200),
      updatedAt: tsNowMinus(200),
    })
  );
  await assertFails(
    aliceDb.collection("channels").doc("general").collection("messages").doc("msg_bloat").set({
      roomId: "general",
      roomType: "channel",
      senderUid: ALICE_UID,
      senderName: "Alice",
      senderPicture: "data:image/jpeg;base64," + "A".repeat(600),
      senderRole: "student",
      content: "Bloated avatar message",
      pinned: false,
      reactions: {},
      seenBy: [ALICE_UID],
      sessionId: sidAlice,
      createdAt: tsNowMinus(200),
      updatedAt: tsNowMinus(200),
    })
  );
});

test("Private multi-person group chats enforce membership, admin/leave rules, bounds, and notifications", async () => {
  const now = tsNowMinus(5000);
  const CAROL_UID = "carol_group_uid";
  const OUTSIDER_UID = "outsider_group_uid";
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@school.edu",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@school.edu",
    email_verified: true,
  }).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL_UID, {
    email: "carol@school.edu",
    email_verified: true,
  }).firestore();
  const outsiderDb = testEnv.authenticatedContext(OUTSIDER_UID, {
    email: "outsider@school.edu",
    email_verified: true,
  }).firestore();

  const users = [
    [aliceDb, ALICE_UID, "Alice"],
    [bobDb, BOB_UID, "Bob"],
    [carolDb, CAROL_UID, "Carol"],
    [outsiderDb, OUTSIDER_UID, "Outsider"],
  ];
  for (const [db, uid, name] of users) {
    await assertSucceeds(
      db.collection("users").doc(uid).set({
        uid,
        name,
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
  }
  const sidAlice = "sess_alice_grp";
  const sidBob = "sess_bob_grp";
  const sidCarol = "sess_carol_grp";
  const sidOutsider = "sess_out_grp";
  await seedActiveSession(aliceDb, ALICE_UID, sidAlice, now);
  await seedActiveSession(bobDb, BOB_UID, sidBob, now);
  await seedActiveSession(carolDb, CAROL_UID, sidCarol, now);
  await seedActiveSession(outsiderDb, OUTSIDER_UID, sidOutsider, now);

  const groupId = "grp_study_physics";
  const groupRef = (db) => db.collection("group_chats").doc(groupId);

  // Reject single-member group on create (must be 2..25 members)
  await assertFails(
    groupRef(aliceDb).set({
      name: "Solo Group",
      icon: "📚",
      topic: "Physics",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID],
      adminUids: [ALICE_UID],
      lastMessagePreview: "created",
      lastSenderUid: ALICE_UID,
      lastMessageId: "",
      sessionId: sidAlice,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Reject >25 members on create
  const tooManyMembers = [ALICE_UID, ...Array.from({ length: 25 }, (_, i) => `u_${i}`)];
  await assertFails(
    groupRef(aliceDb).set({
      name: "Huge Group",
      icon: "📚",
      topic: "Too large",
      createdBy: ALICE_UID,
      memberUids: tooManyMembers,
      adminUids: [ALICE_UID],
      lastMessagePreview: "created",
      lastSenderUid: ALICE_UID,
      lastMessageId: "",
      sessionId: sidAlice,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice creates a valid 3-person private group with Bob and Carol
  await assertSucceeds(
    groupRef(aliceDb).set({
      name: "AP Physics Crew",
      icon: "🧪",
      topic: "Lab reports & problem sets",
      createdBy: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID, CAROL_UID],
      adminUids: [ALICE_UID],
      lastMessagePreview: "Alice created the group",
      lastSenderUid: ALICE_UID,
      lastMessageId: "",
      sessionId: sidAlice,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Outsider cannot read, list, write, or post into the private group
  await assertFails(groupRef(outsiderDb).get());
  await assertFails(
    outsiderDb.collection("group_chats").where("memberUids", "array-contains", ALICE_UID).get()
  );
  await assertFails(
    groupRef(outsiderDb).collection("messages").doc("msg_out").set({
      roomId: groupId,
      roomType: "group",
      senderUid: OUTSIDER_UID,
      senderName: "Outsider",
      senderPicture: "",
      senderRole: "student",
      content: "Sneaking in",
      pinned: false,
      reactions: {},
      seenBy: [OUTSIDER_UID],
      participantUids: [ALICE_UID, BOB_UID, CAROL_UID],
      sessionId: sidOutsider,
      createdAt: tsNowMinus(4000),
      updatedAt: tsNowMinus(4000),
    })
  );

  // Member Bob can read group and send a message + update preview
  await assertSucceeds(groupRef(bobDb).get());
  await assertSucceeds(
    groupRef(bobDb).update({
      lastMessagePreview: "Meet in lab B2",
      lastSenderUid: BOB_UID,
      lastMessageId: "gmsg_1",
      sessionId: sidBob,
      updatedAt: tsNowMinus(3500),
    })
  );
  await assertSucceeds(
    groupRef(bobDb).collection("messages").doc("gmsg_1").set({
      roomId: groupId,
      roomType: "group",
      senderUid: BOB_UID,
      senderName: "Bob",
      senderPicture: "",
      senderRole: "student",
      content: "Meet in lab B2",
      pinned: false,
      reactions: {},
      seenBy: [BOB_UID],
      participantUids: [ALICE_UID, BOB_UID, CAROL_UID],
      sessionId: sidBob,
      createdAt: tsNowMinus(3500),
      updatedAt: tsNowMinus(3500),
    })
  );

  // Mismatched participantUids rejected in group message
  await assertFails(
    groupRef(bobDb).collection("messages").doc("gmsg_bad_roster").set({
      roomId: groupId,
      roomType: "group",
      senderUid: BOB_UID,
      senderName: "Bob",
      senderPicture: "",
      senderRole: "student",
      content: "Bad roster",
      pinned: false,
      reactions: {},
      seenBy: [BOB_UID],
      participantUids: [ALICE_UID, BOB_UID],
      sessionId: sidBob,
      createdAt: tsNowMinus(3400),
      updatedAt: tsNowMinus(3400),
    })
  );

  // Members can read messages, react, and update typing
  await assertSucceeds(
    groupRef(carolDb).collection("messages").where("participantUids", "array-contains", CAROL_UID).get()
  );
  await assertSucceeds(
    groupRef(carolDb).collection("messages").doc("gmsg_1").collection("reactions").doc(CAROL_UID).set({
      uid: CAROL_UID,
      emojis: ["👍"],
      sessionId: sidCarol,
      updatedAt: tsNowMinus(3200),
    })
  );
  await assertSucceeds(
    groupRef(carolDb).collection("typing").doc(CAROL_UID).set({
      uid: CAROL_UID,
      name: "Carol",
      active: true,
      participantUids: [ALICE_UID, BOB_UID, CAROL_UID],
      sessionId: sidCarol,
      updatedAt: tsNowMinus(3100),
    })
  );

  // Non-admin Bob CANNOT pin messages, rename group, or kick Carol
  await assertFails(
    groupRef(bobDb).collection("messages").doc("gmsg_1").update({
      pinned: true,
      sessionId: sidBob,
      updatedAt: tsNowMinus(3000),
    })
  );
  await assertFails(
    groupRef(bobDb).update({
      name: "Hijacked Name",
      icon: "💥",
      topic: "Nope",
      sessionId: sidBob,
      updatedAt: tsNowMinus(3000),
    })
  );
  await assertFails(
    groupRef(bobDb).update({
      memberUids: [ALICE_UID, BOB_UID],
      adminUids: [ALICE_UID],
      sessionId: sidBob,
      updatedAt: tsNowMinus(3000),
    })
  );

  // Group admin Alice CAN pin Bob's message and update group name/topic
  await assertSucceeds(
    groupRef(aliceDb).collection("messages").doc("gmsg_1").update({
      pinned: true,
      sessionId: sidAlice,
      updatedAt: tsNowMinus(2800),
    })
  );
  await assertSucceeds(
    groupRef(aliceDb).update({
      name: "AP Physics Honor Lab",
      icon: "🔬",
      topic: "Updated lab schedule",
      sessionId: sidAlice,
      updatedAt: tsNowMinus(2700),
    })
  );

  // Member Bob CAN voluntarily leave (removing ONLY himself)
  await assertSucceeds(
    groupRef(bobDb).update({
      memberUids: [ALICE_UID, CAROL_UID],
      adminUids: [ALICE_UID],
      sessionId: sidBob,
      updatedAt: tsNowMinus(2500),
    })
  );
  await assertFails(groupRef(bobDb).get());

  // Non-admin Carol CANNOT delete the group, but admin Alice CAN
  await assertFails(groupRef(carolDb).delete());
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("notifications").doc("grp_gmsg_1").set({
      uid: ALICE_UID,
      category: "group",
      title: "🔬 AP Physics Honor Lab",
      body: "Bob: Meet in lab B2",
      deepLinkType: "group",
      deepLinkRoomId: groupId,
      read: false,
      createdAt: tsNowMinus(2400),
      updatedAt: tsNowMinus(2400),
    })
  );
  await assertSucceeds(groupRef(aliceDb).delete());
});




