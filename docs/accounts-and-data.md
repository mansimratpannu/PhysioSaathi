# Accounts, plans and data

How a doctor's plan reaches the patient, how login works, what leaves the phone, and who can read it. To set up the Firebase project, see [FIREBASE_SETUP.md](../FIREBASE_SETUP.md).

## How a plan reaches the patient

1. The patient gives the doctor their ID (or an invite code) and accepts the doctor's request. That
   screen says a plan the doctor sends will start by itself.
2. The doctor opens the patient and taps **Make a plan** or **Change the plan**. The editor starts from
   the last plan sent, or, the first time, from what the patient's phone last saved, because the plan
   sent takes the place of all of it. If neither can be loaded, nothing can be written.
3. Before sending, the doctor confirms, and anything that will **stop** is listed by name.
4. The patient's phone picks the plan up when the app opens, each time Home comes back into view, and
   about every two hours in between. There are no push messages (that would need a server), so with the
   app closed it can take a couple of hours, and longer with no internet.
5. The phone compares the plan with what it has and changes only what differs, in one database
   transaction, keeping history. Reminders follow. A card on Home and a notification say what changed.
6. The phone confirms the version, and "has not picked it up yet" goes from the doctor's screen, leaving
   only when the plan was sent.

**What must never happen is a medicine stopping because a message went wrong.** So a plan is always sent
whole, never as a list of changes; it is checked on both phones; one part that cannot be read makes the
whole plan unreadable, and an unreadable plan changes nothing and is not confirmed. An exercise from a
newer version of the app is left out, and My plan says an update is needed.

**Two doctors, or two phones.** Each version has a number, and a plan is only accepted by the rules if it
follows the version it was started from. Otherwise the doctor is told it changed elsewhere and can load
the latest. A doctor who is removed can send nothing more; the plan already on the phone stays.

**A plan typed in before this existed** stays, can be removed line by line but not added to, and is
replaced by the first plan a doctor sends.

Limits: 20 medicines, a 1,000-character note, holds of 5 to 120 seconds. There is no limit on exercises, but an
app from before that change cannot read a plan with more than 12 and goes on with the one it has. A patient whose app is
older than December 2026 receives the plan, but their app does not know about the hold time and has no timer. The plan is `users/{patient}/plan/current` in
Firestore. Code: `domain/DoctorPlan.kt`, `sync/PlanJson.kt`, `sync/DoctorPlanSync.kt`,
`ui/caregiver/PlanEditor.kt`, `ui/caregiver/HomeNotices.kt`, `ui/plan/`.

## What setup asks

The first question is **what brings you here**, and the answer (`Goal` in `domain/Profile.kt`) decides:

| Goal | Extra questions | Camera asked up front |
|---|---|---|
| Recover from an injury or operation | Body part, side, pain, stage, standing | Yes |
| Lose weight | None | No |
| Get stronger and fitter | None | Yes |
| Stay healthy and active | None | No |
| Manage a long-term condition | Standing | No |

- **Questions nobody can answer are not asked.** Only the recovery goal has an injury to ask about.
- **Only the permissions the goal needs are requested at the start.** A prompt for a feature somebody has
  not met yet is usually refused, and a refusal is hard to undo.
- **It is asked once.** There is no page to change the answer later. The joint movement chart on Progress does not
  depend on it: anyone whose exercises were measured sees it.
- **None of the answers chooses an exercise.** They set the
  calorie figures and, for losing weight, the weight card on Progress. That card reports the trend and,
  when it stalls, says to ask the doctor; it never offers more exercise.

After the questions, a page shows the patient's ID and says the plan comes from their doctor.

## The account

Firebase Authentication is the login, for everybody. There is no way past the login page, and the
phone keeps no password and no way to check one.

- **Patient or Doctor is chosen at the top of the page.** It is written to `users/{uid}` when the
  account is made and decides which half of the app opens. It grants nothing: anybody can call
  themselves a doctor, so only a patient lets one see anything, with an invite code or by accepting
  their request.
- **Signing up makes the account and its entry; logging in finds them.** Signing up with an email
  that already has an account logs in to it if the password is right, and says so if it is not.
  Logging in never makes an account, so a mistyped email is a refusal and not an empty new account.
  Google uses one button for both.
- **An account is one or the other.** Logging in on the wrong side says which one to choose. Somebody
  who is both a patient and a doctor needs two emails. A family member's account may later become either.
- **A patient's records are brought down before the app opens**, so nobody on a new phone is asked to
  set up a plan they already have. If the connection drops first, they stay on the login page rather
  than landing in an empty app.
- **A phone belongs to one patient at a time.** Logging in as somebody else on a phone that holds
  records says whose they are and asks before removing them. Accounts from before Firebase was the
  login sign up once with the same email, and keep everything on the phone.
