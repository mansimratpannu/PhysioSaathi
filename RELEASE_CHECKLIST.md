# What stands between Physio Saathi and the Play Store

Written 2026-12-16 against commit `7b77b4e`, updated 2026-12-17 after the first run on a phone. Everything here was checked against the repository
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

**505 strings in Punjabi and 505 in Hindi** carry `TODO: native speaker check` — which is
essentially all of them (519 each).

The app exists because its users read Punjabi and Hindi. Machine-shaped phrasing in a medical
instruction is not a cosmetic problem: "breathe out as you push" landing as something slightly
wrong is a safety instruction that does not land. One afternoon with somebody fluent, reading the
exercise steps and the breathing cues aloud, is worth more than any further feature.

---

## 2. Release engineering that does not exist yet

### ☐ There is no signing configuration

**The release bundle does build** — `./gradlew bundleRelease` succeeds and produces a **48.6 MB
`app-release.aab`**. It is unsigned: there is no signature block in it and no keystore anywhere in
the repository.

`app/build.gradle.kts` has a `release` block with no `signingConfig`. Play needs a signed bundle,
and the upload key has to be generated once and then never lost — losing it means never updating
the app again under that listing. Generate it, back it up somewhere that is not this laptop, and
enrol in Play App Signing.

### ☐ Shrinking is switched off

`isMinifyEnabled = false`, while `proguardFiles` is configured — so the rules are wired up and
unused.

Measured, not guessed: the release bundle holds **65.1 MB of native libraries** across four ABIs
(`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`), **35.7 MB of dex** and a **5.8 MB** pose model.

The ABI spread matters less than it looks: a bundle splits by ABI, so no phone downloads all
four, and `x86`/`x86_64` are emulator ABIs that real users never receive. The honest estimate for
an `arm64-v8a` phone is roughly a third of the bundle.

R8 is still worth turning on for that 35.7 MB of dex — but **test pose detection immediately
afterwards**. MediaPipe loads classes reflectively, and R8 stripping something reached that way
is precisely the failure that passes every unit test and dies on a phone. Shipping an unshrunk
bundle is a size problem; shipping a broken one is not.

### ☐ `versionCode` is 1 and `versionName` is `0.1.0`

Fine for a first upload. Worth deciding now how they advance, because `versionCode` can never go
backwards.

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

### ☐ Backups of the backup server
Nothing currently backs up `physio.db` itself.

### ☐ Rate limiting
`/v1/signin` will take as many guesses as anybody cares to make. The app locks out after 5
attempts; the server does not, and the server is the one exposed to the internet.

### ☐ HTTPS proof
The app refuses plain `http`, so a server without a valid certificate will simply not work. Check
`/v1/health` over `https` from a phone on mobile data, not from this laptop.

---

## What is genuinely done

So the list above is not mistaken for the whole picture:

- Accounts, with PBKDF2 hashing, lockout, and recovery by security question
- Backup, restore, conflict handling that asks rather than guesses, and deletion of both backup
  and account
- 283 unit tests, 24 server tests and 27 instrumented tests passing; lint clean with 0 errors
- Database at v5, with the 3→5 upgrade proven on a real phone against a real old database
- A privacy policy and a Data Safety sheet, both written from the code rather than from memory

A pattern worth naming: writing the policy turned up two bugs, writing the Data Safety sheet
turned up a third, and the first run on a phone turned up two more. Five defects, every one in
something that had been asserted confidently and never checked. The MediaPipe item above is the
last claim on this page resting on reading rather than running.
