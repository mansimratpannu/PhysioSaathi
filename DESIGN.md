# Physio Saathi design guide

Read this before adding or changing any screen. It says what the app looks like, which Kotlin
pieces draw it, and which rules may not be broken. The look comes from a doctor-booking UI kit
the team chose in December 2026. We follow its style, not its content: there is no booking,
payment or doctor search in this app.

**In one line:** white cards and soft pastel panels on a pale grey page, near-black ink for text
and buttons, everything rounded, one clear action per screen.

If this file and the code disagree, `ui/theme/Theme.kt` and `ui/components/Kit.kt` are what
ships. Fix whichever one is wrong in the same change.

---

## 1. Rules that outrank the look

These protect patients. When a mockup conflicts with one, the rule wins.

1. **Solid red means STOP.** Only the STOP – PAIN button and the live form-warning strip are
   solid red blocks (`StatusColors.stopFill`). No ordinary button, badge, tab, chart or heading is
   red. "Remove" and "Clear data" use red *words*, and their confirm step is a dialog.
2. **Text must be readable.** At least 4.5:1 for all text against what is behind it, in both
   themes. The kit's pale grey captions fail this, so ours are darker. `ThemeContrastTest` checks
   the colour pairs; add a line there when you add a pair.
3. **Big targets.** 48dp minimum for anything tappable, 56dp for main buttons, 72dp for
   STOP – PAIN. Many patients are older, or have unsteady hands.
4. **Colour is never the only signal.** Pair it with a word, a tick or a number.
5. **Never invent a figure or a face.** No heart rate, ratings, community ranks, or stock photos
   of doctors. If the app has not measured it, show a dash or leave it out. Where the kit uses a
   portrait, use the moving exercise figure, an initial, or an icon badge.
6. **Three languages, three text sizes.** English, Hindi and Punjabi, each at up to 1.3x. Use
   `heightIn(min = …)` rather than a fixed height for new controls, and let text wrap. Every string goes
   in all three `strings.xml` files.
7. **Icons that navigate carry a word.** The kit's bottom bar hides the labels of inactive tabs;
   ours does not.
8. **The doctor's plan comes first.** Home shows only what the doctor asked for today. Steps, calories,
   other activities and weight live under Workout and Progress. Nothing on a patient's screen suggests an
   exercise, or lets them add to or change the plan; when there is no plan, show their ID to give to a doctor.

---

## 2. Colour

Never write a hex value in a screen. Use the tokens.

### Base

| Role | Token | Light | Dark |
|---|---|---|---|
| Page | `colorScheme.background` | `#F2F2F2` | `#141414` |
| Card, sheet, dialog, field | `colorScheme.surfaceContainer` | `#FFFFFF` | `#232323` |
| Quiet fill inside a card | `colorScheme.surfaceVariant` | `#EDEDF0` | `#303033` |
| Main text | `colorScheme.onSurface` | `#1F1F1F` | `#F2F2F2` |
| Secondary text | `colorScheme.onSurfaceVariant` | `#57575E` | `#C4C4CA` |
| Ink: main button, selected state | `colorScheme.primary` | `#393939` | `#F2F2F2` |
| Text on ink | `colorScheme.onPrimary` | `#FFFFFF` | `#1F1F1F` |
| Soft button | `colorScheme.secondaryContainer` | `#E8E8EC` | `#3A3A3D` |
| Field and button outline | `colorScheme.outline` | `#7C7C84` | `#96969D` |
| Divider | `colorScheme.outlineVariant` | `#DEDEE3` | `#434347` |

### Pastel panels

One panel colour per idea. Text on a panel is always the normal ink, never white.

| `PanelTone` | Light | Dark | Use it for |
|---|---|---|---|
| `LAVENDER` | `#EEECFF` | `#34314A` | The one thing to do next; the chosen option |
| `MINT` | `#D9F4F2` | `#1F3D3A` | Measured and going well: steps, hero cards |
| `PEACH` | `#FFEBDE` | `#48342A` | Time and attention: streak, reminders, gentle warnings |
| `BLUSH` | `#FFE8E8` | `#47302F` | Medicines and other care items |
| `WHITE` | card colour | card colour | Everything else |

Most of a screen stays white and grey. Aim for one or two pastel panels in view. The Home tiles
are the exception: four equal tiles, one tone each.

### Meaning

`StatusColors` carries meaning and comes in two kinds that must not be swapped.

| Kind | Tokens |
|---|---|
| **Fills**, a block with text on it | `goodFill`, `stopFill`, `infoFill` (white text); `partialFill`, `missedFill` (with `onPartialFill`, `onMissedFill`) |
| **Marks**, words, icons and thin lines | `good`, `warning`, `caution`, `info`, `streak` |

`StatusColors.brand`, the red of the logo, is for the **logo only**. Headings are ink.

---

## 3. Type

