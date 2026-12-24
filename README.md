# Physio Saathi

**Physio Saathi** ("physio companion") is an Android app that helps patients recovering from a fracture,
injury or surgery follow the home-exercise and medicine plan their doctor wrote on paper.
Built by polytechnic diploma students for the **Punjab Polytechnics Innovation Challenge 2026–27**..

> Physio Saathi helps you follow your doctor's plan. It does not replace your doctor or physiotherapist.

| | What it does |
|---|---|
| **Guide** | Shows each of the 28 built-in exercises step by step, with a moving picture of a person doing it (small ones in the plan too), in English, Punjabi (Gurmukhi) or Hindi. |
| **Check** | Uses the phone camera to track the body, count reps and warn about wrong form ("Knee too far forward"); times a hold (balance, plank) only while the patient is in position. Nothing is counted without the camera. |
| **Speak** | Counts the reps and says the corrections out loud, using the voice already on the phone. |
| **Plan** | The patient's plan comes from their doctor, through the app: exercises, medicines with dose and times, and a note. It starts on the patient's phone by itself and a card on Home says what changed. The patient reads it and follows it; only the doctor changes it. |
| **Remind** | Alarms for exercises and medicines (with snooze), a medicine tracker with tablet-stock warnings, and a missed-dose prompt that never advises taking a dose late. |
| **Account & sharing** | Everybody logs in or signs up with Firebase as a patient or a doctor. A patient's records are saved to Firestore as they change and come back on a new phone. Also an encrypted export file, and linked family/doctor accounts: family see a read-only dashboard, the doctor sees the same and writes the plan. Needs the Firebase project in `FIREBASE_SETUP.md`; `server/` is legacy. |
| **Motivate** | A daily streak, plus charts of how far the joint moves and how much of the plan was done each week. |
| **Report** | The main figures on screen in the patient's language, and a PDF to share with the doctor (WhatsApp or any other app), usually one page, with a range-of-motion line per exercise. |

---

## Contents

