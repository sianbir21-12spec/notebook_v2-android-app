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

test("Direct messages: full creation, existence check, reply, seenBy, and outsider isolation", async () => {
  const now = tsNowMinus(4000);
  const dmId = `dm_${ALICE_UID}_${BOB_UID}`;
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext("charlie_outsider").firestore();

  // Mirror ChatRepository.sendDmMessage: check threadRef.get() BEFORE thread exists
  const preCheck = await assertSucceeds(aliceDb.collection("dm_threads").doc(dmId).get());
  if (preCheck.exists) throw new Error("Expected dm_thread not to exist yet");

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

  // Bob reads existing thread, replies, and Alice marks seenBy
  await assertSucceeds(bobDb.collection("dm_threads").doc(dmId).get());
  await assertSucceeds(
    bobDb.collection("dm_threads").doc(dmId).update({
      lastMessagePreview: "Hey Alice!",
      lastSenderUid: BOB_UID,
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
      createdAt: tsNowMinus(1500),
      updatedAt: tsNowMinus(1500),
    })
  );
  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_msg_2").update({
      seenBy: [BOB_UID, ALICE_UID],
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

  // Alice sets presence visibility = "hidden" and last_seen visibleToCampus = false
  await assertSucceeds(
    aliceDb.collection("presence").doc(ALICE_UID).set({
      uid: ALICE_UID,
      campusScope: "campus_default",
      state: "offline",
      availability: "studying",
      visibility: "hidden",
      activeConnectionCount: 0,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("last_seen").doc(ALICE_UID).set({
      uid: ALICE_UID,
      campusScope: "campus_default",
      visibleToCampus: false,
      lastActiveAt: now,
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
      updatedAt: now,
    })
  );
  await assertSucceeds(
    bobDb.collection("last_seen").doc(BOB_UID).set({
      uid: BOB_UID,
      campusScope: "campus_default",
      visibleToCampus: true,
      lastActiveAt: now,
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

  // Irreversible: cannot flip revoked back from true -> false
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("sessions").doc(sid1).update({
      revoked: false,
      updatedAt: tsNowMinus(500),
    })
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

  // Bob can still react to Alice's earlier message without touching Alice's revoked sessionId
  await assertSucceeds(
    bobDb.collection("channels").doc("general").collection("messages").doc("msg_s1").update({
      reactions: { "🔥": [BOB_UID] },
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

  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).set({
      participantUids: [ALICE_UID, BOB_UID],
      lastMessagePreview: "Original",
      lastSenderUid: ALICE_UID,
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
      createdAt: tsNowMinus(2000),
      updatedAt: tsNowMinus(2000),
    })
  );

  // Alice can edit her own message with editedAt; Bob CANNOT edit Alice's message
  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_m1").update({
      content: "See you at the library at 4?",
      editedAt: tsNowMinus(1000),
      updatedAt: tsNowMinus(1000),
    })
  );
  await assertFails(
    bobDb.collection("dm_threads").doc(dmId).collection("messages").doc("dm_m1").update({
      content: "Hijacked edit",
      editedAt: tsNowMinus(900),
      updatedAt: tsNowMinus(900),
    })
  );

  // DM typing indicator: Alice writes, Bob reads/queries, Charlie denied
  await assertSucceeds(
    aliceDb.collection("dm_threads").doc(dmId).collection("typing").doc(ALICE_UID).set({
      uid: ALICE_UID,
      name: "Alice",
      active: true,
      participantUids: [ALICE_UID, BOB_UID],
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

