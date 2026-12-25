# Exercise engine

How the app turns camera frames into counted repetitions and form warnings, and the limits each exercise uses.

## How the engine works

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
so a tilted phone or a patient slumped in a chair cannot change the number. Tipping the whole body
over cannot fake a neck bend either, and a test checks this.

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

## The 28 exercises and their thresholds

> **Thresholds must be reviewed by a physiotherapist before real use.**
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
| 12 | Knee bend lying face down (prone) | side | knee | bend **below 105°**, back **above 160°** | None |
| 13 | Step-ups (advanced) | side | knee | straighten **above 160°**, back **below 115°** | None |
| 14 | Wall push-ups | side | elbow | bend **below 100°**, back **above 150°** † | None |
| 15 | Marching, high knees (advanced) | front | thigh lift, from knee height | lift **above 50°**, back **below 25°** | None |
| 16 | Glute bridge | side | hip (shoulder–hip–knee) | hips up **above 162°**, back **below 145°** | None |
| 17 | Tandem balance (advanced) | front | ankles apart, % of shoulder width | hold: **at most 25%** apart, trunk lean at most 20° | what is missing from the position |
| 18 | Resistance band row | side | elbow | pull **below 100°**, back **above 150°** | None |
| 19 | Side-lying leg raise | front | leg vs trunk | lift **above 35°**, back **below 8°** | None |
| 20 | Wall arm slides | front | hip–shoulder–elbow | slide **above 125°**, back **below 85°** † | None |
| 21 | Standing knee lifts | front | thigh lift, from knee height | lift **above 40°**, back **below 25°** | None |
| 22 | Single-leg balance (advanced) | front | foot height, % of shin length | hold: one foot **at least 15%** higher, trunk lean at most 20° | what is missing from the position |
| 23 | Mini lunge (advanced) | side | knee | bend **below 125°**, back **above 140°** † | None |
| 24 | Chair dips (advanced) | side | elbow | bend **below 105°**, back **above 165°** | None |
| 25 | Standing hip hinge | side | trunk lean | lean **above 40°**, back **below 8°** | None |
| 26 | Plank hold (advanced) | side | hip (shoulder–hip–knee) | hold: hip **at least 160°**, trunk at least 55° from upright, upper arm 50° to 130° from the trunk | what is missing from the position |
| 27 | Step jack (advanced) | front | both arms (hip–shoulder–elbow) and ankles apart, % of shoulder width | together: both arms **above 110°** and feet **over 140%** apart; back: arms **below 30°**, feet **under 110%** | None |
| 28 | Jumping jack (advanced) | front | both arms (hip–shoulder–elbow) and ankles apart, % of shoulder width | together: both arms **above 110°** and feet **over 140%** apart; back: arms **below 40°**, feet **under 120%** | None |

† Measured on labelled videos. See [Checked against labelled repetitions](#checked-against-labelled-repetitions-rehab24-6).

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

### Notes on the exercises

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
