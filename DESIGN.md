# Physio Saathi design guide

Read this before adding or changing any screen. It says what the app looks like, which Kotlin
pieces draw it, and which rules may not be broken. The look is called Evergreen. The team chose it
in December 2026.

**In one line:** white cards on a pale green-grey page, one deep green card for the thing that
matters most, one family of clean rounded letters, and one clear action per screen.

If this file and the code disagree, `ui/theme/Theme.kt` and `ui/components/Kit.kt` are what
ships. Fix whichever one is wrong in the same change.

---

## 1. Rules that outrank the look

These protect patients. When a mockup conflicts with one, the rule wins.

1. **Solid red means STOP.** Only the STOP – PAIN button and the live form-warning strip are
   solid red blocks (`StatusColors.stopFill`). No ordinary button, badge, tab, chart or heading is
   red. "Remove" and "Clear data" use red *words*, and their confirm step is a dialog.
2. **Text must be readable.** At least 4.5:1 for all text against what is behind it, in both
   themes and inside a deep card. `ThemeContrastTest` checks
   the colour pairs; add a line there when you add a pair.
3. **Big targets.** 48dp minimum for anything tappable, 56dp for main buttons, 72dp for
   STOP – PAIN. Many patients are older, or have unsteady hands.
4. **Colour is never the only signal.** Pair it with a word, a tick or a number.
5. **Never invent a figure or a face.** No heart rate, ratings, community ranks, or stock photos
   of doctors. If the app has not measured it, show a dash or leave it out. In place of a
   portrait, use the moving exercise figure, an initial, or an icon badge.
6. **Three languages, three text sizes.** English, Hindi and Punjabi, each at up to 1.3x. Use
   `heightIn(min = …)` rather than a fixed height for new controls, and let text wrap. Every string goes
   in all three `strings.xml` files.
7. **Icons that navigate have a name.** The open tab shows it; every tab is read out by it.
8. **The doctor's plan comes first.** Home shows only what the doctor asked for today. Steps, calories,
   other activities and weight live under Workout and Progress. Nothing on a patient's screen suggests an
   exercise, or lets them add to or change the plan; when there is no plan, show their ID to give to a doctor.

---

## 2. Colour

Never write a hex value in a screen. Use the tokens.

### Base

| Role | Token | Light | Dark |
|---|---|---|---|
| Page | `colorScheme.background` | `#F1F5F3` | `#0B1110` |
| Card, sheet, dialog, field | `colorScheme.surfaceContainer` | `#FFFFFF` | `#151D1B` |
| Quiet fill inside a card | `colorScheme.surfaceVariant` | `#EBF1EE` | `#222D2A` |
| Main text | `colorScheme.onSurface` | `#10231F` | `#EAF2EF` |
| Secondary text | `colorScheme.onSurfaceVariant` | `#4A5D58` | `#B4C4BF` |
| Ink: main button, selected state | `colorScheme.primary` | `#0E3B34` | `#C9F2DF` |
| Text on ink | `colorScheme.onPrimary` | `#FFFFFF` | `#0A2D27` |
| Soft button, chosen option | `colorScheme.primaryContainer` | `#DDEFE6` | `#1C3A33` |
| Field outline | `colorScheme.outline` | `#70827D` | `#82958F` |
| Divider | `colorScheme.outlineVariant` | `#DAE3DF` | `#2C3936` |

"Ink" in this guide is that `primary`: deep green in light, pale mint in dark.

### Panels

| `PanelTone` | Light | Dark | Use it for |
|---|---|---|---|
| `WHITE` | card colour | card colour | Almost everything |
| `DEEP` | `#0E3B34` | `#0E3B34` | The one card that matters most on this screen |
| `SAGE` | `#DDEFE6` | `#1C3A33` | Something to know or to share: an ID, a plan's status, a dose taken |
| `SAND` | `#F8EEDA` | `#3A3120` | Something that needs attention: a warning, a permission |

**One `DEEP` card per screen, near the top.** Its strength comes from being alone. `Panel` swaps the colours inside
it (`PanelTheme`), so words, buttons, bars and figures use the ordinary tokens there and come out right.
At most one `SAGE` or `SAND` panel should be in view beside it.

### Meaning

`StatusColors` carries meaning and comes in two kinds that must not be swapped.

| Kind | Tokens |
|---|---|
| **Fills**, a block with text on it | `goodFill`, `stopFill`, `infoFill` (white text); `partialFill`, `missedFill` (with `onPartialFill`, `onMissedFill`) |
| **Marks**, words, icons and thin lines | `good`, `warning`, `caution`, `info`, `streak` |

