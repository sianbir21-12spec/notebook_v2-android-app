const { onValueWritten } = require("firebase-functions/v2/database");
const { onDocumentCreated, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getDatabase } = require("firebase-admin/database");
const { getFirestore, FieldValue, Timestamp } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

const DATABASE_ID = "ai-studio-android-notebook-133f6e07-6997-46c4-952c-fcf16bb41549";
const RTDB_URL = "https://gen-lang-client-0933769642-default-rtdb.asia-southeast1.firebasedatabase.app";
const RTDB_INSTANCE = "gen-lang-client-0933769642-default-rtdb";
const db = getFirestore(DATABASE_ID);

/**
 * 1. RTDB onDisconnect -> Firestore Presence Aggregator
 * Aggregates all device connections under /status/{uid}/connections/{sessionId}.
 * Marks a user offline ONLY when all device connections are removed/disconnected.
 */
exports.syncRtdbPresenceToFirestore = onValueWritten(
  {
    ref: "/status/{uid}/connections/{sessionId}",
    instance: RTDB_INSTANCE,
  },
  async (event) => {
    const uid = event.params.uid;
    const snap = await getDatabase(RTDB_URL).ref(`/status/${uid}/connections`).get();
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
        updatedAt: FieldValue.serverTimestamp(),
      },
      { merge: true }
    );

    const lastSeenVisible = showLastSeen && showOnline;
    await db.doc(`last_seen/${uid}`).set(
      lastSeenVisible
        ? {
            uid,
            campusScope: "campus_default",
            visibleToCampus: true,
            lastActiveAt: FieldValue.serverTimestamp(),
            updatedAt: FieldValue.serverTimestamp(),
          }
        : {
            uid,
            campusScope: "campus_default",
            visibleToCampus: false,
            lastActiveAt: Timestamp.fromMillis(0),
            updatedAt: FieldValue.serverTimestamp(),
          },
      { merge: true }
    );
  }
);

/**
 * 2. Scoped Session Cleanup & Explicit Global Firebase Auth Token Revocation
 * Always removes the revoked session's RTDB presence node.
 * Only calls getAuth().revokeRefreshTokens(uid) when revokeAllAuthTokens === true
 * (emergency "Revoke All Sessions" action), so revoking a single inactive device
 * does not log out the user's current active device.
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
      await getDatabase(RTDB_URL).ref(`/status/${event.params.uid}/connections/${event.params.sessionId}`).remove();
      if (after?.revokeAllAuthTokens === true) {
        await getAuth().revokeRefreshTokens(event.params.uid);
      }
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

    const prefsSnap = await db.doc(`users/${recipientUid}/private/preferences`).get();
    const allowDmPush = prefsSnap.exists ? prefsSnap.data().notifyDirectMessages !== false : true;
    if (!allowDmPush) return;

    const sessionsSnap = await db
      .collection(`users/${recipientUid}/sessions`)
      .where("revoked", "==", false)
      .get();

    const sessionTokenPairs = sessionsSnap.docs
      .map((d) => ({ ref: d.ref, token: d.data().fcmToken }))
      .filter((item) => typeof item.token === "string" && item.token.length > 0);

    if (sessionTokenPairs.length === 0) return;

    const title = `DM from ${msg.senderName || "Classmate"}`;
    const body = (msg.content || "Sent a photo").slice(0, 140);

    const response = await getMessaging().sendEachForMulticast({
      tokens: sessionTokenPairs.map((item) => item.token),
      notification: { title, body },
      data: {
        category: "dm",
        deepLinkType: "dm",
        deepLinkRoomId: event.params.dmId,
        peerUid: msg.senderUid,
        messageId: event.params.messageId,
        notificationId: `dm_${event.params.messageId}`,
      },
    });

    const cleanupWrites = [];
    response.responses.forEach((res, idx) => {
      if (!res.success && res.error) {
        const code = res.error.code || "";
        if (code === "messaging/registration-token-not-registered" || code === "messaging/invalid-registration-token") {
          cleanupWrites.push(
            sessionTokenPairs[idx].ref.update({
              fcmToken: "",
              updatedAt: FieldValue.serverTimestamp(),
            })
          );
        }
      }
    });
    if (cleanupWrites.length > 0) {
      await Promise.all(cleanupWrites);
    }
  }
);
