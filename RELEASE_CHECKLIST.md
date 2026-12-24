# What stands between Physio Saathi and the Play Store

Written 2026-12-16 against commit `7b77b4e`, updated 2026-12-17 after the first run on a phone, and 2026-12-20 when the release build and store forms were set up. Everything here was checked against the repository
rather than remembered, and each item says where to look so you can disagree with it.

Ordered by what would hurt most if it were skipped — not by effort.

---

## 1. Blockers that are not paperwork

### ☐ The joint-angle thresholds are placeholders

**20 of them**, every one marked as awaiting physiotherapist review in
`engine/ExerciseDefinitions.kt`.

This is the one I would not ship past. The app tells somebody their knee has not bent far enough
and counts the rep only when a number is crossed. If those numbers are wrong, it is giving wrong
form feedback to people recovering from injuries, in a confident voice, in their own language. A
physiotherapist needs to go through the list — not approve it in principle, but put real numbers
against each exercise.

Everything else on this page is paperwork or plumbing. This one is the app being wrong.

### ☑ Instrumented tests — done, 2026-12-17

Run on an SM-S938B (Android 16, API 36, arm64-v8a) over wireless adb. **27 of 27 pass.** The
first run was 25 of 27, and both failures were real:

- **An empty password crashed the app.** Android's PBKDF2 provider throws on an empty password
  where the JVM's accepts one, and `signIn` passed the field's contents straight through — so
  tapping Sign in with an empty box took the app down on every phone while 283 PC tests passed.
- **A migration test had been wrong since M13**, naming two migrations by hand while the database
  moved to v4 and then v5. It had never run, so nothing noticed.

Both fixed in `65004b2`. The migration list now lives in one place (`PhysioDatabase.ALL_MIGRATIONS`)
so the test cannot fall behind again.

**Better than the tests:** the phone already held a real schema-v3 database from 11 December. The
new build was installed *over* it rather than replacing it, and migrated 3 → 4 → 5 on real
hardware, creating `day_steps` and `account` without crashing. That is the upgrade path a real
patient takes, against a real old database.

**PBKDF2 timing, now measured:** roughly 0.3–0.5s per hash at 120,000 iterations. Fine — but that
is a flagship phone. A budget device of the kind this app is actually for could be three to five
times slower, so 1.5–2.5s. Watch this if sign-in is ever called sluggish.

### ☐ Still needs a person, not a test suite

Neither of these can be automated:

- Whether all-day step counting survives a reboot
- Whether the breathing cue arrives helpfully or becomes something people switch off

Both need somebody using the app for a day. It is installed on the phone now.

### ☐ MediaPipe's telemetry

It can reach the network now. Excluding it at the dependency level was tried and reverted — the
reasoning is in `app/build.gradle.kts` — because `TasksStatsLoggerFactory` builds that logger
unconditionally and the exclusion would, on inspection of the AAR, kill pose detection.

That conclusion came from reading bytecode, not from running it. Ten minutes on a device settles
it either way. Until then it stays declared in the Data Safety form, which is the safe direction.

### ☐ The translations have never been read by a native speaker

**Nearly every string in Punjabi and Hindi** carries `TODO: native speaker check` (892 marks in each
file on 2026-12-24).

The app exists because its users read Punjabi and Hindi. Machine-shaped phrasing in a medical
instruction is not a cosmetic problem: "breathe out as you push" landing as something slightly
wrong is a safety instruction that does not land. One afternoon with somebody fluent, reading the
exercise steps and the breathing cues aloud, is worth more than any further feature.

---

## 2. Release engineering — the code side is done (2026-12-20)

### ☑ Signing configuration — set up, waiting for your key

`app/build.gradle.kts` now has a `release` signing config that reads the upload key's location
and passwords from **local.properties** or **environment variables** — never from the
repository. Keystores (`*.jks`, `*.keystore`) are in `.gitignore`.

With nothing set, `bundleRelease` still builds, unsigned (that is what CI does). With only some
of the four values set, the build stops and names what is missing, so a half-configured machine
cannot quietly produce an unsigned bundle. How to make the key and fill in the values is in
**"What you have to do yourself"** below.

### ☑ Shrinking is on — test pose detection on a phone before uploading

