# Architecture

How the code is organised.

## Project structure

Single-activity app with Jetpack Compose (Material 3), Navigation Compose and simple MVVM:
**Screen (Compose) → ViewModel (StateFlow) → Repository → Room / DataStore**.
Dependency injection is done by hand in `AppContainer.kt`; there's no Hilt.

```
app/src/main/
├─ AndroidManifest.xml          permissions (CAMERA, POST_NOTIFICATIONS, SCHEDULE_EXACT_ALARM,
│                               RECEIVE_BOOT_COMPLETED, ACTIVITY_RECOGNITION), receivers,
│                               FileProvider; INTERNET (login, saved records); step sensors optional
├─ assets/pose_landmarker_lite.task   MediaPipe pose model (~5.8 MB, stored uncompressed)
├─ res/drawable-nodpi/logo.jpg  the logo, as supplied: shown on the sign-in page and as the app
│                               icon (ic_launcher_foreground only sets its size)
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

## Colours

A pale green-grey page, white rounded cards, deep green buttons and one deep green card for what
matters most on a screen. **Light is the default**; Settings → Look and text size also offers dark, or
following the phone. It does not use Android's "dynamic colour", so the same theme looks the
same on every phone. All of it lives in `ui/theme/Theme.kt`, and the shared cards, pills and
fields are in `ui/components/Kit.kt`.

**[DESIGN.md](../DESIGN.md) is the full guide**: read it before adding or changing a screen.

One rule governs the palette:

> **A large block of solid red means STOP.**

The patient must be able to find the pain button without reading the words on it, so no
ordinary button is allowed to be red.

`StatusColors` holds the colours that carry a meaning rather than a style, and they come in two
kinds that must not be swapped:

| Kind | Examples | Why it is that shade |
|---|---|---|
| **Fills**, a solid block with white text on it | `goodFill`, `stopFill`, `infoFill` | Dark, or the white text on top cannot be read |
| **Text, icons and chart marks** on a page, card or panel | `good`, `warning`, `caution`, `info` | Dark in the light theme and light in the dark one, or the words cannot be read |

`ThemeContrastTest` checks every one of these pairs at 4.5 to 1 or better, in both themes.
