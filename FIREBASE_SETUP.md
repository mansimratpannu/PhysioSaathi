# Firebase setup for PhysioSaathi

**Firebase Authentication** is the login for every patient, doctor and family member, and **Cloud
Firestore** is the database their records are saved in. The app does **not** use Firebase Analytics
or Crashlytics. The old FastAPI code in `server/` is legacy and is not used by the app.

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

   It is intentionally git-ignored in this change. Without it the app still builds,
   but **nobody can log in**, and the login page says this build is not connected. That
   includes a CI APK built without the file. Before release, either commit
   the file (Google treats it as app identifiers, not a password) or inject it in CI from
   a secret and fail the release job if it is absent.
4. In **Authentication → Sign-in method**, enable:
   - **Email/Password**
   - **Google** (choose the support email)

   After enabling Google, download `google-services.json` again and replace
   `app/google-services.json`, so the generated `default_web_client_id` is present.
5. In **Firestore Database**, create the database in **production mode** and choose
   **`asia-south1` (Mumbai)**. The location is permanent for that database.
6. Deploy the rules and indexes from this repo, **before** giving anybody a build that needs
   them: with older rules every login is refused, because the app cannot write the account's entry. With Firebase CLI installed and logged in:

   ```powershell
   firebase login
   firebase use <your-firebase-project-id>
   firebase deploy --only firestore:rules,firestore:indexes
   ```

   Use the CLI rather than pasting the rules into the console, so the index settings go too: the collection-group index on
   `requests.doctorUid` is what lets a doctor see the requests they sent, the one on
   `proposals.doctorUid` clears up what older versions of the app sent, and the
   exemption on `backup.hashes` keeps a long history under Firestore's index limits.
7. Optional but recommended before public release: enable **App Check** with Play
   Integrity for the Android app, then enforce it for Firestore/Auth after testing.
   App Check proves requests come from the real app; it does not replace the rules.

## Getting SHA-1 fingerprints

Debug key on Windows, from the repo folder:

```powershell
keytool -list -v -keystore .github/ci/debug.keystore -alias androiddebugkey -storepass android -keypass android
```

Copy the `SHA1:` line into the Android app settings in Firebase. Do the same for the
release/upload keystore, and add the Play App Signing SHA-1 from Play Console once the
app exists there. Re-download `google-services.json` after changing fingerprints.

## How accounts work

- Everybody signs up or logs in with email and password, or with Google. `users/{uid}` is made the
  first time: `{email, name, role, shareId, createdAt, updatedAt}`, with role `PATIENT`, `DOCTOR` or `FAMILY`.
  A patient's or doctor's role cannot be changed afterwards.
- The role opens the right half of the app and grants nothing. Reading a patient's records needs a
  link made by that patient, with an invite code or by accepting a doctor's request.
- Every patient and doctor has an ID, `PT-XXXX-XXXX` or `DR-XXXX-XXXX`. `shareIds/{ID}` says whose it
  is and `users/{uid}.shareId` points back; the two are written together, once, and cannot be changed.
  The document's name is the ID, so two accounts cannot have the same one. Accounts made before this
  get theirs the next time the app opens.
- A doctor's request is `users/{patient}/requests/{doctor}`, `PENDING` until the patient answers.
  Accepting deletes it and makes the `members` and `patients` documents, in one batch. Declining marks
  it `DECLINED`, which holds for a day.
- A patient's records are `users/{uid}/records/{profile | plan | day_yyyy-MM-dd}`, and
  `users/{uid}/backup/current` lists which there are. Older versions wrote one compressed snapshot in
  `backup/current/chunks`; it is still read, and replaced at the next save.
- The doctor's plan is `users/{patient}/plan/current`: `rev` goes up by one each time it is sent, and
  `receivedRev` is the version the patient's phone says it follows. Only an account that is linked as
  their doctor at that moment can write the plan; only the patient can confirm it.
- Family and doctors redeem a one-time invite code. Codes are 26 characters, single-use, expire after
  7 days, and only their SHA-256 hash is stored as the invite document id.
- Sharing (invites, redeeming, sending or accepting requests, sending a plan) requires a verified email. The app sends a
  verification email on registration and re-sends it when sharing is blocked, at most once a minute, and
  says so if Firebase would not send it. It comes from `noreply@<project id>.firebaseapp.com`, which Gmail
  often puts in Spam; a custom domain under **Authentication → Templates** helps. Logging in and saving
  one's own records do not need it. An account made with Google is verified from the start.
- Password reset is the email Firebase sends. Its wording is under **Authentication → Templates**.
- Firestore's own offline cache is off: the phone's database is the offline copy.

## Test accounts to try, in order

Use three different email addresses: patient, family, doctor.

1. Patient: sign up as **Patient**, add a little data, and look in the console for `users/{uid}` and
   its `records`. Log out, log in again, and on another phone log in and find the same plan.
   Try logging in to the same account as **Doctor**: it must be refused with an explanation.