`isMinifyEnabled = true` and `isShrinkResources = true` for release. The keep rules are in
`app/proguard-rules.pro`, each with its reason: MediaPipe and protobuf (reached from native code
and by reflection), Flogger, Google's telemetry library, Room's generated database class, and
Credential Manager's Play services provider (without which the Google button breaks).

CI now has a **Release build** job that builds the shrunk bundle and a release APK on every pull
request, uploads the R8 mapping file, and checks that the 64-bit native libraries support
16 KB memory pages, which Play requires of apps targeting Android 15 and later.

What CI cannot prove: that pose detection, Google sign-in and a backup still *work* after R8.
That needs a release build on a phone — see the list below.

### ☑ Version numbers

`versionCode = 1`, `versionName = "0.1.0"`. The rule from now on: **add 1 to `versionCode`
for every bundle you upload to Play, to any track** — Play refuses a number it has seen, and it
can never go back down. `versionName` is only what people see; bump it however you like
(0.1.0, 0.1.1, 0.2.0 …).

### ☑ Target SDK

`targetSdk = 37`. Play requires new apps and updates to target **API 36 (Android 16)** from
31 August 2026, so this is ahead of the requirement.

### Store forms

Draft answers for every Play Console form — content rating, target audience, health apps,
foreground service, account deletion, store listing text in three languages — are in
[PLAY_CONSOLE.md](PLAY_CONSOLE.md). The Data safety sheet was updated for Google sign-in.

---

## What you have to do yourself

None of this can be done from the repository. In roughly this order:

1. ☑ **Licence:** done 2026-12-20 — Apache-2.0, in `LICENSE`, with the copyright line in `NOTICE`.
2. **Create the upload key, once**, on your own computer:
   ```
   keytool -genkeypair -v -keystore physiosaathi-upload.jks -keyalg RSA -keysize 2048 -validity 10000 -alias upload
   ```
   Keep the `.jks` file **outside** the repository folder. Back it up somewhere that is not this
   laptop (a password manager or an encrypted drive), and write the passwords down with it.
3. **Point the build at it** — add to `local.properties` (which git ignores):
   ```
   releaseStoreFile=C:\\Users\\you\\keys\\physiosaathi-upload.jks
   releaseStorePassword=...
   releaseKeyAlias=upload
   releaseKeyPassword=...
   ```
   (In this file a backslash is written twice.) Or set `PHYSIO_RELEASE_STORE_FILE`,
   `PHYSIO_RELEASE_STORE_PASSWORD`, `PHYSIO_RELEASE_KEY_ALIAS` and `PHYSIO_RELEASE_KEY_PASSWORD`
   instead. Then `.\gradlew.bat bundleRelease` gives a signed
   `app/build/outputs/bundle/release/app-release.aab`.
4. **Try the release build on a phone** before uploading: `.\gradlew.bat installRelease`
   (uninstall the debug build first; the signatures differ). Check pose detection counts reps,
   Google sign-in, a backup and a restore, the PDF report, and a reminder firing. If pose
   detection breaks, the fix is a keep rule in `app/proguard-rules.pro`.
5. **Create a Google Play developer account** at play.google.com/console — a one-time
   **US$25** fee and identity verification (a personal account needs a government ID; an
   organisation account needs a D-U-N-S number).
6. **Host the privacy policy** at a public web address (GitHub Pages is enough), after filling
   in its `[BRACKETS]` — see section 3 below.
7. **Make a deletion-request page** (it can be a page with your email address on it) and put
   its address in the Console.
8. **Decide the age question** (18+ only, or teens too) — see PLAY_CONSOLE.md, "Target audience".
9. **Screenshots and graphics:** a 512×512 icon, a 1024×500 feature graphic and at least two
   phone screenshots, taken on a real phone.
10. **Fill in the Console forms** from PLAY_CONSOLE.md and DATA_SAFETY.md.
11. **Upload to Internal testing first**, and accept **Play App Signing** when asked (Google
    then keeps the real signing key; yours is only the upload key, which Google can reset if you
    lose it).
12. **Closed test before production.** A personal developer account created after November 2023
    has to run a closed test with at least **12 testers opted in for 14 days in a row** before
    it may apply for production. Classmates and family with Android phones count. Check the
    current numbers in the Console — Google has changed them before.