Noto Sans, bundled. The kit uses SF Pro Display, which Apple licenses for Apple platforms only and
which has no Hindi or Punjabi. Use the `MaterialTheme.typography` styles and do not set
`fontSize` in a screen (the session's across-the-room numerals are the exception).

| Style | Used for |
|---|---|
| `headlineLarge` | Home greeting, sign-in title |
| `headlineSmall` | A setup page's title, a patient's name |
| `titleLarge` | Section heading on the page (`SectionHeading`) |
| `titleMedium` | Card title, top bar title, the biggest button on a screen |
| `bodyLarge` / `bodyMedium` | Reading text / supporting text |
| `labelLarge` / `labelMedium` | Buttons and pills (16sp) / captions |

Large English headings are tracked slightly tighter by the theme. Hindi and Punjabi are not:
tightening breaks the joined top line of the letters.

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

Flat: no shadows and no gradients. Cards stand out because they are white on grey. The floating bottom bar is
the one exception: it has a shadow, and the page fades out behind it.

---

## 5. Components

Use these before writing a new one. They live in `ui/components/`; most are in `Kit.kt`.

| Need | Use | Notes |
|---|---|---|
| Card or pastel panel | `Panel(tone = …)` | Pass `onClick` to make all of it tappable. |
| Top bar | `PhysioTopBar` | Title centred, round white back button, up to two actions. |
| Round icon button | `CircleIconButton` | White circle, 48dp. Always give it a label for screen readers. |
| Icon in a circle | `IconBadge` | 44dp, starts most list rows. |
| A person | `InitialBadge` | Their initial on lavender. No stock photos. |
| Heading between cards | `SectionHeading` | Ink. Optional short text on the right. |
| Row that opens something | `MenuRow` inside a `Panel` | Badge, words, chevron. |
| 2–3 views of one thing | `SegmentedPills` | A white capsule with an ink pill that slides to the chosen one. |
| Pick one or several | `ChoicePill` | Replaces `FilterChip`. |
| Pick one, with long words | `RadioOptions` inside a `Panel` | |
| Text entry | `PhysioField`, `PasswordField` | White pill, label stays visible inside. Replaces `OutlinedTextField`. |
| Setup progress | `PagerDots` | With "Step 2 of 6" in words beside it. |
| Warning that can be fixed | `WarningCard` | Peach, with its button. |
| How much is done | `ProgressBar` | Ink on a faint track. Always with the figure in words beside it. |
| A scrolling page | `ScreenColumn` | Side margins, 12dp between cards, room for the keyboard and the tab bar. |
| The page's main button | `BottomActions` in the `Scaffold`'s `bottomBar` | Stays in reach while the page scrolls. |
| Bottom bar | `PhysioTabBar` | Floating white pill. Five tabs, each with its word. My plan is in the middle and lavender. Drawn once, by `PhysioNavHost`, so it stays still while the pages change. |

### Buttons

| Importance | Composable | Look |
|---|---|---|
| The main action | `Button` | Ink pill, full width, 56dp |
| The alternative | `OutlinedButton` | Outlined pill |
| Quiet action | `FilledTonalButton` | Soft grey pill |
| Way out, or minor link | `TextButton` | Words only |

One ink button per card, and preferably per screen. Put the main action above the alternative.

---

## 6. Screen recipes

**Tab screen** (Home, Workout, My plan, Progress, Settings): `Scaffold` with `PhysioTopBar`, then a
`ScreenColumn` of cards ending in `TabBarSpace`. No back arrow: a tab is not opened from anywhere. Home replaces the title with the patient's initial, today's
date and their level.

**Detail screen** (an exercise, medicines): back button and centred title; a pastel hero with
the main fact; white cards below; main action full width in `BottomActions`.

**A doctor's patient:** their name in the bar, how old the figures are, then Overview, Progress and Plan as
`SegmentedPills`. Changing the plan is in `BottomActions` on all three.

**Loading:** say so (`LoadingState`). Never show the empty state before the answer has come.

**List** (exercises, awards, linked people): one white `Panel` per item. Badge or figure on the
left, name and one supporting line, then a single control on the right.

**Settings-like menu:** related `MenuRow`s grouped in one white `Panel` under a `SectionHeading`. The
doctor's group comes first. Destructive row last, in a panel of its own.

**Form** (setup, profile, a doctor's plan): `PhysioField`s 12dp apart, label inside each, the error in
words underneath, main button last.

**Record or summary** (profile): white `Panel` of "label … value" lines with thin dividers.

**Empty state:** a `Panel` with an `IconBadge`, one sentence, and the button that fixes it.

**Dialog:** for confirming or a short form only. Name the action on the button ("Remove", not
"Yes").

**Session** (camera or tapping): function over style. STOP – PAIN stays full width, solid red and
in the same place in every phase. Text over the camera is white on a dark scrim or a status fill.

---

## 7. Charts

- Ink for the patient's own line or bar; pastel or `outlineVariant` for what is behind it.
- Green only for "done", amber for "partly", always with the number shown.
- Dials: ink arc on a faint track, the figure in the middle, no arc when there is no goal.
- Give every chart a `contentDescription` that says the figure in words.

## 8. Motion

Motion shows what changed or where something went. It never decorates and never makes anybody wait.

- **Only the exercise figure loops**, because the movement is the instruction.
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

- [ ] Only tokens and kit components: no hex values, `OutlinedTextField`, `FilterChip` or `StatusColors.brand` heading
- [ ] Nothing red except stopping, form warnings, and the words of destructive actions
- [ ] One obvious main action
- [ ] Looked at in light, in dark, in Punjabi, and at Extra large text
- [ ] Every tappable thing is at least 48dp and says what it is to a screen reader
- [ ] New strings added in English, Hindi and Punjabi
- [ ] `./gradlew testDebugUnitTest lintDebug` passes