2. Patient: open the verification email link, then Settings → Family → invite family.
3. Family phone/profile: "I'm a family member", sign in, verify email if asked, redeem code.
   Confirm the dashboard is read-only and says "as of their last backup".
4. Repeat with a doctor who signs up as **Doctor**; the doctor makes a plan and sends it.
   Reopen Home on the patient's phone: the plan is there without being asked for, and the doctor's screen
   no longer says it was not picked up. Send a changed one and check the card on Home names what changed.
   Remove that doctor, then link again by email (the patient must have verified theirs and opened Home
   since): the search shows the patient's ID and email before anything is sent. Then once more by ID: the doctor taps **Add a patient** and types the ID from
   the patient's profile. Decline it once (the doctor must see "Declined" and be held for a day), then
   use a second doctor account and accept.
5. Patient removes the family/doctor link; confirm their next refresh cannot read the backup.
6. Patient deletes the backup, then deletes the account; confirm logging in is refused. With Google, choose
   another account first: it must be refused, and the patient must still be logged in.
7. A linked doctor with a sent plan deletes their account (under Log out on their screen), once with email
   and once with Google; confirm logging in is refused, the patient no longer lists them, and the plan is
   still on the patient's phone. The same for a family member, who has no plan to leave behind.

## Security model and residual risks

Firestore rules are the server. They allow: owner-only writing and deleting of records; read-only
access for verified linked family/doctors; an account entry whose role is chosen once; patient-only invite creation/revocation; invite redemption
only as one atomic batch that marks the invite used and creates matching member/mirror link
documents; a doctor's request to the patient whose email or ID they typed, and a link from it only when that
patient accepts; a plan written only by the patient's linked doctor, one version after the last, and
confirmed only by the patient. Invite codes have 130 bits of randomness because rules cannot rate-limit reads.

Rules-only limits, honestly: there is no server lockout or per-IP rate limit, no audit log,
no automatic cleanup of expired invites, and no push notification when a request or plan arrives.
Abuse can burn the free Spark quota (50k reads/day, 20k writes/day, 20k deletes/day at the
time of writing), which would pause cloud features until reset. Anyone who is given an invite
code can redeem it, so share codes like passwords. Revoking a link stops future reads; it
cannot claw back a copy already cached on that person's phone. Cloud Functions would fix
rate limiting/cleanup/notifications, but they require the Blaze plan.

A patient's email address is no secret here either. Any verified account can ask whether one exact
address belongs to a patient, and gets their ID and account number, but not a name. That tells whoever
asks that this person uses a physiotherapy app. The addresses cannot be listed, but rules cannot
rate-limit looking them up one at a time.

An ID is not a secret. A verified account that has one can look up whether it is a patient's or a
doctor's, and its account number, but not a name or email. A doctor can send a request to any ID they
have, at most one every 10 seconds, and nothing shows that they really are a doctor; that is why the
patient's screen shows the doctor's own ID to compare. The doctor's name on a request is the one they
typed at sign-up.

Logging in and signing up are rate-limited by Firebase itself. In **Authentication → Settings**,
leave **email enumeration protection** on, so the login page cannot be used to find out who has an
account.

## Rules tests

`firestore-tests/rules.test.mjs` checks the IDs, finding by email, requests, links and plans against the real rules in
Google's emulator on this PC. It never touches the live project. Run it after any change to
`firestore.rules` (needs Node and Java):

```powershell
firebase emulators:exec --only firestore --project demo-physiosaathi "node --test firestore-tests/rules.test.mjs"
```

## Trying the app without the live project

A debug build can talk to Google's local emulators instead, so test patients and doctors never
reach the real project. Start them with `firebase emulators:start --only auth,firestore`, then:

```powershell
.\gradlew.bat installDebug -PfirebaseEmulatorHost=127.0.0.1
adb reverse tcp:9099 tcp:9099
adb reverse tcp:8080 tcp:8080
```

Without the property a debug build uses the live project as before. A release build ignores it.

`DeleteAccountEmulatorTest` deletes patient, doctor and family accounts this way, through the real Firebase
libraries. It skips itself in a build made without the property. With the emulators running and the two
`adb reverse` lines done:

```powershell
.\gradlew.bat installDebug installDebugAndroidTest -PfirebaseEmulatorHost=127.0.0.1
adb shell am instrument -w -e class com.physiosaathi.sync.DeleteAccountEmulatorTest com.physiosaathi.test/androidx.test.runner.AndroidJUnitRunner
```

## Manual rules checklist

Before release, test with real accounts: owner can back up/restore; stranger cannot read a
backup; family can read but cannot write or send a plan; a doctor can send one only while linked;
expired/reused/self invite fails; a request shows the doctor nothing until it is accepted; unverified email cannot invite, redeem or send a plan but can back
up its own records; revoked member cannot refresh; delete backup/account removes cloud data.
