const { onValueWritten } = require("firebase-functions/v2/database");
const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const admin = require("firebase-admin");

admin.initializeApp();

const DATABASE_ID = "ai-studio-android-notebook-133f6e07-6997-46c4-952c-fcf16bb41549";
const db = admin.firestore(DATABASE_ID);

/**
 * 1. RTDB onDisconnect -> Firestore Presence Aggregator
 * Aggregates all device connections under /status/{uid}/connections/{sessionId}.
 * Marks a user offline ONLY when all device connections are removed/disconnected.
 */
exports.syncRtdbPresenceToFirestore = onValueWritten(
  "/status/{uid}/connections/{sessionId}",
  async (event) => {
    const uid = event.params.uid;
    const snap = await admin.database().ref(`/status/${uid}/connections`).get();
    const connections = snap.val() || {};
    const values = Object.values(connections).filter(Boolean);

    let aggregatedState = "offline";
    if (values.some((c) => c.state === "online")) {
      aggregatedState = "online";
    } else if (values.some((c) => c.state === "inactive")) {
      aggregatedState = "inactive";
    } else if (values.some((c) => c.state === "away")) {
      aggregatedState = "away";
    }

    const prefsSnap = await db.doc(`users/${uid}/private/preferences`).get();
    const showOnline = prefsSnap.exists ? prefsSnap.data().showOnlineStatus !== false : true;
    const showLastSeen = prefsSnap.exists ? prefsSnap.data().showLastSeen !== false : true;

    await db.doc(`presence/${uid}`).set(
      {
        uid,
        campusScope: "campus_default",
        state: aggregatedState,
        visibility: showOnline ? "campus" : "hidden",
        activeConnectionCount: values.length,
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    if (showLastSeen) {
      await db.doc(`last_seen/${uid}`).set(
        {
          uid,
          campusScope: "campus_default",
          visibleToCampus: true,
          lastActiveAt: admin.firestore.FieldValue.serverTimestamp(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        },
        { merge: true }
      );
    }
  }
);

/**
 * 2. Server-Side Firebase Auth Token Revocation on Session Revocation
 * Revokes refresh tokens when a user revokes an active session so stolen JWTs cannot persist.
 */
exports.onSessionRevoked = onDocumentUpdated(
  {
    database: DATABASE_ID,
    document: "users/{uid}/sessions/{sessionId}",
  },
  async (event) => {
    const before = event.data.before.data();
    const after = event.data.after.data();
    if (!before?.revoked && after?.revoked) {
      await admin.auth().revokeRefreshTokens(event.params.uid);
      await admin.database().ref(`/status/${event.params.uid}/connections/${event.params.sessionId}`).remove();
    }
  }
);

/**
 * 3. Server-Originated FCM Push Dispatch for Direct Messages
 */
exports.sendDmPushNotification = onDocumentCreated(
  {
    database: DATABASE_ID,
    document: "dm_threads/{dmId}/messages/{messageId}",
  },
  async (event) => {
    const msg = event.data.data();
    if (!msg || !Array.isArray(msg.participantUids)) return;
    const recipientUid = msg.participantUids.find((u) => u !== msg.senderUid);
    if (!recipientUid) return;

    const sessionsSnap = await db
      .collection(`users/${recipientUid}/sessions`)
      .where("revoked", "==", false)
      .get();

    const tokens = sessionsSnap.docs
      .map((d) => d.data().fcmToken)
      .filter((t) => typeof t === "string" && t.length > 0);

    if (tokens.length === 0) return;

    const title = `DM from ${msg.senderName || "Classmate"}`;
    const body = (msg.content || "Sent a photo").slice(0, 140);

    await admin.messaging().sendEachForMulticast({
      tokens,
      notification: { title, body },
      data: {
        category: "dm",
        deepLinkType: "dm",
        deepLinkRoomId: event.params.dmId,
        peerUid: msg.senderUid,
      },
    });
  }
);
