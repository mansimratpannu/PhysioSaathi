# Firebase setup for PhysioSaathi backup, family and doctor accounts

The app now uses **Firebase Authentication + Cloud Firestore** for cloud backup and
linked family/doctor accounts. It does **not** use Firebase Analytics or Crashlytics.
The old FastAPI code in `server/` is legacy and is not used by the app.

## What you must do in the Firebase console

1. Open <https://console.firebase.google.com/> and create a project, or add Firebase
   to the existing Google Cloud project `physiosaathi` if that is the project you want
   to keep. The free Spark plan is enough to start; do not enable Analytics.
2. In **Project settings → Your apps**, add an **Android** app:
   - Package name: `com.physiosaathi`
   - App nickname: `PhysioSaathi`
   - Add SHA-1 fingerprints for every signing key that will run Google sign-in:
     debug, release/upload, and Play App Signing (once Play is set up).
3. Download `google-services.json` and put it exactly here:

   ```text
   app/google-services.json
   ```

   It is intentionally git-ignored in this change. Without it the app still builds and
   local/offline use works, but cloud backup/family/doctor show "not set up". That also
   means a CI APK built without the file is cloud-disabled. Before release, either commit
   the file (Google treats it as app identifiers, not a password) or inject it in CI from
   a secret and fail the release job if it is absent.
4. In **Authentication → Sign-in method**, enable:
   - **Email/Password**
   - **Google** (choose the support email)

   After enabling Google, download `google-services.json` again and replace
   `app/google-services.json`, so the generated `default_web_client_id` is present.
5. In **Firestore Database**, create the database in **production mode** and choose
   **`asia-south1` (Mumbai)**. The location is permanent for that database.
6. Deploy the rules and indexes from this repo. With Firebase CLI installed and logged in:

   ```powershell
   firebase login
   firebase use <your-firebase-project-id>
   firebase deploy --only firestore:rules,firestore:indexes
   ```

   If you do not want the CLI yet, paste `firestore.rules` into
   **Firestore Database → Rules** and publish it, then create the indexes listed in
   `firestore.indexes.json` in **Firestore Database → Indexes** if the console asks.
7. Optional but recommended before public release: enable **App Check** with Play
   Integrity for the Android app, then enforce it for Firestore/Auth after testing.
   App Check proves requests come from the real app; it does not replace the rules.

## Getting SHA-1 fingerprints

Debug key on Windows, from the repo folder:

```powershell
keytool -list -v -keystore "$env:USERPROFILE\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android
```

Copy the `SHA1:` line into the Android app settings in Firebase. Do the same for the
release/upload keystore, and add the Play App Signing SHA-1 from Play Console once the
app exists there. Re-download `google-services.json` after changing fingerprints.

## Optional: AI exercise suggestions (Firebase AI Logic)

The advisor works fully on-device. The optional "Ask AI" button uses
Firebase AI Logic with the Gemini Developer API on the Spark (free) plan —
no API key in the app, no billing needed for the free tier
(Flash-Lite model, about 500 requests/day shared across all patients;
the app caches one answer per patient per day and falls back to on-device
suggestions when quota runs out).

To enable it, in the Firebase console for project `physiosaathi-735e6`:

1. Left menu: **Build → AI Logic** (or "Firebase AI Logic").
2. **Get started** → choose the **Gemini Developer API** provider
   (NOT Vertex AI / Agent Platform, which needs Blaze billing).
3. Enable the APIs it asks for (Gemini Developer API + Firebase AI Logic API).
4. Do NOT link a billing account if you want to stay on the free tier —
   linking billing moves Gemini usage to pay-as-you-go.
5. Recommended before release: enable **App Check** (Play Integrity) and
   enforce it for AI Logic, so only the real app can spend the quota.

Until this is enabled, tapping "Ask AI" simply falls back to the on-device
suggestions with an honest label. Only age/height/weight/goal/area/pain/
progress numbers are sent, after a consent dialog; no name/email/phone.
Google may use free-tier content to improve its products — the consent
dialog says so.

## How accounts work now

- The phone account is still local/offline: signing in on the phone needs no network.
- Cloud backup/sharing uses a Firebase account. Existing local users connect backup with
  the same email and password (created in Firebase on first backup) or with Google.
- Family/doctor use their own Firebase account on their own phone and redeem a one-time
  invite code. Codes are 26 characters, single-use, expire after 7 days, and only their
  SHA-256 hash is stored as the invite document id.
- Sharing (invites, redeeming, doctor proposals) requires a verified email. The app sends
  a verification email on registration and re-sends it when sharing is blocked.
- The patient backup snapshot is gzip-compressed and split into Firestore Blob chunks,
  so it is not limited to one 1 MiB document. Firestore offline persistence is disabled in
  the app so snapshots do not linger in Firestore's own cache.

## Test accounts to try, in order

Use three different email addresses: patient, family, doctor.

1. Patient: sign up locally, add a little data, Settings → Backup → Back up now.
2. Patient: open the verification email link, then Settings → Family & doctor → invite family.
3. Family phone/profile: "I'm a family member", sign in, verify email if asked, redeem code.
   Confirm the dashboard is read-only and says "as of their last backup".
4. Repeat with a doctor invite; doctor sends a proposal; patient accepts and declines one.
5. Patient removes the family/doctor link; confirm their next refresh cannot read the backup.
6. Patient deletes the backup, then deletes the cloud account; confirm restore finds nothing.

## Security model and residual risks

Firestore rules are the server. They allow: owner-only backup write/delete; verified linked
family/doctor read-only backup; patient-only invite creation/revocation; invite redemption
only as one atomic batch that marks the invite used and creates matching member/mirror link
documents; doctor-only proposals; patient-only accept/decline while the doctor link still
exists. Invite codes have 130 bits of randomness because rules cannot rate-limit reads.

Rules-only limits, honestly: there is no server lockout or per-IP rate limit, no audit log,
no automatic cleanup of expired invites, and no push notification when a proposal arrives.
Abuse can burn the free Spark quota (50k reads/day, 20k writes/day, 20k deletes/day at the
time of writing), which would pause cloud features until reset. Anyone who is given an invite
code can redeem it, so share codes like passwords. Revoking a link stops future reads; it
cannot claw back a copy already cached on that person's phone. Cloud Functions would fix
rate limiting/cleanup/notifications, but they require the Blaze plan.

## Manual rules checklist

Before release, test with real accounts: owner can back up/restore; stranger cannot read a
backup; family can read but cannot write/propose; doctor can propose only while linked;
expired/reused/self invite fails; unverified email cannot invite/redeem/propose but can back
up its own records; revoked member cannot refresh; delete backup/account removes cloud data.