13. **Before production:** a physiotherapist's numbers in `engine/ExerciseDefinitions.kt`, and a
    native speaker's read of the Punjabi and Hindi — both in section 1 above.

---

## 3. Paperwork — real, but none of it is code

Both documents exist and are accurate as of this commit. What they still need is you:

### ☐ In `PRIVACY.md`
- Publish date
- Who is legally answerable for the data, and an address
- A contact email somebody reads
- Server hosting: which company, which country, whether the disk is encrypted, who can reach it
- A web address where deletion can be requested without installing the app
- How you will tell existing users when the policy changes

### ☐ In `DATA_SAFETY.md`
- The public URL where `PRIVACY.md` is hosted — a repository file is not a privacy policy
- The deletion-request URL again (Play asks separately from the in-app flow, which is done)

### ☐ A decision only you can make: children
A rehabilitation app will be used for a child after an injury. Play asks, and India's DPDP Act
2023 treats children's data separately. Either say the app is not for under-18s, or describe how
a parent consents and how they reach you. Both are defensible; silence is not.

### ☐ A lawyer
Both documents say plainly that they are drafts. Health data is sensitive under the DPDP Act, and
a rehabilitation app storing it has duties beyond publishing a notice.

---

## 4. The server, before it holds anyone's real data

### ☐ A disk that survives a deploy
`server/` keeps everything in one SQLite file. Free tiers wipe the filesystem on deploy. Point
`PHYSIO_DB` at a persistent disk or move to Postgres. A backup server that silently loses backups
is worse than none, because people stop keeping their own copies once they trust it.

### ☐ Backups of the backup server, switched on and rehearsed
`server/backup.py` already makes dated, compressed backups of `physio.db` (encrypted with
age when `BACKUP_AGE_RECIPIENT` is set), and the docker-compose `backup` service runs it
daily. What remains is deployment, not code: set the age recipient, put `BACKUP_DIR` on a
disk that survives the server, and rehearse a restore (`backup.py --restore`) before
anyone's real data depends on it.

### ☐ Rate limiting, verified in deployment
`/v1/signin` already limits wrong tries per account and per client address and answers
429 with `Retry-After` (`server/main.py`). What remains is proving it in the real
deployment: behind the proxy, check the client address the server sees is the patient's
and not the proxy's (see `server/README.md` on forwarded headers), or every patient
shares one client's limit.

### ☐ HTTPS proof
The app refuses plain `http`, so a server without a valid certificate will simply not work. Check
`/v1/health` over `https` from a phone on mobile data, not from this laptop.

---

## What is genuinely done

So the list above is not mistaken for the whole picture:

- Accounts with Firebase Authentication, for patients, doctors and family
- Backup, restore, conflict handling that asks rather than guesses, and deletion of both backup
  and account
- The unit tests and the Firestore rules tests passing; lint clean with 0 errors. The instrumented tests
  were last run before the doctor's plan was built
- Database at v5, with the 3→5 upgrade proven on a real phone against a real old database
- A privacy policy and a Data Safety sheet, both written from the code rather than from memory

A pattern worth naming: writing the policy turned up two bugs, writing the Data Safety sheet
turned up a third, and the first run on a phone turned up two more. Five defects, every one in
something that had been asserted confidently and never checked. The MediaPipe item above is the
last claim on this page resting on reading rather than running.


### ☐ Firebase release checks

- [ ] Firebase project created; Auth Email/Password + Google enabled; Firestore `asia-south1`; rules/indexes deployed **before** the build that needs them.
- [ ] `app/google-services.json` in release build (committed or CI-injected fail-if-missing); SHA-1 fingerprints registered.
- [ ] Manual rules checklist in `FIREBASE_SETUP.md` passed with patient/family/doctor accounts, including revoke/delete.
- [ ] Every login tried on a real phone: patient and doctor, sign-up and log-in, email and Google, wrong side of the selector, forgotten password, second phone.
- [x] In-app account deletion for doctor and family accounts (patients have it in Settings → Backup): under Log out on their own screen. Checked against the local emulators, not yet on the live project.
- [ ] App Check Play Integrity tested/enforced, or decision not to recorded.
- [ ] Spark quota/billing decision recorded; privacy/Data Safety name Google Firebase and Mumbai region.
