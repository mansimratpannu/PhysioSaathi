# Google sign-in setup

Google sign-in is provided by **Firebase Authentication**. Follow `FIREBASE_SETUP.md`: enable the **Google** provider, register Android app `com.physiosaathi` with debug/release/Play SHA-1 fingerprints, then download `google-services.json` again into `app/google-services.json`.

The app reads generated `default_web_client_id` for the Credential Manager Google sheet, then signs in to Firebase with the Google credential. A `googleWebClientId` in `local.properties` remains a local fallback, not the release setup; no server client id is needed.

If Google buttons are missing/refused check: Google provider enabled, fresh `app/google-services.json` after enabling it, SHA-1 of the installed APK signing key registered, and Google Play services present. Email and password logins do not need Google.

## "Developer console is not set up correctly" (28444)

The phone log shows this when Google has no Android client for the key that signed the installed app. Registering the SHA-1 in Firebase is not enough on its own: check that the same fingerprint also appears in `app/google-services.json`, as a `certificate_hash` with `client_type` 1. If it does not, the usual reason is that another Google Cloud project already has an Android client for this package and SHA-1. Delete that client there, remove and add the SHA-1 again in Firebase, download `google-services.json` again and rebuild.
