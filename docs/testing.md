# Testing

What the automated tests cover, and what to check by hand before a release. Commands are for macOS and Linux. On Windows, use `.\gradlew.bat` instead of `./gradlew`.

## Automated tests

There are two kinds of test. **Unit tests** (`app/src/test`) need no Android and run in seconds on any
machine. Nearly everything is tested there, which is why the engine, the rules and the walking maths
are written as plain Kotlin. **Instrumented tests** (`app/src/androidTest`) need a device or emulator,
because they open a real SQLite database; they cover the migrations, the saved profile and account deletion.

`./gradlew testDebugUnitTest` runs **813 tests**. The table lists the main files, not all of them. The legacy backup server has **98** Python tests in `server/test_server.py` and `server/test_backup.py`, and the Firestore rules have **42** in `firestore-tests/` ([how to run them](../FIREBASE_SETUP.md#rules-tests)).

| Test file | What it checks |
|---|---|
| `engine/AngleMathTest` | right angle, straight line, folded joint, order of points, pixels vs normalised coordinates |
| `engine/SmootherTest` | moving average, spike damping, reset |
| `engine/RepCounterTest` | clean reps, half reps, jitter around target and rest, single-frame spikes, INCREASE direction |
| `engine/ExerciseEngineTest` | camera-counted exercises on **recorded fake landmark sequences** (`FakePoses.kt` builds geometrically correct poses): good reps, leaning, knee forward, bent elbow, wrong side, low visibility, body leaving the picture mid-rep, noisy recordings, range of motion in both directions |
| `engine/HoldEngineTest` | timed holds: the demo position is accepted, ten seconds count once, leaving it goes back to zero, a flicker does not, nobody in the picture is not timed, and standing, lying flat or feet side by side are refused |
| `engine/Rehab246Test` | counting and form warnings against physiotherapist-labelled videos; skipped unless `REHAB24_DIR` is set ([details](exercise-engine.md#checked-against-labelled-repetitions-rehab24-6)) |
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

`./gradlew connectedDebugAndroidTest` runs **31 tests**. The 16 in `data/db/MigrationTest` cover what happens
when a patient who has been using the app for months installs a new version. The main ones:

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

**They have been run on a real phone.** On 17 December 2026, 27 instrumented tests passed, including a
v3 to v5 upgrade of a real old database (see [RELEASE_CHECKLIST.md](../RELEASE_CHECKLIST.md)). Re-run them on a
phone before a release that changes the database; an emulator needs several gigabytes of
RAM, and a cheap real phone over USB is lighter and is what this app is for anyway.

## Manual test checklist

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
7. **Walk** (Workout, under Other activities). **This needs a real phone.** The emulator has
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
