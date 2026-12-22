> ## How to use this
>
> This is an answer sheet for the **Data safety** form in the Google Play Console
> (*App content → Data safety*). Work down it and copy the answers across. Every answer was
> derived from the code on 2026-12-16 and says which file it came from, so you can check any of
> them rather than take my word for it.
>
> **The rule that decides most of this:** Google counts data as *collected* only when it leaves
> the device. Data that stays on the phone is not declared. Physio Saathi keeps almost
> everything on the phone, which is why most of this form is "No" — not because little is
> stored, but because little is sent.
>
> **This is not legal advice.** A wrong declaration here gets an app removed, so have somebody
> qualified check it alongside [PRIVACY.md](PRIVACY.md). The two must agree; if you change one,
> change the other.
>
> Delete this block if you keep the file in the repository for reference.

---

# Google Play Data safety — answers for Physio Saathi

## Section 1: Data collection and security

| Question | Answer | Why |
|---|---|---|
| Does your app collect or share any of the required user data types? | **Yes** | Backup sends an email address and health data to a server. Opt-in, but still collection. |
| Is all of the user data collected by your app encrypted in transit? | **Yes** | The app refuses any address that is not `https`, except localhost for development. `sync/Backup.kt`, `isAddressSafe`, with tests in `SyncTest.kt`. |
| Do you provide a way for users to request that their data be deleted? | **Yes — both account and data deletion** | Settings → Backup → Delete the account removes the Firebase account, backup, links, invites and proposals; Delete the backup removes the backup alone. Settings also clears everything on the phone. `sync/FirebaseServer.kt`. |

> ### On the deletion question
>
> Google asks apps that create accounts for in-app account deletion **and** a web URL where
> deletion can be requested without installing the app. The in-app half is done. The URL half is
> yours: [PUT THE URL OF A PAGE OR FORM WHERE SOMEBODY CAN ASK YOU TO DELETE THEIR ACCOUNT. IT
> CAN BE A PAGE WITH YOUR EMAIL ADDRESS ON IT, BUT IT HAS TO EXIST AND YOU HAVE TO ANSWER IT.]
>
> Deleting the account removes the account row, the backup and every token it holds, in one
> transaction. There is no grace period and no soft-delete flag: the rows go. A token issued
> before the deletion stops working immediately, which is tested, because a token that outlived
> its account would become a key to whatever the next person to register that email stores.

## Section 2: Data types

### Collected — declare these

**Personal info → Email address**
- Collected: **Yes** · Shared: **No** · Processed ephemerally: **No**
- Required or optional: **Optional** (only if the user sets up backup)
- Purpose: **App functionality**, **Account management** — it identifies whose backup is whose
- Source: `sync/FirebaseServer.kt` (Firebase Auth email/password), stored by Google Firebase`

**Personal info → User IDs** *(added 2026-12-20, with Google sign-in)*
- Collected: **Yes** · Shared: **No** · Processed ephemerally: **No**
- Required or optional: **Optional** (only for somebody who signs in with Google and backs up)
- Purpose: **Account management**
- What it covers: Google's permanent id for the person (`sub` in the Google id token). The
  server stores it with the account so that a Google sign-in is matched to the right backup even
  if the person's Gmail address later changes.
- Source: `sync/FirebaseServer.kt` (Firebase Auth Google), stored by Google Firebase`
  (`accounts.google_subject`)

**Personal info → Name**
- Collected: **Yes** · Shared: **No** · Processed ephemerally: **No**
- Required or optional: **Optional**
- Purpose: **App functionality** — a restore puts the patient's own details back
- What it covers: the patient's name and their doctor's name
- Source: `sync/BackupJson.kt`, `BackupProfile`

**Health and fitness → Health info**
- Collected: **Yes** · Shared: **No** · Processed ephemerally: **No**
- Required or optional: **Optional**
- Purpose: **App functionality** — so a lost phone does not take the records with it
- What it covers: exercise sessions with repetitions, form warnings, joint angles and reported
  pain levels; medicines with doses and times; which doses were taken; and the patient's age,
  height, weight, affected body part, side, pain at rest, recovery stage and mobility
- Source: `sync/BackupJson.kt`

**Health and fitness → Fitness info**
- Collected: **Yes** · Shared: **No** · Processed ephemerally: **No**
- Required or optional: **Optional**
- Purpose: **App functionality**
- What it covers: walks and recorded activities, with steps, distance and duration; daily step
  totals
- Source: `sync/BackupJson.kt`

> **"Shared" is No throughout.** Google defines sharing as transfer to a *third party*. The
> backup goes to a server the user nominates, for the user's own benefit, and nobody else
> receives it. If you later run a server for your users, that is still not sharing — but if you
> ever pass data to anyone else, this changes and so does the policy.

### Not collected — do not declare these

