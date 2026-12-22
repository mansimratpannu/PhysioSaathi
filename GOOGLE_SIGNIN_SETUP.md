# Google sign-in setup

Google sign-in is provided by **Firebase Authentication**. Follow `FIREBASE_SETUP.md`: enable the **Google** provider, register Android app `com.physiosaathi` with debug/release/Play SHA-1 fingerprints, then download `google-services.json` again into `app/google-services.json`.

The app reads generated `default_web_client_id` for the Credential Manager Google sheet, then signs in to Firebase with the Google credential. A `googleWebClientId` in `local.properties` remains a local fallback, not the release setup; no server client id is needed.

If Google buttons are missing/refused check: Google provider enabled, fresh `app/google-services.json` after enabling it, SHA-1 of the installed APK signing key registered, and Google Play services present. Email/password backup and local/offline use do not need Google.