- **After the first login the app opens without a connection.** Firebase keeps the session.
- **A forgotten password is reset by an emailed link**, which Firebase sends. The message is the same
  whether or not the account exists.
- **Signing out deletes nothing**, and the screen says so. Logging in again needs the internet.

Code: `account/AccountRepository.kt`, `sync/FirebaseServer.kt`, `ui/account/`.

Database at **version 9** (v8 added tablet stock on medicines and the 0–10 pain score on
sessions; v9 the hold time a doctor chose). The account step sits in onboarding after the language step.

## Saving online

Everybody logs in, and a patient's records are kept in Firestore under their account. That is a copy of somebody's
medical history, with their name on it, off their phone. Settings → Backup turns it off.

Every exercise, angle, rep, step and calorie is still worked out on the phone. Every screen reads and writes the
phone's own database (Room), so once somebody has logged in, the app opens and records exercises with no connection.

| | |
|---|---|
| Sent | the patient (name, doctor's name, appointments, age, height, weight, goal, affected part, side, pain, stage, mobility), plus plan, medicines, finished sessions, dose logs, walks, weigh-ins, daily step totals and awards |
| Not sent | anything from the camera, and anything that belongs to this phone: language, sound, voice, which camera, reminder times. The password goes to Firebase Authentication and nowhere else |
| When | on logging in; a few seconds after a change, at most once a minute, or when the phone is next online; a daily alarm as a safety net; and on a button press |
| Where | Firebase Authentication + Cloud Firestore (`asia-south1`, Mumbai) |
| Off switch | Settings → Backup: "Save changes automatically", and "Back up my records", which stops all of it |

**One document per day.** `users/{uid}/records` holds `profile`, `plan` and `day_2026-12-22`, laid
out by `sync/CloudRecords.kt`. `backup/current` lists their fingerprints, so finishing one session
rewrites one small document. Firestore counts reads and writes, which is why it is not one document
per row. Records saved by older versions (one compressed snapshot in chunks) are still read, and are
replaced by the new layout at the next save.

**How it decides** (`sync/SyncRepository.kt`). It compares a fingerprint of the phone's records with
the one from the last save, so an edited plan or a removed medicine counts as a change. An empty
phone never replaces saved records. Step totals move all day and are never treated as a
disagreement. Every call checks that the person signed in is the person the phone's records belong
to, so one patient's history cannot be saved into another's account.

**The profile is saved too.** Without it, a restored phone would have the plan but no height, so steps would not
become a distance, and age, weight and condition would be empty. `BackupProfile` names every field that leaves the
phone, so adding one is always a deliberate change. Language, volume and other settings of the phone itself stay on it.

**`firestore.rules` is the access control.** There is no server of ours. Only the owner writes their
records; family and doctors they invited, with a verified email, may read them; invites are
patient-only and are redeemed as one atomic batch. Invite codes are 26 characters (130 bits), are found in the whole message when that is pasted, are checked before an account is made, and only
their SHA-256 hash is stored, because rules cannot rate-limit guessing. See [FIREBASE_SETUP.md](../FIREBASE_SETUP.md) for
the remaining risks.

**When both sides have changed, the app asks.** It never picks. Choosing wrongly deletes somebody's
exercise history, and they would not find out until they went looking for a month that is no longer
there. `domain`-level rules are in `sync/Backup.kt` with a test per case.

**A locked copy of your own.** Settings → Backup can also save the same snapshot as a
password-encrypted file ("Keep a locked copy yourself", AES-256-GCM with a PBKDF2-derived key in
`sync/ExportCrypto.kt`) and restore from one. The password is not stored anywhere and cannot be
recovered: lose it and the file is unreadable, which the screen says before saving.

**Deleting.** Settings → Backup can delete the saved
records (keeping the account, and turning automatic saving off so they are not put straight back) or
the account outright, which asks for the password or Google again. Both confirm first, and neither
deletes anything on the phone. Play requires account deletion of any app that lets
people make an account, and a server holding somebody's medical history should offer it
regardless. Deleting the account deletes the Firestore records, links, invites, requests, the doctor's plan and the account's ID first and the Firebase Auth user last.

Doctors and family members have the same button under Log out on their Profile
(`CaregiverRepository.deleteAccount`). It removes their name and ID, their links to patients, the
requests they sent, the login, and the copies of patients' records on that phone. **A plan a doctor
already sent stays with the patient**, with the doctor's name and account number on it: the patient is
still doing those exercises, only the patient can delete it, and the dialog says so before anything
happens. A login that is also a patient's cannot be deleted from here, because that would take the patient's
own records with it; the screen sends them to Settings → Backup.

For everybody, a wrong password or another Google account changes nothing and leaves them logged in. Once
it has started, leaving the page does not stop it. If the connection drops half way, the login is still
there and pressing Delete again finishes the job.

**Firestore stamps the time, not the phone.** A phone with a wrong clock would otherwise claim its
backup is newer than one made afterwards and quietly win every comparison.

**MediaPipe's usage statistics.** MediaPipe bundles a Google usage-statistics library, and with the `INTERNET`
permission it can send data. Removing the library was tried and reverted, because MediaPipe always builds that logger
and pose detection would probably fail without it. The note in `app/build.gradle.kts` has the details. **Try any
change here on a real phone before release.**

Publishing the app needs a [privacy policy](../PRIVACY.md) and a [Play Store data safety declaration](../DATA_SAFETY.md),
because health data leaves the phone.

The old FastAPI server remains in `server/` for reference, marked legacy; the app no longer talks to it. Firebase setup, data model, rules and limits: [FIREBASE_SETUP.md](../FIREBASE_SETUP.md), `firestore.rules`, `firestore.indexes.json`.

**Family and the doctor can follow along.** Settings → Family invites a family
member and Settings → My doctor a doctor, each with its own one-time code (one waiting invite per role). They install the app on their own phone. A
doctor chooses **Doctor** at the top of the login page; a relative taps **I'm a family member** below
it. They sign in with their *own* Firebase account (password or Google), verify their email, and
redeem the code. What they may see comes from the invite, never from what they chose on the login page. The dashboard shows the patient's
exercises and medicines today and over the last seven days, streak, last session, pain trend and
next visit, computed on their phone from the patient's backup snapshot with the same `Progress`
rules the patient's own screens use, and labelled "as of their last backup" with a warning when
that backup is more than two days old. It is never live; the page asks the cloud again when it comes back
on screen, unless it did so in the last minute. A doctor starts from a list of
patients; a tap opens that patient's own page, with their name in the bar, and no figures are shown until
then. Overview, Progress and Plan are three views of that page, and **Report** above them opens the report ([the report](features.md))
about that patient, so the doctor can choose the dates and make the PDF without waiting to be sent it. A family member has two pages in a bar
along the bottom: Family, where today's exercises and medicines are listed by name with whether each was done, and Profile,
laid out as Settings is: the people they follow with a row that opens the page for linking another one, then the account, with logging out (which asks first) and deleting it. A doctor has the same bar, with Patients and
Profile: their email and ID, logging out and deleting the account. The doctor's page about a patient adds the current
plan and medicines, session counts, and a range-of-motion trend per exercise (latest best angle
against the earlier average). A doctor also writes the plan ([how](#how-a-plan-reaches-the-patient)); family
only look. The snapshot is parsed in memory and cached in a directory of its own for
offline viewing; it is **never imported into the local database**, and the family/doctor session
(own email and Keystore-encrypted session marker, separate Firebase app instance) is kept apart from the backup connection so it
can never become the account this phone backs up to. The patient can cancel a pending invite or
remove a linked person at any time, including while backup is turned off; signing out of the app
or clearing all data also forgets the family session and its saved copies. Inviting requires the
backup connection and the "Back up my records" switch, because family and doctor read the backup.
Code: `sync/CaregiverApi.kt`, `sync/CaregiverRepository.kt`, `sync/PlanJson.kt`,
`domain/CaregiverSummary.kt`, `domain/DoctorPlan.kt`, `ui/caregiver/`.

**A doctor can also ask, using the patient's email address or ID.** Every patient and doctor account has an ID of its
own, `PT-7K4M-2QXX` or `DR-…`, made at the first login and never changed. The patient finds theirs on
the profile and at the top of Settings, and reads it out. The doctor types it, or the email address
the patient logs in with, under **Add a patient**; **Search** shows the ID (and the email, if that is
what they typed), and **Send request** asks. The patient sees a banner on Home, with the doctor's name, email and
own ID, and accepts or declines. Accepting makes the same link an invite code does. Declining shows
the doctor nothing, and they may ask again a day later.

**Finding by email** works through `patientEmails/{email}`, which holds the patient's ID and account
number. The patient's own app lists the address, once, when Home opens and the address is verified, so
a patient from before this version can be found only after updating and opening Home. Whoever knows the
address can learn that it belongs to a patient here; the list itself cannot be read. The rules must be
deployed before the search works.

The ID is a name, not a key, which is why it can be short. The doctor learns nothing by typing it,
not even whose it is, until the patient says yes; the app only tells them whether some patient has
that ID. It leaves out 0, O, 1, I and L, and its last character is worked out from the others, so a
slip while typing is caught on the phone instead of reaching a stranger. Anybody can still sign up as
a doctor, so the patient's screen says to compare the ID with the one their doctor told them.
Accepting needs the backup to be on; declining never does. Family members have no ID and still use a
code. There are no push messages: Home looks for requests each time it opens.
Code: `sync/ShareId.kt`, `ui/caregiver/AddPatient.kt`, `ui/caregiver/ShareIdCard.kt`; the rules have
their own tests in `firestore-tests/`.
