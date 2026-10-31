# Physio Saathi

An offline Android app that helps patients follow their doctor's home-exercise and medicine plan
(Punjab Polytechnics Innovation Challenge 2026–27).

> Physio Saathi helps you follow your doctor's plan. It does not replace your doctor or physiotherapist.

The full README (how the exercise engine works, the exercise list, licences) is written in milestone M7.

## Build and run (Windows PowerShell)

Open the folder in Android Studio and press **Run**. From a terminal:

```powershell
.\gradlew.bat assembleDebug        # builds app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat testDebugUnitTest    # runs the unit tests
.\gradlew.bat installDebug         # installs on the running emulator / phone
```

## Progress

- [x] M1: project skeleton, navigation, onboarding, settings, three-language strings
- [x] M2: camera + pose detection with skeleton overlay
- [x] M3: exercise engine with rep counting and form warnings (+ tests)
- [x] M4: plan setup, Room database, session history, streak
- [ ] M5: medicines and reminders
- [ ] M6: PDF report and WhatsApp sharing
- [ ] M7: polish, app icon, full README