| Data type | Why not |
|---|---|
| **Personal info → Address, phone, race, beliefs, orientation** | Never asked for. |
| **Location (precise or approximate)** | The app *uses* `ACCESS_FINE_LOCATION`, but under Google's definition that is not collection: coordinates never leave the phone. They are used only while an activity is being recorded, to measure distance; they are never written to the database or sent anywhere -- only the running total in metres is kept, and that is declared under Fitness info. No `ACCESS_BACKGROUND_LOCATION`. Verified: `RideTracker` holds no position beyond the previous fix, and `WalkEntity` has no latitude or longitude column. *(Corrected 2026-12-20: this row used to say "Collected", which contradicted the rest of the table.)* |
| **Photos and videos** | The camera is used for pose detection only. Frames are examined in memory and discarded; nothing is written and nothing is sent. No image file is ever created — verified across the whole source tree. |
| **Audio** | Text-to-speech only *outputs*. No microphone permission. |
| **Files and docs** | The PDF report is created on the phone. Sending it is a share *the user performs*, to an app they pick; Google does not count a user-initiated share as collection by you. |
| **Messages, Contacts, Calendar** | No permissions, no access. |
| **Financial info** | None. There are no payments. |
| **App activity → App interactions, search history** | No analytics of any kind. Verified: no analytics, ads or crash-reporting dependency in `libs.versions.toml` or `app/build.gradle.kts`. |
| **Web browsing** | No browser, no web views. |
| **Device or other IDs** | No advertising ID, no device identifier read or sent. |

### App info and performance → Crash logs and diagnostics

**Declare this as collected by a third party: Yes.**

The app itself collects none. But MediaPipe, which does the pose detection, bundles a Google
component (`com.google.android.datatransport`, "Cloud Client Telemetry") that can report usage
statistics about that feature to Google.

- Collected: **Yes** (by Google, not by you) · Shared: **No** · Processed ephemerally: **No**
- Required or optional: **Required** — it ships with the pose detection
- Purpose: **Analytics** (Google's own)

> This could not send anything in earlier versions, which had no `INTERNET` permission. It can
> now. The attempt to strip it out and why it was reverted are recorded in
> `app/build.gradle.kts`. **If you succeed in removing it, delete this subsection and the
> matching paragraph in the privacy policy.** Declaring it and then removing it is harmless;
> failing to declare it is not.

## Section 3: Other questions Play will ask

| Question | Answer |
|---|---|
| Privacy policy URL | [THE PUBLIC URL WHERE YOU HOST `PRIVACY.md`] |
| Is your app covered by Families policy / aimed at children? | [YOU MUST DECIDE — see the Children section of `PRIVACY.md`. A rehabilitation app may well be used for a child after an injury.] |
| Does your app contain ads? | **No** |
| Does your app use the advertising ID permission? | **No** |

## Section 4: Health apps declaration

Play asks a separate set of questions of apps that handle health data, and this is one.

- It does **not** claim to diagnose, treat or prevent disease. It is an exercise and adherence
  aid, and the app says on first launch and in the policy that it does not prescribe.
- It is **not** a regulated medical device as built. [IF YOU EVER CLAIM A CLINICAL OUTCOME, OR
  IF A PHYSIOTHERAPIST PRESCRIBES THROUGH IT, GET ADVICE — THAT IS A DIFFERENT CATEGORY.]
- Every joint-angle threshold in `engine/ExerciseDefinitions.kt` is still a **placeholder
  awaiting physiotherapist review**, which is stated in the code and the README. Do not publish
  while that is true.

---

## A defect this form uncovered, and how it was settled

Writing these answers turned up that **`Backup.Keys.PROFILE` was declared and never used**:
nothing wrote the patient's details into a backup and nothing read them out. A restore brought
back the plan, the sessions, the medicines, the walks and the step totals, but not the name, age,
height, weight, goal, affected body part, pain level, recovery stage or mobility — so height,
which turns steps into a distance, and the age, weight and condition the advisor and the starter
plan are built from, all came back empty.

**It is now in the backup**, which is why "Personal info → Name" is declared above. The cost is
real and is stated plainly in the privacy policy: the patient's name, their doctor's name and the
description of their condition now leave the phone when backup is used. The alternative was a
restore that hands somebody back a plan with nobody to do it.

What is still deliberately excluded is anything belonging to **this handset** rather than to the
patient — language, sound and voice, which camera, reminder times, handset settings. A new
phone has its own settings, and a backup should not overwrite them. `BackupProfile` names every
field that travels, so adding one is a decision somebody has to make on purpose rather than a
side effect of editing a settings class.

A backup written before this change has no profile in it. That reads as "no profile" and leaves
the details on the phone alone, rather than blanking them — covered by
`BackupProfileTest.a_backup_with_no_profile_in_it_reads_as_null`.


## Optional AI suggestions + YouTube (added 2026-12-22)

- **AI suggestions (optional, consent-gated):** age, height, weight, goal,
  affected area, pain and progress numbers are sent to Google Gemini via
  Firebase AI Logic only when the patient taps Ask AI and consents.
  Declare as health/fitness data shared with Google for app functionality;
  free-tier content may be used by Google to improve its products.
  No name/email/phone is sent.
- **YouTube demonstration links:** tapping opens YouTube (Google) outside
  the app. No data is sent by the app itself beyond the video URL.
