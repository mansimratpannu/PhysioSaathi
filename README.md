# Physio Saathi

**Physio Saathi** ("physio companion") is an Android app that helps patients recovering from a fracture,
injury or surgery follow the home-exercise and medicine plan their doctor wrote on paper.
Built by polytechnic diploma students for the **Punjab Polytechnics Innovation Challenge 2026–27**..

> Physio Saathi helps you follow your doctor's plan. It does not replace your doctor or physiotherapist.

| | What it does |
|---|---|
| **Guide** | Shows each of the 12 built-in exercises step by step, with a moving stick figure (animated thumbnails in the plan too), in English, Punjabi (Gurmukhi) or Hindi. Custom exercises can be added by name and counted by tapping. |
| **Check** | Uses the phone camera to track the body, count reps and warn about wrong form ("Knee too far forward"); or counts by tapping when the camera cannot be used (no form or range-of-motion claim then). |
| **Speak** | Counts the reps and says the corrections out loud, using the voice already on the phone. |
| **Suggest** | Asks a few questions (what is being treated, height, weight, age, pain, what the patient can do today) and sorts the exercises for that patient, with the reason for every line. |
| **Remind** | Alarms for exercises and medicines (with snooze), a medicine tracker with tablet-stock warnings, and a missed-dose prompt that never advises taking a dose late. |
| **Back up & share** | Optional daily auto-backup to Firebase (Auth + Firestore), an encrypted export file, and linked family/doctor accounts: family see a read-only dashboard, the doctor can propose plan changes the patient accepts or declines. Needs the Firebase project in `FIREBASE_SETUP.md`; `server/` is legacy. |
| **Motivate** | A daily streak, plus charts of how far the joint moves and how much of the plan was done each week. |
| **Report** | A one-page PDF summary, with a range-of-motion line per exercise, to share with the doctor on WhatsApp. |

---

## Contents

