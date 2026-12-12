# CampusConnect External Backend Deployment Guide

The Android client and `firestore.rules` run standalone with Cloud Firestore and Google Sign-In. To enable the external backend features below, configure your Firebase project (`gen-lang-client-0933769642`):

1. **Firebase Console Configuration**:
   - **Phone Authentication**: Enable *Phone* under *Authentication > Sign-in method* and add your Android debug & release SHA-1 / SHA-256 fingerprints under *Project Settings*.
   - **Firebase Realtime Database**: Ensure the Realtime Database instance (`gen-lang-client-0933769642-default-rtdb`, `asia-southeast1`) is created and deploy `backend/database.rules.json`. The Android app already reads its regional fallback URL from `campus_rtdb_url` (or `firebase_database_url` if your downloaded `google-services.json` includes `firebase_url`) without resource duplication.

2. **Cloud Functions Deployment** (`backend/functions/`):
   - Deploy `syncRtdbPresenceToFirestore`, `onSessionRevoked`, and `sendDmPushNotification` using `firebase deploy --only functions,database`.
   - Never embed FCM server keys or Firebase Admin service account JSON inside the Android APK.
