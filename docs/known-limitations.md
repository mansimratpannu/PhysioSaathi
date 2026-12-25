# Known limitations

What the app cannot do yet, and what must happen before patients use it.

- **The spoken coaching depends on the phone.** It uses the voice already installed, and many phones have
  no **Punjabi** voice at all. The app then speaks English rather than mispronouncing Punjabi with an
  English voice, and if there is no voice at all it says so and falls back to beeps. Nothing else changes.
- **The charts need data.** A range-of-motion line needs two days of sessions of the same exercise and side,
  and sessions recorded by the earliest versions have no angle to draw.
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
  review, in particular the 130 steps-a-minute line between walking and running.
- **The all-day step total can put a few steps on the wrong day.** The phone keeps a running count
  and the app reads it every half hour, so steps taken between the last reading before midnight and the
  first after it are credited to the wrong side of it. The alternative, a service watching all day, costs
  battery and puts a permanent notification in the status bar that people swipe away, which would stop
  the counting altogether.
- **The first reading of all adds nothing.** The phone's count may hold days of walking done before the
  app was installed, and crediting that to someone's first day would be a lie on the first screen they see.
- **Instrumented tests are not run by CI.** The migration and other instrumented tests
  ([Testing](testing.md)) have passed on a real phone, including a v3 to v5 upgrade, but CI only compiles
  them. A release that changes the database still needs
  `./gradlew connectedDebugAndroidTest` run on a phone first.
- **The release (R8-shrunk) build still needs proving on a real, budget phone:** camera
  pose, reminders, PDF, Google sign-in and backup/restore after shrinking, not only in the
  debug build. See [RELEASE_CHECKLIST.md](../RELEASE_CHECKLIST.md).
- **2D angles from one camera** depend on where the phone stands: side view for knee exercises, front view
  for raises. A badly placed phone gives wrong angles. That's why the instructions show the phone position.
- **The emulator is slow** for pose detection (it uses your PC's CPU through emulation). Real phones are faster.
- Thresholds are placeholders and translations are machine-drafted (see [Exercise engine](exercise-engine.md) and the README).
- **Linked family/doctor accounts need the Firebase project** set up, rules deployed ([FIREBASE_SETUP.md](../FIREBASE_SETUP.md)) and `app/google-services.json` in the build. The dashboard shows the last backup, never live data.
- **A deleted doctor's name and account number stay on the plans they sent**, until the patient gets a new plan or deletes their own account. A family member's or doctor's account number also stays on the invite they used.
- The weigh-in history is included in the backup snapshot and encrypted export.
- Home, Medicines and My plan roll "today" over at midnight while the app is open.