The logo is `R.drawable.logo`, the supplied picture on its own black. Use the file as it is: do not redraw, recolour or
tint it. Its lime green is for the **logo only**. Headings are ink.

---

## 3. Type

One family for each language, bundled, all under the Open Font License (`licenses/`): **Plus Jakarta Sans** for English,
**Anek Devanagari** for Hindi and **Anek Gurmukhi** for Punjabi. Each is one variable file, so every weight is the
real one. Use the `MaterialTheme.typography` styles and do not set
`fontSize` in a screen (the session's across-the-room numerals are the exception).

| Style | Used for |
|---|---|
| `headlineLarge` | Sign-in and setup titles |
| `headlineSmall` | The main fact of a deep card |
| `titleLarge` | Section heading on the page (`SectionHeading`), the name on Home |
| `titleMedium` | Card title, top bar title, the biggest button on a screen |
| `titleSmall` | One row in a list of things that happened |
| `bodyLarge` / `bodyMedium` | Reading text / supporting text |
| `labelLarge` / `labelMedium` | Buttons and pills (16sp) / captions |

The style already has its weight: do not add bold to a title. Bring order with size and with secondary text colour,
not with more weights.

Large English headings are tracked slightly tighter by the theme. Hindi and Punjabi are not:
tightening breaks the joined top line of the letters. Their letters also sit high in the line, so the theme
puts the spare line height above them.

---

## 4. Shape and space

| Thing | Value |
|---|---|
| Buttons, chips, one-line fields, tabs | Full pill |
| Cards and panels | 24dp (`shapes.medium`) |
| Card nested in a panel, exercise figure | 16dp (`shapes.small`) |
| Dialogs and sheets | 28–32dp |
| Page side margin | 16dp (20dp in setup) |
| Between cards | 12dp |
| Between sections | 20–24dp above a `SectionHeading` |
| Inside a card | 16dp |

In light, a card has one wide, very faint shadow (`softShadow`). In dark a shadow cannot be seen, so a card has a hairline
edge. Never draw a second kind of shadow. No gradients, except where the page fades out behind the floating bottom bar.

---

## 5. Components

Use these before writing a new one. They live in `ui/components/`; most are in `Kit.kt`.

| Need | Use | Notes |
|---|---|---|
| Card or panel | `Panel(tone = …)` | Pass `onClick` to make all of it tappable. |
| Top bar | `PhysioTopBar` | Title centred, round white back button, up to two actions. |
| Round icon button | `CircleIconButton` | White circle, 48dp. Always give it a label for screen readers. |
| Icon in a circle | `IconBadge` | 44dp, starts most list rows. |
| A person | `InitialBadge` | Their initial on sage. No stock photos. |
| A medicine | `MedicineRow` | Name, time, then "Total dose: 1" under it. The box to tick, or whether it was taken, on the right. |
| Heading between cards | `SectionHeading` | Ink. Optional short text on the right. |
| Row that opens something | `MenuRow` inside a `Panel` | Badge, words, chevron. `opens = false` leaves the chevron out, for a row that ends in a question. |
| 2–3 views of one thing | `SegmentedPills` | A white capsule with an ink pill that slides to the chosen one. |
| Pick one or several | `ChoicePill` | Replaces `FilterChip`. |
| Pick one, with long words | `RadioOptions` inside a `Panel` | |
| Text entry | `PhysioField`, `PasswordField` | White pill, label stays visible inside. Replaces `OutlinedTextField`. |
| Setup progress | `PagerDots` | With "Step 2 of 6" in words beside it. |
| Warning that can be fixed | `WarningCard` | Sand, with its button. |
| How much is done | `ProgressBar` | Ink on a faint track. Always with the figure in words beside it. |
| A scrolling page | `ScreenColumn` | Side margins, 12dp between cards, room for the keyboard and the tab bar. |
| The page's main button | `BottomActions` in the `Scaffold`'s `bottomBar` | Stays in reach while the page scrolls. |
| Bottom bar | `PhysioTabBar` | Floating white pill. Four tabs: the one you are on is wide and says its name, the others are icons, still read out by name. Drawn once, by `PhysioNavHost`, so it stays still while the pages change. |

### Buttons

| Importance | Composable | Look |
|---|---|---|
| The main action | `Button` | Ink pill, full width, 56dp |
| Any other action | `QuietButton` | Sage pill with ink words. On a sage or sand panel it turns white by itself |
| One of many small choices | `FilledTonalButton` | Soft grey pill, as the pain numbers |
| Way out, or minor link | `TextButton` | Words only |

No outlined buttons: grey words in a thin outline looked switched off. The one over the camera picture is the exception.

One ink button per card, and preferably per screen. Put the main action above the alternative.

---

## 6. Screen recipes

**Tab screen** (Home, Workout, My plan, Progress): `Scaffold` with `PhysioTopBar`, then a
`ScreenColumn` of cards ending in `TabBarSpace`. No back arrow: a tab is not opened from anywhere.

**Home:** the bar is the patient's initial and name with a short line of encouragement over it, and the Settings button. Under it one
line has the date, the level and the streak. Then any notice, one slim row that opens what it is about. Then the
deep card with the next exercise, and today's list.

**Detail screen** (an exercise, medicines): back button and centred title; a deep card with
the main fact; white cards below; main action full width in `BottomActions`.

**A family member:** a `TabBar` with Family and Profile. Family has today by name; everything about the account and who is
followed is on Profile, a settings-like menu with no form on it: linking somebody opens a page. Nothing is said on both.

**A doctor:** the same `TabBar`, with Patients and Profile. The list has nothing about the doctor's own account on it.

**A doctor's patient:** their name in the bar, how old the figures are, then Overview, Progress and Plan as
`SegmentedPills`. Above them a `MenuRow` opens the report, the same screen as the patient's with their name in the bar.
Changing the plan is in `BottomActions` on all three.

**Loading:** say so (`LoadingState`). Never show the empty state before the answer has come.

**List:** badge or figure on the left, name and one supporting line, then a single control on the right. Short rows that only
open something share one `Panel` (patients, today's exercises, a day's events). Items with more in them get a `Panel` each.

**Settings-like menu:** related `MenuRow`s grouped in one white `Panel` under a `SectionHeading`. The
doctor's group comes first. Destructive row last, in a panel of its own.

**Form** (setup, profile, a doctor's plan): `PhysioField`s 12dp apart, label inside each, the error in
words underneath, main button last.

**Record or summary** (profile): white `Panel` of "label … value" lines with thin dividers.

**Empty state:** a `Panel` with an `IconBadge`, one sentence, and the button that fixes it.

**Dialog:** for confirming or a short form only. Name the action on the button ("Remove", not
"Yes").

**Session** (camera): function over style. STOP – PAIN stays full width, solid red and
in the same place in every phase. The count and the countdown are on deep green, large enough to read from across a room. Text over the camera is white on a dark scrim or a status fill.

---

## 7. Charts

- Ink for the patient's own line or bar; `outlineVariant` for what is behind it.
- Green only for "done", gold for "partly" and for pain, always with the number shown.
- Dials: ink arc on a faint track, the figure in the middle. With no goal there is no dial, only the number, large.
- Give every chart a `contentDescription` that says the figure in words.

## 8. Motion

Motion shows what changed or where something went. It never decorates and never makes anybody wait.

- **Only the exercise figure loops**, because the movement is the instruction. It is always the same person
  (`DemoAnimation`, `DemoThumbnail`); do not draw a figure of your own.
- **Pages:** one opened from another slides in from the right and back out again. Tabs fade. Steps of one
  thing (setup, a session's phases, the views of a patient) slide in the order they come (`stepTransition`).
- **Answers to a touch:** a card gives a little when pressed (`pressedScale`), the chosen pill slides, a new
  count pops (`popOn`).
- **Figures:** bars and dials grow once to their value (`growTo`). The number beside them is right from the start.
- **STOP – PAIN never moves**, and is never covered by something that does.
- Use the specs and helpers in `ui/components/Motion.kt`, not a `tween` of your own. They already follow
  `LocalAnimationsOn` and the phone's own setting: with either off, everything is simply there.
- Read an animated value where it is drawn (`graphicsLayer { }`, `drawBehind { }`), not in the composable, or
  the whole card is rebuilt on every frame.

## 9. Light and dark

Light is the default. Dark is a full second theme, chosen in Settings, and uses the same tokens. A colour that
works in one theme and not the other is a bug. `ThemeContrastTest` checks every text pair in both;
add a line there when you add a colour that carries words.

---

## 10. Before you finish a screen

- [ ] Only tokens and kit components: no hex values, `OutlinedTextField`, `OutlinedButton` or `FilterChip`
- [ ] Nothing red except stopping, form warnings, and the words of destructive actions
- [ ] One obvious main action, and at most one deep card
- [ ] Looked at in light, in dark, in Punjabi, and at Extra large text
- [ ] Every tappable thing is at least 48dp and says what it is to a screen reader
- [ ] New strings added in English, Hindi and Punjabi
- [ ] `./gradlew testDebugUnitTest lintDebug` passes
