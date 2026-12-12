# CampusConnect (Android)

Native Kotlin & Jetpack Compose Material 3 Android application for school friend group chat, built with Firebase Authentication (Jetpack Credential Manager Google Sign-In & Phone OTP linking/sign-in), Cloud Firestore, Firebase Cloud Messaging, WorkManager, and optional Realtime Database `onDisconnect()` tracking.

## Features
- **Authentication & App Lock**: Credential Manager Google Sign-In + Phone OTP sign-in and UID-preserving account linking, plus PBKDF2-HMAC-SHA256 / Android Keystore PIN & Biometric App Lock with automatic background re-locking.
- **Real-Time Presence & Physically Separated Privacy**: Multi-device `Online`, `Inactive`, `Away`, and `Offline` lifecycle tracking paired with user-selected `Available`, `Studying`, and `Busy` availability, separated `/presence`, `/last_seen`, `/dm_policies`, and `/users/{uid}/private` documents enforced in `firestore.rules`.
- **Messaging, Replies, Edits & Search**: Default and staff channels, 1-on-1 DMs (with rule-enforced classmate DM opt-out), quoted replies, sender-only edits, reactions, read receipts, typing indicators, camera/Photo Picker sharing (with EXIF rotation normalization), and reactive search across loaded channels, classmates, and DM previews.
- **Notifications & Deep Linking**: Category-filtered FCM push handling, WorkManager background sync (`NotificationSyncWorker`), read-state deduplication, and in-app notification inbox with exact channel/DM/arcade/security deep linking.
- **Multi-Device Session Management**: Device session registry enforcing active `sessionId` tokens in `firestore.rules` plus explicit emergency global token revocation via Cloud Functions.
- **Classic Campus Arcade**: Four native Compose Canvas retro games (**Classic Snake**, **Space Defender**, **Flappy Campus**, **Brick Breaker**) with validated global Top 10 leaderboards and score sharing.
- **Campus Moderation Console & Themes**: Admin/moderator role controls, audit logs, global broadcasts, and **Midnight**, **Ocean**, and **Forest** themes in Dark, Light, and System modes.

## Security Notes
- **Single-Device vs. Global Revocation**: Revoking an individual device session marks it revoked in Firestore, blocks subsequent `sessionId`-gated writes, and triggers client-side sign-out on that device, without revoking the user's shared Firebase Auth refresh tokens (so other devices stay signed in). **Revoke All Sessions** is the path that calls `revokeRefreshTokens(uid)` to invalidate Firebase Auth tokens globally; enforcing token-level read cutoff on a single revoked device would require session custom claims paired with read-rule checks or per-device token rotation.
