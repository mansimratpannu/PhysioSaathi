<p align="center">
  <img src="docs/images/logo.jpg" alt="PhysioSaathi: your recovery companion" width="640">
</p>

<p align="center">
  <a href="https://github.com/mansimratpannu/PhysioSaathi/actions/workflows/ci.yml"><img src="https://github.com/mansimratpannu/PhysioSaathi/actions/workflows/ci.yml/badge.svg?branch=main" alt="CI status"></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-Apache%202.0-blue" alt="Licence: Apache 2.0"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84" alt="Android 8.0 or later">
</p>

# Physio Saathi

Physio Saathi ("physio companion") is an Android app for patients recovering at home from a fracture, injury or
operation. The doctor sends an exercise and medicine plan to the patient's phone. The phone's camera then counts each
repetition and warns about wrong form, in English, Punjabi or Hindi.

Polytechnic diploma students built it for the Punjab Polytechnics Innovation Challenge 2026–27.

> **Physio Saathi helps you follow your doctor's plan. It does not replace your doctor or physiotherapist.**
>
> This is a student prototype. A physiotherapist has not yet reviewed the exercise angle limits, and a native speaker has
> not yet checked the Punjabi and Hindi text. Both must happen before patients rely on it.

**[Download the latest debug APK](https://github.com/mansimratpannu/PhysioSaathi/releases/download/latest-debug/PhysioSaathi-debug.apk)**
or [build it from source](#build-from-source).

## Features

**For patients**

- **Guided exercises.** 28 built-in exercises, each with written steps and a moving picture of a person doing it.
- **Camera coaching.** The app tracks the body, counts repetitions, times holds and names the mistake, for example "Knee
  too far forward".
- **Spoken feedback.** The phone's own text-to-speech voice counts aloud and reads corrections, because a patient standing
  two or three metres away cannot read the screen.
- **Reminders.** Alarms for exercises and medicines, with a warning when tablets run low. The app never advises taking a
  missed dose late.
- **Progress.** A daily streak, awards, steps, activities, and charts of how far each joint moves over time.
- **Report.** A PDF for the next doctor's visit, with sessions, doses, pain scores and range of motion.

**For doctors and family**

- **Doctors** write and change the plan, see each linked patient's progress, and make the same PDF report.
- **Family members** see a read-only page with today's exercises and medicines.
- Nobody sees a patient's records until that patient invites them or accepts their request.

## Privacy and safety

- **Camera images are never stored or sent.** The app processes each frame in memory on the phone and saves only numbers,
  such as repetitions and angles.
- **Records are saved online by default.** A patient's plan and history go to Cloud Firestore in Mumbai so that they can be
  restored on a new phone. Settings → Backup turns this off or deletes them.
- **No route is kept.** Location is optional and used only while an activity is being recorded. The app stores the distance
  and no coordinates.
- **The app prescribes nothing.** Only the doctor the patient has linked can add to or change the plan.
- **A large STOP – PAIN button** is on screen while repetitions are counted. It ends the session at once and records the
  pain for the report.
- **Our code has no analytics.** MediaPipe, the body-tracking library, includes a Google usage-statistics component that
  [we have not been able to remove](docs/accounts-and-data.md#saving-online).

The full policy is in [PRIVACY.md](PRIVACY.md).

## Install on a phone

You need Android 8.0 or later. CI publishes a new debug APK after every push to `main` that passes its tests.

1. On the phone, open the [latest debug APK](https://github.com/mansimratpannu/PhysioSaathi/releases/download/latest-debug/PhysioSaathi-debug.apk).
2. Open the downloaded file, and allow installs from that app when Android asks.
3. Tap **Install**.

Each new build installs over the last one and keeps the app's data. If Android refuses the update, the installed copy was
signed with a different key. Back up from Settings → Backup before you uninstall it, because uninstalling deletes the data on
the phone.

## Build from source

You need a version of [Android Studio](https://developer.android.com/studio) that supports Android Gradle Plugin 9.5, and
Android SDK Platform 37. Gradle 9.9 runs on Java 25 and downloads it if it is missing.

1. Clone the repository:

   ```bash
   git clone https://github.com/mansimratpannu/PhysioSaathi.git
   ```

2. Open the folder in Android Studio and wait for the Gradle sync to finish. If it offers to install SDK Platform 37, accept.
3. Select a phone or an emulator, and press **Run**. For an emulator, set **Front camera** to **Webcam0** in its advanced
   settings, because exercises are counted only through the camera.

You can also build from a terminal. On Windows, use `.\gradlew.bat` instead of `./gradlew`.

| Command | What it does |
|---|---|
| `./gradlew assembleDebug` | Builds `app/build/outputs/apk/debug/app-debug.apk` |
| `./gradlew installDebug` | Installs the debug build on the connected phone or emulator |
| `./gradlew testDebugUnitTest` | Runs the unit tests, with no phone needed |
| `./gradlew lintDebug` | Runs Android lint |
| `./gradlew connectedDebugAndroidTest` | Runs the database and account tests on a connected phone or emulator |

The committed `app/google-services.json` points at the project's own Firebase. To use a different Firebase project, follow
[FIREBASE_SETUP.md](FIREBASE_SETUP.md), which also covers
[running against local emulators](FIREBASE_SETUP.md#trying-the-app-without-the-live-project). Google sign-in needs one more
setting, described in [GOOGLE_SIGNIN_SETUP.md](GOOGLE_SIGNIN_SETUP.md).

## How it works

```
Camera (CameraX) → 33 body points (MediaPipe) → joint angles → smoothing → rep counter and form checks → screen and voice
```

The exercise engine is plain Kotlin with no Android code, so unit tests can run it on any computer. A repetition counts only
when the joint reaches the target angle and then returns past a separate rest angle, so camera jitter cannot add extra
repetitions.

We ran the engine on 606 repetitions from the public [REHAB24-6](https://zenodo.org/records/13305826) dataset, covering six
of the 28 exercises. It counted all 98 squats and all 88 side arm raises, but only 42 of 107 push-ups.
[The full results](docs/exercise-engine.md#checked-against-labelled-repetitions-rehab24-6) include how often form warnings
were wrong.

| Part | Technology |
|---|---|
| User interface | Jetpack Compose, Material 3, Navigation Compose |
| Body tracking | CameraX, MediaPipe Pose Landmarker (lite model) |
| Storage on the phone | Room, DataStore |
| Accounts and online records | Firebase Authentication, Cloud Firestore |
| Structure | Single activity, MVVM, dependencies wired by hand in `AppContainer.kt` |

## Repository layout

| Path | Contents |
|---|---|
| `app/` | The Android app and its tests |
| `docs/` | Technical documentation |
| `firestore.rules`, `firestore-tests/` | Access rules for online records, and their tests |
| `tools/` | Scripts that make the exercise pictures and run the REHAB24-6 check |
| `server/` | The old backup server, kept for reference. The app no longer uses it |

## Documentation

| Document | Read it for |
|---|---|
| [Architecture](docs/architecture.md) | Project structure and screens |
| [Exercise engine](docs/exercise-engine.md) | Rep counting, the angle limits of all 28 exercises, how to add one |
| [Features](docs/features.md) | Plans, voice, charts, reminders, the report, walking and activities |
| [Accounts, plans and data](docs/accounts-and-data.md) | Login, sending a plan, what is saved online, who can read it |
| [Testing](docs/testing.md) | What the tests cover, and the manual checklist |
| [Known limitations](docs/known-limitations.md) | What the app cannot do yet |
| [Design guide](DESIGN.md) | Colours, components and rules for every screen |
| [Release checklist](RELEASE_CHECKLIST.md) | What remains before a Play Store release |
| [Play Console answers](PLAY_CONSOLE.md), [data safety answers](DATA_SAFETY.md) | Store listing and declarations |

## Known limitations

- The angle limits are placeholders, apart from four return angles that were measured on REHAB24-6.
- Nothing checks that somebody who signs up as a doctor is one. Patients must compare the doctor's ID with the one their
  doctor told them.
- A new plan arrives when the patient opens the app, or within about two hours if the phone is online. Anything urgent needs
  a phone call.
- Many phones have no Punjabi voice. The app then speaks English, or beeps if the phone has no voice at all.
- The camera must see the whole body from the side or front, as each exercise shows. A badly placed phone gives wrong angles.

The [full list](docs/known-limitations.md) has the details.

## Contributing

1. Read [DESIGN.md](DESIGN.md) before you add or change a screen, component, colour or icon.
2. Put visible text in all three `strings.xml` files: `values`, `values-pa` and `values-hi`.
3. Run `./gradlew testDebugUnitTest lintDebug` before you open a pull request.

Corrections from Punjabi and Hindi speakers are especially useful. Machine-drafted strings are marked
`TODO: native speaker check`. Delete the comment once you have checked the line.

## Licence and credits

Physio Saathi is licensed under the [Apache License 2.0](LICENSE). See also [NOTICE](NOTICE).

| Component | Used for | Licence |
|---|---|---|
| Kotlin, kotlinx.coroutines, AndroidX, Jetpack Compose, Room, DataStore, CameraX | The app itself | Apache 2.0 |
| MediaPipe Tasks Vision and the `pose_landmarker_lite` model | Body tracking | Apache 2.0 |
| Firebase Authentication, Cloud Firestore | Accounts and online records | Apache 2.0 for the Firestore SDK. Google's [Android SDK terms](https://developer.android.com/studio/terms) for Authentication |
| Credential Manager, Google ID | Google sign-in | Apache 2.0 for Credential Manager. Google's [Android SDK terms](https://developer.android.com/studio/terms) for Google ID |
| Microsoft Rocketbox avatar `Sports_Male_04` | The person in the exercise pictures | [MIT](licenses/Rocketbox-MIT.txt) |
| Plus Jakarta Sans, Anek Gurmukhi, Anek Devanagari | Fonts | [SIL OFL 1.1](licenses/PlusJakartaSans-OFL.txt) ([Anek](licenses/Anek-OFL.txt)) |
| Material Icons | Icons | Apache 2.0 |
| JUnit 4, Robolectric | Tests | EPL 1.0, MIT |

The [REHAB24-6](https://zenodo.org/records/13305826) dataset (Černek, Sedmidubsky and Budikova, SISAP 2024) is licensed
CC BY-NC 4.0. It was used only to check and tune the engine, and is not part of this repository or the app.
