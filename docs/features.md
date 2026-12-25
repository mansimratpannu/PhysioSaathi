# Features

What each part of the app does and why it works that way. Accounts, the doctor's plan and online records are in [Accounts, plans and data](accounts-and-data.md).

## The plan, sessions, reminders and report

**Plan.** Written by the doctor ([how it arrives](accounts-and-data.md#how-a-plan-reaches-the-patient)) and read by the patient under **My plan**. Exercises (from the built-in list) with sets, reps per set, times per day and, for a timed hold, how many seconds, with a small moving picture beside each. Medicines with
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
at all, which is when the app has something to say. A beep can only mean "something happened".
Many of our patients are also elderly or read little, so for them speech is not a convenience but the only
channel that works. The instructions page has a **Listen to the steps** button for the same reason.

The spoken language follows the app, falling back to the same language without a country and then to
English. Whichever one the phone can actually pronounce decides the language of the **words** too, because
an English voice reading Punjabi text is unintelligible. A correction is repeated at most once every five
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
25 pictures for each exercise by [tools/demo-figure](../tools/demo-figure/README.md). Nothing is downloaded or
drawn in 3D on the phone. If a threshold changes, `DemoPicturesTest` fails until the pictures are made again.

**Charts.** The history screen draws two: **how far the joint moves**, one line per exercise and side with
a dashed line at the angle the plan asks for and a ring on any day pain was reported, and **exercises done
each week**. One session's angle means little by itself. Fifteen reps a day for three weeks with a knee that
still will not bend past 150° means the exercises were *done* and the treatment is *not working*, and the line shows that. Better is always drawn **higher up**, whichever way the joint moves, so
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

## Walking and running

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
| **Calories** | MET value for the speed × weight in kilograms × hours. **No weight, no figure.** The screen asks for the weight instead of printing a guess. |

The height and weight are the ones setup asks for ([setup](accounts-and-data.md#what-setup-asks)), and can be changed in the profile.

Gait is decided **before** the step length, from cadence, which needs no step length at all. Doing it the
other way round would be circular: the step length depends on whether they are running, and the speed
used to tell depends on the step length.

### How distance is measured

Cadence decides the gait, not speed, because a short patient and a tall one run at very different speeds but turn
their legs over at a similar rate.

Steps cannot measure cycling: the pedals turn, the body does not bob, and the step counter sees nothing. So the
app asks for location to measure distance. A location history is a record of everywhere somebody has been, so
the app limits what it listens to and what it keeps:

- Listening happens **only between Start and Stop**, in a foreground service with a visible
  notification. There is no `ACCESS_BACKGROUND_LOCATION`, and nothing starts at boot.
- **No coordinates are stored anywhere.** `RideTally` holds one previous fix in memory to measure the
  next hop against, and keeps a running total. `WalkEntity` has no latitude or longitude column, and
  the saved records have none either.
- It is optional. Refused, a walk falls back to steps and height exactly as before, and a ride falls
  back to a distance the rider types in.

`domain/Walking.kt` records which of the four it used in `DistanceSource`, so the screen can say
whether a figure was measured, worked out from steps, typed in, or absent. The app never shows an
estimate as though it were a measurement.

GPS is noisy in a way a pedometer is not, and `location/RideDistance.kt` is where that is handled: a
fix the phone says could be out by more than 25 m is discarded, movement under 6 m is treated as a
still phone wandering, and a hop over 250 m is a bad fix rather than a sprint. Those thresholds are
placeholders like every other threshold in this app.

### The step counter

`steps/StepSensor.kt` reads `TYPE_STEP_COUNTER` if the phone has it, `TYPE_STEP_DETECTOR` if not, and
reports **no sensor** if neither. Plenty of cheap phones have neither, and the screen then says so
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

- **The page of the activity:** the live figures, today's count, and what was recorded of that activity
  today (each can be deleted).
- **Progress:** today's steps. **There is no daily step goal anywhere in the app:** it counts whatever
  the patient walks and judges none of it. How much to walk is for their doctor to say.
- **History:** the steps and distance on the day you tap, and a **Steps each week** chart in Progress,
  scaled to the patient's own best week rather than to a target, because the question that chart answers
  is whether they are walking more than they were.
- **The PDF report:** one line with every step the phone counted (total, average, highest day; a day with
  no count is left out of the average, not counted as zero), and one with the recorded walks, steps, distance and calories over the period, under
  *Days and walking*. "Recorded walks: none" when there were none, so its absence is on the record too.

## Counting all day, and what else can be recorded

**All day, with no notification.** The step counter inside the phone runs whether or not anything is
listening, and reports a total since the phone last started. So the app does not watch: it reads that
total when it is opened, while an activity is being recorded, and on a repeating alarm every half hour,
and keeps the differences (`steps/DailySteps.kt`, maths in `domain/Activities.kt`). There is no foreground
service and nothing in the status bar.

Three cases make that safe, and each has a test:

| Reading | What is added | Why |
|---|---|---|
| The first one ever | Nothing | The total may include walking done before the app existed |
| Lower than the last | The new total itself | The phone restarted and its count began again |
| Anything else | The difference | The ordinary case |

Because a repeat reading adds nothing, it is safe to sample as often as we like. Opening
the app is itself a reading, so someone who checks their total through the day gets a better one than
the alarm alone would give.

**Six activities.** `domain/Activities.kt` splits them by what a pedometer can measure:

- **Step-based:** walk, run, hike and stairs. Steps are measured. Hiking and stairs carry their own effort figure,
  because speed understates a slope.
- **Time-based:** cycling and meditation. The app records the time and estimates the energy from a published figure for
  the activity. A ride's distance comes from location, or the rider types it in. Without either, none is shown.

The app never overrules the person: the history row says what they chose, not what the cadence guessed.
The measured `gait` is still worked out separately, because it decides the step length, and somebody's
legs are a better guide to that than their label.

**The day's total already includes recorded activities**, because the phone counted those steps too. The
screen says so, so nobody adds the two together.

## Figures stored, not recomputed

A saved walk keeps the distance, the calories and the step length that were used **at the time**. A patient
who corrects their weight next month must not have last month's walks quietly rewritten underneath them,
and a doctor comparing the report with what the patient remembers seeing should find the same numbers.

The `walks` table is database **version 3**, added by `MIGRATION_2_3`, which creates one new table and
changes nothing else: a patient upgrading keeps every session, dose and plan row they had.

## Breathing

People hold their breath when they strain, almost always without noticing. Bearing
down against a closed throat drives blood pressure up sharply. That matters for the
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
correction is being spoken. A correction is about doing the exercise safely, and two voices
over each other leave the patient with neither. Can be turned off in Settings.

## Awards

Awards are personal, never a leaderboard: 24 awards in Bronze/Silver/Gold
tiers (streaks to 90 days, sessions/reps milestones, perfect weeks, medicine
streaks, movement personal bests, pain easing, comeback after
a break, variety, early bird, active days) plus levels. Pain-stopped sessions
are never penalised, a bad week never takes an award away, and they travel in
the backup. In Progress, tapping a calendar day selects it and the
"Details for this day" button opens that day in full (exercises and pain,
medicines, walks/steps, weight, awards earned that day).
