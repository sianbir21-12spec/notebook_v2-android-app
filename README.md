# CampusConnect (Android)

Native Kotlin & Jetpack Compose Material 3 Android application for school friend group chat, built with Firebase Authentication (Jetpack Credential Manager Google Sign-In) and Cloud Firestore.

## Features
- **Google Sign-In**: Credential Manager (`GetSignInWithGoogleOption`) + silent auto sign-in (`GetGoogleIdOption`).
- **Real-Time School Channels & DMs**: 5 default channels (`#general`, `#homework-help`, `#gaming`, `#hangouts`, `#events`), custom staff channels, 1-on-1 direct messages, rich-text formatting (`**bold**`, `_italic_`, `~strike~`, `` `code` ``, `@mentions`, links), emoji picker, reactions, read receipts, typing indicators, and slash commands (`/arcade`, `/roll`, `/flip`, `/gif`, `/clear`, `/help`).
- **Camera & Photo Sharing**: Capture study snaps with runtime camera permission or pick from Android Photo Picker (`PickVisualMedia`) with lightbox preview.
- **Classic Campus Arcade**: Four native Compose Canvas retro games (**Classic Snake**, **Space Defender**, **Flappy Campus**, **Brick Breaker**) with persistent local high scores and one-tap score sharing to chat.
- **Campus Moderation Console**: Role-based console for admins and moderators (`Overview`, `Members`, `Channels`, `Messages`, `Broadcast`, `Audit Log`).
- **Themes & Alerts**: Switchable **Midnight**, **Ocean**, and **Forest** dark Material 3 themes plus local channel notification preferences.