1. [Rules we follow: privacy and safety](#1-rules-we-follow-privacy-and-safety)
2. [Build and run on Windows](#2-build-and-run-on-windows)
3. [Project structure](#3-project-structure)
4. [How the exercise engine works](#4-how-the-exercise-engine-works)
5. [The thirty exercises and their placeholder thresholds](#5-the-thirty-exercises-and-their-placeholder-thresholds)
6. [Plan, streak, voice, charts, reminders and report](#6-plan-streak-voice-charts-reminders-and-report)
7. [The exercise advisor: which exercises suit whom](#7-the-exercise-advisor-which-exercises-suit-whom)
8. [Walking and running](#8-walking-and-running)
9. [Tests](#9-tests)
10. [Translations](#10-translations)
11. [Manual test checklist (emulator or phone)](#11-manual-test-checklist-emulator-or-phone)
12. [Known limitations](#12-known-limitations)
13. [Open-source libraries and licences](#13-open-source-libraries-and-licences)

---

## 1. Rules we follow: privacy and safety

- **Online only for backup and linked family/doctor accounts.** No analytics of our own, and
  nothing is sent unless the patient connects a backup themselves, after which it also runs
  daily unless switched off, and family/doctor the patient invites can read that backup
  (see *Backing up, and what that costs*). Every exercise, angle and figure is worked out on
  the phone. The app holds the `INTERNET` permission for those features; it used to hold none
  at all, and the consequences of the change are written out rather than glossed over.
- **No images are stored.** Camera frames are processed in memory and thrown away. Only numbers are
  saved: reps, form warnings, times, pain stops and medicines taken.
- **No cloud backup.** `allowBackup="false"` and `data_extraction_rules.xml` keep the data on the phone.
- **Location only while recording, and no route is kept.** The app asks for `ACCESS_FINE_LOCATION` so
  it can measure distance, listens only between Start and Stop with a notification showing, and keeps
  the total in metres and nothing else -- no coordinates, no route, no map, no background permission.
  It is optional: refuse it and walks fall back to the step counter as before (see section 8).
- **The app never prescribes.** Exercises are chosen from the built-in list (or added by name as
  custom exercises, counted by tapping only), with the sets, reps and times per day that the
  patient copies from the doctor's sheet. The app never changes them by itself: a linked doctor
  may *propose* a change, and only the patient accepting it applies it.
- **Disclaimer.** The "does not replace your doctor" text is at the top of this README and at the
  bottom of the PDF report. It is **not** currently shown as an onboarding step or a Settings page.
- **A large "STOP – PAIN" button is visible while repetitions are being counted** (the active
  phase of a session; not on the countdown or rest pages). It ends the session at once and
  records a pain stop, which appears in History and in the report.
- **All angle thresholds are placeholders** and must be reviewed by a physiotherapist before real use.

## 2. Build and run on Windows

**You need:** the latest **Android Studio** (the project uses Android Gradle Plugin 9.5, Gradle 9.8.2,
Kotlin 2.4 and compileSdk 37). Android Studio includes the Java runtime (JBR 21) that the build needs.

1. Open the `PhysioSaathi` folder in Android Studio (**File → Open**) and wait for **Gradle sync**.
   If it asks to install **Android SDK Platform 37**, click **Install**.
2. Create an emulator (**Tools → Device Manager → +**). Under *Advanced / Additional settings*, set
   **Front camera = Webcam0**. The app uses the front camera by default, and you can switch to the back camera.
3. Press **Run ▶**.

Terminal commands. Use Android Studio's **Terminal** tab, which already knows where Java is:

```powershell
.\gradlew.bat assembleDebug        # build: app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat testDebugUnitTest    # unit tests (report: app\build\reports\tests\testDebugUnitTest\index.html)
.\gradlew.bat lintDebug            # Android lint (report: app\build\reports\lint-results-debug.html)
.\gradlew.bat installDebug         # install on the running emulator / phone
```

**Just want to try the latest build on a phone, without Android Studio?** CI publishes a debug APK
after every push to `main` that passes its tests, always at the same link:
<https://github.com/mansimratpannu/PhysioSaathi/releases/download/latest-debug/PhysioSaathi-debug.apk>.
Open that link on the phone, open the downloaded file, allow installs from that app when Android asks,
and tap **Install**. Each new build installs over the last one and keeps the app's data. It will not
install over a build from Android Studio or Play (they are signed with a different key): uninstall that
first, or see `.github/ci/README.md` to make Android Studio sign with the same key.

**Slow or blocked internet during the first sync?** Gradle downloads itself once from
`services.gradle.org`. If that times out, download `gradle-9.8.2-bin.zip` in a browser, put it in
`C:\Gradle\`, and in `gradle\wrapper\gradle-wrapper.properties` change the `distributionUrl` line to
`distributionUrl=file\:///C:/Gradle/gradle-9.8.2-bin.zip`. The first sync also downloads the libraries
(a few hundred MB). After that, the project builds offline.

**APK size:** the debug APK is about 90 MB because it contains MediaPipe's native code for four CPU
types (so it runs on phones *and* on the x86_64 emulator). An App Bundle from Google Play would give each phone
only its own CPU type (about 25 MB).

## 3. Project structure

Single-activity app with Jetpack Compose (Material 3), Navigation Compose and simple MVVM:
**Screen (Compose) → ViewModel (StateFlow) → Repository → Room / DataStore**.
Dependency injection is done by hand in `AppContainer.kt`; there's no Hilt.

```
app/src/main/
├─ AndroidManifest.xml          permissions (CAMERA, POST_NOTIFICATIONS, SCHEDULE_EXACT_ALARM,
│                               RECEIVE_BOOT_COMPLETED, ACTIVITY_RECOGNITION), receivers,
│                               FileProvider; INTERNET (backup only); step sensors optional
├─ assets/pose_landmarker_lite.task   MediaPipe pose model (~5.8 MB, stored uncompressed)
├─ res/drawable/ic_launcher_*   the app icon: a red figure in motion on black, as an adaptive
│                               icon (foreground + a monochrome copy for Android 13 themed icons)
├─ res/values/strings.xml       English (default)   ─┐ every visible text
├─ res/values-pa/strings.xml    Punjabi (Gurmukhi)    ├ lives here
├─ res/values-hi/strings.xml    Hindi               ─┘
└─ java/com/physiosaathi/
   ├─ PhysioApp.kt, AppContainer.kt, MainActivity.kt   app start, manual DI, the one Activity
   ├─ engine/        THE EXERCISE ENGINE: pure Kotlin, no Android, fully unit-tested
   │   ├─ Pose.kt                 Landmark, PoseFrame, MediaPipe landmark numbers, skeleton lines
   │   ├─ AngleMath.kt            joint angles in 2D pixel coordinates
   │   ├─ Smoother.kt             moving average against jitter
   │   ├─ RepCounter.kt           the rep state machine
   │   ├─ Joints.kt               what can be measured (knee, trunk lean, ankle, neck, …)
   │   ├─ ExerciseDefinitions.kt  the 30 exercises AS DATA: thresholds, and the facts the
   │   │                          advisor reads (body part, posture, load, balance, effort)
   │   ├─ ExerciseEngine.kt       frames in → reps, form warnings, "step back" out
   │   └─ DemoPoses.kt            the demo stick figure, built from those same thresholds
   ├─ pose/          CameraX + MediaPipe: PoseCamera (camera setup), PoseAnalyzer (frames),
   │                 PoseDetector (MediaPipe Pose Landmarker, live-stream mode)
   ├─ steps/         StepSensor: the phone's pedometer (no network)
   ├─ location/      RideTracker and its service: distance while recording, no route kept
   ├─ domain/        pure rules (unit-tested): Progress (day status, streak), Reminders, Report
   │                 Trends.kt: range of motion over time, weekly adherence
   │                 Profile.kt: what the patient told us about themselves, and their BMI
   │                 Recommender.kt: WHICH EXERCISE SUITS WHOM — every rule, in one file
   │                 Walking.kt: steps → distance, calories, pace; and the step-counter tally
   ├─ data/          Room database (db/), DataStore settings (settings/), repositories
   ├─ reminders/     AlarmManager scheduler, notification channels, broadcast receivers
   ├─ report/        PdfReportWriter (A4 PDF), ReportFiles (preview, share via FileProvider)
   ├─ ui/            one folder per screen (Screen + ViewModel) + shared components + theme
   │                 session/SessionVoice.kt   spoken coaching (the phone's own text-to-speech)
   │                 session/ExerciseDemo.kt   draws the demo figure
   │                 history/ProgressCharts.kt the range-of-motion line and the weekly bars
   │                 advisor/  the questions, and the sorted exercises with their reasons
   │                 walk/     the walk stopwatch, its live figures and today's walks
   └─ util/          language picker helper, dates, safe intents
```

The build also writes the database layout to `app/schemas/` as JSON. Those files are committed: a future
migration is written against the previous version's layout, and Room checks the migrated database
against the new one.

Screens: **Onboarding** (language → account → goal → details → about you → starting plan → permissions, with a "look around first" skip), **Home**, **My plan**,
**Exercise picker → Session** (instructions → camera → summary), **Medicines**, **Streak and history**,
**Report**, **Settings**, **Exercise advisor**, **Walk or run**, and the **family/doctor**
dashboard for a linked relative or doctor. Settings rows are: Account, Language, Permissions,
Reminders, Theme (animations and text size), Backup, Family & doctor, I'm a family member,
I'm a doctor, Sounds, Camera, and Clear all data.
The history screen also holds the **Progress** charts, and the instructions page of a session holds the
moving demo figure and a **Listen to the steps** button. The advisor opens from the bottom of **My plan**,
and **Walk or run** from a tile on Home.

### Colours

The app takes its colours from the icon: a red figure on black. It is **always dark**. It does
not follow the phone's light/dark setting and it does not use Android's "dynamic colour", so
every patient sees the same screens and a photograph of a problem means the same thing on
anyone's phone. All of it lives in `ui/theme/Theme.kt`.

One rule governs that file:

> **A large block of solid red means STOP.**

The patient must be able to find the pain button without reading the words on it, so no
ordinary button is allowed to be red. The brand red `#E53935` is used for headings and accents;
filled buttons are a warm off-white on near-black, which is also the strongest contrast
available to an older patient with poor sight.

`StatusColors` in the same file holds the colours that carry a meaning rather than a style, and
they come in two kinds that must not be swapped:

| Kind | Examples | Why it is that shade |
|---|---|---|
| **Fills** -- a solid block with white text on it | `goodFill`, `stopFill`, `infoFill` | Dark, or the white text on top cannot be read |
| **Text, icons and chart marks** on the dark background | `good`, `warning`, `caution`, `info` | Light, or the words cannot be read against near-black |

The same colour cannot do both jobs: dark green on black is unreadable as words, and white on
light green is unreadable as a label. The calendar day circles and the session status strip use
the fills; everything else uses the light set.

## 4. How the exercise engine works

The engine lives in `engine/` and has **no Android code**, so it can be tested on a normal computer.

**1. Body points.** MediaPipe Pose Landmarker (lite model, live-stream mode, CPU) finds 33 body points
in each camera frame. Each point has `x`, `y` (0…1 across the picture) and a `visibility` (0…1).
To stay fast on budget phones, CameraX gives us small 640×480 frames, drops old frames while the model is
busy (`STRATEGY_KEEP_ONLY_LATEST`), and we send at most 15 frames per second to the model.

**2. Angles in pixels.** An angle such as the knee angle is measured at the middle of three points
(hip–knee–ankle) with the dot-product formula:

```
angle = acos( (BA · BC) / (|BA| × |BC|) )      → 180° = straight leg, 90° = right angle
```

The points are first converted to **pixels**, because the picture is not square (480×640) and normalised
coordinates would bend the angles. Other measurements: trunk lean (hips→shoulders against straight up),
arm raise (hip–shoulder–elbow), leg raise (leg against the trunk), "knee past toes" (as a % of
shin length), the ankle (knee–ankle–toe: about 100° is a flat foot, less means the toes are pulled up,
more means the heel is lifted) and the neck (how far the head leans off the line of the trunk).

The ankle, the leg raise and the neck are measured **against the body itself**, never against the picture,
so a tilted phone or a patient slumped in a chair cannot change the number – and tipping the whole body
over cannot fake a neck bend (this is tested).

**3. Visibility check.** If any point needed for the main angle has visibility below 0.5, the frame is
ignored and the screen shows **"Step back so your whole body is visible"**. Form checks whose points
cannot be seen are skipped for that frame.

**4. Smoothing.** Each value is averaged over the last 5 frames (about ⅓ second) to remove jitter.

**5. Rep counting: a state machine with hysteresis.**

```
            angle passes targetAngle           angle passes restAngle again
   REST ───────────────────────────▶ TARGET ─────────────────────────────▶ REST   (+1 rep)
```

- `direction = DECREASE` for bending (squat: knee angle goes *down*), `INCREASE` for raising (arm angle goes *up*).
- **Hysteresis:** there are two different thresholds (rest and target). While the angle wobbles in
  the gap between them nothing changes, so jitter around one threshold can never add an extra rep.
- A crossing must hold for **2 frames in a row**, which filters single-frame spikes.
- A half rep (never reaching the target) is not counted.

**6. Form checks.** Each exercise lists rules such as "trunk lean must be ≤ 45°". They're only checked
while the patient is moving (not while standing at rest), and a rule must fail for **3 frames in a row**
before the red banner appears. A rep during which any rule failed is counted as a **"rep with form
warning"**. The engine also remembers which warning happened most often (for the summary and the report).

**7. Side.** One-sided exercises use the side chosen in the plan (left/right). For "either side", the
engine uses the side the camera sees best and sticks to it, so the angle does not jump between legs.

**Adding a new exercise** needs no new engine code: add an `ExerciseDefinition` to
`ExerciseDefinitions.kt`, add its name, steps and any warnings to the three `strings.xml` files, and add a
test in `ExerciseEngineTest.kt`.

Awards are personal, never a leaderboard: 28 awards in Bronze/Silver/Gold
tiers (streaks to 90 days, sessions/reps milestones, perfect weeks, medicine
streaks, step-goal days, movement personal bests, pain easing, comeback after
a break, variety, early bird, active days) plus levels. Pain-stopped sessions
are never penalised, earned awards are never taken away, and they travel in
the backup. In Progress, tapping a calendar day selects it and the
"Details for this day" button opens that day in full (exercises and pain,
medicines, walks/steps, weight, awards earned that day).

## 5. The thirty exercises and their placeholder thresholds

> **⚠ Thresholds must be reviewed by a physiotherapist before real use.**
> They live at the top of `engine/ExerciseDefinitions.kt`.

| # | Exercise | Phone position | Main angle | One rep = | Form checks (warning shown) |
|---|---|---|---|---|---|
| 1 | Mini squat | side, hip height | knee (hip–knee–ankle) | bend **below 140°**, back **above 160°** | trunk lean > 45° ("Keep your back straighter"); knee past toes > 15% of shin ("Knee too far forward") |
| 2 | Seated knee extension | side, hip height | knee | straighten **above 155°**, back **below 100°** | trunk lean > 30° ("Don't lean back") |
| 3 | Arm raise to the side (shoulder abduction) | front, waist height | hip–shoulder–elbow | raise **above 80°**, back **below 30°** | elbow < 150° ("Keep your elbow straight"); trunk lean > 15° ("Don't lean sideways") |
| 4 | Leg raise to the side (hip abduction) | front, waist height | leg vs trunk | raise **above 25°**, back **below 10°** | trunk lean > 15° ("Don't lean sideways") |
| 5 | Heel slide (knee bend) | side, hip height | knee | bend **below 115°**, back **above 165°** | trunk lean > 30° ("Don't lean back") |
| 6 | Sit to stand | side, hip height | knee | straighten **above 160°**, back **below 110°** | trunk lean > 50° ("Keep your back straighter") |
| 7 | Ankle pumps | side, hip height | ankle (knee–ankle–toe) | toes up **below 85°**, back **above 100°** | trunk lean > 40° ("Sit up straight") |
| 8 | Heel raise (calf) | side, hip height | ankle | heel up **above 130°**, back **below 105°** | knee < 150° ("Keep your knees straight"); trunk lean > 20° ("Keep your back straighter") |
| 9 | Arm raise to the front (shoulder flexion) | side, waist height | hip–shoulder–elbow | raise **above 80°**, back **below 30°** | elbow < 150° ("Keep your elbow straight"); trunk lean > 15° ("Don't lean back") |
| 10 | Neck side bend | front, waist height | head vs trunk | tilt **above 25°**, back **below 8°** | trunk lean > 15° ("Move only your head") |
| 11 | Straight leg raise (lying on the back) | side | leg vs trunk | raise **above 30°**, back **below 12°** | knee < 150° ("Keep your knee straight") |
| 12 | Knee bend lying face down (prone) | side | knee | bend **below 105°**, back **above 160°** | — |
| 13 | Step-ups (advanced) | side | knee | straighten **above 160°**, back **below 115°** | — |
| 14 | Wall push-ups | side | elbow | bend **below 100°**, back **above 165°** | — |
| 15 | Marching, high knees (advanced) | front | leg vs trunk | lift **above 50°**, back **below 12°** | — |
| 16 | Glute bridge | tap-counted | — | hips lift and lower | — |
| 17 | Tandem balance (advanced) | tap-counted hold | — | heel-to-toe hold, slow count of ten | — |
| 18 | Heel-to-toe walk (advanced) | tap-counted | — | each heel-to-toe step | — |
| 19 | Resistance band row | tap-counted | — | elbows pull back | — |
| 20 | Clamshell with band | tap-counted | — | top knee opens, feet together | — |
| 21 | Side-lying leg raise | front | leg vs trunk | lift **above 35°**, back **below 8°** | — |
| 22 | Wall arm slides | front | hip–shoulder–elbow | slide **above 125°**, back **below 60°** | — |
| 23 | Standing knee lifts | front | leg vs trunk | lift **above 40°**, back **below 12°** | — |
| 24 | Single-leg balance (advanced) | tap-counted hold | — | hold, slow count of ten | — |
| 25 | Side stepping (advanced) | tap-counted | — | each side step | — |
| 26 | Mini lunge (advanced) | side | knee | bend **below 125°**, back **above 160°** | — |
| 27 | Chair dips (advanced) | side | elbow | bend **below 105°**, back **above 165°** | — |
| 28 | Standing hip hinge | side | trunk lean | lean **above 40°**, back **below 8°** | — |
| 29 | Plank hold (advanced) | tap-counted hold | — | hold, slow count of ten | — |
| 30 | Step jack (advanced) | front | hip–shoulder–elbow | arms **above 110°**, back **below 25°** | — |

Sit to stand is there because it is the movement patients lose after a hip or knee injury, and the one a
physiotherapist times to judge whether someone can manage at home. The calf raise watches the knees,
because bending them lifts the heels without using the calf at all.

Exercises 13–30 are moderate/high activity only. **Advanced** (high-activity) exercises are
labelled "only if your physiotherapist agrees" and the advisor only suggests them when the
patient's record shows readiness: settled recovery stage, no pain at rest, settled recent
pain, and (for somebody recovering) a track record of doing the current plan. Balance holds,
band work and walking exercises are tap-counted honestly — the camera cannot count them and
claims no form check. Every exercise has a verified YouTube demonstration link on its Video
tab (replacing the old Timer tab in the exercise screen; the rest countdown still runs
between sets in a session). Tapping it opens YouTube (Google); nothing is fetched before.

The advisor scores all thirty from profile (age/height/weight/BMI, goal, area/side, stage,
mobility) plus the recent record (pain scores/trend, adherence, pain-stopped sessions, ROM,
steps, weight trend). An optional **Ask AI** button (consent dialog first; only
age/height/weight/goal/area/pain/progress numbers sent, no name/email/phone) lets Gemini
via Firebase AI Logic re-rank what the on-device safety gate already allows — it cannot
unblock an exercise, exceed the gate's dose, or invent one; any failure falls back to the
on-device suggestions with an honest source label. See FIREBASE_SETUP.md to enable AI Logic.

Most exercises are standing or sitting because one phone camera sees them well; the lying-down exercises are included for patients who cannot stand yet, and their thresholds are placeholders like the rest. Custom exercises added by name have no camera counting and no demo figure — tap-to-count only, because the app must not invent thresholds for a movement it does not know.
The leg raise is measured against the **trunk**, not the floor. Because of that, leaning the body cannot "fake" a rep (this is tested).

## 6. Plan, streak, voice, charts, reminders and report

**Plan.** Exercises (from the built-in list, or custom exercises added by name) with sets, reps per set and times per day — animated stick-figure thumbnails beside each; medicines with
name, dose, times of day and an optional tablet count that warns when stock runs low (about a week left). Edits **keep history**: each item has a start and end day. Editing ends the
old version and starts a new one today, so past days and reports keep the plan they really had.

**Medicine names.** Typing in the medicine name field suggests common names used after injuries and
operations (generic names, plus well-known Indian brands as "Brand (generic)", in
`domain/MedicineNames.kt`). Names only: no doses or strengths, and any other name can still be typed.
The dose is always copied from the doctor's sheet.

**Sessions.** A session asks for sets × reps. It is **done** when all reps were completed without a
pain stop. Practice sessions (exercises not in the plan) are saved but do not count for the plan.

**Home** leads with the next exercise due (tap to start it) and a doctor-report entry.

**Streak.** A day is **complete** when every planned exercise session **and** every scheduled medicine
dose was done. The streak counts complete days in a row up to today. If today is not finished yet, it
counts up to yesterday, so the streak does not "break" in the morning.

**A session.** Start with camera, or count by tapping when the camera cannot be used (permission refused, poor light, no room to stand back; tap-counted sessions claim no form check and no range of motion) → a five-second countdown while the patient walks back and gets into position, during which nothing is counted → repetitions counted, with a beep on each one and a different note at the end of a set → a 45-second rest between sets → the summary, which asks for a pain score from 0 to 10.

Throughout, the app records the **furthest the joint moved**: the smallest angle for a bending exercise, the largest for a raising one. That is the patient's range of motion, and it is the number that says whether the treatment is *working*, where the repetition count only says whether the exercises were *done*. It goes on the report beside the counts.

**The voice.** The app counts the repetitions out loud and speaks each correction
("Keep your back straighter"), using the text-to-speech voice **already installed on the phone**, so it
ships no recordings and needs no internet of its own. This matters because of where the phone has to be: for a
knee exercise the patient stands **sideways** to it, two or three metres away, and cannot read the screen
at all – which is exactly when the app has something to say. A beep can only mean "something happened".
Many of our patients are also elderly or read little, so for them speech is not a convenience but the only
channel that works; the instructions page has a **Listen to the steps** button for the same reason.

The spoken language follows the app, falling back to the same language without a country and then to
English. Whichever one the phone can actually pronounce decides the language of the **words** too, because
an English voice reading Punjabi text is unintelligible. A corrections is repeated at most once every five
seconds (the engine reports it on every frame), counting is held back briefly so a correction is never cut
off mid-word, and if the phone has no voice at all the app says so once and falls back to the beeps.

**The demo figure.** The instructions page shows a stick figure performing the exercise on a loop, with a
sketch of where to stand the phone. It is **not drawn by hand**: `engine/DemoPoses.kt` builds the body from
the exercise's own rest and target angles, so the figure can never show a movement the engine would not
count. It deliberately moves a little **past** both thresholds, because a figure that stopped exactly on
the target would be teaching the patient to move just barely too little. Tests measure the drawn figure
with the same `JointMeasure` the camera uses, run it through the engine (one repetition must be counted)
and check it never breaks the exercise's own form rules.

**Charts.** The history screen draws two: **how far the joint moves**, one line per exercise and side with
a dashed line at the angle the plan asks for and a ring on any day pain was reported, and **exercises done
each week**. The app has recorded the range of motion of every session since M8 but only ever showed it
one session at a time, where the number means nothing: fifteen reps a day for three weeks with a knee that
still will not bend past 150° means the exercises were *done* and the treatment is *not working*, and
nothing in the app said so before. Better is always drawn **higher up**, whichever way the joint moves, so
a deeper squat and a higher arm raise both read as improvement. A decline is shown, not hidden.

**Reminders.** The app keeps the next **three** reminders set as alarms. When one goes off, the app
checks the database. Exercise reminders are skipped if today's sessions are done, and medicine reminders
list only doses not yet taken, with a **"Mark as taken"** button. Then it sets the following three again.
Three and not one because Android forgets the alarms of an app that is force-stopped, and some phone
makers let a battery saver drop them: with only the next alarm set, a single lost alarm would stop
reminders for good until the app was opened again. A reminder that arrives twice does no harm, because
the app looks up what is still to do before it shows anything.
Exact alarms are used when Android allows them (Android 12+: Settings → "Alarms & reminders"). Otherwise
there's an inexact fallback that may be a few minutes late, and Settings shows a button to allow exact
alarms. Alarms are set again after a **reboot**, an app update, and a time or time-zone change.
A reminder can be **snoozed** for 15 minutes; Settings → Reminders has a test reminder (fires in
about a minute) and a battery-optimisation warning, because some phone makers quietly drop alarms.
A dose still unmarked an hour after its time prompts on Home and Medicines; the prompt asks whether
it was taken and never advises taking a missed dose late. The Reminders settings screen itself
covers exercise reminders; medicine times live with each medicine in the plan.

**Report.** One A4 page, black and white: patient, doctor, period; per exercise sessions done/planned,
total reps, reps with form warnings, the most common warning and the **best angle reached**; doses
taken/scheduled per medicine; current streak, days missed and **how much pain was reported**; every
pain stop (date, time, exercise); and, in whatever room is genuinely left at the foot of the page, a
**range-of-motion line** per exercise with the target angle dashed across it; footer *"Generated by Physio
Saathi on the patient's phone. No video is recorded."*. The default period is **since the last doctor
visit**. The app remembers the old date when the patient moves the next-visit date on. Otherwise it uses
the period since the plan started. Long lists shrink to "…and N more" so it always fits one page. The PDF
is in English. **Share on WhatsApp** opens Android's share sheet
through a `FileProvider`, so only that one file is shared, never storage access.

## 7. The exercise advisor: which exercises suit whom

### The goal: who the app is for

The app was built for physiotherapy patients and assumed everyone using it was recovering from
something. That assumption was wrong, and it showed: a healthy person was asked which of their
knees was injured, and was then offered the gentle range-of-movement exercises given to someone
six weeks after an operation.

The first question onboarding asks is now **what brings you here**, and the answer (`Goal` in
`domain/Profile.kt`) decides three separate things:

| Goal | Extra questions | Camera asked up front | What the advisor puts first |
|---|---|---|---|
| Recover from an injury or operation | Body part, side, pain, stage, standing | Yes | Gentle range of movement |
| Lose weight | None | No | Movement that carries the body, plus a note pointing at Walk or run |
| Get stronger and fitter | None | Yes | Strengthening work |
| Stay healthy and active | None | No | Everyday movement |
| Manage a long-term condition | Standing | No | Everyday movement, plus the walking note |

Three things about this are deliberate:

- **The goal orders the list; it never unblocks anything.** `suitsGoal` is worth 16 points
  against the 50 the treated joint is worth, and the blockers in `Recommender.blockers` do not
  consult it at all. Somebody who says they are here to get stronger and also says they feel
  unsteady is still kept off one-legged work. There is a test that asserts exactly this
  (`a goal never unblocks an exercise`).
- **Questions nobody can answer are not asked.** Only the recovery goal has an injury to ask
  about. The standing question is asked more widely, because it is the gate on every standing
  exercise and a person's balance changes.
- **Only the permissions the goal needs are requested at the start.** A permission prompt for a
  feature somebody has not met yet is usually refused, and a refusal is far harder to undo than
  a question deferred, so the camera is left to the exercise session for anyone who is not
  there to exercise in front of it.

The measurements can be edited afterwards in Profile; the goal and the next-visit date are asked in onboarding and cannot currently be changed afterwards.


Many patients reach us with no written sheet, or with one they cannot read. The advisor
(**My plan → Which exercises suit me?**) asks a few questions and sorts the same thirty built-in
exercises for that person, saying why for every line.

**What it asks.** Age; height in centimetres and weight in kilograms (from which it works out BMI);
which part is being treated (knee, ankle, hip, shoulder, neck — any number of them); which side;
how much it hurts sitting still; how long since the injury or the operation; what the patient can do
safely today (cannot stand yet / stands holding a chair / stands and walks alone); and whether they
feel dizzy or unsteady. Every answer is optional, and the advisor says less when it knows less
rather than guessing. The answers stay on the phone with everything else and never enter the
shared report.

**What each exercise says about itself.** `ExerciseDefinitions.kt` now carries, next to the angles,
the facts the rules need: the body part, the posture the written steps ask for, whether the
patient's own weight goes through the healing joint, whether the body ends up balanced on one leg,
whether the exercise is gentle movement or strength work, and whether it is itself a daily task.
Those facts were read off the step text, not invented: where the steps say "stand", the exercise is
standing here, even though a physiotherapist might also teach a seated version.

**The rules** are all in `domain/Recommender.kt`, which is short on purpose — a physiotherapist can
read the whole of the advisor's thinking in one sitting and tell us which line is wrong. It may
reorder the list and it may say "not yet", and it must always show its reason. It never invents an
exercise, never changes a prescription, and never hides why it said something.

It says **not yet** only for things the patient told us about themselves:

| It waits when | Because |
|---|---|
| the steps need standing and the patient cannot stand yet | nothing to stand on |
| the exercise balances on one leg and the patient is unsteady, or cannot stand | a fall costs more than the exercise gains |
| the joint carries body weight and the pain is bad | load on an angry joint |
| the joint carries body weight and the injury is under two weeks old | too soon for load |

Weight for height never bans anything by itself. Extra weight moves the exercises that do **not**
carry it to the top of the list and adds "hold a support, and stop if the pain rises" to the ones
that do — because weight-bearing work is how a knee gets strong again, and a blanket ban would take
that away. Being underweight is said once, at the top, with a note to keep the repetitions low.

Being 65 or older adds the balance warning even when nobody said "unsteady", shortens the sets, and
moves **sit to stand** up the list: getting out of a chair is the movement that decides whether
someone keeps living on their own.

Each suggestion carries a starting amount (gentle movement little and often, strength work in fewer
bigger helpings, everything cut back by pain and by the first weeks) and an **Add to my plan**
button that copies it into the plan at that amount, on the side being treated, exactly as if it had
been typed in from a doctor's sheet. It can be edited there afterwards.

Two properties are checked by tests over 2,592 made-up patients rather than argued about: an
exercise with a blocker is **never** offered, and the full built-in list **never** leaves a patient
with nothing to do. When some smaller list would leave nothing, the advisor says so and sends them
to a physiotherapist instead of showing an empty page.

### The plan we suggest

Sorting the exercise list is not the same as answering "what do I do tomorrow morning". The
last question of onboarding is answered by `domain/Planner.kt`, which turns the advisor's
opinion into a handful of exercises with a starting amount for each.

**How many.** `Planner.size` starts at four and comes down for whatever the person told us
they are carrying:

| What they said | Plan size |
|---|---|
| Nothing in particular | 4 |
| Here to get stronger | 5 |
| Some pain at rest | 3 |
| Bad pain at rest | 2 |
| Injury less than two weeks old | at most 3 |
| Cannot stand yet | at most 3 |
| 65 or older | at most 3 |

Never fewer than 2 and never more than 5. These are a judgement about what somebody will still
be doing in a fortnight, not a clinical dosage: adding an exercise in the plan editor is easy,
and recovering from a first week that felt impossible is not.

**Which ones.** Taken in the advisor's own order, skipping anything it marked NOT_NOW. A body
part the person is being treated for may fill up to three of the slots; any other part is
capped at two, so a healthy person is not handed four exercises for the same joint.

**How much of each.** `Recommender.dose` already works this out, and the plan does not
second-guess it: gentle movement goes little and often, strength work in fewer bigger
helpings, and pain, a fresh injury, age or being underweight all cut it down.

**It can be refused.** Every number has a stepper, every line has a Remove, and
"I will make my own" is a full-width button beside the accept button rather than a line of
grey text. A suggestion somebody cannot refuse is a prescription, and this app does not write
those. Declining starts the plan empty; the exercises are then added by hand from My plan or
the advisor, exactly as before this feature existed.

The plan is written through the ordinary `PlanRepository.addExercise`, so a plan created here
is indistinguishable afterwards from one built by hand.

## 8. Walking and running

Rehabilitation is not only the exercises. A patient doing their knee work but never leaving the chair is
a different case from one walking two kilometres a day, and the doctor should be able to see which.

**Walk or run** (on Home) is a stopwatch over the phone's pedometer. The patient taps **Start walking**,
walks, and taps **Stop**; the walk is saved with the figures as they stood at that moment.

### What is counted and what is estimated

Only two things are measured. Everything else is worked out from them.

| Figure | Where it comes from |
|---|---|
| **Steps** | Measured by the phone's step-counter chip. |
| **Time** | Measured with the clock that does not jump when the time zone changes. |
| **Walking or running** | From **cadence** (steps a minute): 130 or more is counted as running. |
| **Distance** | Steps × step length. |
| **Step length** | The patient's own measured figure if they typed one in the plan; else about 0.41 of their height walking and 0.50 running; else an adult average. The screen says which of the three was used. |
| **Speed and pace** | Distance ÷ time. Pace is withheld below 100 m, where it is noise. |
| **Calories** | MET value for the speed × weight in kilograms × hours. **No weight, no figure** — the screen asks for the weight instead of printing a guess. |

The height and weight are the ones the exercise advisor already asks for (section 7), so a patient who
has used the advisor gets better distances with no extra typing.

Gait is decided **before** the step length, from cadence, which needs no step length at all. Doing it the
other way round would be circular: the step length depends on whether they are running, and the speed
used to tell depends on the step length.

### Why cadence, and how distance is arrived at

Cadence rather than speed, because a short patient and a tall one run at very different speeds but turn
their legs over at a similar rate.

**This section used to say "no GPS", and the reasoning is kept here because it still shapes what was
built.** The worry was never the measuring -- it was that a location history is a record of everywhere
somebody has been, which is a far heavier thing to hold than the one snapshot a backup sends. What
forced the change was cycling: the pedals turn, the torso does not bob, the step counter sees nothing,
and `steps x stride` produces no distance at all. The choice was between a figure nobody could rely on
and asking for location.

So location is asked for, and the old worry is answered by what is kept rather than by going without:

- Listening happens **only between Start and Stop**, in a foreground service with a visible
  notification. There is no `ACCESS_BACKGROUND_LOCATION`, and nothing starts at boot.
- **No coordinates are stored anywhere.** `RideTally` holds one previous fix in memory to measure the
  next hop against, and keeps a running total. `WalkEntity` has no latitude or longitude column, and
  the sync payload has none either. The route does not exist to be leaked.
- It is optional. Refused, a walk falls back to steps and height exactly as before, and a ride falls
  back to a distance the rider types in.

`domain/Walking.kt` records which of the four it used in `DistanceSource`, so the screen can say
whether a figure was measured, worked out from steps, typed in, or absent -- the app never shows an
estimate as though it were a measurement.

GPS is noisy in a way a pedometer is not, and `location/RideDistance.kt` is where that is handled: a
fix the phone says could be out by more than 25 m is discarded, movement under 6 m is treated as a
still phone wandering, and a hop over 250 m is a bad fix rather than a sprint. Those thresholds are
placeholders like every other threshold in this app.

### The step counter

`steps/StepSensor.kt` reads `TYPE_STEP_COUNTER` if the phone has it, `TYPE_STEP_DETECTOR` if not, and
reports **no sensor** if neither — plenty of cheap phones have neither, and the screen then says so
plainly rather than showing a counter stuck at zero. The sensor is unregistered as soon as the screen
stops listening, so a forgotten walk screen cannot keep it awake.

`TYPE_STEP_COUNTER` counts every step since the phone last started, not since Start was pressed, and it
goes back to zero when the phone restarts. `StepTally` (in `domain/Walking.kt`, free of Android and
unit-tested) turns those readings into "steps during this walk": the first reading only sets the starting
point, and a reading **lower** than the starting point means the phone restarted, so the steps so far are
banked and a fresh stretch begins. The steps taken during the restart itself are lost, which is a better
answer than a negative one.

Android 10 and later put the step counter behind the **`ACTIVITY_RECOGNITION`** permission. The app asks
for it only when the patient opens the walk screen, explains why first, and everything else keeps working
if they say no. Both step sensors are declared `required="false"`, so a phone without a pedometer can
still install the app and use the exercises, the reminders and the report.

### Where the walks turn up

- **The walk screen** — the live figures, today's total against the step goal, and today's walks (each can
  be deleted).
- **Home** — a line with today's steps against the goal, once there is a walk to show.
- **History** — the steps and distance on the day you tap, and a **Steps each week** chart in Progress,
  scaled to the patient's own best week rather than to a target, because the question that chart answers
  is whether they are walking more than they were.
- **The PDF report** — one line with the walks, steps, distance and calories over the period, next to the
  adherence figures. "Walking: none recorded" when there were none, so its absence is on the record too.
- **My plan** — the daily step goal (default 3,000, deliberately low) and the optional measured step length live with the plan they belong to, not in Settings.

### Backing up, and what that costs

Until this version the app had **no `INTERNET` permission at all**, and the README said so as a
promise. That promise has changed, so here is exactly what changed and what did not.

**What did not change.** Every exercise, angle, rep, step, calorie and recommendation is still
worked out on the phone, and the app is completely usable with backup never connected: no cloud
sign-in means nothing is ever sent. **What did change:** once a backup connection
exists, backup runs automatically about once a day (Settings → Backup can turn that off), as well
as whenever somebody presses the button. There is still no sync-on-launch and no sync-on-change.

**What did change.** With an email and password -- or, for an account signed in with
Google, the Google account sheet instead of a password -- Settings → Backup sends one JSON
snapshot of the patient and their history to Firebase (Google), under the patient Firebase account. The phone account stays local/offline; Firebase is only for backup/sharing, and existing local users connect with the same email/password (created in Firebase on first backup) or Google. That is a real copy of
somebody's medical history, with their name on it, leaving their phone.

| | |
|---|---|
| Sent | the patient (name, doctor's name, appointments, age, height, weight, goal, affected part, side, pain, stage, mobility), plus plan, medicines, finished sessions, dose logs, walks, daily step totals and step goal |
| Not sent | the password, its hash, the security answer, anything from the camera, and anything belonging to this handset -- language, sound, voice, which camera, reminder times |
| When | automatically about once a day once backup is connected (switchable off in Settings), and on a button press |
| Where | Firebase Authentication + Cloud Firestore (`asia-south1`, Mumbai, once set up as in `FIREBASE_SETUP.md`); snapshot gzip-compressed and chunked, not capped by the 1 MiB document limit |

**The profile travels, and that was a decision.** It was left out at first, which made the restore
useless in a quiet way: the plan came back but height did not, so steps no longer became a
distance, and age, weight and the condition the advisor works from were empty. `BackupProfile`
names every field that leaves, precisely so that adding one is a deliberate act and not a side
effect of somebody editing `UserSettings`. Settings belonging to the phone stay on the phone: a
new handset has its own volume and its own language, and a backup has no business overwriting
them. A backup written before this reads as "no profile" and leaves the details alone rather than
blanking them.

**There is no server address to type any more.** The app talks to Firebase over its encrypted connection, and `firestore.rules` is the access control: owner-only backup writes, verified linked family/doctor read-only access, patient-only invites/revocation, invite redemption as one atomic batch. Invite codes are 26 characters (130 bits), only their SHA-256 hash is stored, because rules cannot rate-limit guessing; see `FIREBASE_SETUP.md` for residual risks.

**When both sides have changed, the app asks.** It never picks. Choosing wrongly deletes somebody's
exercise history, and they would not find out until they went looking for a month that is no longer
there. `domain`-level rules are in `sync/Backup.kt` with a test per case.

**A locked copy without any cloud account.** Settings → Backup can also save the same snapshot as a
password-encrypted file ("Keep a locked copy yourself", AES-256-GCM with a PBKDF2-derived key in
`sync/ExportCrypto.kt`) and restore from one. The password is not stored anywhere and cannot be
recovered: lose it and the file is unreadable, which the screen says before saving.

**Deleting is part of the feature, not an afterthought.** Settings → Backup can delete the backup
(keeping the account) or the account outright, both needing the password (or Google), both confirming first,
and neither touching anything on the phone. Play requires account deletion of any app that lets
people make an account, and a server holding somebody's medical history should offer it
regardless. Deleting the cloud account deletes Firestore backup, links, invites and proposals first and the Firebase Auth user last.

**Google accounts back up too.** An account signed in with Google has no password to type, so each backup button opens the Google sheet and signs in to Firebase. Firebase keeps the session, so automatic backup needs neither password nor sheet; a Keystore-encrypted marker only records this phone is connected. Turning automatic backup off, or signing out, forgets that marker. On a new phone, connecting backup first
checks whether a backup exists and asks -- "We found your records backed up on … Bring them
back?" -- before anything is downloaded or replaced. A Google account other than the one the phone's account
belongs to is refused on the phone before anything is sent. If Firebase already has an account
made with a password under that email, it will not join the two on the email alone; the app asks:
type that account password to join it and keep its backup, or type the same password and start fresh, which deletes it (confirmed first). On a new phone, the "I already have an account" page has **Restore with Google**. Code: `sync/GoogleBackup.kt`, `sync/FirebaseServer.kt`. Setup: `FIREBASE_SETUP.md`, `GOOGLE_SIGNIN_SETUP.md`.

**Firestore stamps the time, not the phone.** A phone with a wrong clock would otherwise claim its
backup is newer than one made afterwards and quietly win every comparison.

**The honest cost.** MediaPipe bundles a Google usage-statistics library that asks for internet
access. While the permission was stripped it could not send anything, and nobody had to care; it
can now. Removing it at the dependency level was tried and reverted -- see the note in
`app/build.gradle.kts` -- because MediaPipe builds that logger unconditionally and excluding it
would, in all likelihood, kill pose detection. **It must be tried on a real phone before release.**

Publishing this now also needs a **privacy policy** and a **Play Store Data Safety declaration**,
because health data leaves the device. Neither is code.

The old FastAPI server remains in `server/` for reference, marked legacy; the app no longer talks to it. Firebase setup, data model, rules and limits: `FIREBASE_SETUP.md`, `firestore.rules`, `firestore.indexes.json`.

**Family and the doctor can follow along, read-only.** Settings → Family & doctor invites a family
member or a doctor, each with its own one-time code (one waiting invite per role). They install the app on their own phone, tap **I'm a
family member** or **I'm a doctor** (also offered on the sign-in screen and the onboarding account
step), sign in with their *own* Firebase account -- password or Google -- verify email, and redeem the code; the
role comes from the invite, never from the person redeeming it. The dashboard shows the patient's
exercises and medicines today and over the last seven days, streak, last session, pain trend and
next visit, computed on their phone from the patient's backup snapshot with the same `Progress`
rules the patient's own screens use, and labelled "as of their last backup" with a warning when
that backup is more than two days old. It is never live. The doctor's dashboard adds the current
plan and medicines, session counts, and a range-of-motion trend per exercise (latest best angle
against the earlier average). A doctor may also **propose** plan changes -- add, remove or change
exercises, plus a note -- which the patient reads in plain language (Settings → Family & doctor,
with a Home banner when a token is already held) and accepts or declines; only accepting changes
anything, the change is made by the patient's phone through `PlanRepository`, the rules check the doctor link still exists before a decision is recorded, so a removed doctor proposal can never be applied, and medicine changes are note-only,
never auto-applied. The snapshot is parsed in memory and cached in a directory of its own for
offline viewing; it is **never imported into the local database**, and the family/doctor session
(own email and Keystore-encrypted session marker, separate Firebase app instance) is kept apart from the backup connection so it
can never become the account this phone backs up to. The patient can cancel a pending invite or
remove a linked person at any time, including while backup is turned off; signing out of the app
or clearing all data also forgets the family session and its saved copies. Inviting requires the
backup connection and the "Back up my records" switch, because family and doctor read the backup.
Code: `sync/CaregiverApi.kt`, `sync/CaregiverRepository.kt`, `sync/ProposalJson.kt`,
`domain/CaregiverSummary.kt`, `domain/DoctorProposal.kt`, `ui/caregiver/`.

### Why this exercise, and breathing

**Why this exercise.** Every exercise in `engine/ExerciseDefinitions.kt` carries a `whyRes`: one
or two sentences on what it helps with, shown above the steps on the instructions page and on each
card in the advisor. It is general information and says so on the page, because the app does not
prescribe. It answers a different question from the advisor's reasons underneath: this is *what the
exercise is for*, those are *why it was suggested to you*.

Somebody who knows what an exercise is for does it properly and keeps doing it. Somebody following
numbered steps for no stated reason stops the first week they feel better.

**Breathing.** People hold their breath when they strain, almost always without noticing. Bearing
down against a closed throat drives blood pressure up sharply -- which matters for exactly the
patients this app is for: older, often on blood-pressure medicine, exercising with nobody in the
room. A physiotherapist standing there would say "keep breathing". Nobody is standing there.

The guidance is derived from the exercise's `Effort`, not written per exercise:

| Effort | Guidance |
|---|---|
| `STRENGTHENING` | Breathe out as you lift or push, in as you come back |
| `GENTLE_RANGE` | Breathe slowly and evenly throughout |

That is deliberate. "Breathe out on the effort" is the general rule for working a muscle; inventing
a bespoke instruction per exercise would be inventing physiotherapy we are not qualified to invent.

Mid-exercise the reminder is both spoken and shown, and `domain/Breathing.kt` holds the restraint,
with a test for each rule: nothing before rep 2, then gated on **both** reps and seconds (reps alone
nags a fast mover, time alone nags a slow one), at most four per set, and never while a form
correction is being spoken -- a correction is about doing the exercise safely at all, and two voices
over each other leave the patient with neither. Can be turned off in Settings.

### The account

The account is created and checked **on the phone**, and is what stops somebody who picks the phone
up from reading a medical history. Signing in needs no network: the hash it is checked against is on
the device. The same email and password can connect the Firebase backup account, so one password covers both; see *Backing up, and what that costs* and `FIREBASE_SETUP.md`.

- **The password is never stored.** What is stored is a PBKDF2-HMAC-SHA256 hash and the random salt
  that made it (`account/Passwords.kt`). Each account gets its own salt, so identical passwords do
  not produce identical hashes. The comparison is constant-time.
- **120,000 iterations**, a compromise: high enough to make guessing expensive, low enough that an
  old phone in a village clinic does not appear to freeze on sign-in. Hashing runs off the main
  thread. The stored iteration count is used when checking, so an account made by an older version
  still opens.
- **Recovery is a security question, not an email.** The app sends no email and has no way to, so a
  reset link would be a route that silently does nothing -- worse than one that is plainly local. The answer is hashed exactly like the password, because it is one. The **question's stable
  id** is stored, not its text, so somebody who later switches the app to Hindi is still asked in
  the language they are reading.
- **Eight characters, not twelve.** This is one phone, one person, no network: the realistic threat
  is somebody picking the phone up, not a cracking rig. A rule long enough to force a written-down
  password would make things worse.
- **Five wrong tries, then a minute's wait**, counted down on screen. Short, because the
  likeliest person being kept out is the owner, mistyping.
- **The recovery question is on by default** at sign-up; turning it off needs confirming a warning
  that a forgotten password then cannot be reset on the phone. Forgot-password without a question
  offers the other real routes instead of a dead end: sign in with Google, restore from a backup,
  or start fresh (which wipes the phone's data, confirmed first). Google sign-up/sign-in is also
  offered directly.
- **Wrong email and wrong password give different messages**, naming the field that is wrong.
  That is deliberate here: there is one account on the phone, its email is shown on the sign-in
  screen anyway, and the lockout (with an on-screen countdown) limits guessing. Server sign-in
  errors stay vague. Signing up with an email that already has an account switches to the log-in
  tab with an explanation instead of silently continuing.
- **Signing out deletes nothing**, and the screen says so. The plan and the history are the point of
  the app.
- **An app upgraded from before accounts has no account and is not locked out by one.** The account
  screens appear only for somebody who has not finished onboarding.

Database at **version 8** (v8 added tablet stock on medicines and the 0–10 pain score on
sessions). The account step sits in onboarding after the language step.

### Counting all day, and what else can be recorded

**All day, with no notification.** The step counter inside the phone runs whether or not anything is
listening, and reports a total since the phone last started. So the app does not watch: it reads that
total when it is opened, while an activity is being recorded, and on a repeating alarm every half hour,
and keeps the differences (`steps/DailySteps.kt`, maths in `domain/DaySteps.kt`). There is no foreground
service and nothing in the status bar.

Three cases make that safe, and each has a test:

| Reading | What is added | Why |
|---|---|---|
| The first one ever | Nothing | The total may include walking done before the app existed |
| Lower than the last | The new total itself | The phone restarted and its count began again |
| Anything else | The difference | The ordinary case |

Because a repeat reading adds nothing, it is safe to sample as often as we like -- which is why opening
the app is itself a reading, and someone who checks their total through the day gets a better one than
the alarm alone would give.

**Thirteen activities.** `domain/Activities.kt` splits them by what a pedometer can honestly measure:

- **Measured** -- walk, brisk walk, jog, run, hike, stairs. Steps, distance, pace and calories are all real.
  Hiking and stairs carry their own effort figure, because speed understates a slope.
- **Timed only** -- cycling, swimming, gym, yoga, dancing, sport, something else. The app records how long
  you went for and estimates the energy from a published figure for that activity, and shows **no distance
  at all** rather than inventing kilometres a pedometer never saw.

The app never overrules the person: the history row says what they chose, not what the cadence guessed.
The measured `gait` is still worked out separately, because it decides the step length, and somebody's
legs are a better guide to that than their label.

**The day's total already includes recorded activities**, because the phone counted those steps too. The
screen says so, so nobody adds the two together.

### Figures stored, not recomputed

A saved walk keeps the distance, the calories and the step length that were used **at the time**. A patient
who corrects their weight next month must not have last month's walks quietly rewritten underneath them,
and a doctor comparing the report with what the patient remembers seeing should find the same numbers.

The `walks` table is database **version 3**, added by `MIGRATION_2_3`, which creates one new table and
changes nothing else: a patient upgrading keeps every session, dose and plan row they had.

## 9. Tests

There are two kinds of test. **Unit tests** (`app/src/test`) need no Android and run in seconds on any
machine — that is where nearly everything lives, which is why the engine, the rules and the walking maths
are written as plain Kotlin. **Instrumented tests** (`app/src/androidTest`) need a device or emulator,
because they open a real SQLite database; only the migrations are tested that way.

`.\gradlew.bat testDebugUnitTest` runs **701 JUnit tests** (counted by `@Test` in `app/src/test`; the table below lists the main files, not all of them). The legacy backup server has **98** Python tests in `server/test_server.py` and `server/test_backup.py`:

| Test file | What it checks |
|---|---|
| `engine/AngleMathTest` | right angle, straight line, folded joint, order of points, pixels vs normalised coordinates |
| `engine/SmootherTest` | moving average, spike damping, reset |
| `engine/RepCounterTest` | clean reps, half reps, jitter around target and rest, single-frame spikes, INCREASE direction |
| `engine/ExerciseEngineTest` | camera-counted exercises on **recorded fake landmark sequences** (`FakePoses.kt` builds geometrically correct poses): good reps, leaning, knee forward, bent elbow, wrong side, low visibility, body leaving the picture mid-rep, noisy recordings, range of motion in both directions |
| `domain/ProgressTest` | complete/partial/missed days, pain stops, sides, plan dates, two identical plan rows sharing their sessions, streak rules, missed days |
| `domain/RemindersTest` | next alarm time, the next few alarm times, which times are scheduled, smart reminder content |
| `domain/ReportBuilderTest` | planned vs done, reps and warnings, practice sessions, medicine versions, pain stops, reported pain levels, best range of motion, default period |
| `engine/DemoPosesTest` | the demo figure: it starts at rest and passes the target, the engine counts one rep from it, it never breaks the exercise's own form rules, it stays inside the drawing, a squat sinks, a heel raise lifts the body, a seated figure stays on the chair, and the loop timing |
| `domain/TrendsTest` | range of motion per exercise and side, best of the day in each direction, worst pain of the day, improvement and decline, "better is higher" on the chart, weekly adherence against the plan, week boundaries and the chosen first day of the week |
| `domain/RecommenderTest` | BMI and its bands, a missing or impossible figure, the matched body part deciding the order, every hard rule (cannot stand, unsteady, bad pain, the first two weeks), extra weight reordering rather than banning, the older patient, the suggested amounts fitting the plan editor, which side, the notes above the list, and — across 2,592 made-up patients — that a blocked exercise is never offered and that nobody is ever left with nothing to do |
| `domain/WalkingTest` | the walking maths: a measured step length beating a guessed one and an impossible one being ignored, taller patients getting longer steps, running reaching further than walking, gait from cadence, distance from steps, calories needing a weight and saying nothing without one, a heavier patient burning more, the effort ladder never going down, pace withheld over too short a distance, a walk that has not started not dividing by zero, negative input, the step counter starting a walk at zero rather than at this morning's count, a phone restart mid-walk, a repeated reading not counting twice, and the weekly totals lining up with the exercise chart's weeks including a part week |
| `data/ConvertersTest`, `util/VisitCountdownTest` | database text converters, "days until next visit" |

Each recorded repetition pauses for a quarter of a second at the top and bottom, as real patients do.
Without that pause, the smoothing delay would hide the last rep.

### The migration tests (need a phone or emulator)

`.\gradlew.bat connectedDebugAndroidTest` runs **30 instrumented tests** (`@Test` in `app/src/androidTest`), including `data/db/MigrationTest`, **7 tests** covering what happens
when a patient who has been using the app for months installs a new version:

| Test | What it proves |
|---|---|
| `migration1To2_keepsTheSessionsAlready` | a session recorded under version 1 survives, and gains an empty angle and pain level rather than a wrong one |
| `migration2To3_addsWalksAndKeepsEverythingElse` | sessions, medicines and dose logs all survive, and the new `walks` table exists and accepts a row of the shape the app writes |
| `migration2To3_allowsAWalkWithNoCalorieEstimate` | the calorie column really is nullable, as a walk with no weight entered needs |
| `migration1To3_runsEveryStepInOrder` | the whole way up, as someone who has not updated in a long time would travel it |
| `theAppCanOpenAnUpgradedDatabase` | Room itself opens the migrated file and the real DAOs read from it |
| `migration2To3_createsTheDayIndex` | the index History reads walks by is really created, not just the table |
| `migration2To3_leavesTheOtherTablesAlone` | version 3 adds a table and takes none away |

These matter more than their number suggests: a migration that drops a table or misspells a column loses a
patient's entire history, and no unit test can catch it. `MigrationTestHelper` builds the database at the
old version from the committed schema JSON in `app/schemas/`, runs the real migration, and makes Room check
the result against the new schema column by column. That is why `app/build.gradle.kts` adds the schemas
folder to the androidTest assets.

**They have been run on a real phone** — 27 instrumented tests passing, including a real
v3→v5 upgrade against a real old database (see `RELEASE_CHECKLIST.md`). Re-run them on a
phone before a release that changes the database; an emulator needs several gigabytes of
RAM, and a cheap real phone over USB is lighter and is what this app is for anyway.

## 10. Translations

All visible text is in `res/values*/strings.xml`. The language picker (onboarding and Settings) uses
`AppCompatDelegate.setApplicationLocales`. On Android 13+ the choice also appears in the phone's
per-app language settings.

**Every Punjabi and Hindi string was drafted by a machine and is marked with
`<!-- TODO: native speaker check -->`.** Please have a native speaker read each one, fix it, and delete
the TODO comment. Pay special attention to the medical wording (exercise steps, warnings, the pain-stop
message and the disclaimer).

## 11. Manual test checklist (emulator or phone)

1. **First launch:** choose ਪੰਜਾਬੀ / हिन्दी (the app switches at once) → **what brings you here** (Next stays disabled until one is picked) → details (empty name shows an error; doctor and next visit can be left blank) → about you (injury questions appear only for the recovery goal) → **a starting plan** (change the numbers, remove a line, or refuse it entirely) → permissions (only the ones that goal needs; all skippable) → Home.
2. **My plan:** add a mini squat (2 sets × 5 reps, 2 times a day) and a medicine with two times. Editing and removing should work, and the same exercise on the same side can't be added twice.
3. **Home:** shows today's exercises and medicines with check marks; tap a medicine to mark it taken; a banner asks for notification permission.
4. **Start exercise:** pick the planned squat → instructions → Start → allow the camera.
   - On the instructions page, the **stick figure** should be squatting on a loop with a phone drawn at its
     side, and **Listen to the steps** should read the steps aloud (an emulator needs a text-to-speech
     voice installed; without one the page says so and only the beeps are used).
   - Stand back until the banner turns green and the skeleton covers your body.
   - Squat to see the counter, "Set 1 of 2", the red warnings when leaning forward, and a vibration per rep.
   - With the voice on, each rep should be **counted out loud**, a lean should be **spoken** ("Keep your back
     straighter") and the end of a set announced. Turn it off in Settings → Sounds and check the beeps remain.
   - Try one of the new exercises too: **sit to stand** (side view) and **neck side bend** (front view).
   - **Switch camera** works.
   - **STOP – PAIN** ends the session immediately and the summary shows the pain message.
5. **Streak and history:** today's colour changes as you complete things; tap a day to see sessions and pain stops.
   - Scroll to **Progress**: after two or more finished sessions of the same exercise there should be a line
     with a dashed target, the first/best angles underneath, and a bar per week. Report "bad pain" after a
     session and check that day's point gets a red ring.
6. **Exercise advisor** (My plan, at the bottom):
   - Tick **knee**, say **bad pain** and **less than 2 weeks**: the suggestions should put the heel slide
     first, and mini squat, sit to stand and the calf raise should drop to **Leave these for now**, each
     with a reason.
   - Switch to **I cannot stand yet**: every standing exercise should move to that same group, and the
     list should still offer something that can be done sitting.
   - Enter 165 cm and 95 kg: the two knee exercises that do not carry weight should rise to the top, and
     the mini squat should keep a "take care" line rather than disappearing.
   - Enter an age of 80: the calf raise should gain the balance warning and the suggested repetitions drop.
   - Tap **Add to my plan** on one suggestion and check it appears in the plan above with that amount,
     and that the card then reads "Already in your plan".
   - Type a nonsense height (7) and check the field shows an error instead of accepting it; clear the box
     and check the weight line disappears from the notes.
7. **Walk or run** (Home, below the history and report tiles) — **needs a real phone**: the emulator has
   no step-counter sensor, and the screen should say so rather than showing zero.
   - Allow **physical activity** when asked; refuse it once first and check the explanation and the
     **Allow step counting** button come back.
   - Tap **Start walking** and walk about fifty steps. The step count, distance, time and pace should move,
     and the card should read **Walking**. Jog on the spot and check it switches to **Running**.
   - With a height entered in the advisor, the line under the figures should say the distance came from
     your height; clear the height and check it says an average was used instead. Type your own step
     length in My plan and check it says "measured".
   - With no weight entered, **Calories** should read "Add weight" with a line explaining why, not a zero.
   - Tap **Stop**: the walk is saved, appears in **Today's walks**, and Home shows the steps against the goal.
   - Tap Start then Stop immediately: it should say the walk was too short to keep, and save nothing.
   - Turn the phone sideways mid-walk: the walk must keep running, not restart.
   - Check the walk in **History** on that day, and after two weeks of walks, the **Steps each week** chart.
   - Change the **daily step goal** in My plan and check Home and the walk screen follow it.
8. **Reminders:**
   - In Settings, set an exercise reminder 2 minutes from now and wait for the notification.
   - Set a medicine time 2 minutes ahead, then tap **Mark as taken** on the notification.
   - Restart the emulator: the next reminder still comes.
9. **Report:** check the preview, change the dates, then **Share on WhatsApp**. The share sheet opens; on the emulator, try Gmail or Files.
   The walking line should appear next to the adherence figures, and read "none recorded" if there were no walks.
10. **Settings:** Account, Language, Permissions, Reminders (snooze/test/battery warning), Theme (animations, text size), Backup, Family & doctor, I'm a family member, I'm a doctor, Sounds, Camera, **Clear all data** (back to onboarding, reminders stop, the saved report is deleted).

## 12. Known limitations

- **The spoken coaching depends on the phone.** It uses the voice already installed, and many phones have
  no **Punjabi** voice at all. The app then speaks English rather than mispronouncing Punjabi with an
  English voice, and if there is no voice at all it says so and falls back to beeps. Nothing else changes.
- **The charts need data.** A range-of-motion line needs two days of sessions of the same exercise and side,
  and sessions recorded before M8 have no angle to draw.
- **The step counter needs a real phone.** The emulator has no pedometer, so the whole walking feature can
  only be tried on hardware.
- **The advisor is a suggestion aid, not a prescription.** Its rules come from general teaching, not
  from a treatment protocol, and they must be reviewed by a physiotherapist before real use. It also
  knows only the thirty exercises in this app: a patient who cannot stand, with a shoulder being treated,
  is told honestly that the list holds nothing for them today rather than being offered the nearest thing.
- **Distance and calories from a walk are estimates, not measurements.** Only the steps and the time are
  measured. A step length guessed from a height can be out by a tenth or more, and the calorie figure is a
  MET estimate for an average body. They are honest enough for "am I walking more than last week" and not
  good enough for anything clinical. Like the angle thresholds, these rules deserve a physiotherapist's
  review — in particular the 130 steps-a-minute line between walking and running, and whether a step goal
  should be shown to a patient at all, since it could encourage someone to overdo it.
- **The all-day step total can put a few steps on the wrong day.** The phone keeps a running count
  and the app reads it every half hour, so steps taken between the last reading before midnight and the
  first after it are credited to the wrong side of it. The alternative, a service watching all day, costs
  battery and puts a permanent notification in the status bar that people swipe away -- which would stop
  the counting altogether.
- **The first reading of all adds nothing.** The phone's count may hold days of walking done before the
  app was installed, and crediting that to someone's first day would be a lie on the first screen they see.
- **Instrumented tests are not run by CI.** The migration and other instrumented tests
  (section 9) have passed on a real phone, including a v3→v5 upgrade, but CI only compiles
  them. A release that changes the database still needs
  `.\gradlew.bat connectedDebugAndroidTest` run on a phone first.
- **The release (R8-shrunk) build still needs proving on a real, budget phone** — camera
  pose, reminders, PDF, Google sign-in and backup/restore after shrinking, not only in the
  debug build. See `RELEASE_CHECKLIST.md`.
- **2D angles from one camera** depend on where the phone stands: side view for knee exercises, front view
  for raises. A badly placed phone gives wrong angles. That's why the instructions show the phone position.
- **The emulator is slow** for pose detection (it uses your PC's CPU through emulation). Real phones are faster.
- Thresholds are placeholders and translations are machine-drafted (see above).
- **Linked family/doctor accounts need the Firebase project** set up, rules deployed (`FIREBASE_SETUP.md`) and `app/google-services.json` in the build. The dashboard shows the last backup, never live data.
- **The goal and next-visit date cannot be changed after onboarding**, and the weigh-in history is included in the backup snapshot and encrypted export.
- Home, Medicines and the exercise list roll "today" over at midnight while the app is open.

## 13. Open-source libraries and licences

Physio Saathi itself is licensed under the **Apache License 2.0** — see [LICENSE](LICENSE) and
[NOTICE](NOTICE). The libraries it uses keep their own licences:

| Library | Used for | Licence |
|---|---|---|
| Kotlin, kotlinx.coroutines | language, background work | Apache 2.0 |
| AndroidX Core, AppCompat, Activity, Lifecycle | app basics, language picker | Apache 2.0 |
| Jetpack Compose + Material 3 | user interface | Apache 2.0 |
| Navigation Compose | moving between screens | Apache 2.0 |
| Room (+ KSP) | local database | Apache 2.0 |
| DataStore | settings | Apache 2.0 |
| CameraX | camera preview and frames | Apache 2.0 |
| MediaPipe Tasks Vision (Pose Landmarker) | body tracking | Apache 2.0 |
| `pose_landmarker_lite.task` model (Google MediaPipe) | body tracking model | Apache 2.0 (see the MediaPipe model card) |
| Material Icons (arrow, check, settings shapes) | icons | Apache 2.0 |
| JUnit 4 | unit tests | Eclipse Public License 1.0 |

MediaPipe also brings in Guava (Apache 2.0), Flogger (Apache 2.0), Protocol Buffers lite (BSD-3-Clause)
and Google's Android data transport library (Apache 2.0). We exclude MediaPipe's on-device LLM runtime
(`litertlm`), which pose detection does not use. Android's built-in `PdfDocument`, `PdfRenderer`,
`AlarmManager` and `FileProvider` are part of the Android platform and AndroidX.

---

Built step by step in milestones M1–M11 (see `git log`).
