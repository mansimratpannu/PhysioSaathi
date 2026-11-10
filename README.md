# Physio Saathi

**Physio Saathi** ("physio companion") is an Android app that helps patients recovering from a fracture,
injury or surgery follow the home-exercise and medicine plan their doctor wrote on paper.
Built by polytechnic diploma students for the **Punjab Polytechnics Innovation Challenge 2026–27**..

> Physio Saathi helps you follow your doctor's plan. It does not replace your doctor or physiotherapist.

| | What it does |
|---|---|
| **Guide** | Shows each prescribed exercise step by step, in English, Punjabi (Gurmukhi) or Hindi. |
| **Check** | Uses the phone camera to track the body, count reps and warn about wrong form ("Knee too far forward"). |
| **Remind** | Alarms for exercises and medicines, plus a medicine tracker. |
| **Motivate** | A daily streak for completing the plan. |
| **Report** | A one-page PDF summary to share with the doctor on WhatsApp before the next visit. |

---

## Contents

1. [Rules we follow: privacy and safety](#1-rules-we-follow-privacy-and-safety)
2. [Build and run on Windows](#2-build-and-run-on-windows)
3. [Project structure](#3-project-structure)
4. [How the exercise engine works](#4-how-the-exercise-engine-works)
5. [The four exercises and their placeholder thresholds](#5-the-four-exercises-and-their-placeholder-thresholds)
6. [Plan, streak, reminders and report](#6-plan-streak-reminders-and-report)
7. [Tests](#7-tests)
8. [Translations](#8-translations)
9. [Manual test checklist (emulator or phone)](#9-manual-test-checklist-emulator-or-phone)
10. [Known limitations](#10-known-limitations)
11. [Open-source libraries and licences](#11-open-source-libraries-and-licences)

---

## 1. Rules we follow: privacy and safety

- **Fully offline.** No backend, no login, no analytics. The app has **no `INTERNET` permission**.
  MediaPipe includes a Google usage-statistics library that asks for internet access; we remove that
  permission in `AndroidManifest.xml` (`tools:node="remove"`), so nothing can ever be sent.
- **No images are stored.** Camera frames are processed in memory and thrown away. Only numbers are
  saved: reps, form warnings, times, pain stops and medicines taken.
- **No cloud backup.** `allowBackup="false"` and `data_extraction_rules.xml` keep the data on the phone.
- **The app never prescribes.** Exercises can only be chosen from the built-in list, with the sets,
  reps and times per day that the patient copies from the doctor's sheet. The app never changes them.
- **Disclaimer on first launch**, repeated in Settings → About and at the bottom of the PDF report.
- **A large "STOP – PAIN" button is always visible during a session.** It ends the session at once and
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
│                               RECEIVE_BOOT_COMPLETED), receivers, FileProvider; INTERNET removed
├─ assets/pose_landmarker_lite.task   MediaPipe pose model (~5.8 MB, stored uncompressed)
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
   │   ├─ Joints.kt               what can be measured (knee angle, trunk lean, …)
   │   ├─ ExerciseDefinitions.kt  the 4 exercises AS DATA + placeholder thresholds
   │   └─ ExerciseEngine.kt       frames in → reps, form warnings, "step back" out
   ├─ pose/          CameraX + MediaPipe: PoseCamera (camera setup), PoseAnalyzer (frames),
   │                 PoseDetector (MediaPipe Pose Landmarker, live-stream mode)
   ├─ domain/        pure rules (unit-tested): Progress (day status, streak), Reminders, Report
   ├─ data/          Room database (db/), DataStore settings (settings/), repositories
   ├─ reminders/     AlarmManager scheduler, notification channels, broadcast receivers
   ├─ report/        PdfReportWriter (A4 PDF), ReportFiles (preview, share via FileProvider)
   ├─ ui/            one folder per screen (Screen + ViewModel) + shared components + theme
   └─ util/          language picker helper, dates, safe intents
```

The build also writes the database layout to `app/schemas/` as JSON. Those files are committed: a future
migration is written against the previous version's layout, and Room checks the migrated database
against the new one.

Screens: **Onboarding** (disclaimer → language → patient details), **Home**, **My plan**,
**Exercise picker → Session** (instructions → camera → summary), **Medicines**, **Streak and history**,
**Report**, **Settings**.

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
arm raise (hip–shoulder–elbow), leg raise (leg against the trunk), and "knee past toes" (as a % of
shin length).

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

## 5. The four exercises and their placeholder thresholds

> **⚠ Thresholds must be reviewed by a physiotherapist before real use.**
> They live at the top of `engine/ExerciseDefinitions.kt`.

| # | Exercise | Phone position | Main angle | One rep = | Form checks (warning shown) |
|---|---|---|---|---|---|
| 1 | Mini squat | side, hip height | knee (hip–knee–ankle) | bend **below 140°**, back **above 160°** | trunk lean > 45° ("Keep your back straighter"); knee past toes > 15% of shin ("Knee too far forward") |
| 2 | Seated knee extension | side, hip height | knee | straighten **above 155°**, back **below 100°** | trunk lean > 30° ("Don't lean back") |
| 3 | Arm raise to the side (shoulder abduction) | front, waist height | hip–shoulder–elbow | raise **above 80°**, back **below 30°** | elbow < 150° ("Keep your elbow straight"); trunk lean > 15° ("Don't lean sideways") |
| 4 | Leg raise to the side (hip abduction) | front, waist height | leg vs trunk | raise **above 25°**, back **below 10°** | trunk lean > 15° ("Don't lean sideways") |

Standing and sitting exercises were chosen because one phone camera sees them well; lying-down exercises are harder.
The leg raise is measured against the **trunk**, not the floor. Because of that, leaning the body cannot "fake" a rep (this is tested).

## 6. Plan, streak, reminders and report

**Plan.** Exercises (from the built-in list) with sets, reps per set and times per day; medicines with
name, dose and times of day. Edits **keep history**: each item has a start and end day. Editing ends the
old version and starts a new one today, so past days and reports keep the plan they really had.

**Sessions.** A session asks for sets × reps. It is **done** when all reps were completed without a
pain stop. Practice sessions (exercises not in the plan) are saved but do not count for the plan.

**Streak.** A day is **complete** when every planned exercise session **and** every scheduled medicine
dose was done. The streak counts complete days in a row up to today. If today is not finished yet, it
counts up to yesterday, so the streak does not "break" in the morning.

**A session.** Start → a five-second countdown while the patient walks back and gets into position, during which nothing is counted → repetitions counted, with a beep on each one and a different note at the end of a set → a 45-second rest between sets → the summary, which asks how much pain there was (none / some / bad).

Throughout, the app records the **furthest the joint moved**: the smallest angle for a bending exercise, the largest for a raising one. That is the patient's range of motion, and it is the number that says whether the treatment is *working*, where the repetition count only says whether the exercises were *done*. It goes on the report beside the counts.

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

**Report.** One A4 page, black and white: patient, doctor, period; per exercise sessions done/planned,
total reps, reps with form warnings, the most common warning and the **best angle reached**; doses
taken/scheduled per medicine; current streak, days missed and **how much pain was reported**; every
pain stop (date, time, exercise); footer *"Generated by Physio
Saathi on the patient's phone. No video is recorded."*. The default period is **since the last doctor
visit**. The app remembers the old date when the patient moves the next-visit date on. Otherwise it uses
the period since the plan started. Long lists shrink to "…and N more" so it always fits one page. The PDF
is English by default (Settings → Report language). **Share on WhatsApp** opens Android's share sheet
through a `FileProvider`, so only that one file is shared, never storage access.

## 7. Tests

`.\gradlew.bat testDebugUnitTest` runs **94 JUnit tests**:

| Test file | What it checks |
|---|---|
| `engine/AngleMathTest` | right angle, straight line, folded joint, order of points, pixels vs normalised coordinates |
| `engine/SmootherTest` | moving average, spike damping, reset |
| `engine/RepCounterTest` | clean reps, half reps, jitter around target and rest, single-frame spikes, INCREASE direction |
| `engine/ExerciseEngineTest` | all 4 exercises on **recorded fake landmark sequences** (`FakePoses.kt` builds geometrically correct poses): good reps, leaning, knee forward, bent elbow, wrong side, low visibility, body leaving the picture mid-rep, noisy recordings, range of motion in both directions |
| `domain/ProgressTest` | complete/partial/missed days, pain stops, sides, plan dates, two identical plan rows sharing their sessions, streak rules, missed days |
| `domain/RemindersTest` | next alarm time, the next few alarm times, which times are scheduled, smart reminder content |
| `domain/ReportBuilderTest` | planned vs done, reps and warnings, practice sessions, medicine versions, pain stops, reported pain levels, best range of motion, default period |
| `data/ConvertersTest`, `util/VisitCountdownTest` | database text converters, "days until next visit" |

Each recorded repetition pauses for a quarter of a second at the top and bottom, as real patients do.
Without that pause, the smoothing delay would hide the last rep.

## 8. Translations

All visible text is in `res/values*/strings.xml`. The language picker (onboarding and Settings) uses
`AppCompatDelegate.setApplicationLocales`. On Android 13+ the choice also appears in the phone's
per-app language settings.

**Every Punjabi and Hindi string was drafted by a machine and is marked with
`<!-- TODO: native speaker check -->`.** Please have a native speaker read each one, fix it, and delete
the TODO comment. Pay special attention to the medical wording (exercise steps, warnings, the pain-stop
message and the disclaimer).

## 9. Manual test checklist (emulator or phone)

1. **First launch:** disclaimer → choose ਪੰਜਾਬੀ / हिन्दी (the app switches at once) → patient details (empty name shows an error) → Home.
2. **My plan:** add a mini squat (2 sets × 5 reps, 2 times a day) and a medicine with two times. Editing and removing should work, and the same exercise on the same side can't be added twice.
3. **Home:** shows today's exercises and medicines with check marks; tap a medicine to mark it taken; a banner asks for notification permission.
4. **Start exercise:** pick the planned squat → instructions → Start → allow the camera.
   - Stand back until the banner turns green and the skeleton covers your body.
   - Squat to see the counter, "Set 1 of 2", the red warnings when leaning forward, and a vibration per rep.
   - **Switch camera** works.
   - **STOP – PAIN** ends the session immediately and the summary shows the pain message.
5. **Streak and history:** today's colour changes as you complete things; tap a day to see sessions and pain stops.
6. **Reminders:**
   - In Settings, set an exercise reminder 2 minutes from now and wait for the notification.
   - Set a medicine time 2 minutes ahead, then tap **Mark as taken** on the notification.
   - Restart the emulator: the next reminder still comes.
7. **Report:** check the preview, change the dates, then **Share on WhatsApp**. The share sheet opens; on the emulator, try Gmail or Files.
8. **Settings:** language, camera, report language, reminder switches/times, **Clear all data** (back to onboarding, reminders stop, the saved report is deleted).

## 10. Known limitations

- **Not yet tried on a real phone by us.** The code was built, lint-checked and unit-tested, but the camera,
  reminders and PDF must be checked on an emulator or phone with the checklist above.
- **2D angles from one camera** depend on where the phone stands: side view for knee exercises, front view
  for raises. A badly placed phone gives wrong angles. That's why the instructions show the phone position.
- **The emulator is slow** for pose detection (it uses your PC's CPU through emulation). Real phones are faster.
- "Today" on Home and in History refreshes when the screen is opened again, not exactly at midnight.
- Thresholds are placeholders and translations are machine-drafted (see above).

## 11. Open-source libraries and licences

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

Built step by step in milestones M1–M7 (see `git log`).