1. [Rules we follow: privacy and safety](#1-rules-we-follow-privacy-and-safety)
2. [Build and run on Windows](#2-build-and-run-on-windows)
3. [Project structure](#3-project-structure)
4. [How the exercise engine works](#4-how-the-exercise-engine-works)
5. [The twenty-eight exercises and their placeholder thresholds](#5-the-twenty-eight-exercises-and-their-placeholder-thresholds)
6. [Plan, streak, voice, charts, reminders and report](#6-plan-streak-voice-charts-reminders-and-report)
7. [The doctor's plan, and what setup asks](#7-the-doctors-plan-and-what-setup-asks)
8. [Walking and running](#8-walking-and-running)
9. [Tests](#9-tests)
10. [Translations](#10-translations)
11. [Manual test checklist (emulator or phone)](#11-manual-test-checklist-emulator-or-phone)
12. [Known limitations](#12-known-limitations)
13. [Open-source libraries and licences](#13-open-source-libraries-and-licences)

---

## 1. Rules we follow: privacy and safety

- **Online for the account, saved records and linked family/doctor accounts.** No analytics of our
  own. Logging in needs the internet; after that the app works without it. A patient's records are
  saved to their account as they change, which Settings → Backup can turn off, and only family or a
  doctor the patient invites can read them (see *Saving online, and what that costs*). Every
  exercise, angle and figure is worked out on the phone. The app holds the `INTERNET` permission for
  those features; it used to hold none at all, and the consequences of the change are written out
  rather than glossed over.
- **No images are stored.** Camera frames are processed in memory and thrown away. Only numbers are
  saved: reps, form warnings, times, pain stops and medicines taken.
- **No Android cloud backup.** `allowBackup="false"` and `data_extraction_rules.xml` keep the data out of the phone maker's and Google's own device backups.
- **Location only while recording, and no route is kept.** The app asks for `ACCESS_FINE_LOCATION` so
  it can measure distance, listens only between Start and Stop with a notification showing, and keeps
  the total in metres and nothing else -- no coordinates, no route, no map, no background permission.
  It is optional: refuse it and walks fall back to the step counter as before (see section 8).
- **The app never prescribes.** The plan is written by the doctor the patient linked, and by nobody
  else: the app suggests no exercises, and the patient cannot add or change any. Accepting the doctor
  is the consent, and the screen where they accept says so: plans they send start by themselves.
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
│                               FileProvider; INTERNET (login, saved records); step sensors optional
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
   │   ├─ ExerciseDefinitions.kt  the 28 exercises AS DATA: thresholds, and facts about each
   │   │                          (body part, posture, load, balance, effort)
   │   ├─ ExerciseEngine.kt       frames in → reps, form warnings, "step back" out
   │   ├─ HoldEngine.kt           the same for a timed hold: frames in → seconds kept in position
   │   └─ DemoPoses.kt            how the demo figure stands, built from those same thresholds
   ├─ pose/          CameraX + MediaPipe: PoseCamera (camera setup), PoseAnalyzer (frames),
   │                 PoseDetector (MediaPipe Pose Landmarker, live-stream mode)
   ├─ steps/         StepSensor: the phone's pedometer (no network)
   ├─ location/      RideTracker and its service: distance while recording, no route kept
   ├─ domain/        pure rules (unit-tested): Progress (day status, streak), Reminders, Report
   │                 Trends.kt: range of motion over time, weekly adherence
   │                 Profile.kt: what the patient told us about themselves, and their BMI
   │                 DoctorPlan.kt: a doctor's plan, and what it changes on the phone
   │                 Walking.kt: steps → distance, calories, pace; and the step-counter tally
   ├─ data/          Room database (db/), DataStore settings (settings/), repositories
   ├─ reminders/     AlarmManager scheduler, notification channels, broadcast receivers
   ├─ report/        PdfReportWriter (A4 PDF), ReportFiles (preview, share via FileProvider)
   ├─ ui/            one folder per screen (Screen + ViewModel) + shared components + theme
   │                 session/SessionVoice.kt   spoken coaching (the phone's own text-to-speech)
   │                 session/ExerciseDemo.kt   plays the demo figure's pictures
   │                 history/ProgressCharts.kt the range-of-motion line and the weekly bars
   │                 caregiver/ family and doctor: dashboard, plan editor, requests
   │                 walk/     the walk stopwatch, its live figures and today's walks
   └─ util/          language picker helper, dates, safe intents
```

The build also writes the database layout to `app/schemas/` as JSON. Those files are committed: a future
migration is written against the previous version's layout, and Room checks the migrated database
against the new one.

Screens: **Onboarding** (language → account → goal → details → about you → your doctor → permissions; the account step is the login page and cannot be skipped), **Login** (Patient or Doctor), **Home**, **My plan**,
**Exercise picker → Session** (instructions → camera → summary), **Medicines**, **Streak and history**,
**Report**, **Settings**, a page for each **activity** (Walk, Run, Hike, Stairs, Cycling, Meditation), and the **family/doctor** dashboard for a linked relative or
doctor, with the **plan editor** for the doctor. The bar along the bottom has four places: Home, Workout,
My plan, Progress. Settings opens from the top right of Home, and starts with what the doctor's plan needs: the **patient ID** to give
out, then *Your doctor's plan* (My doctor, Next visit date, Report for doctor, Reminders), *During an
exercise* (Sounds, Camera), *You and your records* (Account, Backup, Family, I'm a family member),
*This phone* (Language, Look and text size, Permissions), and Clear all data on its own at the end.
Nothing in Settings changes the plan.
The Progress screen also holds the charts, today's steps, calories and accuracy, and the
weight card, and the instructions page of a session holds the
moving demo figure and a **Listen to the steps** button. The activities
open from the lower half of **Workout**, each on a page of its own with only the figures it has: no steps for cycling, only the clock for meditation. Its upper card opens a page with only the exercises from the plan.

### Colours

A pale green-grey page, white rounded cards, deep green buttons and one deep green card for what
matters most on a screen. **Light is the default**; Settings -> Theme also offers dark, or
following the phone. It does not use Android's "dynamic colour", so the same theme looks the
same on every phone. All of it lives in `ui/theme/Theme.kt`, and the shared cards, pills and
fields are in `ui/components/Kit.kt`.

**[DESIGN.md](DESIGN.md) is the full guide**: read it before adding or changing a screen.

One rule governs the palette:

> **A large block of solid red means STOP.**

The patient must be able to find the pain button without reading the words on it, so no
ordinary button is allowed to be red. The brand red is for the logo only.

`StatusColors` holds the colours that carry a meaning rather than a style, and they come in two
kinds that must not be swapped:

| Kind | Examples | Why it is that shade |
|---|---|---|
| **Fills** -- a solid block with white text on it | `goodFill`, `stopFill`, `infoFill` | Dark, or the white text on top cannot be read |
| **Text, icons and chart marks** on a page, card or panel | `good`, `warning`, `caution`, `info` | Dark in the light theme and light in the dark one, or the words cannot be read |

`ThemeContrastTest` checks every one of these pairs at 4.5 to 1 or better, in both themes.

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

**8. Timed holds.** Tandem balance, single-leg balance and the plank are positions to keep, so
`HoldEngine` watches them instead. Each has a list of rules that together are the position, and a
timer. The doctor sets how long, from 5 to 120 seconds, in the plan; it is 10 seconds when they do not:

- The timer runs only while every rule passes. Until then the screen and the voice say what is missing
  ("Lift one foot off the floor").
- Coming out of position for more than 0.7 seconds puts the timer back to zero. Anything shorter is taken
  for a flicker of the pose model: the number on the screen waits, then catches up.
- A hold kept for the full time is one rep. The patient must leave the position before the next one can start.
- A hold has no accuracy figure and no range of motion: only good holds count, so there is nothing to compare.

**Adding a new exercise** needs no new engine code: add an `ExerciseDefinition` to
`ExerciseDefinitions.kt`, add its name, steps and any warnings to the three `strings.xml` files, and add a
test in `ExerciseEngineTest.kt`.

Awards are personal, never a leaderboard: 24 awards in Bronze/Silver/Gold
tiers (streaks to 90 days, sessions/reps milestones, perfect weeks, medicine
streaks, movement personal bests, pain easing, comeback after
a break, variety, early bird, active days) plus levels. Pain-stopped sessions
are never penalised, a bad week never takes an award away, and they travel in
the backup. In Progress, tapping a calendar day selects it and the
"Details for this day" button opens that day in full (exercises and pain,
medicines, walks/steps, weight, awards earned that day).

## 5. The twenty-eight exercises and their placeholder thresholds

> **⚠ Thresholds must be reviewed by a physiotherapist before real use.**
> They live at the top of `engine/ExerciseDefinitions.kt`.

| # | Exercise | Phone position | Main angle | One rep = | Form checks (warning shown) |
|---|---|---|---|---|---|
| 1 | Mini squat | side, hip height | knee (hip–knee–ankle) | bend **below 140°**, back **above 155°** † | trunk lean > 45° ("Keep your back straighter"); knee past toes > 15% of shin ("Knee too far forward") |
| 2 | Seated knee extension | side, hip height | knee | straighten **above 155°**, back **below 100°** | trunk lean > 30° ("Don't lean back") |
| 3 | Arm raise to the side (shoulder abduction) | front, waist height | hip–shoulder–elbow | raise **above 80°**, back **below 30°** | elbow < 150° ("Keep your elbow straight"); trunk lean > 15° ("Don't lean sideways") |
| 4 | Leg raise to the side (hip abduction) | front, waist height | leg vs trunk | raise **above 25°**, back **below 10°** | trunk lean > 15° ("Don't lean sideways") |
| 5 | Heel slide (knee bend) | side, hip height | knee | bend **below 115°**, back **above 165°** | trunk lean > 30° ("Don't lean back") |
| 6 | Sit to stand | side, hip height | knee | straighten **above 160°**, back **below 110°** | trunk lean > 50° ("Keep your back straighter") |
| 7 | Ankle pumps | side, hip height | ankle (knee–ankle–toe) | toes up **below 85°**, back **above 100°** | trunk lean > 40° ("Sit up straight") |
| 8 | Heel raise (calf) | side, hip height | ankle | heel up: ankle opens **15° past the patient's own flat foot**, back **within 7°** of it ‡ | knee < 150° ("Keep your knees straight"); trunk lean > 20° ("Keep your back straighter") |
| 9 | Arm raise to the front (shoulder flexion) | side, waist height | hip–shoulder–elbow | raise **above 80°**, back **below 30°** | elbow < 150° ("Keep your elbow straight"); trunk lean > 15° ("Don't lean back") |
| 10 | Neck side bend | front, waist height | head vs trunk | tilt **above 25°**, back **below 8°** | trunk lean > 15° ("Move only your head") |
| 11 | Straight leg raise (lying on the back) | side | leg vs trunk | raise **above 30°**, back **below 12°** | knee < 150° ("Keep your knee straight") |
| 12 | Knee bend lying face down (prone) | side | knee | bend **below 105°**, back **above 160°** | — |
| 13 | Step-ups (advanced) | side | knee | straighten **above 160°**, back **below 115°** | — |
| 14 | Wall push-ups | side | elbow | bend **below 100°**, back **above 150°** † | — |
| 15 | Marching, high knees (advanced) | front | thigh lift, from knee height | lift **above 50°**, back **below 25°** | — |
| 16 | Glute bridge | side | hip (shoulder–hip–knee) | hips up **above 162°**, back **below 145°** | — |
| 17 | Tandem balance (advanced) | front | ankles apart, % of shoulder width | hold: **at most 25%** apart, trunk lean at most 20° | what is missing from the position |
| 18 | Resistance band row | side | elbow | pull **below 100°**, back **above 150°** | — |
| 19 | Side-lying leg raise | front | leg vs trunk | lift **above 35°**, back **below 8°** | — |
| 20 | Wall arm slides | front | hip–shoulder–elbow | slide **above 125°**, back **below 85°** † | — |
| 21 | Standing knee lifts | front | thigh lift, from knee height | lift **above 40°**, back **below 25°** | — |
| 22 | Single-leg balance (advanced) | front | foot height, % of shin length | hold: one foot **at least 15%** higher, trunk lean at most 20° | what is missing from the position |
| 23 | Mini lunge (advanced) | side | knee | bend **below 125°**, back **above 140°** † | — |
| 24 | Chair dips (advanced) | side | elbow | bend **below 105°**, back **above 165°** | — |
| 25 | Standing hip hinge | side | trunk lean | lean **above 40°**, back **below 8°** | — |
| 26 | Plank hold (advanced) | side | hip (shoulder–hip–knee) | hold: hip **at least 160°**, trunk at least 55° from upright, upper arm 50° to 130° from the trunk | what is missing from the position |
| 27 | Step jack (advanced) | front | both arms (hip–shoulder–elbow) and ankles apart, % of shoulder width | together: both arms **above 110°** and feet **over 140%** apart; back: arms **below 30°**, feet **under 110%** | — |
| 28 | Jumping jack (advanced) | front | both arms (hip–shoulder–elbow) and ankles apart, % of shoulder width | together: both arms **above 110°** and feet **over 140%** apart; back: arms **below 40°**, feet **under 120%** | — |

† Measured, not guessed: see below.

‡ A flat foot does not read the same on everybody: it depends on the foot, the shoe and the height of the phone. The old
fixed limit (back below 105°) was never reached by some people, so their heel raises were not counted. The app now
learns the resting angle while the patient stands still for a moment (`engine/OwnRest.kt`), and learns it again if the
phone is moved. The 15° and 7° are placeholders. Ankle pumps still use fixed limits.

A **step jack** needs every part at once. One arm, or arms without the step, is not a rep, and the screen says which part
is missing. A **jumping jack** is counted the same way with easier limits and less smoothing, because at one a second there
are only a few camera frames at each end. The camera cannot tell the jump from a step. A **knee lift** is worked out from how much higher one knee is than the other, because from the front a
knee coming towards the camera opens no angle in the picture.

### Checked against labelled repetitions (REHAB24-6)

[REHAB24-6](https://zenodo.org/records/13305826) is a set of exercise videos whose repetitions were labelled
correct or incorrect. The app's own pose model and engine were run on 56 of its recordings
(10 people, 606 repetitions), using only the camera that saw the person from the side the app asks for.

| App exercise | Dataset exercise | Repetitions | Counted before | Counted now |
|---|---|---|---|---|
| Arm raise to the side | arm abduction | 88 | 88 | 88 |
| Leg raise to the side | leg abduction | 116 | 112 | 112 |
| Mini squat | squats | 98 | 94 | 98 |
| Mini lunge | leg lunge | 88 | 55 | 79 |
| Wall arm slides | arm VW, no wall | 109 | 80 | 106 |
| Wall push-ups | push-ups on a table | 107 | 7 | 42 |

Only the return angles marked † changed. In push-ups the pose model read a straight arm as 3 to 21
degrees more bent than motion capture did. In lunges and arm slides it agreed with motion capture: people
simply did not return as far as the old limits asked. The new limits accept that, so a physiotherapist should
confirm that a lunge may count without the front leg fully straight. Choosing each limit without one person and testing it on
that person gave nearly the same counts (98, 79, 106 and 40).

What this does **not** show:

- The target angles say how far a patient must move, so they were left for a physiotherapist. The wall
  push-up target of 100° is why 65 of 107 are still missed.
- The form warnings were not changed. "Knee too far forward" and "Keep your back straighter" together fired on
  29 of 72 **correct** squats and 25 of 26 incorrect ones. "Don't lean sideways" fired on 22 of 62 correct leg
  raises and 42 of 50 incorrect ones.
- The people were filmed in a lab, not at home on a phone, and the other 21 exercises are untested.

To repeat it, put `Segmentation.csv` and the unzipped `videos.zip` (2.7 GB) in a folder **outside** this repository:

```
uv run --python 3.12 --with mediapipe python tools/rehab24_poses.py <folder>
REHAB24_DIR=<folder> ./gradlew testDebugUnitTest --tests '*Rehab246Test' --info
```

The dataset is licensed CC BY-NC 4.0, for academic or non-profit research only (Černek, Sedmidubsky and
Budikova, SISAP 2024). Never commit it or ship it in the app. Before any commercial use of the limits marked †,
ask the authors (info@visioncraft.ai).

Sit to stand is there because it is the movement patients lose after a hip or knee injury, and the one a
physiotherapist times to judge whether someone can manage at home. The calf raise watches the knees,
because bending them lifts the heels without using the calf at all.

Exercises 13–28 are moderate/high activity only. **Advanced** (high-activity) exercises are
labelled "only if your physiotherapist agrees". Every exercise has a demonstration video that plays on its Video
tab (`ui/session/VideoPlayer.kt`, YouTube's embedded player). It needs internet, and nothing is fetched from
YouTube until the tab is opened. The owner of a video can switch embedding off, and then it stops playing here.

**Deleted (December 2026):** clamshell with band, heel-to-toe walk and side stepping, because the camera cannot count
them: in a clamshell one leg hides the other, and walking and side steps leave the picture. They are taken out of any
plan that still has them, on the patient's phone and the doctor's. Only the names are kept (`Exercises.DELETED`), so that
saved sessions still say what they were.

**What the camera cannot tell in a hold.** In tandem balance, feet pressed together side by side look almost
the same from the front as heel to toe. In single-leg balance either foot may be the one in the air, whichever
side the plan names. The hold limits, and those for the band row and the glute bridge, have been tested on
drawn figures only, never on filmed people.

Most exercises are standing or sitting because one phone camera sees them well; the lying-down exercises are included for patients who cannot stand yet, and their thresholds are placeholders like the rest. Doctors choose from this list only. A plan made before December 2026 may still hold an exercise written in by name: it can be read but not started, because the camera cannot count a movement the app does not know, so a day with one in it is never complete until the doctor takes it out.
The leg raise is measured against the **trunk**, not the floor. Because of that, leaning the body cannot "fake" a rep (this is tested).

## 6. Plan, streak, voice, charts, reminders and report

**Plan.** Written by the doctor (section 7) and read by the patient under **My plan**. Exercises (from the built-in list) with sets, reps per set, times per day and, for a timed hold, how many seconds — small moving pictures beside each; medicines with
name, dose, times of day and an optional tablet count that warns when stock runs low (about a week left). The tablet count is the patient's own and survives a change of dose. Changes **keep history**: each item has a start and end day. A change ends the
old version and starts a new one today, so past days and reports keep the plan they really had.

**Medicine names.** Typing in the medicine name field suggests common names used after injuries and
operations (generic names, plus well-known Indian brands as "Brand (generic)", in
`domain/MedicineNames.kt`). Names only: no doses or strengths, and any other name can still be typed.
This list is in the doctor's editor, where a dose is required.

**Sessions.** A session asks for sets × reps. It is **done** when all reps were completed without a
pain stop. Practice sessions (exercises not in the plan) are saved but do not count for the plan.

**Home** shows what the doctor asked for today and nothing else: anything new from the doctor, the next
exercise, all of today's exercises, today's medicines and the report for the next visit. The streak is
the flame beside the level. With no plan yet it shows the patient's ID to give to the doctor. Steps, calories and charts are
on Progress.

**Streak.** A day is **complete** when every planned exercise session **and** every scheduled medicine
dose was done. The streak counts complete days in a row up to today. If today is not finished yet, it
counts up to yesterday, so the streak does not "break" in the morning.

**A session.** Start with camera, the only way to do one: without camera permission nothing is counted → a five-second countdown while the patient walks back and gets into position, during which nothing is counted → repetitions counted, with a beep on each one and a different note at the end of a set → a 45-second rest between sets → the summary, which asks for a pain score from 0 to 10.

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

**The demo figure.** The instructions page shows a person performing the exercise on a loop, and says where
to stand the phone. He is **not posed by hand**: `engine/DemoPoses.kt` works out the movement from
the exercise's own rest and target angles, so the figure can never show a movement the engine would not
count. It deliberately moves a little **past** both thresholds, because a figure that stopped exactly on
the target would be teaching the patient to move just barely too little. Tests measure the drawn figure
with the same `JointMeasure` the camera uses, run it through the engine (one repetition must be counted)
and check it never breaks the exercise's own form rules.

The person is a 3D avatar from Microsoft Rocketbox (MIT, see `licenses/`), put into those poses and saved as
25 pictures for each exercise by [tools/demo-figure](tools/demo-figure/README.md). Nothing is downloaded or
drawn in 3D on the phone. If a threshold changes, `DemoPicturesTest` fails until the pictures are made again.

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

**Report.** The screen has three parts. **The period** is one tap: *Since last visit* (or *Since plan
started*, or *Last 90 days* for a longer plan), *Last 7 days*, *Last 30 days*, or *Other dates* with a first
and a last day to pick. It opens on **since the last doctor visit**; the app remembers the old date when the
patient moves the next-visit date on. **The figures** are the ones at the top of the PDF, in the patient's
own language, and under them are the pages exactly as the doctor gets them; a tap makes them bigger.
**Share report** is always at the bottom and opens Android's share sheet through a
`FileProvider`, so only that one file is shared, never storage access. With nothing planned and nothing
recorded it is switched off, and the page says why. A plan nobody did can be sent: that is news for the doctor.

**The PDF** is A4, black and white and in English. First a box with four figures: exercise sessions done,
medicine doses taken, average and highest pain score, and how often pain stopped an exercise. Then per exercise
the sessions done of those planned, total reps, the **angle on the first day, the last day and at its best**, and
the reps with form warnings with the most common one; how much pain was reported and every pain stop (date, time,
exercise); a **range-of-motion line** per exercise with the target angle dashed across it; doses taken per
medicine; days with everything, something or nothing done, the current streak, **every step the phone counted**
(total, average per day counted, highest day) and the recorded walks; footer *"Generated by Physio Saathi on
the patient's phone. No video is recorded."*. What was not measured is a dash: with no exercise recorded, pain
is unknown, not "none". Most patients fit on one page. A longer report goes on to another page, numbered and
with the patient's name on it, and leaves nothing out.

**The doctor's own copy.** A doctor has the same screen for each linked patient, made on their phone from the
records the patient's phone last saved (`report/ReportSource`). It ends on the day of that save and says so, on
screen and in the footer: the days after it are unknown, and must not be counted as missed. The PDF made there is
deleted when the doctor logs out.

## 7. The doctor's plan, and what setup asks

### How a plan reaches the patient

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

### What setup asks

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

## 8. Walking and running

Rehabilitation is not only the exercises. A patient doing their knee work but never leaving the chair is
a different case from one walking two kilometres a day, and the doctor should be able to see which.

An activity page (Workout, **Other activities**) is a stopwatch over the phone's pedometer. The patient taps **Start**,
walks, and taps **Stop**; the walk is saved with the figures as they stood at that moment.

### What is counted and what is estimated

Only two things are measured. Everything else is worked out from them.

| Figure | Where it comes from |
|---|---|
| **Steps** | Measured by the phone's step-counter chip. |
| **Time** | Measured with the clock that does not jump when the time zone changes. |
| **Walking or running** | From **cadence** (steps a minute): 130 or more is counted as running. |
| **Distance** | Steps × step length. |
| **Step length** | About 0.41 of the patient's height walking and 0.50 running; else an adult average. The screen says which of the two was used. |
| **Speed and pace** | Distance ÷ time. Pace is withheld below 100 m, where it is noise. |
| **Calories** | MET value for the speed × weight in kilograms × hours. **No weight, no figure** — the screen asks for the weight instead of printing a guess. |

The height and weight are the ones setup asks for (section 7), and can be changed in the profile.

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

- **The page of the activity** — the live figures, today's count, and what was recorded of that activity
  today (each can be deleted).
- **Progress** — today's steps. **There is no daily step goal anywhere in the app:** it counts whatever
  the patient walks and judges none of it. How much to walk is for their doctor to say.
- **History** — the steps and distance on the day you tap, and a **Steps each week** chart in Progress,
  scaled to the patient's own best week rather than to a target, because the question that chart answers
  is whether they are walking more than they were.
- **The PDF report** — one line with every step the phone counted (total, average, highest day; a day with
  no count is left out of the average, not counted as zero), and one with the recorded walks, steps, distance and calories over the period, under
  *Days and walking*. "Recorded walks: none" when there were none, so its absence is on the record too.

### Saving online, and what that costs

The first versions had **no `INTERNET` permission at all**, and the README said so as a promise.
Then backup was something a patient could connect. Now Firebase is the login and the database, so
here is exactly what that means.

**What did not change.** Every exercise, angle, rep, step, and calorie is still
worked out on the phone. The phone's own database (Room) is still what every screen reads and
writes, so once somebody is logged in the app opens and records exercises with no connection.

**What did change.** Everybody logs in, and a patient's records are kept in Firestore under their
account: a real copy of somebody's medical history, with their name on it, off their phone.

| | |
|---|---|
| Sent | the patient (name, doctor's name, appointments, age, height, weight, goal, affected part, side, pain, stage, mobility), plus plan, medicines, finished sessions, dose logs, walks, weigh-ins, daily step totals and awards |
| Not sent | anything from the camera, and anything belonging to this handset -- language, sound, voice, which camera, reminder times. The password goes to Firebase Authentication and nowhere else |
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

**The profile travels, and that was a decision.** It was left out at first, which made the restore
useless in a quiet way: the plan came back but height did not, so steps no longer became a
distance, and age, weight and the condition were empty. `BackupProfile`
names every field that leaves, precisely so that adding one is a deliberate act and not a side
effect of somebody editing `UserSettings`. Settings belonging to the phone stay on the phone: a
new handset has its own volume and its own language, and saved records have no business overwriting
them.

**`firestore.rules` is the access control.** There is no server of ours. Only the owner writes their
records; family and doctors they invited, with a verified email, may read them; invites are
patient-only and are redeemed as one atomic batch. Invite codes are 26 characters (130 bits), are found in the whole message when that is pasted, are checked before an account is made, and only
their SHA-256 hash is stored, because rules cannot rate-limit guessing. See `FIREBASE_SETUP.md` for
the remaining risks.

**When both sides have changed, the app asks.** It never picks. Choosing wrongly deletes somebody's
exercise history, and they would not find out until they went looking for a month that is no longer
there. `domain`-level rules are in `sync/Backup.kt` with a test per case.

**A locked copy of your own.** Settings → Backup can also save the same snapshot as a
password-encrypted file ("Keep a locked copy yourself", AES-256-GCM with a PBKDF2-derived key in
`sync/ExportCrypto.kt`) and restore from one. The password is not stored anywhere and cannot be
recovered: lose it and the file is unreadable, which the screen says before saving.

**Deleting is part of the feature, not an afterthought.** Settings → Backup can delete the saved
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

**The honest cost.** MediaPipe bundles a Google usage-statistics library that asks for internet
access. While the permission was stripped it could not send anything, and nobody had to care; it
can now. Removing it at the dependency level was tried and reverted -- see the note in
`app/build.gradle.kts` -- because MediaPipe builds that logger unconditionally and excluding it
would, in all likelihood, kill pose detection. **It must be tried on a real phone before release.**

Publishing this now also needs a **privacy policy** and a **Play Store Data Safety declaration**,
because health data leaves the device. Neither is code.

The old FastAPI server remains in `server/` for reference, marked legacy; the app no longer talks to it. Firebase setup, data model, rules and limits: `FIREBASE_SETUP.md`, `firestore.rules`, `firestore.indexes.json`.

**Family and the doctor can follow along.** Settings → Family invites a family
member and Settings → My doctor a doctor, each with its own one-time code (one waiting invite per role). They install the app on their own phone. A
doctor chooses **Doctor** at the top of the login page; a relative taps **I'm a family member** below
it. They sign in with their *own* Firebase account -- password or Google -- verify their email, and
redeem the code. What they may see comes from the invite, never from what they chose on the login page. The dashboard shows the patient's
exercises and medicines today and over the last seven days, streak, last session, pain trend and
next visit, computed on their phone from the patient's backup snapshot with the same `Progress`
rules the patient's own screens use, and labelled "as of their last backup" with a warning when
that backup is more than two days old. It is never live; the page asks the cloud again when it comes back
on screen, unless it did so in the last minute. A doctor starts from a list of
patients; a tap opens that patient's own page, with their name in the bar, and no figures are shown until
then. Overview, Progress and Plan are three views of that page, and **Report** above them opens the report (section 6)
about that patient, so the doctor can choose the dates and make the PDF without waiting to be sent it. A family member has two pages in a bar
along the bottom: Family, where today's exercises and medicines are listed by name with whether each was done, and Profile,
laid out as Settings is: the people they follow with a row that opens the page for linking another one, then the account, with logging out (which asks first) and deleting it. A doctor has the same bar, with Patients and
Profile: their email and ID, logging out and deleting the account. The doctor's page about a patient adds the current
plan and medicines, session counts, and a range-of-motion trend per exercise (latest best angle
against the earlier average). A doctor also writes the plan (section 7); family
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

### Breathing

People hold their breath when they strain, almost always without noticing. Bearing
down against a closed throat drives blood pressure up sharply -- which matters for exactly the
patients this app is for: older, often on blood-pressure medicine, exercising with nobody in the
room. A physiotherapist standing there would say "keep breathing". Nobody is standing there.

The reminder is derived from the exercise's `Effort`, not written per exercise:

| Effort | Reminder |
|---|---|
| `STRENGTHENING` | Breathe out as you lift |
| `GENTLE_RANGE` | Keep breathing, slowly and evenly |

That is deliberate. "Breathe out on the effort" is the general rule for working a muscle; inventing
a bespoke instruction per exercise would be inventing physiotherapy we are not qualified to invent.

It comes only mid-exercise, both spoken and shown, and `domain/Breathing.kt` holds the restraint,
with a test for each rule: nothing before rep 2, then gated on **both** reps and seconds (reps alone
nags a fast mover, time alone nags a slow one), at most four per set, and never while a form
correction is being spoken -- a correction is about doing the exercise safely at all, and two voices
over each other leave the patient with neither. Can be turned off in Settings.

### The account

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

`.\gradlew.bat testDebugUnitTest` runs **790 JUnit tests** (counted by `@Test` in `app/src/test`; the table below lists the main files, not all of them). The legacy backup server has **98** Python tests in `server/test_server.py` and `server/test_backup.py`:

| Test file | What it checks |
|---|---|
| `engine/AngleMathTest` | right angle, straight line, folded joint, order of points, pixels vs normalised coordinates |
| `engine/SmootherTest` | moving average, spike damping, reset |
| `engine/RepCounterTest` | clean reps, half reps, jitter around target and rest, single-frame spikes, INCREASE direction |
| `engine/ExerciseEngineTest` | camera-counted exercises on **recorded fake landmark sequences** (`FakePoses.kt` builds geometrically correct poses): good reps, leaning, knee forward, bent elbow, wrong side, low visibility, body leaving the picture mid-rep, noisy recordings, range of motion in both directions |
| `engine/HoldEngineTest` | timed holds: the demo position is accepted, ten seconds count once, leaving it goes back to zero, a flicker does not, nobody in the picture is not timed, and standing, lying flat or feet side by side are refused |
| `engine/Rehab246Test` | counting and form warnings against physiotherapist-labelled videos; skipped unless `REHAB24_DIR` is set (section 5) |
| `domain/ProgressTest` | complete/partial/missed days, pain stops, sides, plan dates, two identical plan rows sharing their sessions, streak rules, missed days |
| `domain/RemindersTest` | next alarm time, the next few alarm times, which times are scheduled, smart reminder content |
| `domain/ReportBuilderTest` | planned vs done, reps and warnings, practice sessions, medicine versions, pain stops, reported pain levels, best range of motion, days done in full, in part or not at all, totals, the periods offered |
| `engine/DemoPosesTest` | the demo figure: it starts at rest and passes the target, the engine counts one rep from it, it never breaks the exercise's own form rules, it stays inside the drawing, a squat sinks, a heel raise lifts the body, a seated figure stays on the chair, a step jack steps out with each foot in turn, and the loop timing |
| `engine/DemoPicturesTest` | the pictures of the person: every exercise has them, and they were made from the angles the app uses now |
| `domain/TrendsTest` | range of motion per exercise and side, best of the day in each direction, worst pain of the day, improvement and decline, "better is higher" on the chart, weekly adherence against the plan, week boundaries and the chosen first day of the week |
| `domain/DoctorPlanTest` | what may be sent, what a new plan adds, changes and stops, one medicine name at two doses, exercises this version does not know, two plans told as one |
| `sync/DoctorPlanSyncTest` | the plan arriving, against the real database: history kept, today's ticks and the tablet count kept, read twice changes nothing, and offline, missing or unreadable plans changing nothing |
| `ui/caregiver/PlanEditorViewModelTest` | starting from what the patient has, nothing sent before confirming, a plan changed elsewhere never overwritten |
| `domain/WalkingTest` | the walking maths: taller patients getting longer steps, running reaching further than walking, gait from cadence, distance from steps, calories needing a weight and saying nothing without one, a heavier patient burning more, the effort ladder never going down, pace withheld over too short a distance, a walk that has not started not dividing by zero, negative input, the step counter starting a walk at zero rather than at this morning's count, a phone restart mid-walk, a repeated reading not counting twice, and the weekly totals lining up with the exercise chart's weeks |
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

1. **First launch:** choose ਪੰਜਾਬੀ / हिन्दी (the app switches at once) → **what brings you here** (Next stays disabled until one is picked) → about you (asks for a name only if the account has none, and an empty one shows an error; injury questions appear only for the recovery goal) → **your doctor** (shows the patient's ID) → permissions (only the ones that goal needs; all skippable) → Home.
2. **The plan** (two phones, or one phone and one doctor account): before any doctor, Home and My plan show the
   patient's ID. The doctor adds the patient by ID; the patient accepts. The doctor makes a plan with a mini squat
   (2 sets × 5 reps, 2 times a day), a medicine with two times and a note, and sends it. Reopen Home on the
   patient's phone: a card lists what is new, My plan shows it with the doctor's name, and nothing there can be
   edited. The doctor's screen then says only when it was sent, no longer that it was not picked up. Change the dose and remove the squat: the
   doctor is told what stops before sending, and the patient sees "Changed" and "Stopped".
3. **Home:** shows today's exercises and medicines with check marks, and no steps or calories; tap a medicine to mark it taken; a banner asks for notification permission.
4. **Start exercise:** pick the planned squat → instructions → Start → allow the camera.
   - On the instructions page, the **person** should be squatting on a loop with "Phone at the side"
     under him, and **Listen to the steps** should read the steps aloud (an emulator needs a text-to-speech
     voice installed; without one the page says so and only the beeps are used).
   - Stand back until the banner turns green and the skeleton covers your body.
   - Squat to see the counter, "Set 1 of 2", the red warnings when leaning forward, and a vibration per rep.
   - With the voice on, each rep should be **counted out loud**, a lean should be **spoken** ("Keep your back
     straighter") and the end of a set announced. Turn it off in Settings → Sounds and check the beeps remain.
   - Try one of the new exercises too: **sit to stand** (side view) and **neck side bend** (front view).
   - **Switch camera** works.
   - **STOP – PAIN** ends the session immediately and the summary shows the pain message.
5. **Streak and history:** today's colour changes as you complete things; tap a day and the card under the calendar shows its sessions, pain, medicines, steps and weight.
   - Scroll to **Progress**: after two or more finished sessions of the same exercise there should be a line
     with a dashed target, the first/best angles underneath, and a bar per week. Report "bad pain" after a
     session and check that day gets a red dot under the line.
6. **Progress, lower half:** today's steps, calories (a dash without a weight) and accuracy.
   No step goal and no box to type a step length should be shown. With the goal **Lose weight**, a weight card: type 7.25 and check it is refused.
7. **Walk** (Workout, under Other activities) — **needs a real phone**: the emulator has
   no step-counter sensor, and the screen should say so rather than showing zero.
   - Allow **physical activity** when asked; refuse it once first and check the explanation and the
     **Allow step counting** button come back.
   - Tap **Start** and walk about fifty steps. The step count, distance, time and pace should move.
   - Open Run, Hike, Stairs, Cycling and Meditation: each page has its own name, Cycling and Meditation show no
     steps, and Meditation shows only the time.
   - With a height entered in the profile, the line under the figures should say the distance came from
     your height; clear the height and check it says an average was used instead.
   - With no weight entered, **Calories** should read "Add weight" with a line explaining why, not a zero.
   - Tap **Stop**: the walk is saved, appears under **Recorded today**, and Progress shows the steps.
   - Tap Start then Stop immediately: it should say it was too short to keep and how much is enough (10 steps, or a minute
     for cycling and meditation), and save nothing.
   - Turn the phone sideways mid-walk: the walk must keep running, not restart.
   - Check the walk in **History** on that day, and after two weeks of walks, the **Steps each week** chart.
8. **Reminders:**
   - In Settings, set an exercise reminder 2 minutes from now and wait for the notification.
   - As the doctor, send a medicine time a few minutes ahead, open Home on the patient's phone, then tap **Mark as taken** on the notification.
   - Restart the emulator: the next reminder still comes.
9. **Report:** tap each period and check that the figures and dates change, and pick a first and last day under **Other dates**. Tap the page
   to read it large, then **Share report**. The share sheet opens; on the emulator, try Gmail or Files.
   The steps line and the recorded-walks line should be at the end of the PDF, and each say so if there were none. Days before the plan
   started, with nothing recorded, leave the button switched off.
10. **Settings:** the patient ID is first, and can be shared. My doctor (names the doctor once they have sent a plan; requests, invite, remove), Next visit date (also shown on Home), Report for doctor, Reminders (snooze/test/battery warning), Sounds, Camera, Account, Backup, Family, I'm a family member, Language, Look and text size (animations too), Permissions, **Clear all data** (signs out, back to onboarding, reminders stop, the saved report is deleted).

## 12. Known limitations

- **The spoken coaching depends on the phone.** It uses the voice already installed, and many phones have
  no **Punjabi** voice at all. The app then speaks English rather than mispronouncing Punjabi with an
  English voice, and if there is no voice at all it says so and falls back to beeps. Nothing else changes.
- **The charts need data.** A range-of-motion line needs two days of sessions of the same exercise and side,
  and sessions recorded before M8 have no angle to draw.
- **The step counter needs a real phone.** The emulator has no pedometer, so the whole walking feature can
  only be tried on hardware.
- **Without a linked doctor there is no plan.** The patient can still open and practise any exercise and
  record activities, but nothing is planned or reminded.
- **A new plan is not instant.** There are no push messages: it arrives when the app opens or within about
  two hours, if the phone has internet. A phone that puts the app to sleep can take longer. The doctor sees
  whether it has arrived. Anything urgent needs a phone call.
- **Anybody can sign up as a doctor.** Nothing checks that they are one; the patient compares the ID.
- **Distance and calories from a walk are estimates, not measurements.** Only the steps and the time are
  measured. A step length guessed from a height can be out by a tenth or more, and the calorie figure is a
  MET estimate for an average body. They are honest enough for "am I walking more than last week" and not
  good enough for anything clinical. Like the angle thresholds, these rules deserve a physiotherapist's
  review — in particular the 130 steps-a-minute line between walking and running.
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
- **A deleted doctor's name and account number stay on the plans they sent**, until the patient gets a new plan or deletes their own account. A family member's or doctor's account number also stays on the invite they used.
- The weigh-in history is included in the backup snapshot and encrypted export.
- Home, Medicines and My plan roll "today" over at midnight while the app is open.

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
| Microsoft Rocketbox avatar `Sports_Male_04` | the person in the exercise pictures | MIT |
| JUnit 4 | unit tests | Eclipse Public License 1.0 |

MediaPipe also brings in Guava (Apache 2.0), Flogger (Apache 2.0), Protocol Buffers lite (BSD-3-Clause)
and Google's Android data transport library (Apache 2.0). We exclude MediaPipe's on-device LLM runtime
(`litertlm`), which pose detection does not use. Android's built-in `PdfDocument`, `PdfRenderer`,
`AlarmManager` and `FileProvider` are part of the Android platform and AndroidX.

---

Built step by step in milestones M1–M11 (see `git log`).
