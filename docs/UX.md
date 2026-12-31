# UX and UI specification

| Field | Value |
|---|---|
| Document | `docs/UX.md` |
| Version | 1.1.0 (2026-10-07; aligned with D13-D16, the revised F11, F21-F27 and the cross-document resolutions C37-C65) |
| Status | Draft for implementation (M1 onward) |
| Source of truth | `docs/DECISIONS.md` (D1-D16, F1-F27, C1-C65). Where this document and DECISIONS.md disagree, DECISIONS.md wins and this document is the one that is wrong. Where DECISIONS.md section 3.1 names another document as the owner of a topic (for example ALGORITHMS_PLANNING for the `ui.*` functions, C53; ANDROID for platform behaviour, C54; DATA_MODEL for stored vocabularies, event names and column names, C38, C39, C55), this document references the owner instead of restating it. |
| Research inputs | `docs/research/ux_ui.md` (primary), `planning.md`, `challenge_engine.md`, `load_prescription.md`, `tech_stack.md`, `exercise_selection.md`, `data_model.md`, `critique.md` |
| Readers | The user (product owner) and future Claude Code sessions that implement the app and periodically review its algorithms |

This document specifies everything the user sees and touches: design principles, information
architecture, every screen and bottom sheet (purpose, content, states, actions, wireframe, empty /
error / offline behaviour, and which engine module feeds it), the visual system, haptics, audio,
accessibility, copy rules, the display side of the deterministic UI functions (`ui.*` modules, whose
logic is specified in `docs/ALGORITHMS_PLANNING.md` section 19, C53), the user-visible behaviour of the
platform controllers for the rest timer and hold timer (whose mechanics `docs/ANDROID.md` owns, C54),
and the telemetry events the UI emits into `session_events` (C24; event names follow the DATA_MODEL
section 9.8.1 registry, C39).

It does **not** specify the training algorithms themselves. Where a screen shows an algorithm's
output, this document names the module id from the registry (for example `today`, `rx`, `rest`,
`challenge.plan`) and lists, in section 22, exactly which fields the UI expects from it. If an
algorithm specification does not provide such a field, that is an interface gap and is listed in
the Open issues section.

## Contents

1. Conventions used in this document
2. Design principles
3. Information architecture and navigation
4. Visual design system (tokens, typography, spacing, shape, icons, motion, dark mode, contrast, font scale)
5. Number, unit, date and language formatting
6. Interaction components and patterns (steppers, chips, keypad, snackbar, sheets, haptics, audio)
7. Global states: sync, offline, safety banners, permission warnings, errors
8. Screens: onboarding
9. Screens: Today
10. Screens: Week
11. Screens: Live Session (full-screen flow), including the rest timer
12. Screens: Session Summary
13. Screens: Exercises (catalog)
14. Screens: Challenges, Challenge setup, Test-day wizard
15. Screens: You
16. Bottom sheets (Why, Pain, Readiness, Skip, Swap, Add exercise, Keypad, Weigh-in, Change, Day, Calendar event, Notes, Finish, Set edit)
17. Warnings UI (UI-10 display policy)
18. Notifications and reminders catalogue
19. Deterministic UI functions (`ui.todaycard`, `ui.prefill`, `ui.reasonchips`, `ui.prompts`, `ui.volumebars`, `ui.warndisplay`, `ui.progress`: references to ALGORITHMS_PLANNING section 19 plus display details) and platform controllers (rest timer, hold timer, telemetry writer)
20. Telemetry event catalogue (when the UI emits each `session_events` type of the DATA_MODEL registry, and the UI-originated `challenge_events`)
21. Screen to module map
22. Interfaces the UI requires from engine modules
23. Accessibility
24. Copy guidelines
25. Golden fixtures and tests (the real week of 2026-10-05 to 2026-10-11, plus DST end 2026-10-25)
26. Open issues
27. Implementation notes for Claude Code
28. Screens: Train together

---

## 1. Conventions used in this document

**Evidence grades.** Every constant and every design rule that rests on evidence carries one of:
`strong`, `moderate`, `weak`, `expert-opinion`, `engineering-fact`. A constant that is a guess or a
convention is marked **tunable** and the table says which logged data would tune it.

**Constant keys.** Constants of the deterministic UI functions live in the versioned params JSON
under the key `<module>.<constant>` with a lower snake_case constant name (C41), for example
`ui.todaycard.close_rel`; they are registered in ALGORITHMS_PLANNING section 23.19 (C53). Constants of
the platform controllers (rest timer, hold timer, telemetry writer, reminders) are not engine
parameters because they never change a recommendation; they live in `:app` `PlatformConfig`, outside
`params_hash`, are logged in event payloads and are versioned through `app_version` (C54; register in
ANDROID section 25).

**Module ids.** Module ids are exactly those of the registry: `clock`, `load`, `bodyweight`,
`calendar.classify`, `safety`, `challenge.cds`, `challenge.fitexpr`, `challenge.enrollment`,
`challenge.eca`, `challenge.materialize`, `challenge.plan`, `challenge.contract`,
`challenge.calendar`, `setcredit`, `readiness`, `rircal`, `rcm`, `sse`, `fatigue`, `hold`, `stall`,
`targets`, `runs`, `allocator`, `today`, `weekplan`, `catalog`, `pref`, `elig`, `select`, `order`,
`substitute`, `rotate`, `time`, `injury`, `rx`, `warmup`, `rest`, `reason`, `autoreg`, `warnings`,
`ui.todaycard`, `ui.prefill`, `ui.reasonchips`, `ui.prompts`, `ui.volumebars`, `ui.warndisplay`,
`ui.progress`, `tuner`, `sim`, `replay`. Each is versioned `id@semver`, all start at `1.0.0`.

**Mapping of the UX research lens ids (UI-01 ... UI-12) to registry modules.**

| Lens id | What it was | Where it lives now |
|---|---|---|
| UI-01 | Today verdict composer + reason chips | `ui.todaycard`, specified in ALGORITHMS_PLANNING section 19.1 (C53); display details in 19.1 here. It does not re-threshold rest advice; it reads `today`'s verdict `TRAIN / REST_SOFT / REST_HARD` and uses the relative close margin `ui.todaycard.close_rel` = 0.10 (C53). |
| UI-02 | Time-budget trimming | `time` (TIME-1) executes the tier order (C19; ALGORITHMS_PLANNING section 17.7). The UI only offers the chips. |
| UI-03 | Rest timer state machine | Platform controller `RestTimerController` in `:app`; behaviour owned by ANDROID section 12 (C54), user-visible behaviour in 19.8. Durations come from `rest` (REST-1, C18). |
| UI-04 | Prefill, snapping, steppers | `ui.prefill`, specified in ALGORITHMS_PLANNING section 19.7 (C53); display details in 19.2. |
| UI-05 | Reason chips, skip/defer | `ui.reasonchips`, specified in ALGORITHMS_PLANNING section 19.2 (C53); display details in 19.3. Reason semantics belong to `reason` (REASON-1, C16). |
| UI-06 | In-session suggestion trigger | Inside `autoreg` (AUTO-1 + UI-06 trigger, C16), for general items only (C46). The UI only renders the card. |
| UI-07 | Prompt budget | `ui.prompts`, specified in ALGORITHMS_PLANNING section 19.3 (C53), with F15 values; display details in 19.4. |
| UI-08 | Calendar classifier + matcher | `calendar.classify` (C20) and `challenge.calendar`. The UI renders and corrects. |
| UI-09 | Weekly volume bars | `ui.volumebars`, specified in ALGORITHMS_PLANNING section 19.4 (C53), reading `setcredit` (C6) and `targets` (C14); display details in 19.5. |
| UI-10 | Warning display policy | `ui.warndisplay`, specified in ALGORITHMS_PLANNING section 19.5 (C53), reading the single `warnings` engine (C14); display details in 19.6. |
| UI-11 | Progress charts + PR detection | `ui.progress`, specified in ALGORITHMS_PLANNING section 19.6 (C53), reading `sse` (C4) and engine-logged per-set e1RM (C3); display details in 19.7. |
| UI-12 | UI telemetry logger | Platform `TelemetryWriter` writing `session_events` (C24; no `ui_event` table; event names from the DATA_MODEL section 9.8.1 registry, C39). |

**Screen ids.** Every screen and sheet has an id that is written into the `screen` field of every
telemetry event: tabs `today`, `week`, `exercises`, `challenges`, `you`; flows `onboarding.<step>`,
`session.live`, `session.summary`, `test.wizard`, `challenge.setup`; sub-screens such as
`exercises.detail`; sheets `sheet.<name>`.

**Wireframes** are ASCII, drawn for a 393 x 873 dp portrait phone (a typical Xiaomi / OnePlus /
Oppo 1080 x 2400 panel, D2). Symbols: `( - )` / `( + )` steppers, `[ x ]` buttons or chips, `(i)`
info / Why, `:` overflow menu, `v` minimise or collapse, `>` navigate, `*` planned, `o`
recommended, `v` (in lists) done, `x` blocked, `-` rest, `T` test day, `!` advisory, `!!` safety.

---

## 2. Design principles

The user asked for a "very clean" UI. In this app "clean" has a precise meaning: on every screen the
user can tell within one second what the single most important thing is and where to tap for it,
and nothing on the screen is decoration.

| # | Principle | Concrete rules | Evidence | Source |
|---|---|---|---|---|
| P1 | One primary action per screen | Exactly one filled (primary) button or one primary chip row per screen. Everything else is tonal (`raised`), outlined or text. Live Session: the primary action is the RIR chip row (D9). Today: "Start ...". | expert-opinion | M3 guidance; Hick's law |
| P2 | One accent per screen | The periwinkle accent (D31) marks the one primary action and progress. Amber (advisory) appears only when there is advice. Red (safety) appears only when there is a safety state. No colour is ever decorative and colour never carries meaning alone (always icon + text). | expert-opinion; WCAG 1.4.1 | F16; ux_ui visual spec |
| P3 | Thumb zone | Every in-gym action sits in the bottom 40 % of the screen. The top of the screen shows passive information only (titles, progress, the exercise list). Bottom-centre is easiest to reach; top corners are hardest. | moderate | Hoober 2013 (1,333 observations: 49 % one-handed, 36 % cradled) |
| P4 | Big targets in the gym | Minimum 48 x 48 dp everywhere with 8 dp between targets. Primary in-session controls 56-64 dp (steppers 64 dp, RIR chips 64 dp tall). One exception outside the gym: the keys for a friend code (28.2). | moderate | Parhi, Karlson & Bederson 2006: 9.2-9.6 mm thumb targets = 58-60 dp; WCAG 2.5.8 |
| P5 | Wet and sweaty fingers | No precision gestures: no swipe-to-complete, no swipe-to-delete, no tiny icons. A second tap within 300 ms on the same control is ignored. Controls that appear in the place where the user just tapped ignore input for 500 ms (input guard). | moderate | RainCheck (Wobbrock lab, ICMI 2018): wet-touch filtering improved accuracy 47.9 % |
| P6 | Undo instead of confirm | Actions are applied immediately and offered for undo in a snackbar (6 s default, 10 s for session-level actions). Confirmation dialogs are used only for: abandoning a challenge, deleting a custom exercise that has history, signing out, and discarding an unsynced local database. | expert-opinion | ux_ui; Material guidance |
| P7 | Layered explanations (F19) | Layer 1: at most 3 reason chips inline. Layer 2: the Why sheet (numbers, rule id, module version, evidence grade, citations, "use mine anyway" / "use suggested"). Layer 3: trace export for Claude Code reviews. Nothing more is ever shown inline. | moderate | Tintarev & Masthoff 2012; Laato et al. 2022 |
| P8 | Honest about evidence | Every claim is labelled with its evidence grade. Coach heuristics are called heuristics. Preprints are called preliminary. No "science says". | expert-opinion | C29; critique UNSUPPORTED list |
| P9 | The user's preference wins, safety always wins | Evidence conflicts produce a non-blocking warning with a one-tap "use suggested" (D10). Safety rules are always enforced and are shown in red with the rule that enforced them. General (non-challenge) mid-session load changes are suggestions, never automatic (D10, C16). The in-session rules of the user's approved challenge are the exception: they change the remaining sets immediately and show "Rule: ... · Undo" (D14, C46). The user's approved challenge rules also win over the generic load-jump caps; the excess is shown as a non-blocking warning (D13, C45). | (decision) | D10, D13, D14, C16, C33, C45, C46 |
| P10 | Never block logging | The phone database is the source of truth (F4). Nothing in a session ever waits for the network, the calendar or an engine computation. If the engine fails, the user can still log an empty session. | engineering-fact | F4, C23 |
| P11 | Precedence is visible | When messages compete for space they are ordered safety > challenge > the user's hard constraints > general advice, the same precedence the pipeline uses. | (decision) | Pipeline order L1-L8 |
| P12 | Determinism | Everything the UI decides (ordering of chips, card state, which banner shows) is a pure function of logged inputs and versioned constants, so a review can replay exactly what the user saw. | engineering-fact | C22, C24, C30 |
| P13 | Calm motion | Standard M3 springs. Expressive bounce only on two moments: set logged and challenge gate achieved. Honour "remove animations". | moderate | Google M3 Expressive research (restraint in utility contexts) |
| P14 | Ask little, ask once | At most 6 taps per session outside set logging (F15). Prompts that the user keeps skipping are shown less often, except safety prompts. | strong (that subjective measures are useful); expert-opinion (the budget) | Saw, Main & Gastin 2016; Foster 2001; F15 |
| P15 | Defaults first, little text (D35) | A screen asks only for what has no sensible default; optional inputs and tuning sit behind a collapsed "More" or "Customize" row (`MoreSection`). Helper text is at most one short line and never repeats what the screen already shows. User-visible text never shows decision, rule or proposal ids, raw codes or engine terms; those stay in the Why sheet layer 2 (P7) or the trace export. Where a wireframe in this document shows longer text, P15 wins. | (decision) | D35 |

---

## 3. Information architecture and navigation

### 3.1 Destinations

Five bottom-navigation destinations (the floating Bento navigation tile of 4.3, icon + label, at most
five destinations):

| Tab | Id | Question it answers | Main content |
|---|---|---|---|
| Today | `today` | "Do I train today, and what?" | Today card (verdict, primary option, alternatives, time-budget chips, Start), home habits checklist, week strip, prompts such as weigh-in |
| Goals | `goals` | "Am I hitting my weekly muscle targets?" | Muscle volume bars per group (done, planned, target), group sheet with contributions and the Why, week arrows (this and past weeks), link to the muscle goals |
| Plan | `plan` | "What does my week look like?" | Calendar grid of recommended vs planned sessions, challenge / blocked / rest reasons, Plan it, app-written event markers, adopt, day sheet; a vertical pinch zooms the hours |
| Exercises | `exercises` | "What have I done, and what else is there?" | Exercises the user has logged ("Done" chip, on by default; off shows the whole catalog), search and filters, exercise detail (muscle map, preference, history, loading, alternatives), custom exercise creation |
| Settings | `settings` | "How am I progressing, and how is the app set up?" | Progress, History, Challenges (library, active dashboard, rules, history, tests, pause/resume/abandon), Friends (28.2), Preferences, Equipment, Calendars, Rest and alerts, Prompts, Data and sync, Account |

D114 (2026-11-10) replaced the earlier Today, Week, Exercises, Challenges, You tabs: Week was split into Goals (its
volume bars, 10.8) and Plan (the rest of section 10), You was renamed Settings, and the Challenges library (14.1)
is a screen opened from Settings. Sub-screens of Settings keep their `you.*` ids.

Full-screen flows hide the navigation bar:

| Flow | Id | Entered from | Exits to |
|---|---|---|---|
| Onboarding | `onboarding.*` | First launch; "Redo setup" in You | Today |
| Live Session | `session.live` | Today Start; Week day sheet Start; Change sheet; session notification; mini-bar | Session Summary (finish), Today (abandon or minimise) |
| Session Summary | `session.summary` | Finish in Live Session | Today |
| Test-day wizard | `test.wizard` | Today on a test day; Challenges dashboard "Log test day" | Challenges dashboard (recalculation report) |
| Challenge setup | `challenge.setup` | Challenges library; onboarding last step | Challenges dashboard |

### 3.2 Navigation graph

```
                 +-------------------- Onboarding (first run) --------------------+
                 v                                                                 |
+--------+  +--------+  +-----------+  +------------+  +------+                    |
| Today  |  | Week   |  | Exercises |  | Challenges |  | You  |   bottom nav       |
+---+----+  +---+----+  +-----+-----+  +-----+------+  +--+---+                    |
    |           |             |              |            |                        |
    | Start     | day sheet   | detail       | dashboard  | Progress / History /   |
    v           v             v              v            | Preferences / ...      |
+-----------------------+  +----------+  +-------------+  |                        |
| Live Session (full)   |  | Custom   |  | Rules /     |  +-> Session detail (edit)|
|  - minimise -> mini-bar  | exercise |  | History /   |                           |
|  - Finish -> Summary  |  +----------+  | Tests       |                           |
+-----------+-----------+                +------+------+                           |
            v                                   | Log test day / Setup            |
   +------------------+                         v                                  |
   | Session Summary  |               +--------------------+   +----------------+  |
   +------------------+               | Test-day wizard    |   | Challenge setup|<-+
                                      +--------------------+   +----------------+
Sheets (modal, any screen): Why, Pain, Readiness, Skip, Swap, Add exercise, Keypad, Weigh-in,
Change, Day, Calendar event, Notes, Finish, Set edit.
```

### 3.3 Mini-bar while a session is minimised

When the Live Session is minimised (chevron `v` top-left, or system back from the Live Session),
a persistent mini-bar sits directly above the navigation bar on every tab:

```
+-------------------------------------+
| * Session A    32:10   Rest 1:42  > |   56 dp raised tile, whole bar = tap target
+-------------------------------------+
| Today  Week  Exercises  Chall.  You |
+-------------------------------------+
```

* Left: a filled dot in the accent colour (a session is running) and the session name.
* Centre: elapsed session time (counts up, from the session's start Instant).
* Right: rest countdown if a rest timer runs; "+0:23" in advisory colour when overtime; nothing
  when no timer runs.
* Tapping anywhere on the bar returns to the Live Session at the current set. The current set is on the
  exercise the user was on when they left the screen (D112: stored on the phone at every focus change); without
  one, the exercise of the last logged set while it has sets to do, else the first open exercise.
* The bar is not dismissable while the session is in progress; it disappears on finish or abandon.

### 3.4 Back behaviour, deep links, restoration

* System back on a tab returns to Today; on Today it leaves the app (session keeps running in the
  foreground service).
* System back in Live Session minimises it (it never ends a session). Predictive back animation is
  the standard one.
* There are no deep links (C54). Notification taps, notification actions that open the app and the
  `AlarmClockInfo` show-intent open `MainActivity` with one string extra `route` whose value is an
  **internal route name**; ANDROID section 7.4 owns the parser and the mapping to Navigation3 keys. The
  names look like URIs but are not deep links: no intent filter declares the `fitapp` scheme, nothing is
  exported and the strings never leave the app. An unknown route opens Today. Route names used by this
  document (as in ANDROID section 7.4):

  | Route name | Opens |
  |---|---|
  | `fitapp://session/current` | Live Session at the current set (`LiveSessionKey`); Today if no session is in progress |
  | `fitapp://session/current/rest` | Live Session with the rest card in focus |
  | `fitapp://today` | Today |
  | `fitapp://habit/<habit_id>` | the home mini-session screen of that habit (`HabitSessionKey`); the `kind = home` session starts when the user taps Start there |
  | `fitapp://challenge/<enrollment_id>/test` | the test-day wizard |
  | `fitapp://you/data` | You > Data and sync (sync problems) |
  | `fitapp://challenge/<enrollment_id>` | the Challenges dashboard (`ChallengeDetailKey`), used by N-PROGRAM, N-SAFETY and N-CELEBRATE (section 18) |
  | `fitapp://visit/<visit_id>` | the page of that visit with a friend (28.4 to 28.6), used by the notifications of 28.8 |
* Process death: the session, every logged set and the rest timer's absolute end time are persisted
  on every change. On relaunch with a session in progress, the app opens straight into Live Session
  at the current set; the rest timer resumes (or shows overtime if its end time has passed), and the
  event `session_restored` is emitted (section 20). When a notification opened the app, the page it
  asks for lies on top, and Back leads to the session. Without a relaunch a session that was minimised
  stays minimised when a notification opens another page.
* A page is never open twice. When a notification or a button asks for a page that lies below another one,
  that page comes up, so Back does not lead to the same page again.
* The selected tab, scroll positions, open filters and unsent drafts (notes) are kept in saved
  state. Unsaved drafts never block anything.

### 3.5 Global elements

| Element | Where | Shown when |
|---|---|---|
| Safety banner (red) | Top of Today, Week, Challenges, Live Session | A SafetyState is active (pain protocol, injury mode) or a safety warning is unacknowledged (section 7.3). |
| Sync status chip | Top-right of Today header and You > Data and sync | Only when something is wrong or pending for long (section 7.1). Hidden when all is fine. |
| Offline indicator | Same chip | Device offline and the outbox is not empty. |
| Permission warning row | Top of Today; inside Live Session header as an icon | Notifications, exact alarm, battery optimisation or calendar permission missing (section 7.4). |
| Mini-bar | Above the navigation bar | A session is minimised. |
| Disclaimer | Pain sheet, injury banners, onboarding, You > Account | Always present in those places: "This app does not give medical advice." (C33) |

---

## 4. Visual design system

### 4.1 Colour tokens (D31)

The app is dark only and uses the "Bento" palette the user chose from four mock directions (D31,
2026-10-11). The colours are constants in `ui/theme/Color.kt`; the Material 3 colour scheme is mapped
onto them so that stock components (dialogs, menus, bottom sheets, text fields, switches, checkboxes)
match the Bento components. There is no dynamic colour.

| Token | Value | Use |
|---|---|---|
| `ground` | `#0B0D12` | Screen background, window background |
| `tile` | `#151922` | Tiles, bottom sheets, dialogs, the navigation bar |
| `raised` | `#1E2330` | Inner tiles, stepper buttons, chips and tonal buttons, the current exercise row, menus |
| `line` | `#2A3040` | Dividers and decorative outlines (never the only boundary of a control) |
| `outline` | `#6A7286` | Text-field borders and other UI boundaries that need 3:1 |
| `ink` | `#EEF0F6` | Body text and numbers |
| `muted` | `#9AA1B2` | Secondary text, maintain bars |
| `accent` (periwinkle, the one accent) | `#A9A4FF` | Primary action, progress, selected chip, done, improve bars |
| `onAccent` | `#14123A` | Text and icons on the accent |
| `advisory` (amber) | `#F5B85C` | Evidence warnings, overtime, deficit bars |
| `advisoryContainer` | `#342F2A` | Advisory banners |
| `safety` (red) | `#FF8A80` | Pain, injury mode, enforced safety rules |
| `safetyContainer` | `#36292F` | Safety banners |
| `friend` (mint) | `#6FDDB9` | Only the friend you train with: their initial, their exercises, their colour in the closeness mark (28) |
| `onFriend` | `#06281E` | Text and icons on `friend` |
| `friendContainer` | `#223437` | The line about the friend in the gym and the circle behind their initial |

Containers are the role colour mixed over `tile` at 14 %.

**Verified contrast ratios** (WCAG 2.x relative-luminance formula, computed 2026-10-11; text needs
4.5:1, UI parts and chart lines 3:1):

| Foreground | on `ground` | on `tile` | on `raised` |
|---|---|---|---|
| `ink` | 17.06 | 15.44 | 13.77 |
| `muted` | 7.51 | 6.80 | 6.06 |
| `accent` | 8.74 | 7.91 | 7.05 |
| `advisory` | 11.01 | 9.96 | 8.89 |
| `safety` | 8.51 | 7.70 | 6.87 |
| `friend` | 11.77 | 10.65 | 9.50 |
| `outline` (UI parts only) | 4.04 | 3.65 | 3.26 |

`onAccent` on `accent` is 8.02; `advisory` on its container 7.50; `safety` on its container 6.07.
`onFriend` on `friend` is 9.56, `friend` on its container 7.88 and `ink` on it 11.42.

Tiles differ from the ground by only 1.11:1 and `raised` from `tile` by 1.12:1, so a surface change never
carries meaning by itself: every control is identified by its text label or by an icon of at least 3:1, and
every banner has a leading icon in the role colour and a 1 dp outline in the role colour at 40 %.

**High-contrast option** (You > Appearance): `muted` becomes `ink`, `line` becomes `outline`, chart lines
become 3 dp and chips on `raised` get a 1 dp `outline` border. Gym lighting (fluorescent, sometimes
glare) is the reason; test under fluorescent light (ux_ui, engineering-fact).

**Muscle-goal colours** (Week bars, goal editor, muscle map): improve = `accent`; improve with focus
= `accent` with a 2 dp outline; maintain = `muted`; skip = `outline`, dashed; covered by challenge =
`accent` at 50 % with a small challenge icon. Never colour alone: each row also has a text label. The
muscle map draws the base silhouette in `#262C3A` and idle muscles in `#343B4C`, with the shading of 13.3
in `accent`.

### 4.2 Typography

* Font: **Manrope** (SIL Open Font License), bundled as one variable font (`res/font/manrope.ttf`,
  weight axis 200-800) and used at weights 500, 700 and 800. Reason for bundling: Xiaomi, OnePlus and
  Oppo replace the system font (MiSans, OnePlus Sans, OPPO Sans) and those may not offer tabular
  figures; bundling guarantees identical numerals on the user's phone, in Roborazzi screenshots and in
  reviews. The font's `tnum` feature was verified on 2026-10-11.
* Every text style sets `fontFeatureSettings = "tnum"`, so all digits are tabular and counting
  digits never jitter.
* Sentence case everywhere, including section labels (13 sp, 700, `muted`). No uppercase overlines.
* Headlines use tight letter spacing (-0.5 to -1 sp); other styles use none.

| Style | Size / line height | Weight | Used for |
|---|---|---|---|
| Rest countdown (custom) | 72 sp / 76 sp | 800 | Rest timer digits inside the ring (overtime 56 sp) |
| Hold timer (custom) | 96 sp / 100 sp | 800 | Hold lead-in and hold digits |
| Display M | 40 sp / 44 sp | 800 | Stepper values (load, reps, seconds) |
| Headline L | 34 sp / 40 sp | 800 | Hero tile title on Today, "Session done" |
| Headline M | 28 sp / 34 sp | 800 | Tab titles |
| Headline S | 24 sp / 30 sp | 800 | Sub-screen titles, wizard step titles |
| Title L | 22 sp / 28 sp | 800 | Exercise name on the set card, tile titles |
| Title M | 16 sp / 22 sp | 700 | List row titles |
| Title S | 14 sp / 20 sp | 700 | Small row titles |
| Body L | 16 sp / 24 sp | 500 | Body text |
| Body M | 14 sp / 20 sp | 500 | Secondary text |
| Body S | 12.5 sp / 18 sp | 500 | Captions |
| Label L | 15 sp / 20 sp | 700 | Buttons, chips |
| Label M | 13 sp / 16 sp | 700 | Section labels, pills |
| Label S | 11 sp / 14 sp | 700 | Navigation labels, small badges |

Font scaling uses Android 14+ non-linear scaling. Fixed-size exceptions: none. Every screen is
tested at font scale 1.0, 1.3 and 2.0 (section 4.8).

### 4.3 Spacing and layout

| Token | Value |
|---|---|
| Grid | 4 dp |
| Screen side margin | 16 dp (12 dp around the Live Session tiles) |
| Tile padding | 16 dp (hero tiles 18 dp) |
| Gaps | 12 dp between tiles; 2-8 dp between rows inside a tile |
| Minimum touch target | 48 x 48 dp, 8 dp apart |
| In-session primary targets | 56-64 dp |
| Docked primary button | 58 dp tall pill, full width minus margins |
| Navigation bar | A floating tile, 64 dp tall, 16 dp from the screen sides and 12 dp above the system bar; the active destination is a `raised` pill with the icon and label in `accent` |
| Mini-bar | 56 dp `raised` tile directly above the navigation bar |
| Bottom sheet | `tile` colour, 28 dp top corners, drag handle 32 x 4 dp |

The Live Session screen has two full-height views (D124): Exercise and Schedule, switched by a
segmented control under the header or a horizontal swipe. The exercise view holds the set column (rest
tile, suggestion, set tile) and, pinned below it in its own tile, the log row (RIR chips, felt chips or the
warm-up Done), so the log row is always in the thumb zone even on short screens (P3); it is hidden while a
rest counts down and ignores taps for 500 ms after it appears for a new set (P5). The schedule view holds
the exercise list (11.4) in one tile.

### 4.4 Shape

D31 replaces the M3 corner set with larger, softer corners.

| Element | Corner |
|---|---|
| Tiles | 24 dp |
| Set and rest tiles in the Live Session | 28 dp |
| Inner tiles, list rows, RIR and felt chips | 16-18 dp |
| Buttons (primary and tonal) | full (pill) |
| Chips and pills | full (pill) |
| Stepper buttons | full (circle, 64 dp) |
| Text fields | 16 dp, filled with `raised`, 1 dp `outline` border (`accent` when focused) |
| Bottom sheets and dialogs | 28 dp |

### 4.5 Icons

Material icons in the Rounded style (Compose `Icons.Rounded`), 24 dp. Filled variant only for selected
or done states. Icons are always paired with a text label in navigation, chips and banners. Icon
choices that carry meaning:

| Meaning | Symbol |
|---|---|
| Done | `check_circle` (filled) |
| Planned in calendar | `event` |
| Written by the app (marker) | `edit_calendar` |
| Recommended (not in calendar) | `lightbulb` (outlined) |
| Rest day | `bedtime` |
| Blocked by a challenge rule | `block` |
| Test day | `flag` |
| Advisory warning | `info` in advisory colour |
| Safety | `health_and_safety` in safety colour |
| Why / explanation | `help` (outlined) inside a 48 dp target |
| Offline / sync pending | `cloud_off` / `cloud_sync` |
| Challenge | `emoji_events` |
| Home habit | `home` |
| Unilateral | `back_hand` (left) and a mirrored copy (right) |
| Timed hold | `timer` |
| Lower = harder (assisted) | `arrow_downward` with the text "harder" |

### 4.6 Motion

| Motion | Spec | Evidence |
|---|---|---|
| Spatial, default | spring damping 0.9, stiffness 700 | engineering-fact (M3 tokens) |
| Spatial, fast | damping 0.9, stiffness 1400 | engineering-fact |
| Spatial, slow | damping 0.9, stiffness 300 | engineering-fact |
| Effects, default | damping 1.0, stiffness 1600 | engineering-fact |
| Effects, fast / slow | damping 1.0, stiffness 3800 / 800 | engineering-fact |
| Set-logged micro-confirm (expressive) | chip scales 1.0 -> 1.08 -> 1.0 with an expressive spring (damping 0.6, stiffness 800), 1 time | expert-opinion |
| Gate achieved (expressive) | progress bar fills, then the gate row bounces once (damping 0.6, stiffness 500) | expert-opinion |
| Set card -> rest card | crossfade + 16 dp vertical slide, effects default spring | expert-opinion |

When the system setting "Remove animations" is on (`ANIMATOR_DURATION_SCALE == 0`), every
transition is instant and the expressive moments are replaced by the haptic alone. The exercise
animation (13.3, D175) then stays on its first frame until the user taps it.

### 4.7 Dark only

* The app is dark only (D31): there is no light theme, no System / Light / Dark setting and no
  dynamic colour. Gym use is often in the evening (19:45 sessions).
* The ground is blue-black, not pure black; depth comes from lighter tiles, not shadows.
* The window background is `ground`, so the app never flashes white at start, and the status and
  navigation bar icons are always light.
* Charts and bars use the role tokens of 4.1; line widths at least 2 dp.

### 4.8 Font scale and screen-size tests

Every screen has Roborazzi screenshot tests at:

| Config | Width x height (dp) | Font scale | Theme |
|---|---|---|---|
| Reference | 393 x 873 | 1.0 | dark |
| Large text | 393 x 873 | 1.3 | dark |
| Maximum text | 393 x 873 | 2.0 | dark |
| Narrow phone | 360 x 800 | 1.0 and 1.3 | dark |

Responsive rules that the tests must prove:

1. The RIR chip row switches from one row of six to a 2 x 3 grid when the computed chip width is
   below 52 dp or the font scale is 1.5 or more (section 6.2).
2. Display M (40 sp) values draw their words and units ("BW +", "kg", "reps") at half size (D31) and
   shrink with auto-size down to 24 sp before the stepper buttons would
   overlap; the stepper buttons never shrink below 56 dp.
3. The 72 sp ring countdown shrinks down to 56 sp at font scale 2.0 if needed to keep the three timer
   buttons on one row; if that still does not fit, the buttons wrap to two rows (Skip on its own row).
4. No text is truncated in buttons; labels wrap to two lines instead.
5. No horizontal scrolling on any screen at any tested size.

---

## 5. Number, unit, date and language formatting

**Language (D12).** The UI is English. Exercise names are stored in English and Dutch; the UI
shows English. Only when the phone's language is Dutch (`nl`) does the Dutch name appear as secondary
text and does search match it too; otherwise Dutch names are neither shown nor searched. Dutch calendar titles (`sessie C`, `een arm zwaar` /
`één arm zwaar`, `testdag`, `hardlopen`) are recognised by `calendar.classify`; the UI shows the
event's own title verbatim.

**Decimal point always (D12).** Numbers are formatted with `Locale.ROOT`-style rules (point as
decimal separator, no thousands separator) regardless of the phone's locale. A Dutch phone locale
(`nl-NL`) must still show `42.8 kg`, never `42,8 kg`. Input fields accept both `.` and `,` and
normalise to a point.

| Quantity | Format | Examples |
|---|---|---|
| Load, kg (external, added, bodyweight) | Shortest of 0, 1 or 2 decimals that represents the value exactly on the 0.01 grid (C22) | `20 kg`, `22.5 kg`, `1.25 kg`, `70.7 kg` |
| Derived kg (assist kg, one-arm load, e1RM) | 1 decimal on screen (assist kg per ANDROID G7, C54; one-arm load and e1RM the same for consistency). The stored and compared values stay on the 0.01 kg grid (C22); only the display rounds. | `24.6 kg`, `46.1 kg`, `+39.2 kg` |
| Added load on bodyweight exercises | `BW + x kg`; `BW` alone when x = 0; assisted shown as pin, never as negative kg | `BW + 22.5 kg` |
| Machine pin (lb machines) | Native unit, integer, `lb`; kg equivalent secondary with `≈` and 1 decimal (C54) | `Pin 40 lb  ≈ 24.6 kg assist` |
| Reps | Integer | `5 reps` |
| RIR | Integer 0-5, `5+` for five or more | `2 in reserve` |
| Hold time | `s` with 1 decimal below 10 s if not integer, integer otherwise; `m:ss` from 60 s | `0.5 s`, `8 s`, `1:30` |
| Rest timer | `m:ss`; overtime `+m:ss` | `2:18`, `+0:23` |
| Session elapsed | `mm:ss` below one hour, `h:mm:ss` above | `32:10`, `1:04:12` |
| Fractional sets | 1 decimal, `.0` dropped | `9.5`, `12` |
| Percent | Integer | `65 %` |
| Dates | `EEE d MMM` in English | `Wed 7 Oct` |
| Times | 24-hour `HH:mm`, local time zone Europe/Amsterdam (F18) | `19:45` |
| ISO week | `Week 41` | |

**Units (D12, F7).** All loads are kilograms. Equipment whose native unit is pounds (the assisted
pull-up machine; any lb stack the user marks as such) is displayed in its native unit with the kg
equivalent as secondary text. Pin values are never auto-converted in the primary display (critique,
units gap). Storage keeps the native value, the unit, the machine id and the computed kg (C2).

---

## 6. Interaction components and patterns

### 6.1 Steppers

```
  ( - )        BW + 22.5 kg        ( + )
  64 dp           45 sp            64 dp
```

* Circular 64 dp buttons with a minus and a plus, the value between them in Display M.
* Step size per load type is computed by `ui.prefill` (section 19.2): one rep; the loadable
  increment for loads (next dumbbell, next stack step, next belt combination, 5 lb pin step); 0.5 s
  or 1 s for holds.
* Non-uniform loadable sets (dumbbells, belt plates) move to the next loadable value up or down,
  not by a fixed amount.
* Long-press: after 400 ms the step repeats every 120 ms; after 8 repeats the step is multiplied by
  5 (or jumps 5 entries in non-uniform lists). `CLOCK_TICK` haptic per step.
* At the end of the range the button is disabled and a `REJECT` haptic plays on press.
* Assisted machines label the buttons by effect: `( - ) harder` and `easier ( + )`, because a lower
  pin means less help (C2, ux_ui).
* Tapping the value opens the Keypad sheet (section 16.7).

### 6.2 Chip rows used as log actions (RIR and Felt)

**RIR chips (D9).** Label above the row: "Reps left in the tank?". Chips: `0 1 2 3 4 5+`. Tapping a
chip logs the set with the prefilled load and reps and that RIR. There is no separate Log button,
no prefilled RIR and no highlighted "target" chip (D9: avoid anchoring). The target RIR appears
only in the prescription line above ("aim: 2 in reserve").

Layout: chips are equal width, height 64 dp, 6 dp apart, inside a row with 12 dp side padding:
`chipWidth = (screenWidth - 2 * 12 - 5 * 6) / 6`. At 393 dp this is 56.5 dp; at 360 dp it is 51 dp.
If `chipWidth < 52 dp` or font scale >= 1.5, the row becomes a 2 x 3 grid (`0 1 2` / `3 4 5+`),
each chip one third of the width. The 6 dp gap is below the M3 recommendation of 8 dp; it is a
deliberate trade-off (an adjacent mis-tap is an off-by-one RIR, which is within the ~1 rep
self-report error of Halperin 2022, and Undo is available). Tunable: `ui.prefill` logs `rir_chip`
and later edits; a high rate of immediate RIR edits by one step means the chips are too close.

**Felt chips for timed holds (D9).** "How did it feel?" `Max  Hard  OK  Easy`. Tapping logs the
hold. Mapping to seconds-in-reserve for HOLD-1 (`hold`): Max = 0 s, Hard = 2 s, OK = 5 s, Easy =
10 s or more (logged as a lower bound). These four values are the HOLD-1 chip set from
`load_prescription.md` (expert-opinion, tunable from hold residuals).

**Debounce.** The first tap on a chip in a log row disables the whole row for 300 ms and then
replaces it (with the rest card or the next side). A second tap within 300 ms
(`ui.doubleTapDebounceMs`, ANDROID section 25.1) is dropped and counted in telemetry
(`log_double_tap_dropped`).

**Other log controls (C63).** D9 applies to working sets. Warm-up block items and specific warm-up
sets are logged with one "Done" tap and no RIR (11.5). Test-day entries are metric observations and
use a "Record" button; a 3RM attempt is stored with RIR 0 by protocol (14.9). Eccentric-only sets
(negatives) are logged with the lowering seconds and the felt chips Max / Hard / OK / Easy, never with
RIR chips (C66, 11.7.5). An "Add/remove sets" action in
the exercise menu sets the number of working sets of the current exercise (11.12, D132).

### 6.3 Reason chips (only on deviation)

Reason chips never appear unless the user deviated from the target (section 19.3). They are
optional for deviations and logged as `none` if untouched; a skip requires exactly one tap on a
reason. At most 6 chips visible (two rows of 3 at 48 dp), the rest behind "More".

### 6.4 Flag toggles

Exercise-specific stop flags (from the catalog entry or the challenge exercise's `flagsOffered`):
`Grip slipped before the last rep`, `Torso rotated`, `Jerky lowering`, `Hand shifted`, `Hips rotated`,
stored as the DATA_MODEL set-flag codes `grip_slip_before_last`, `torso_rotation`, `jerky`,
`hand_shift`, `hip_rotation` (E6, C38). Rendered as 48 dp outlined toggle chips above the RIR row, off by default, only for exercises
that define them. A flag is not a reason; it is a fact about the set that rules read (e.g.
`prog.gripSlip.lock`).

### 6.5 Undo snackbar

| Action | Text | Duration |
|---|---|---|
| Set logged | "Set 2 logged · Undo" | 6 s |
| Side logged (unilateral) | "Left logged · Undo" | 6 s |
| Exercise skipped or ended, add-on skipped (D176) | "Leg press skipped · Undo", "Leg press ended · Undo", "Add-on skipped · Undo" | 8 s |
| Suggestion applied (general item) | "Next sets: BW + 25 kg · Undo" | 6 s |
| Challenge rule applied automatically (D14) | not a snackbar: the set card shows "Rule: pin 35 -> 40 lb · Undo" (11.10) | on that item's card only, until the item's last set is logged or the item ends, or until dismissed with X (D156) |
| Sets changed ("Add/remove sets", C63, D132) | none: the dialog's Cancel is the undo | — |
| Session abandoned | "Session abandoned, 8 sets kept · Undo" | 10 s |
| Calendar event written (Plan it) | "Added to calendar · Undo" | 6 s |
| Pain reported (protocol started) | "Elbow protocol started · Undo (wrong tap)" | 10 s |

The snackbar sits at the top edge of the fixed action area so it never covers the chip row. Undo
reverts the domain write (soft delete or previous value) and emits the matching `*_undone` event.

### 6.6 Bottom sheets

Modal bottom sheets, 28 dp top corners, drag handle, scrim. They open to the height of their
content (maximum 90 % of the screen) and close by drag down, scrim tap or back. Sheets used in the
gym put their actions at the bottom. A sheet never opens another sheet on top of itself; it replaces
its own content instead (for example Skip -> Occupied -> Do later / Swap happens inside one sheet).

### 6.7 Haptics

`View.performHapticFeedback` (no permission needed) for touch feedback; `Vibrator` with a waveform
(needs `VIBRATE`) for alerts.

| Moment | Haptic | Notes |
|---|---|---|
| Set or side logged | `CONFIRM` (API 30+; `VIRTUAL_KEY` below) | plus the micro-confirm animation |
| Stepper step | `CLOCK_TICK` | each step, including auto-repeat |
| Invalid entry, end of range, unloadable value | `REJECT` | |
| Long-press drag start (reorder) | `LONG_PRESS` | |
| Rest pre-warning (10 s left) | one `CLOCK_TICK`-like short pulse, in-app only | only while the app UI is in the foreground (ANDROID section 12.4, C54); no alarm, nothing in the background |
| Rest end | waveform `[0, 300, 150, 300, 150, 600]` ms with `USAGE_ALARM` attributes | always on (F20), felt in a pocket |
| Overtime reminder (60 s over) | one 300 ms pulse | once |
| Hold timer: every 5 s | 40 ms tick | with the beep |
| Hold timer: target reached | two 120 ms pulses 100 ms apart | with the double beep |
| Gate achieved | `CONFIRM` twice, 150 ms apart | |
| Safety banner appears | `REJECT` | once |

### 6.8 Audio

* Rest end tone: optional, default **off** (F20). When on, a 600 ms tone plays through
  `USAGE_ASSISTANCE_SONIFICATION` after requesting `AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK`, so music in
  earbuds ducks instead of stopping; focus is abandoned right after.
* Hold timer cues: default **on** (the hand is on the bar, the phone is on the floor): 3-2-1 lead-in
  beeps (one per second), a short beep every 5 s while holding, a double beep at the target time.
  Same ducking focus request.
* The app never plays audio when the phone is in silent mode, except that the vibration still fires.

---

## 7. Global states

### 7.1 Sync status

Sync is the outbox mechanism of C23 (owned by `:data`). The UI shows sync state only when it
matters:

| State | Condition | Indicator | Text in You > Data and sync |
|---|---|---|---|
| OK | Outbox empty or last push < 15 min ago | none | "All changes uploaded · last sync 19:52" |
| Pending (offline) | Device offline and outbox non-empty | `cloud_off` icon chip, muted | "Offline. 23 changes are saved on this phone and will upload automatically." |
| Pending long | Outbox has an entry older than 24 h while online | `cloud_sync` chip, advisory | "Upload is retrying. Oldest change waiting: 26 h." |
| Server paused | Push fails with the "project paused" pattern (F4: Free plan pauses after 7 quiet days) | `cloud_off` chip, advisory | "The server is paused. Your data is safe on this phone. To wake it: open the Supabase dashboard and restore the project." |
| Dead letter | Any row rejected with a non-transient 4xx (RLS, schema) | `error` chip, safety colour | "3 changes could not be uploaded (server rejected them). They are kept on this phone. Export a review bundle and let Claude Code look at it." |
| Last sync > 7 days | No successful sync for 7 days | advisory chip | "No sync for 8 days. The free server may pause; open the app with internet to keep it awake." |

Sync never blocks a screen. Reinstall-related actions are blocked while the outbox is non-empty
(critique gap; confirmation dialog explains why). Sign-out is not: it keeps the phone's data and the
queue, which uploads when the account signs in again (D155). The erase that would lose waiting changes
says how many first (15.12).

### 7.2 Offline behaviour

Offline is the normal case in the gym. Everything works offline except:

| Needs network | Offline behaviour |
|---|---|
| First sign-in or account creation, and the access check (8.3) | The form shows "No internet. The first sign-in needs a connection." (sign-up: "No internet. Creating an account needs a connection.") and the user tries again; when the access check cannot reach the server, the "No connection" screen offers "Try again" and "Sign out" (8.3). "Use without an account" (D152) needs no network. |
| Pulling newer params, catalog or challenge definitions | Bundled defaults (default params, ~150-exercise catalog, OAP definition) are used; the app pins the params version per session (critique gap). |
| Upload | Queued in the outbox. |

Calendar reading and writing use the on-device CalendarContract provider and work offline; Google
syncs the events when the phone is online.

### 7.3 Safety banners

A red banner at the top of Today, Week, Challenges and Live Session when `safety` reports an active
state. It is persistent (never auto-hidden) and shows: icon, one-line title, one-line consequence,
"Details" (opens the Why sheet with the rule id, the protocol text and the disclaimer).

```
+-------------------------------------+
| !! Elbow protocol · day 3 of 14     |
|    No one-arm work, light bilateral |
|    only. Not medical advice. Details|
+-------------------------------------+
```

Safety warnings from the WarningEngine (for example "0 in reserve logged on a weighted pull-up") use
the same style but have an "Understood" action that acknowledges them; acknowledgement is logged.

### 7.4 Permission and reliability warnings

Shown as a single compact row on Today (and an icon in the Live Session header) when any of these
is false. Tapping opens the matching onboarding permission step.

| Check | API | Warning text |
|---|---|---|
| Notifications allowed | `NotificationManagerCompat.areNotificationsEnabled()` | "Rest alerts are off: notifications are blocked." |
| Exact alarms | `AlarmManager.canScheduleExactAlarms()` | "Rest alerts may be late: exact alarms are not allowed." |
| Battery optimisation exemption | `PowerManager.isIgnoringBatteryOptimizations()` | "Your phone may stop the rest timer: battery optimisation is on for this app." |
| Activity recognition | runtime permission | "Session runs in a fallback mode." (FGS `specialUse` instead of `health`, C28) |
| Calendar read | runtime permission | "Planning without your calendar." (degraded mode, see 10.6) |
| Calendar write | runtime permission | "Challenge sessions cannot be added to your calendar." |
| Promoted notifications (Android 16+) | `canPostPromotedNotifications()` | Not a warning; Live Updates simply fall back to a normal ongoing notification. |

### 7.5 Error states (catalogue)

| Error | Where | What the user sees | Recovery |
|---|---|---|---|
| Engine exception in a module | Any screen that shows a recommendation | "Couldn't work out a recommendation (module `today@1.0.0`). You can still train." + "Start empty session" | Event `engine_error` with module id, version, inputs hash; review later |
| Params or definition failed validation | Startup | Silent fallback to the last valid version; You > Transparency shows "Using params v12 (v13 rejected)". | Event `params_rejected` |
| Calendar provider error | Week, Today | Degraded mode banner (10.6) | Retry on next resume |
| Calendar write failed | Week (Plan it), challenge write-back | Snackbar "Couldn't add to calendar" + "Retry" | Event `calendar_write_failed` |
| Alarm could not be scheduled | Live Session | Rest card shows "Alarm unavailable: keep the app open" in advisory colour | Event `rest_alarm_failed` |
| Database write failed (disk full) | Anywhere | Red banner "Phone storage is full. New sets cannot be saved." | Event cannot be stored; shown only |
| No access (the account is not allowlisted while registration is closed) | Onboarding | See 8.3 | Check again, sign out, or use the app without an account |
| Sign-in or sign-up failed | Onboarding | Inline field error | Retry |
| Session restored after the app was killed | Live Session | Info snackbar "Session restored. Rest timer kept running." | none needed |

---

## 8. Screens: onboarding

### 8.1 Overview

Onboarding is a full-screen, resumable flow. Each step is saved when completed, so the app can be
killed mid-way and resumes at the same step. It starts with the welcome screen (8.2), where the user
creates an account, signs in, or chooses to use the app without an account (D151, D152). Everything
after that account step is the same for every user: a local-only user goes through the same about,
profile, permissions, equipment and later steps as a signed-in one. Every step except the account
step can be revisited later from Settings (the "Revisit in" column). The account itself is managed
in Settings > Account (15.12), where a local-only user can create an account or sign in later and
take the data along (D153). Nothing in onboarding assumes the user is the current owner: there are
no sex- or age-specific defaults and no OAP-specific assumptions outside the challenge offer (D3).

| Order | Step id | Required | Can skip | Revisit in |
|---|---|---|---|---|
| 1 | `onboarding.welcome` (D151, D152) | yes (one of its three choices) | no | Settings > Account |
| 2 | `onboarding.signup` or `onboarding.signin` (not after "Use without an account") | yes, for an account | back to the welcome screen | Settings > Account |
| 3 | `onboarding.rejected` (only when the account has no access, 8.3) | - | - | - |
| 4 | `onboarding.about` | yes (acknowledge disclaimer) | no | Settings > Account |
| 5 | `onboarding.profile` | bodyweight recommended | yes | Settings > Preferences > Profile |
| 6 | `onboarding.permissions` (6 sub-steps + timer self-test) | no, but warned | each sub-step | Settings > Rest and alerts > Reliability |
| 7 | `onboarding.equipment` (F7) | confirm once (DECISIONS 5.6) | "Later" (then bodyweight and machine-only plans until confirmed) | Settings > Equipment |
| 8 | `onboarding.setrep` | no (defaults apply) | yes | Settings > Preferences > Sets and reps |
| 9 | `onboarding.goals` (D6) | yes (one preset tap is enough) | no | Settings > Preferences > Muscle goals |
| 10 | `onboarding.calendars` | no | yes (planning without calendar) | Settings > Calendars |
| 11 | `onboarding.defaults` | no | yes | Settings > Preferences, Rest and alerts, Prompts |
| 12 | `onboarding.challenge` | no | "Not now" | Challenges tab |
| 13 | `onboarding.done` | - | - | - |

The steps from About on show a thin progress bar at the top ("Step 5 of 11"). The primary button is
docked at the bottom ("Continue"); "Skip" is a text button next to it where skipping is allowed.

### 8.2 Welcome, sign up and sign in (`onboarding.welcome`, `onboarding.signup`, `onboarding.signin`)

**Purpose.** The first screen while the phone has no account. The app talks to one server, the
Supabase project its build points at: the dedicated fitness project, where anyone can create an
account in the app (D151), or, in builds made before that project exists, the shared project
(nuvjdvpqibqeyafzgaye), where only allowlisted accounts get in (D3). Whether an account may use the
fitness schemas is decided on the server after the sign-in (8.3).

**Welcome (`onboarding.welcome`).**

```
+-------------------------------------+
|                                     |
|  Fitness                            |
|  Plans your gym week and suggests   |
|  the weights, from what you log.    |
|                                     |
| [========= Create account ========] |
| [            Sign in              ] |
| [      Use without an account     ] |
|                                     |
|  Your data stays on this phone,     |
|  with no backup. You can create an  |
|  account later in Settings.         |
+-------------------------------------+
```

* "Create account" is shown only in builds with `SIGNUP_ENABLED` (`signup.enabled=true` in
  `local.properties`), which are the builds that point at the dedicated project (D151). Without it,
  "Sign in" is the filled button and the screen has two choices.
* "Use without an account" (D152) makes a random local user id and an empty profile, and onboarding
  continues at About. The phone never contacts the server for it: nothing is queued for upload and
  nothing syncs. Planning, logging, challenges, the calendar and the export all work, from the data in
  the APK (the bundled params, catalog and challenge definitions; a newer challenge definition arrives
  with an app update). The line under the button says what that means. Emits `local_mode_started {}`.
* Back on the sign-up or sign-in form returns to this screen (also with the back arrow at the top of
  the form); back on this screen leaves the app.
* The phone has no account on this screen, and the account each choice starts begins empty (D155). Before
  "Use without an account", or a sign-in or sign-up, gives the phone its account, the app erases what is
  still on the phone: an erase that did not finish, a row an unfinished background job wrote after the
  erase, or the data of a sign-out in a build before D155, which forgot the account but kept its data. Nothing shows for it; if the erase
  fails the choice does not go ahead and its screen shows "Couldn't remove this phone's data. Try again."
  (on "Use without an account": "Couldn't start the app without an account. Try again."), and the phone
  stays without an account.

**Sign up (`onboarding.signup`, D151).**

```
+-------------------------------------+
|  (<)                                |
|  Fitness                            |
|  Create your account                |
|                                     |
|  Email                              |
|  [ you@example.com              ]   |
|  Password                           |
|  [ ************           (show) ]  |
|  At least 8 characters.             |
|                                     |
|  Creating an account needs          |
|  internet; after that the app works |
|  offline.                           |
|                                     |
| [========= Create account ========] |
+-------------------------------------+
```

* Fields: email (keyboard type email, autofill hint `emailAddress`) and password (autofill hint
  `newPassword`, so a password manager can suggest and save a new password; show/hide toggle). The
  hint under the password reads "At least 8 characters.", and "Create account" stays disabled until the
  email is filled in and the password is that long. The server's own minimum applies as well; when it
  asks for more, its refusal names the number.
* There is no email confirmation (D151): the new account is signed in at once and the app continues
  exactly as after a sign-in, with the access check (8.3), the first sync and then About. A server that
  still confirms emails returns no session; the app then opens the sign-in form with the email filled in
  and the line "Check your inbox to confirm your email, then sign in."
* The security check is the same sheet as on sign-in and runs only in builds with a Turnstile site key.
* States: idle, submitting (the button becomes a progress indicator, fields disabled), error.
* Errors (inline under the password field, never a dialog): "This email already has an account. Sign
  in instead." / "Use at least N characters for the password." (N is the server's minimum; "Choose a
  stronger password." when it names none) / "That email address doesn't look right." / "New accounts
  can't be created at the moment." (sign-ups switched off on the server) / "Too many attempts. Wait a
  minute and try again." / "No internet. Creating an account needs a connection." / "Security check
  failed. Try again." / "Couldn't create the account. Try again later."
* Emits: `signup_failed {error_class}` (no email in any payload). Like `signin_failed` it is written
  only when the phone already has a user id, so in practice it records failures in the move flow of
  15.12.

**Sign in (`onboarding.signin`).**

```
+-------------------------------------+
|  (<)                                |
|  Fitness                            |
|  Sign in with your account          |
|                                     |
|  Email                              |
|  [ you@example.com              ]   |
|  Password                           |
|  [ ************           (show) ]  |
|                                     |
|  First sign-in needs internet;      |
|  after that it works offline.       |
|                                     |
| [=========== Sign in =============] |
+-------------------------------------+
```

* Fields: email (keyboard type email, autofill hint `emailAddress`), password (autofill hint
  `password`, show/hide toggle). Password managers fill these through Android autofill; the app
  never stores the password, only the Supabase session (supabase-kt session manager).
* States: idle, submitting (button shows a progress indicator, fields disabled), error. An
  information line above the fields carries "Check your inbox to confirm your email, then sign in."
  when the form was opened after a sign-up that needs confirmation.
* Errors (inline under the field, never a dialog): "Email or password is wrong." / "No internet. The
  first sign-in needs a connection." / "Too many attempts. Wait a minute and try again." / "Server
  unreachable (it may be paused). Try again later." / "Security check failed. Try again." / "Security
  check could not load. Check your connection and try again."
* **Security check (D95).** In builds with a Turnstile site key, "Sign in" (and "Create account")
  first opens a sheet "Checking that you're not a bot…" with Cancel, where a Cloudflare Turnstile widget
  (WebView) gets a fresh token for this attempt; the widget is shown only when Cloudflare asks for a
  click. The token goes with the password request. Builds without a site key skip the sheet entirely;
  the dedicated project has no CAPTCHA for now (D151), so its builds carry no site key.
* **Authenticator code (D116).** When the account has a verified TOTP factor, a correct password does not
  finish the sign-in: the form changes to "Enter the 6-digit code from your authenticator app" with a code
  field (numeric, autofill hint one-time code), "Verify" (enabled at 6 digits) and "Cancel". Errors: "Code is
  wrong or expired. Try again." / the offline and rate-limit messages above. Cancel signs the half-finished
  session out and shows the password form again. Accounts without a TOTP factor never see this step. The
  code makes the session `aal2`; a password-only session is deleted by the server whenever the user
  verifies MFA in another app of the shared project.
* **Forgot password (D159).** In builds on the dedicated project (`SIGNUP_ENABLED`) the form shows "Forgot
  password?" under the password field, also on "Sign in again" (D94, D155) and in the move flow (D153). It opens
  "Reset your password" in two steps inside the form; back goes one step back, and from the first step to the form.
  1. "Enter your account's email. We'll send you a code to choose a new password." with the email field (filled in
     from the form; on "Sign in again" after an expired session it is the phone's own account and cannot be changed,
     since only that account may sign in there), "Send code" (in builds with a Turnstile site key the security check
     runs first) and the link "I already have a code", which opens step 2 without sending another email.
  2. A tile "If y***@e***.com has an account, an email with a code is on its way. It can take a few minutes; check
     your spam folder too.", the fields "Code from the email" (digits only, 6 to 10) and "New password" (at least 8
     characters, Show/Hide), the button "Set password and sign in" (enabled with a full code and a long enough
     password) and the link "Send a new code".

  When the password is set, the form fills in the email and the new password and signs in by itself, exactly as if
  "Sign in" had been tapped, so everything after a sign-in works as usual (the access check, the same-account rule
  of "Sign in again", the erase warning of D155, the move of D153). The wording never says whether the email has an
  account. Errors (under the email field in step 1, above the button in step 2): "Password reset by email isn't
  available for this account yet." (only while the project has no custom SMTP: Supabase's built-in mailer reaches
  members of the project's organisation only, D159) / "Code is wrong or expired. Check the email, or send a new code." / "That is already your password. Go back
  and sign in with it." / "Use at least N characters for the password." / "That email address doesn't look right." /
  "Too many emails were sent. Try again later." / "Too many attempts. Wait a minute and try again." (also when a
  new code is asked for within a minute) / "Choose a stronger password." / "Security check failed. Try again." / the
  security-check loading message of D95 / "No internet. Resetting the password needs a connection." / "Couldn't reset
  the password. Try again later." A code works once,
  so a failure after it was accepted adds "Send a new code to try again." (not for the old password). No telemetry
  event (the phone usually has no user id yet).
* Emits: `onboarding_step_completed {step: signin, duration_ms}`, `signin_failed {error_class}` (no
  email in any payload).
* Fed by: Supabase auth (`:data`).
* **Sign in again (D94).** When sync stops in `needs_signin`, the Today banner "Sign in again to upload
  your data" and the "Sign in again" button on Data and sync (15.11) open this form over the app, with the
  remembered email filled in and the subtitle "Your sign-in expired. Sign in again to upload your data."
  Only the remembered account is accepted ("This phone holds the data of y***@e***.com. Sign in with that
  account."); success closes the form and syncs at once, without the access check or onboarding. Both
  entries exist only while the phone syncs; a local-only or moved phone (D152, D153) never sees them.
* **Sign in after a sign-out (D155).** "Sign in" on Today, Data and sync and the Account tile of a
  signed-out phone opens the same form over the app, with the account's email filled in and the subtitle
  "Sign in to sync this phone's data again." The same account signs back in: the form closes and a sync
  uploads what waited, without the access check or onboarding. Unlike after an expired sign-in, another
  account is accepted here, but first a dialog "Erase this phone's data?" says "This phone holds the data
  of y***@e***.com. Signing in as n***@e***.com erases it from this phone; y***@e***.com keeps its copy on
  the server.", followed by "N changes were never uploaded and will be lost." when the outbox (telemetry rows aside) or
  the dead letters hold any, with "Erase and sign in" and "Cancel". Cancel (or back) signs the other account out
  again and the phone stays signed out with its data. "Erase and sign in" shows "Erasing this phone's
  data…" while the phone is erased as in 15.12, then continues as a sign-in from the welcome screen: the
  access check (8.3), the first sync, then About or the app. When the erase fails the screen shows
  "Erasing didn't finish" with "Try again", which erases again and then continues the sign-in.

### 8.3 No access (`onboarding.rejected`)

After a successful sign-in or sign-up the app checks access with a read probe on a seeded reference
table, because the `fitness` schema has no RPC functions (ANDROID section 10.4, DATA_MODEL section
5.4). The server lets an account in when it is on the allowlist, or, while registration is open, when it
is any signed-in account that is not anonymous (`fitness_private.is_allowed()`, D151). Registration is
open while `fitness_private.registration.open` is true (migration 093). That flag is the kill switch: the
owner turns it off to close registration, and the shared project keeps it off, so there only the
allowlist counts. If the account has no access:

```
+-------------------------------------+
|                                     |
|  This account can't use the app     |
|  right now                          |
|                                     |
|  Registration is closed at the      |
|  moment. Check again later, or use  |
|  the app without an account.        |
|                                     |
|  Signed in as y***@e***.com         |
|                                     |
|  [ Check again ]                    |
|  [ Sign out ]                       |
|  [ Use without an account ]         |
+-------------------------------------+
```

* Nothing is written locally (no profile, no outbox rows) until the account has access; the only row
  is the `allowlist_rejected` event.
* "Check again" re-runs the access probe: reopening registration, or adding the account to the
  allowlist (one row, D3), is enough.
* "Sign out" ends the session and returns to the welcome screen. Unlike every other sign-out, which
  keeps the phone's data (15.12), it empties the phone (D155): the account never had access, so nothing
  of it can upload, and only its `allowlist_rejected` row is on the phone.
* "Use without an account" signs out in the same way and then starts local mode (D152) and onboarding,
  as on the welcome screen.
* Emits: `allowlist_rejected {}` (no email; the user id is in the envelope).

**Other blocking screens before onboarding.** Two more screens use the same layout, each with the masked
account:

* "Server needs an update" ("The app can't use the server yet. Try again later.") when the server does
  not expose the fitness schema, with "Check again".
* "No connection" (the server error, or "The first sign-in needs internet.") when the access check could
  not reach the server and the phone holds no profile yet, with "Try again".

Both add "Sign out" below the retry. It is the sign-out of Settings (15.12), which keeps the phone's data
and only stops sync (D155), so nothing can be lost and it is always offered; there is no confirmation
dialog, because the account has not been used on this phone beyond the sign-in. Afterwards the app opens
by the profile, signed out and not syncing: the main app when onboarding is done, else onboarding. When
the phone holds no profile yet (always the case on "No connection", which shows only then) there is
nothing to keep: the app forgets the account and opens the welcome screen, so that a default profile made
offline can never overwrite the account's own on the server once it signs in again.

### 8.4 About and disclaimer (`onboarding.about`)

One screen, three short paragraphs and one checkbox:

1. "The app plans your week, picks exercises and suggests weights from what you log. Every
   recommendation can be explained (tap Why) and overridden."
2. "It is offline-first: everything is saved on this phone and uploaded when you have internet."
3. "This app does not give medical advice. If something hurts, stop and get it checked."

Checkbox: "I understand this is not medical advice." Continue is enabled when checked. Emits
`disclaimer_acknowledged {version}`.

### 8.5 Profile (`onboarding.profile`)

| Field | Input | Default | Used by |
|---|---|---|---|
| Bodyweight | keypad, kg, 0.1 step | empty (last known shown if imported) | `bodyweight` (C32: EWMA for prescriptions), `load` (C1) |
| Training experience | 3 choices with definitions: "Under 1 year", "1-3 years", "More than 3 years" of regular lifting | none preselected; novice ("Under 1 year") when the step is skipped (C64) | `targets` BASE 10/12/14 (C14) |
| Age | optional number | empty | `targets` (maintenance rule for 60+ only) |
| Display name | optional | email prefix | UI greeting only |

There is no sex field: no default in the app depends on it (D3). Copy under age: "Optional. Only
used to adjust maintenance volume if you are 60 or older."

Emits `onboarding_step_completed {step: profile, fields_set: [..]}` and a bodyweight observation
(domain fact) if bodyweight was entered.

### 8.6 Permissions walkthrough (`onboarding.permissions`)

**Purpose.** Make the rest timer and the session reliable on a Xiaomi / OnePlus / Oppo class phone
(D2), which are among the most aggressive background killers. One sub-step per item, each with a
plain reason, a Grant button and a live status line that re-checks when the user returns from
Settings.

```
+-------------------------------------+
| Step 5 of 11 · Reliability    2 / 7 |
|                                     |
|  Exact alarms                       |
|  The rest timer uses an alarm-clock |
|  alarm so it goes off on time, even |
|  with the screen off.               |
|                                     |
|  Status:  Allowed                   |
|                                     |
|  [ Open settings ]                  |
| [=========== Continue =============]|
+-------------------------------------+
```

| # | Item | How | Reason text | If refused |
|---|---|---|---|---|
| 1 | Notifications (Android 13+) | `POST_NOTIFICATIONS` runtime request | "Shows the rest countdown on the lock screen and alerts you when rest is over." | Warning row on Today (7.4); the in-app timer still works while the app is open |
| 2 | Exact alarms | Check `canScheduleExactAlarms()`. The sideloaded build declares `USE_EXACT_ALARM` (auto-granted). If it still reports false, deep link `ACTION_REQUEST_SCHEDULE_EXACT_ALARM`. | "So the rest alarm fires on time, even when the phone is idle." | Inexact fallback, warning row (C28) |
| 3 | Activity recognition | `ACTIVITY_RECOGNITION` runtime request | "Lets the workout session run as a fitness session in the background. The app does not count steps or read sensors." | Session service uses the `specialUse` type (C28) |
| 4 | Calendar | `READ_CALENDAR` + `WRITE_CALENDAR` | "Reads your gym sessions from your calendar and adds your challenge sessions to it. The app only edits events it created itself." (D11) | Planning without calendar (10.6); no write-back |
| 5 | Battery optimisation | `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (declares `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) | "Stops Android from pausing the timer to save battery." | Warning row |
| 6 | Phone-maker settings | Instructions per manufacturer (below) + "Open settings" best-effort intent + "I've done this" confirmation | "Your phone (Xiaomi) has its own battery manager that can stop apps even when the steps above are done." | Warning row stays until confirmed |
| 7 | Timer self-test | Runs a real 20 s rest timer through the production timer path | "Lock your phone now. It should vibrate in 20 seconds." | Shows step 6 again with "The alarm was 9 s late" |

**Phone-maker instructions (step 6).** Detected from `Build.MANUFACTURER` / `Build.BRAND`. Menu
paths differ between OS versions; the texts below follow the commonly documented paths
(dontkillmyapp.com) and must be verified on the user's actual phone at M1 (D2: model and Android
version still to be confirmed; Open issue OI-01). Evidence: weak (community documentation).

| Maker (brand values) | Instructions shown | Best-effort intent (wrapped in try/catch, falls back to `ACTION_APPLICATION_DETAILS_SETTINGS`) |
|---|---|---|
| Xiaomi (`xiaomi`, `redmi`, `poco`; MIUI / HyperOS) | 1. Settings > Apps > Manage apps > Fitness > Autostart: on. 2. Same page > Battery saver: No restrictions. 3. Open Recents, long-press the Fitness card, tap the lock. | `com.miui.securitycenter / com.miui.permcenter.autostart.AutoStartManagementActivity` |
| OnePlus (`oneplus`; OxygenOS) | 1. Settings > Apps > App management > Fitness > Battery usage: Allow background activity, Allow auto-launch. 2. Settings > Battery > Battery optimisation > Fitness: Don't optimise. 3. Lock the app in Recents. | `com.oneplus.security / com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity` (older OxygenOS), else app details |
| Oppo / Realme (`oppo`, `realme`; ColorOS) | 1. Settings > Apps > App management > Fitness > Battery usage: Allow auto-launch, Allow background activity. 2. Settings > Battery > More settings > Optimise battery use > Fitness: Don't optimise. 3. Lock the app in Recents. | `com.coloros.safecenter / com.coloros.safecenter.permission.startup.StartupAppListActivity`, else app details |
| Other | Generic text: "If your phone has its own battery manager, allow this app to run in the background." | app details |

**Timer self-test (step 7).** Starts the session service in a test mode, schedules a 20 s rest via
`RestTimerController` (section 19.8), records the alarm latency (`fired_at - end_at`), then asks
"Did you feel the vibration?" `[Yes] [No]`. Pass = alarm latency of at most 2 s and "Yes". The result
is kept and shown in You > Rest and alerts > Reliability, with a "Run again" button. This
complements, and does not replace, the adb Doze test that Claude Code runs at M1 (D2).

Emits: `permission_requested {permission}`, `permission_result {permission, granted, can_ask_again}`,
`exact_alarm_status {allowed}`, `battery_optimization_status {ignoring}`, `oem_settings_opened
{maker, intent_ok}`, `oem_settings_confirmed {maker}`, `timer_selftest {latency_ms, felt, screen_off,
alarm_mode, passed}`.

### 8.7 Your gym (`onboarding.equipment`, F7, D154)

**Purpose.** Make every prescribed load loadable on the user's real equipment, and know which
stations exist (`requires_station` on every exercise). Someone who trains at Basic-Fit sets the whole
gym up with one tap; anyone else fills in the checklist, where every value is editable and unknown
values are asked, never guessed silently.

**The choice (D154).** The step opens with two tiles and no buttons at the bottom. "I train at
Basic-Fit" opens the Basic-Fit card; "Another gym" opens the checklist. From either, the system back
gesture (and the card's "Back") returns to the choice. The step counts as done only through "Use
Basic-Fit setup", "Confirm equipment" or "Later", so it stays resumable: after a restart the app
comes back to this step and shows the choice again.

```
+-------------------------------------+
| Step 6 of 11 · Your gym             |
| Where do you train?                 |
| +---------------------------------+ |
| | I train at Basic-Fit            | |
| | The Basic-Fit machines, weights | |
| | and dumbbells are set up for    | |
| | you; you can change anything    | |
| | later.                          | |
| +---------------------------------+ |
| +---------------------------------+ |
| | Another gym                     | |
| | Tick what your gym has and set  | |
| | its weights.                    | |
| +---------------------------------+ |
+-------------------------------------+
```

**The Basic-Fit card.** The card lists what the preset sets up, read from the preset file itself (so
a new preset version updates the card): the number of available stations, the unit of the machine
stacks, the plate sizes and the bar, the dumbbell range and the assisted pull-up machine. Its only
question is "I bring my own dip belt", off by default, with the hint "For weighted pull-ups and
dips." "Use Basic-Fit setup" applies the preset, clears the "Equipment not confirmed yet" reminder
and moves on to the next step; "Back" returns to the choice.

```
+-------------------------------------+
| Step 6 of 11 · Your gym             |
| Basic-Fit                           |
| SET UP FOR YOU                      |
| 34 stations, machines and free      |
| weights                             |
| Machine stacks in lb                |
| Plates 20, 10, 5, 2.5 and 1.25 kg,  |
| a 20 kg bar                         |
| Dumbbells 1-50 kg                   |
| Assisted pull-up machine            |
| You can change anything later in    |
| Settings, Equipment.                |
|                                     |
| I bring my own dip belt       [ o] |
| For weighted pull-ups and dips.     |
| [ Back ] [== Use Basic-Fit setup ==]|
+-------------------------------------+
```

Applying the preset writes the bundled file `presets/gym-basic-fit-1.0.0.json` (DATA_MODEL 9.3.2)
through the checklist's own save, confirmed, so calibration revisions and the equipment events behave
exactly as after "Confirm equipment". The gym is a default gym named "Basic-Fit" with the location
keywords `basic-fit` and `basicfit` and no opening hours; when the phone already has a gym, that gym
keeps its name, and its keywords and opening hours whenever they are set. The 37 stations are written
exactly as the file lists them: availability (the dip machine, rings and wide grip bar are off),
labels, load schemes, the measured 45° leg press sled (75.7 kg) and standing calf machine start
(30.4 kg), the measured pec deck and shoulder press stacks, the landmine's kg plate grid and the
assisted pull-up machine's 6.5 kg offset. The dip belt and chalk are the person's own, so the preset
does not contain them: with the switch on, the dip belt is written with the checklist's belt defaults
(at most 60 kg and 4 items, dumbbells allowed on the belt, the preset's plate sizes); with the switch
off it is written as not available. Chalk keeps the value the phone already had (yes when there was
none). The profile's default gym becomes this gym. Besides `equipment_confirmed`, the app records
`gym_preset_applied {preset, preset_version, own_belt}`.

Because the dip belt and chalk rows are built by the checklist from the preset's own values, opening
the checklist afterwards and saving it unchanged rewrites nothing, and the start-up step that adds
equipment types from a newer catalog finds nothing missing.

**Another gym: the checklist.** A new gym starts neutral (D154): it is named "My gym", has no
location keywords, no opening hours and no dip belt. Saving the checklist for a gym that already
exists keeps that gym's keywords and opening hours as they are; only its name is edited here.

```
+-------------------------------------+
| Step 6 of 11 · Your gym             |
| YOUR GYM                            |
| [My gym                           ] |
|                                     |
| STATIONS (untick what's missing)    |
| [x] Pull-up bar (narrow)            |
| [x] Fixed neutral handle            |
| [x] Assisted pull-up machine      > |
| [x] Dip station   [x] Cable station |
| [x] Leg press     [x] Leg extension |
| ...                    Show all   > |
| PLATES  25 20 15 10 5 2.5    Edit > |
| DUMBBELLS 2-10 by 2, 12.5-40 by 2.5 |
|                              Edit > |
| MACHINE STACKS  [kg] [lb]  step 10  |
| SMITH BAR  Ask me the first time  > |
| YOUR OWN  [ ] Dip belt  [x] Chalk   |
|           Belt plates             > |
| [ Later ] [=== Confirm equipment ===]|
+-------------------------------------+
```

| Item | Default (editable) | Status | Notes |
|---|---|---|---|
| Gym | "My gym", no location keywords, no opening hours (D154) | user | An existing gym keeps its keywords and opening hours when the checklist is saved. No opening hours means no restriction, never closed: the week planner keeps the user's training windows as they are, and the calendar's slot matcher counts every start as within the gym's hours |
| Stations | The common stations ticked (the usual Basic-Fit set) | unverified (machine list not verifiable online) | User unticks missing ones; "narrow bar: no archer / typewriter" noted |
| Gym plates | 25, 20, 15, 10, 5, 2.5 kg | unverified | One editable list of sizes; the user adds 1.25 kg if the gym has it. Plates are assumed unlimited (no count per size, F7) |
| Dumbbells | 2-10 kg in 2 kg steps, then 12.5-40 kg in 2.5 kg steps | unverified, expert guess | Must be confirmed in the gym; first use of a dumbbell exercise asks "Is X kg available?" while unconfirmed |
| Machine stacks | 10 lb steps; unit kg or lb | user (F7, 2026-10-09) | Most stacks are marked in lb; the set card shows the lb value with the kg equivalent. First use of a machine asks for its smallest step while unconfirmed. Each machine can get its own stack (unit, step, lightest, heaviest) from the live exercise menu, "Stack setup" (D43); this setting then no longer changes it |
| Smith bar weight | unknown -> "Ask me the first time" | F7 | Smith exercises are prescribed only after it is entered |
| 45° leg press sled | unknown (empty field "45° leg press sled (kg), optional") | D64; the owner's sled weighs 75.7 kg (in the Basic-Fit preset) | The 45° leg press is plate-loaded: a load shows only the plates ("140 kg") with the plates per side; the sled is counted in the background (D68). The seated leg press is its own station with a stack |
| Calf machine start (standing, seated) | unknown (empty fields "Standing calf machine start (kg), optional", "Seated calf machine start (kg), optional") | D101; the owner's standing calf machine starts at 30.4 kg (in the Basic-Fit preset) | Both calf machines are plate-loaded stations of their own: a load shows only the plates, and the starting resistance is counted in the background (D68) |
| Landmine | one sleeve of plates in kg, from 0 in steps of the smallest plate (no own field; Stack setup can change it) | D66 | T-bar / landmine row and landmine press: the entered value is the plates on the sleeve; the bar counts 10 kg |
| Assisted pull-up machine | `{unit lb, step 5, min 0, max: ask, offsetKg 6.5, ratio 1.0}` | F7, C2; the offset is the owner's estimate ("6-7 kg"), the ratio is assumed | Detail screen explains: "assist = pin x 0.4536 x ratio + 6.5 kg; at pin 0 the machine still helps about 6.5 kg." |
| Dip belt | own: no (D154); maximum belt load 60 kg, at most 4 items once switched on | F7 (the maximum is a P default from the challenge) | The belt is the person's own, so nothing is assumed |
| Belt plates | the gym plates above, unlimited per size (F7, 2026-10-09) | user | Limited only by the belt maximum and the items-on-belt cap; each load uses the fewest plates (so 47.5 = 20 + 20 + 5 + 2.5) |
| Chalk | yes | | The hang rules mention chalk |

"Confirm equipment" writes the versioned gym profile and emits `equipment_confirmed {profile_version,
changed_from_default: [..]}` (DECISIONS 5.6). "Later" keeps the defaults but marks them unconfirmed;
Today then shows a one-line reminder until confirmed. A row whose values do not change is not
written again, and confirming keeps the confirmation time of a row that was already confirmed, so
saving an unchanged checklist touches nothing.

Fed by / writes: `load` (loadable sets), `catalog` (`requires_station`), `elig`.

### 8.8 Set and rep preferences (`onboarding.setrep`)

**Purpose.** Capture how the user likes to train; the engine keeps the preference and only warns
when evidence clearly disagrees (D10).

```
+-------------------------------------+
| Step 7 of 11 · How you like to train|
|                                     |
| Sets per exercise                   |
|   [ 2 ]  ( 3 )  [ 4 ]               |
| Reps                                |
|  [6-8] (8-10) [8-12] [10-15] [12-20]|
| Effort: reps left in the tank       |
|   [ 1 ]  ( 2 )  [ 3 ]               |
| Within a range                      |
|  (o) Same weight, reps may drop     |
|      (10 / 9 / 8)                   |
|  ( ) Same reps every set            |
|                                     |
| Different for isolation exercises > |
| [=========== Continue =============]|
+-------------------------------------+
```

* Defaults: 3 sets, 8-10 reps, 2 in reserve, "same weight, reps may drop" (the RX-1 RANGE scheme).
* Per-class override (compound / isolation) here, per-exercise override later in exercise detail.
* Evidence notes come from `warnings` evaluated on the preference alone (for example W7: 1 set per
  exercise -> INFO "two sets per exercise usually beat one" (ACSM 2026); reps above 30 -> WARN;
  target RIR 4 or more -> WARN). Rendering follows `ui.warndisplay`; a note appears under the
  control that caused it, with Why. Notes never block Continue.
* Emits `rep_preference_changed {scope, field, from, to, warning_rule_ids}`.

### 8.9 Muscle goals (`onboarding.goals`, D6)

**Purpose.** Per muscle group (the 18 groups of C9), choose Improve / Maintain / Skip, plus an
optional Focus on improve groups. Presets make this one tap.

```
+-------------------------------------+
| Step 8 of 11 · Muscle goals         |
| Start from a preset:                |
| [Balanced] [Legs only] [No legs]    |
| [Pull focus, push + legs maintained]|
|                                     |
| GROUP       GOAL                    |
| Lats        [Impr.|Maint.|Skip] Foc |
| Upper back  [Impr.|Maint.|Skip] Foc |
| Biceps      [Impr.|Maint.|Skip] Foc |
| ...                                 |
| Quads       [Impr.|Maint.|Skip] Foc |
| (i) Covered by your challenge:      |
|     lats, biceps, forearms, ...     |
| [=========== Continue =============]|
+-------------------------------------+
```

Preset definitions (UX defaults; the user edits freely after applying one):

| Preset | Improve | Maintain | Skip |
|---|---|---|---|
| Balanced | chest, side_delts, rear_delts, lats, upper_back, biceps, triceps, quads, hamstrings, glutes | front_delts, upper_traps, forearms, abs, lower_back, abductors, adductors, calves | none |
| Legs only | quads, hamstrings, glutes, adductors, abductors, calves | abs, lower_back | all upper-body groups |
| No legs | chest, side_delts, rear_delts, lats, upper_back, biceps, triceps | front_delts, upper_traps, forearms, abs, lower_back | quads, hamstrings, glutes, adductors, abductors, calves |
| Pull focus, push + legs maintained | lats (focus), upper_back (focus), biceps, rear_delts, forearms | chest, front_delts, side_delts, triceps, quads, hamstrings, glutes, calves, abs, lower_back, upper_traps, adductors, abductors | none |

* Groups owned by an active challenge show "Covered by challenge" next to the control (D6; contract
  obligation 1 of `challenge.contract`). If the user picks Skip for an owned group, an advisory note
  says "Your challenge trains this group while it is active."
* Evidence notes from `warnings`: for example, a whole family set to Skip gives the one-time INFO
  "Guidelines recommend training all major muscle groups at least twice a week for health
  (ACSM 2026)" (dismiss forever).
* Writes `muscle_goals`; emits `goal_changed {group, from, to, focus_from, focus_to, via: preset|manual,
  preset_id}`.
* Fed by: `targets` (the resulting weekly targets appear in the Week tab, not here).

### 8.10 Calendars (`onboarding.calendars`)

```
+-------------------------------------+
| Step 9 of 11 · Calendars            |
| Read gym sessions from:             |
| [x] you@gmail.com (primary)         |
| [ ] Family                          |
| [ ] Todoist     ignored: old all-day|
|                 tasks               |
| All-day events are always ignored.  |
| New challenge sessions are added to |
| your primary calendar.              |
|                                     |
| THIS WEEK AS THE APP SEES IT        |
| Tue 19:45 Gym - sessie C   -> C   > |
| Thu 19:45 Gym - sessie A   -> A   > |
| Sun 13:00 Gym - testdag   -> Test > |
| Mon 19:30 Schaken          busy   > |
| [=========== Continue =============]|
+-------------------------------------+
```

* Default: primary calendar only (D11). Calendars whose name matches `todoist` are unchecked and
  labelled. All-day events are ignored (fixed rule). The write target is the primary calendar
  (fixed, D11).
* Titles of the events the app writes (F25): challenge events use the challenge definition's title
  template (Dutch for OAP, matching the existing events, for example "Gym — sessie C (volume en
  techniek)"); general sessions use English labels ("Gym — Legs + push"); descriptions are English.
  The step states this in one line under the calendar list.
* The preview runs `calendar.classify` on the current ISO week and lists each event with its typed
  classification (`challenge_session(slot)`, `planned_gym(type)`, `run`, `busy`, `ignored`, C20).
  Tapping a row opens the Calendar event sheet (16.11) to correct it; corrections are stored as
  per-event overrides (C20).
* Emits `calendar_selection_saved {count_selected, primary_selected}`, `calendar_correction {...}`.

### 8.11 Session defaults (`onboarding.defaults`)

| Setting | Default | Source |
|---|---|---|
| Default time budget (no calendar event) | 75 min | F11 |
| Changeover subtracted from a calendar gym event (the event is training time; travel happens before it) | 5 min | F11, C49 |
| Maximum gym visits per week | 4 | D5 |
| Usual training windows | Weekdays 19:45-21:15, weekends 09:00-16:00; used by the planner while none are saved (D75), with a Today card "When do you usually train?" that opens the editor until they are saved | planning lens facts (editable) |
| Running priority | Low | F6 |
| Supersets | Only when a plan does not fit the time (otherwise off) | F13 |
| RIR check sets | Off (opt-in, at most 1 per week, machine / cable / isolation only, never challenge lifts) | F14 |
| Rest alert | Vibration always; tone off | F20 |
| Keep screen on | During session | F20 |
| Feedback prompts | Readiness on, elbow check on, soreness on, session effort on, joint pain on | F15 |

An info card at the bottom states the fixed choices: "Weights are in kilograms. Machines marked in
pounds (like the assisted pull-up machine) are shown in pounds with kilograms next to them. The app
is in English and uses a decimal point (42.8 kg)." (D12, F7)

### 8.12 Challenge offer (`onboarding.challenge`) and done

Lists the published challenge definitions (currently one: "One-arm pull-up"). "Set up" opens the
Challenge setup flow (14.8); "Not now" goes to Done. Done shows "You're set. Today shows what to
train." and opens Today.

**Empty, error and offline for the whole flow.** Every step after sign-in works offline (bundled
catalog, params and challenge definition). The calendar steps work offline (on-device provider).

---

## 9. Screens: Today (`today`)

### 9.1 Purpose

Answer "do I train today, and what?" in one glance and start the session with one tap. Today is the
default destination.

The screen gives **one answer** (D166): one card says what today is, one docked button does it, and every other choice
of the day sits behind one word, "Change". Nothing on the screen needs a second reading: the card holds no sets, loads,
codes or lists of alternatives.

### 9.2 Layout (top to bottom)

1. Header: the weekday in large type, the date on the right (`Tuesday` · `5 January`). It reads "Next week" while the
   strip shows next week.
2. Week strip (9.7).
3. Safety banner, only while a safety protocol is active: its name with the day ("Elbow protocol · day 3 of 14") and
   what it means today ("No one-arm pulls, only light two-arm ones.").
4. Messages that need an "OK": the result of an elbow check, or why a challenge session could not start.
5. Visits with friends that wait for somebody, each on a line of its own tile (28.5). They never fold away.
6. Notices, in one tile: missing permissions, the sync line, a paused challenge, equipment that is not confirmed,
   missing goals or training times. One notice is one line with its action. Two or more fold into "3 things need
   attention", which opens to one line per notice and "Show less". A problem is amber, an unfinished set-up step is not.
7. The card (9.3). It takes the height the other tiles leave, so the button never moves.
8. Home exercises that are due today or done (9.6), in one tile.
9. Two small tiles: the bodyweight (opens the weigh-in; "23 days ago" in amber below it once it is older than
   `bodyweight.stale_days`, C32) and "Past sessions" (opens the history).
10. The main button, docked above the navigation bar (P3).

**The weight of the button** says how strong the advice is:

| Look | Meaning | When |
|---|---|---|
| Filled | Do this | A planned or suggested session, a test, a running session, the set-up |
| Grey | Your call | Rest is advised, or the user picked something the app advises against |
| Text only | Against the plan, or extra | The day before a test, or after today's session |

**Account banners (D94, D152, D153, D155).** Each of these is a line of the notices tile. The sync line (failed uploads,
waiting uploads, "Sign in again to upload your data" when the sign-in expired, or a server state) appears only while the
phone syncs, that is for an account on this build's server. A local-only phone (D152) has no sync line and no line of
its own. A moved phone (D153: an account whose server is not this build's, as the two accounts of the shared project are
after D151) shows "The app moved to a new server. Create a new account there to keep your backup." with "Set up", which
opens the move flow of 15.12; the line stays until the data has moved. A signed-out account (D155) has "Signed out: not
syncing" as its sync line, with "Sign in", which opens the sign-in form of 8.2 over the app; it stays until the account
signs in again or the phone is erased. A moved account that signed out in an older build shows only the moved line.

### 9.3 The card

The state is computed by `ui.todaycard` (specified in ALGORITHMS_PLANNING section 19.1, C53; display
details in 19.1 here) from `today`, `weekplan`, `calendar.classify`, `challenge.plan`, `safety` and the
session store. `today` provides the verdict `TRAIN`, `REST_SOFT` or `REST_HARD` with typed reason codes
(C53); the card never re-thresholds it. `UiToday` turns the state into the card's words and button (D166). It is pure,
and `TodayCases` holds every situation below as a test with a screenshot.

The card shows, in this order: small pills (when, and the challenge's mode), the title, one line of facts, **one** reason
as a sentence, and then either the exercise names or the coming sessions. The exercise names have no sets, loads or
order numbers; they stand in two columns when there are more than seven or when other tiles need room. When two or more
other things are due, they fold behind a chip "6 exercises". The exercises shown are the ones that start: the card and
its button use the same build.

| Situation | State | Pills | Title and facts | Reason | Button |
|---|---|---|---|---|---|
| Challenge session today | `PLANNED` (challenge) | "Today 19:45" | "Session A", "One arm heavy · ~80 min" | the mode's change, if any | "Start session A" |
| Its time has passed (D42, D162) | same | "Planned 19:45, still open" | same | same | same |
| Deload week | same | "Deload week" added | same | "Half the sets, same weights." | same |
| Safety protocol | same | the protocol, in the safety colours | "Session A", "Lighter version · ~35 min" | none (the banner says it) | same |
| Test day | `PLANNED` (test) | "Today 11:00" | "Test day", "~110 min" | "These tests decide your next block." | "Start test day" (the Test-day wizard) |
| Gym planned in the calendar | `PLANNED` (general) | "Today 18:00" | "Legs + push", "~55 min" | "Quads have had 0 of 6 sets this week." | "Start legs + push" |
| Nothing planned | `OPTIONAL` clear | "Nothing planned, this fits best" | same | same | same |
| Nothing planned, a close call | `OPTIONAL` close | same | same | "Legs or push alone are about as good." | same |
| Rest is better | `REST` soft | none | "Rest day" + coming sessions | "Legs fit better on Thursday." | "Train anyway" (grey, opens Change) |
| The day before a test | `REST` hard | none | "Rest day" + coming sessions | "Your test is tomorrow at 11:00. No gym the day before." | "Log a session anyway" (text, opens Change) |
| Gym planned, rest is better | `PLANNED_BUT_REST` soft | "Legs + push planned 18:00" | "Better to rest" + coming sessions | "You are still recovering from yesterday." | "Start anyway" (grey) |
| Gym planned the day before a test | `PLANNED_BUT_REST` hard | same | "Rest day" + coming sessions | the rule | "Log a session anyway" (text, opens Change) |
| A visit with a friend (28.5) | any | "Today 18:00" | "Legs + push", "With Sanne · ~75 min" | "Together for 17 of 59 min, close for 22 more." | "Start with Sanne" |
| A session is running | `IN_PROGRESS` | "In progress" (accent) | "Session A", "32 min · 6 of 18 sets", a progress bar, the exercises with a check when done | none | "Resume session" |
| Trained today | `DONE` | "Done today" | "Session A", "79 min · 18 sets · 1 new best" + coming sessions | none | "Start another session" (text, opens Change) |
| No goals and no challenge | `SETUP_NEEDED` | none | "Set your goals" | "Pick what to improve. Your sessions follow." | "Set goals" |
| The planner failed | `ENGINE_ERROR` | none | "No suggestion" | "Couldn't work one out. You can still train." | "Choose a session" (opens Change) |

Below the content the card has its chips: "Change" (a session that can change), "Do session C today" (on a soft rest day
when the challenge allows a session now, D42), "See summary" (done), "Try again" (failed) and "Train without goals"
(no goals). A test day has no "Change", because the test is the challenge's own decision (C36). In the no-goals state a
tile below the card also offers "Usual training times" and "Bodyweight" while they are missing.

* **The reason** is the first of the option's or the verdict's reasons that has a sentence: safety, the rest day before a
  test, the weekly volume, then the engine's own order. The two reasons that only repeat what the card already shows (a
  protected window before the next challenge session, the next fixed session) have none.
* **Volume** counts whole sets: what is done rounds down and the target rounds up, so an open group never reads as met.
* **Coming sessions** are the challenge, planned and suggested sessions of the next six days, at most three, with
  "Tomorrow 19:45" or the weekday. A visit with a friend reads "Legs + push with Sanne" (28.5).
* While the planner runs for the first time the card holds a loading indicator (D73): a dumbbell that lifts and settles
  over its shadow, with "Warming up the planner…", "Counting this week's sets…" and "Weighing today's options…" fading
  one into the next every two seconds, announced once as "Loading". A rerun (another time, a new session) keeps the card
  it replaces until the new one is ready.
* The minutes of a running session and "still open" follow the clock, and the day changes at midnight. Back in the app
  after more than ten minutes, everything is read again, so a session is never built from old readiness.

"Log a session anyway" (hard rest) opens the Change sheet with a red banner: "This breaks the rest day before your
test." The session is logged; the challenge decides what it means for the test. The challenge engine logs
`rule_override` (CHALLENGE_ENGINE section 8.5); any further consequence (for example for the test's validity) is decided
by the definition's rules. This respects D10 (challenge hard constraints are always enforced in what the app recommends
and plans) and P10 (logging is never blocked).

**Wireframe: nothing planned, two home exercises due.**

```
+-------------------------------------+
| Tuesday                   5 January |
| [M] [T] [W] [T] [F] [S] [S]         |
|  -   o   *   -   *   -   *          |
| +---------------------------------+ |
| | (Nothing planned, this fits best)||
| |                                 | |
| | Legs + push                     | |
| | ~55 min                         | |
| | Quads have had 0 of 6 sets this | |
| | week.                           | |
| |                                 | |
| | (6 exercises v)  (Change)       | |
| +---------------------------------+ |
| | ( ) Two-arm hang                | |
| |     17:15 · 4-5 sets, 2-3 min   | |
| | (t) One-arm plank       (Start) | |
| +---------------------------------+ |
| | 78.4 kg      | | Past sessions  | |
| [====== > Start legs + push =======]|
+-------------------------------------+
|     Today       Plan      Settings  |
+-------------------------------------+
```

**Wireframe: the day before a test.**

```
| +---------------------------------+ |
| | (Deload week)                   | |
| | Rest day                        | |
| | Your test is tomorrow at 11:00. | |
| | No gym the day before.          | |
| | Test day        Tomorrow 11:00  | |
| +---------------------------------+ |
|        Log a session anyway         |
```

On a challenge day the add-on after C and A is not asked for on Today (D87). It is built at Start with the week plan's
family and chosen or skipped only on the session's add-on header ("ADD-ON · LEGS · ~15 min", 11.4).

### 9.4 Time you have (F11)

* The choice stands in the Change and Custom sheets as equal chips: an optional calendar chip, then `45 min`, `60 min`,
  `75 min`, `90+ min`. "90+ min" means no trimming. Every chip is labelled "<minutes> min", the calendar chip too: no
  "cal" suffix, no icon (D91). Four chips stand on one line, five on two, and with large text two stand next to each other.
* If today's planned event has a length, the calendar budget is `event duration - 5 min changeover`
  (F11, C49: calendar gym events are training time; travel happens before them). When that equals a
  standard value, the standard chip is preselected (an 80-min event preselects `75 min`);
  otherwise an extra chip is shown first and preselected (the usual 19:45-21:15 events give `85 min`).
* Without a calendar event, the user's default (75 min) is preselected.
* Selecting a chip re-runs the planner and the session build for that time (L6: `select` with the budget, then
  `time` trimming in the UI-02 tier order, C19); the card shows the new minutes and exercises. What was trimmed is not
  explained on Today.
* The time counts for the sessions the app builds. A challenge session takes the time its program sets, so the chips are
  hidden while it is the chosen session.
* The choice holds for the day.

### 9.5 Change and the custom session (C35, D166)

**Change** is one sheet with every other choice of the day:

1. A red banner on a hard rest day (9.3).
2. "Suggested": a tile for each session the engine offers today, the card's own first (at most three), then "Custom" as
   the last tile. A tile has the name in bold and the time on its own quieter line, so the two never read as one text;
   the chosen tile is filled. On a challenge day the only suggestion is that session. On the day of a visit with a plan the
   first tile is "With Sanne" (28.5).
3. "Not today: pull (session C tomorrow)": the parts the suggestions leave out and why, at most two.
4. "Time you have" (9.4).
5. "Something else": "Do session C today" when the challenge allows it, "With a friend", which opens an invite for today
   (28.3) or the visit that is there already, "Empty session", and "Repeat past session", which opens the list of past
   sessions.
6. "Add to calendar" for the engine's own suggestion (D82 (3)), with Undo.

Tapping a tile or a time changes the card behind the sheet at once; "Done" closes the sheet and the main button starts the
session. The choices of "Something else" start directly. After a choice on a rest day or a finished day, the sheet
also offers the way back: "Rest after all" or "Never mind". The choice holds until the session starts or the day ends,
also when Android closes the app in between.
The card then says "Your choice" (or keeps the time of the planned gym event), and next to an open challenge session
"Session A stays open this week."

**Custom session** opens from the "Custom" tile, in the same sheet with a back arrow:

1. "What to train": Legs, Push, Pull and Core, each with the muscles it means. Any combination can be ticked, 15 in all.
2. "Time you have" (9.4).
3. The session it gives: its name, its minutes and its exercise names, rebuilt with every tap.
4. "Use legs + pull + core", which puts it on the card.

Nothing is locked, also not while a challenge is active. A part that disturbs the challenge shows why in amber instead of
its muscles ("Session C tomorrow"). Once it is ticked, a warning says what it costs ("Pull today can weaken session C
tomorrow."), the card repeats that sentence, and the main button turns grey. The warning follows the nearest challenge
session: today's, tomorrow's, then yesterday's. A safety protocol is different: the hint reads "Light only", the warning
is red ("Elbow protocol: only light two-arm pulls."), and the session that is built keeps the protocol's limits
(ALGORITHMS_PLANNING 7.10, C33). On a hard rest day the red banner of 9.3 stands here too.

The names are the same everywhere: the picked parts in the order legs, push, pull ("Legs + pull"), "Upper body" for push
and pull, "Full body" for all three, and "+ core" when core is picked with them.

Starting any session creates a session whose challenge `session.completed` event later fires on
the template slot, not on the calendar (C35). A calendar event on the same local date within +/- 3 h
is linked after the session (C35); the link can be changed in the Session Summary.

### 9.6 Home habits checklist

Home habits are tiny sessions (`workout_sessions.kind = home`, C34) defined by the active challenge
(D4: the daily hang and the plank become in-app reminders). Today shows the ones that are due or done, one row each in one
tile; a habit that is skipped or off today has no row (D166), and without rows there is no tile. A row holds the name and,
below it, the time and the dose:

```
| ( ) Two-arm hang                              |
|     17:15 · measure today · 4-5 sets, 2-3 min |
```

* The round checkbox is a 48 dp target. Its meaning depends on the habit:
  * Daily two-arm hang: checking it logs the habit as done as prescribed (quick-done), because the
    hang's progression does not depend on per-set results. The row offers "Undo" for a few seconds.
  * One-arm plank: the checkbox is replaced by a timer icon and a "Start" button, because the plank progression rule
    needs per-set seconds and the hip-rotation flag (quick-done would feed the rule assumed-clean
    data). Confirmed by the user (D33).
* Tapping the row (not the checkbox) opens the home mini-session (a Live Session with
  `kind = home`): hold timer, felt chips, flags, and no rest alarm unless the habit defines a rest.
* The dose is today's own, also when the mode scales it (half of it in a deload week).
* A weekly "measure your best time fresh" instance of the hang (from the Todoist rule imported in
  D4) shows "measure today" in its line on the day the definition schedules it.
* Fed by: `challenge.materialize` (habits for today, skip and scale rules), `safety` (disabled in
  injury mode). Writes a home session; the challenge receives `habit.completed` (challenge_events).
* The habit's own exercise added to a free gym session on a day the habit is due (the daily hang
  done at the gym) completes the habit when that session is finished: the row shows done, with the
  gym session's sets (D59). Within the habit's dose it raises no protected-window or gap-day notice.
* A rule against training at all (the day before a test) gives one notice, when the general session opens,
  and none per exercise; none after "Log a session anyway" (D103, D164).
* A challenge notice in the live session names its window and what it keeps out ("Two-arm dead
  hang: forearms, grip-heavy work within 24 h before session A; the challenge keeps this out."),
  and a session tag (grip-heavy, pull-heavy) is charged only to the exercises that make it.
* The habit reminder notification (N-HABIT, section 18) never logs completion itself: its actions are
  Start (opens the home mini-session, route `fitapp://habit/<habit_id>`), Snooze 30 min and Skip today
  (ANDROID section 17, C54).
* Emits `habit_toggled {habit_id, done, via: checkbox|session}`.

### 9.7 Week strip

Seven cells of at least 52 dp high, Monday to Sunday (ISO week, F18), today filled in the accent colour. Each has the day's
letter and one mark, and is announced as a sentence ("Wednesday, planned"): a check for trained, a flag for a test, a
filled dot for a planned session (calendar or challenge), a ring for a suggested one, and a dash for rest, which includes
a blocked day. Home exercises do not count as trained. Tapping a day opens Plan at that day.
A swipe shows next ISO week's provisional plan (D70): challenge sessions placed by the calendar or
`challenge.plan`, and the recommended general sessions as a ring. Fed by `weekplan` and the session store.

### 9.8 Starting a session

1. The user taps the main button, which starts what the card shows.
2. If any pre-session prompt is due (section 19.4), the Readiness sheet (16.3) opens: readiness,
   elbow check, soreness. It has its own "Start" button; every answer is optional.
3. Answers are applied before the first exercise is shown: an elbow trace (score 1 or more) makes
   the challenge skip negatives today (rule `safety.elbow.trace`, enforced); a stop-signal kind starts
   the pain protocol (rule `safety.elbow.stop`, enforced, red banner). A challenge session is made after the
   answers. A session the app built itself was made before them, so when an answer switches the challenge's
   protocol on or off, nothing starts yet: the card shows the message and the session built again under the new
   limits, and the user starts that one. "Worse" readiness produces a
   suggestion card ("Feeling worse: 1 set fewer per exercise today? Apply / Keep"), never an automatic
   change (D10).
4. The session service starts (foreground service type `health`, fallback `specialUse`, C28), the
   params version is pinned for the session, and Live Session opens.

### 9.9 Empty, error and offline states

* No goals and no challenge: `SETUP_NEEDED`, with "Train without goals" for who only wants to log.
* A challenge but no goals: the card works, and the notices offer to set goals.
* No calendar permission: the card works without planned events; the calendar's state stands on Plan and in Settings.
* Engine error, or a challenge that could not be read: the `ENGINE_ERROR` card (7.5). The home exercises, the bodyweight,
  the history and the Change sheet keep working. When the challenge could not be read, the sheet offers no suggestions,
  because they may miss its rules.
* Offline: no visible difference (everything is local).
* Local-only (D152): no visible difference either, except that no sync line ever shows (9.2).

### 9.10 Fed by

`today` (options, verdict, excluded families, reason codes), `weekplan` (week strip, next session),
`calendar.classify` + `challenge.calendar` (today's events and slot matches), `challenge.plan` +
`challenge.materialize` (challenge session, mode, habits), `select` / `rx` / `time` (option
previews, trimming), `safety` (banners, hard rest), `bodyweight` (weigh-in staleness),
`ui.todaycard` (composition; ALGORITHMS_PLANNING section 19.1).

### 9.11 Emits

`screen_viewed`, `today_card_shown`, `today_action`, `time_budget_selected`, `why_opened`,
`habit_toggled`, `prompt_shown` / `prompt_answered` (weigh-in), `session_started`.

---

## 10. Screens: Plan (`plan`) and Goals (`goals`)

Since D114 the former Week tab is two tabs. Plan shows everything below except 10.8; Goals shows the muscle volume
bars of 10.8 with its own week arrows (this week and past weeks; there are no bars ahead) and a link to the muscle
goals. On Plan, two fingers moving apart or together vertically zoom the grid's hours (hour height 24-144 dp,
default 48, kept on the phone; the time under the fingers stays put); one finger still scrolls, taps and long-presses
as before. The sketch below predates the split.

### 10.1 Purpose

Show the current ISO week as recommended by the planner next to what is actually in the calendar,
explain every rest or blocked day, let the user put a recommended session into the calendar with one
tap ("Plan it", D11), and show weekly muscle volume against targets.

### 10.2 Layout

```
+-------------------------------------+
| Week 41 · 5-11 Oct          <   >   |
| OAP block 1 · week 5 · deload + test|
| Gym visits: 4 planned of max 4      |
|      RECOMMENDED      CALENDAR      |
| Mon  - Past           Schaken 19:30 |
|        (busy)                       |
| Tue  v C (done)       [E] sessie C  |
|                       19:45         |
| Wed  - Rest: better   -             |
|        Fri; free for                |
|        legs / push                  |
| Thu  * OAP A + legs   [E] sessie A  |
|        add-on ~14 min 19:45  Adopt  |
| Fri  o Legs + push +  -   [Plan it] |
|        rear delts ~50               |
| Sat  x Rest           -             |
|        day before test              |
| Sun  T OAP test       [E] testdag   |
|                       13:00  Adopt  |
|                                     |
| MUSCLE VOLUME (hard sets this week) |
| Quads   ::::::------  0 (+3) / 6  ! |
| Chest   ##::--------  2 (+2) / 6    |
| Lats    covered by challenge        |
| Calves  ##########    3 / 3    mnt  |
+-------------------------------------+
| Today  Week  Exercises  Chall.  You |
+-------------------------------------+
```

As built (D83, replacing D82's stacked rows), the days are a calendar time grid: hours down, days across, gym
sessions as accent blocks (done ones with a check), the planner's suggested sessions as outlined blocks, and every
other event as a muted block in the background colour, always 7 days on the screen (D84). Tapping a day header or a
block opens the day sheet (10.9); tapping an empty spot plans a session there and a long press drags a gym session
(10.4). The sketch above shows the content, not the layout. A visit with a friend is one block for its whole length, with
the friend's initial in the corner. It cannot be dragged, and its day takes no other session of the user's own (28.5).

`[E]` = an event from the user's calendar without the app's marker; an app-written event shows
`[App]` with the `edit_calendar` icon. In the real fixture week the C, A and test events were created
by hand (by Claude, before the app existed), so they are unmarked and show "Adopt" (D11).

The rows follow the expected week plan of ALGORITHMS_PLANNING section 21.7 (the volume numbers are
illustrative). Wednesday is the day before session A. It is an ordinary gap day (D15, C50): a general
legs and push session may be recommended and planned there, and there is no whole-body penalty for it
in v1. Only the 24 h protected window before A applies (no lats, biceps, brachialis or forearm work,
C12), so the Wednesday row and its day sheet say "free for legs / push" and never "blocked". In this
week the planner prefers Friday (a Wednesday session would take the legs out of Thursday's add-on), so
Wednesday is a soft rest day with the reason "better Friday"; in a week where Wednesday scores best, the
row shows `o Legs + push` with Plan it, as in the synthetic GF-UX-01. Light pull work with low grip
demand (for example the reverse pec deck for the rear delts) may appear on a gap day only when the
user's goals ask for it (C50). The rows that are blocked are the day before a test (Saturday here; not the day before B, D164)
and any day a safety state forbids. Tuesday's C event is in the past, so it is not offered for adoption
(ANDROID section 24.2, G2).

### 10.3 Day rows

Each row has three parts: the day, RECOMMENDED (from `weekplan`, including challenge sessions from
`challenge.plan`) and CALENDAR (from `calendar.classify` + `challenge.calendar` matches).

| Row kind | Recommended column | Calendar column | Actions |
|---|---|---|---|
| Done | `v` + session name + "(done)" | linked event title, if any | Tap: session summary |
| Challenge, matched | `*` slot name | event title + time; `[App]`, or `[E]` + Adopt | Tap: day sheet |
| Visit with a friend (28.5) | `*` the user's session + "with Sanne" | the day's other gym events | Tap: day sheet |
| Challenge, not in calendar | `*` slot name | "Adding..." until written | The app writes it automatically for the current and the next ISO week (D11) |
| Recommended general, not planned | `o` type + est. minutes | "-" + `[Plan it]` | Plan it (10.4) |
| Recommended general, planned | `o` type | event title + time | Tap: day sheet |
| Planned by the user, not recommended | "-" "Planned, not recommended" + the reason (D167): "The plan has nothing left for it that day", "Too little time for a useful session", "Too close to another heavy leg session", "Too close to another heavy pull session" or "Rest before test Sunday" | event + "planned (not recommended)" | Tap: Why (the same reason) |
| Rest (soft) | `-` "Rest" + reason (recovery, no slot, maximum visits reached) | | Tap: Why |
| Blocked (hard) | `x` "Rest" + rule ("day before test", "protected window before A") | | Tap: Why (rule id, challenge) |
| Free with limits | `-` "Free (no pull)" or "Free (legs/push only)" | | Tap: day sheet with the allowed families |
| Busy | reason from the calendar (for example chess) | event title | none |
| Run | `run` badge + minutes | event title | none; runs count as leg fatigue only (F6) |
| Conflict (C36) | "Test postponed: no clean session yet" | "testdag 13:00" | `[App]` event: already rewritten to session B (info line). `[E]` event: "Rename to session B" / "Keep" |

Reasons use the same template strings as reason chips (19.1), and every row has a Why.

### 10.4 Plan it (D11)

* One tap on `[Plan it]` writes the recommended general session to the primary calendar: title
  `Gym — Legs + push` (English labels for general sessions, F25; challenge events use the
  definition's Dutch title template), location = the gym profile location, start = the planner's
  suggested start (inside the usual training window), duration = est. minutes plus the 5 min
  changeover, because a calendar gym event is training time (F11, C49; the write itself is specified
  in ALGORITHMS_PLANNING section 8.9), description = exercise lines (English) + a final marker line.
* The marker format is the single format of C37, shared with `challenge.calendar`, DATA_MODEL and
  ANDROID, so the app only ever edits its own events (D11): the last line of the description is
  `[fitapp:v1 <uuid> <slotKey>]`. For a general session `<uuid>` is the recommendation id and
  `<slotKey>` is `gen/<isoYear>-W<ww>/<isoDow>`, for example `gen/2026-W41/3` for Wednesday 7 October;
  challenge events use the enrollment id and `oap/<slot>/<isoYear>-W<ww>` (for example
  `oap/C/2026-W42`). The slot key matches `[A-Za-z0-9_./-]{1,64}`. Parsing and the edit policy are
  owned by ANDROID sections 16.5 and 16.7 (C37).
* Snackbar "Added to calendar · Undo" (Undo deletes the app's event while it is still unmodified).
* The tap writes at once (D82): to plan another time or day, the user moves the event in their calendar, and the
  moved time is kept (`user_moved`). Plan it is offered for the recommended general items of the current and the
  next week, on the row, in the day sheet (10.9) and as the Today card's "Plan it in calendar" (9.3).
* While the user has not edited the event, the app keeps its exercise lines in step with the plan for that day
  (D82); its title names the session type ("Gym — Full body", D84). The app never moves the event or changes its
  session type on its own, and never deletes it on its own.
* In the Week grid (D84), tapping an empty spot opens "New gym session" at that time (type, length, preview, "Add to
  calendar"), and a long press lifts an app gym event or a suggestion so it can be dragged to another time or day; a
  dropped event is written with Undo and reads "Moved by you"; a dropped suggestion only moves on the phone and is
  planned at its new time from the day sheet. When the
  planner stops recommending a session that day, the row reads "planned (not recommended)" with Remove.
* Without WRITE_CALENDAR, Plan it opens the permission sub-step first.
* Emits `plan_it_tapped {date, type, recommendation_id}` and `calendar_event_written {op: insert,
  kind: general, instance_key, marker_key: gen/2026-W41/3, cause: plan_it, provider_rows}` (a refused or
  failed write is `calendar_write_failed {op, error_class}` instead).

### 10.5 App-written events, adopt, and challenge write-back

* Challenge sessions and test days for the current and next ISO week are written and updated
  automatically by `challenge.calendar` (D11), with the definition's title template (Dutch for OAP,
  for example "Gym — sessie C (volume en techniek)", F25) and an English description. The Week tab
  shows them with `[App]`. When a recalculation changes a session's content, the description is updated
  silently (unless the user edited it, see below) and a one-line info appears on that row for 24 h:
  "Calendar updated: loads changed after test day".
* Unmarked events are never modified (D11). An unmarked event that matches a challenge slot shows
  "Adopt". Adopting appends the marker line to the event's description after a one-line explanation
  in a sheet ("The app will keep this event up to date: title, time and exercise list." `[Adopt]`
  `[Not now]`). This is needed once for the events Claude created by hand.
* User edits to an `[App]` event follow the edit policy owned by ANDROID section 16.7 (C37), and the
  Week tab only shows its result:
  * A time the user moved wins: the app never moves the event back, and the planner treats the new
    time as the anchor. The row shows "Moved by you".
  * A title or description the user edited stops all app updates for that event (C36 slot-type
    changes then appear as a "Rename?" prompt). The row shows "Edited by you: the app no longer
    updates this event".
  * The app deletes only its own unmodified future events; for any other event it asks once ("Remove
    'Gym — sessie B' from your calendar?").
  * An event the user deleted is respected: the app does not re-create that slot for that week; the
    row offers "Add to calendar".
* Emits `calendar_event_adopted {slot, instance_key}`, `calendar_event_written {op, kind, ...}`.

### 10.6 Degraded mode (no calendar)

If calendar permission is missing or the provider fails, a muted banner shows "Planning without your
calendar. Challenge sessions are placed on their preferred days. [Connect]". The CALENDAR column
shows "-" everywhere and Plan it is replaced by "Connect calendar".

### 10.7 Week navigation

* `<` and `>` move by one ISO week. Past weeks are read-only (done sessions, volume achieved). The
  current and next week are interactive. Further weeks show the challenge block structure only
  ("Block 2 · week 3") with no recommendations.
* Swiping between weeks is not offered (P5); the arrows are 48 dp targets.

### 10.8 Muscle volume bars

Rendered by `ui.volumebars` (section 19.5). One row per muscle group with goal Improve or Maintain;
Skip groups collapse into one line. Each row: group name, bar (done solid, planned remaining dotted,
target tick, MRV marker), numbers `done (+planned) / target`, goal tag, and a `!` when the
WarningEngine reports a deficit (amber) or an overshoot. Groups owned by an active challenge show
"covered by challenge" instead of a bar (D6; challenge volume is exempt from MRV warnings). Tapping a
row opens a sheet with the per-exercise contributions this week and the Why for the target.

Planned counts everything still ahead this ISO week (D113): the challenge's sessions and habits, and the week
plan's general sessions (recommended sessions, the user's planned gym events, add-ons). The sheet lists done
exercises first, then committed challenge exercises and each planned general session ("Thu · Legs + push") as
"planned". The `!` deficit uses the same projection.

### 10.9 Day sheet

Opens from any day row: the date, the recommended session (exercise list preview, est. minutes,
reasons), the calendar event (title, time, marker status, classification and "Correct"), a readiness
preview for the families involved ("legs 100 % recovered"), and actions: Start (today only), Plan
it, Adopt, Remove app event (with undo), Change (D92), Correct classification. A visit with a friend shows the pill "With
Sanne", the user's exercises and "Open the visit". A day from today on that can have one offers "Train with a friend"
(28.5).

Change appears on a planned general session the app wrote that still lies ahead (link `active`, `user_moved` or
`user_edited`; not on challenge sessions, test days or the user's own events). It opens the New gym session sheet as
"Change gym session" with the session's type and length preselected and the start fixed (no ±30; moving is a drag);
"Save" is enabled once the type or the length differs. Saving rewrites the same calendar event (title, exercise lines,
end) and shows "Session changed · Undo".

### 10.10 Empty, error and offline

* No challenge and no goals: only calendar events are shown; the recommendations column says "Set
  your muscle goals to get recommendations".
* Planner error: the RECOMMENDED column shows "-" and one row says "Couldn't plan this week (weekplan
  error)". The CALENDAR column still works.
* Offline: no change.

### 10.11 Fed by

`weekplan`, `challenge.plan`, `challenge.contract` (blocked days, protected windows, add-on slots),
`calendar.classify`, `challenge.calendar`, `today` (today's row), `setcredit`, `targets`,
`warnings`, `ui.volumebars`, `runs`.

### 10.12 Emits

`screen_viewed {iso_week_offset}`, `week_day_opened`, `plan_it_tapped`, `calendar_event_written`,
`calendar_event_adopted`, `calendar_correction`, `volume_row_opened`, `why_opened`.

---

## 11. Screens: Live Session (`session.live`, full-screen flow)

### 11.1 Purpose

Log every set with as few taps as possible (typical working set: one tap), follow the prescription,
deviate freely with reasons captured in zero or one tap, rest with a reliable timer, and never lose
data. This is the most-used screen; every rule in section 2 applies here most strictly.

### 11.2 Screen structure

```
EXERCISE VIEW                            SCHEDULE VIEW
+-------------------------------------+  +-------------------------------------+
| v  Session A          Finish     :  |  | v  Session A          Finish     :  |
|    32:10 · 6 of 13 sets             |  |    33:40 · 7 of 13 sets             |
| =========------------               |  | =========------------               |
| [ Exercise ] [ Schedule ]           |  | [ Exercise 2:18 ] [ Schedule ]      |
| WEIGHTED PULL-UP               :    |  | v 2 done                        v   |
| ( Set 2 of 2 )                      |  | > Weighted pull-up          * * o   |
| BW + 22.5 kg x 4 · 2 in reserve (i) |  |   Top hold (L/R)            o o o   |
| Last  BW + 22.5 x 4 4 4 3 · 1 Oct   |  |   90-degree hold (L/R)        o o   |
|                                     |  | Add-on · legs · ~15 min         :   |
|  ( - )     BW + 22.5 kg     ( + )   |  |   Leg press                   o o   |
|            20 + 2.5 on belt         |  |                                     |
|  ( - )        4 reps        ( + )   |  |                                     |
|        Why the change · Flag        |  |                                     |
| Reps left in the tank?              |  |                                     |
| [ 0 ][ 1 ][ 2 ][ 3 ][ 4 ][ 5+ ]     |  |          + Add exercise             |
+-------------------------------------+  +-------------------------------------+
```

The two views sit side by side in a horizontal pager (D124). The segmented control "Exercise ·
Schedule" under the progress bar switches with one tap, a horizontal swipe does the same. While a rest or
interval counts down and the schedule is shown, the Exercise segment carries its digits. Swiping is off
during a hold's lead-in and hold, so the "tap anywhere to stop" target never turns into a view change. The
screen always opens on Exercise (restore, deep links, mini-bar, notification).

Banners sit at the top of the exercise view. Safety banners stay in full; of the advisory banners
(time-budget trim, rule notice, the warning banner) one shows at a time, the next after it is dismissed,
and "N more notes" opens the notes sheet as before; with no advisory banner showing it reads "N notes" (D130). The rule line with Undo (11.10) stays on its own.

The navigation bar is hidden. Status bar stays visible (time, battery, the alarm icon during rest
when `setAlarmClock` is used).

### 11.3 Header and session menu

* `v` (48 dp): minimise. Returns to the previous tab and shows the mini-bar (3.3).
* Title: session name ("Session A", "Legs + push", "Free session").
* Elapsed time since the session's start Instant (mm:ss, then h:mm:ss).
* "Finish" (text button, 48 dp). See 11.14.
* `:` session menu: Add exercise · Report pain · Time budget (shows the 45/60/75/90+ chips again) ·
  Notes · Show warm-up · Abandon session.
* Status icons left of Finish, only when relevant: `cloud_off` (offline with pending changes, muted),
  advisory icon if a reliability check fails (alarm or notifications), safety icon while a safety
  state is active (the red banner is shown below the header in that case).

The progress bar counts working sets (warm-up sets excluded; a unilateral L+R pair counts as 1 set,
matching C7).

**Overrun line (C63).** When the elapsed time plus the remaining estimate from `time` (TIME-1) exceeds
the session budget (the selected time chip) by more than 10 min, a muted line appears under the
progress bar: "About 12 min over your 85 min. Options: Time budget". Tapping it opens the time-budget
chips (9.4), so `time` can trim the rest of the session. It is shown once per session and logged as
`session_overrun_shown`. The 10 min margin is fixed by C63; it is the `PlatformConfig` key
`session.overrunLineMin` (ANDROID section 25.5, outside `params_hash`, C54), not a params key. Whether it works is visible in the share
of sessions that still end more than 10 min over budget after the line was shown; a different margin
needs a change of C63 first.

### 11.4 Exercise list (schedule view)

The list is plain (D124, schedule S1): one row per exercise with the name on the left and, on the
right, one dot per set: filled `accent` for a set done, an `accent` ring for the current set, an outline for
a set to do. An exercise with more than six sets shows "3/8" instead of dots. There are no per-set lines
and no hint text. Done, ended and skipped exercises fold into one "N done" row at the top, which expands
in place.

| Row state | Marker | Text | Tap |
|---|---|---|---|
| Done | inside "N done"; check, muted | name + dots | opens Add/remove sets (D141); a higher count reopens it, makes it current and switches to the exercise view |
| Current | `raised` row | name + dots, bold | switches to the exercise view |
| Pending | none | name + dots | makes it current and switches to the exercise view (jump) |
| Deferred | "later" tag | name + dots | makes it current and switches |
| Skipped | inside "N done"; strike-through, muted | name + "skipped" | none |
| Ended early | inside "N done"; check, muted | name + dots | makes it current |
| Excluded by a rule | inside "N done"; lock icon, muted | name + "skipped today: elbow trace" | Why (enforced safety rule, no override) |

A unilateral item (name + " (L/R)") counts L+R pairs (C7), one dot per pair; a warm-up item does not
carry the suffix.

Block labels (C34) are small muted text, shown only when the session has more than one block:
"Warm-up", "OAP · Session A" (challenge block), "Add-on · legs · ~15 min" (general block built by
`select` with the add-on capacity from `time`, the contract's allowed patterns and forbidden muscles).
The add-on label has a `:` menu with "Skip" (at once, with Undo, D176) and the family
choices. A general session has a single block without a label.

Long-press (300 ms) on a pending row starts drag-to-reorder with a `LONG_PRESS` haptic. The exercise's `:`
menu has no "Move up" / "Move down" since D132. Moving an item of the challenge
block out of the program's order shows an advisory line once: "Order changed from the program
(Session A does one-arm work first, while fresh)."

"+ Add exercise" at the end opens the Add exercise sheet (16.6).

### 11.5 Blocks

**Warm-up block.** For challenge sessions, the challenge's fixed warm-up (OAP `warmup10`: 20 face pulls,
10 scap pulls, 2 ramp pull-up sets; no cardio since `oap@1.5.0`, D44). For general sessions, an optional "General
warm-up · 10 min" row (TIME-1 budgets it, C19). The block card replaces the set card while it is
current:

```
| WARM-UP · 10 min                    |
| Face pulls x 20     [   Done    ]   |
| Scap pulls x 10     [   Done    ]   |
| Pull-up ramp  BW x 3 [Done] x 2 [Done]|
| [========== All done =============] |
```

Warm-up items are logged with one "Done" tap each, without RIR (C63: D9 applies to working sets); the
rows carry `rir_source = missing` (DATA_MODEL E5) and never enter an estimator. Specific warm-up sets
generated by `warmup` (WARMUP-1) for a
working exercise appear as the first rows of that exercise's card ("Warm-up BW x 4 [Done]",
"Warm-up +12.5 kg x 2 [Done]"), also without RIR. Add-on blocks have no second general warm-up, only
specific warm-up sets (C34).

The warm-up card has a "Skip warm-ups" link under Done (D104); while the rest before a warm-up counts down,
the link shows in place of the hidden log row and leaves the rest running (D132). The set card's menu has no
"Log working sets" since D132; on a working-set card it offers "Log a warm-up set", which adds one warm-up: once
it is logged the card goes back to the generated warm-ups left, else to the working sets (D104). "Skip warm-ups"
holds for that exercise for the rest of the session, also after leaving the screen or a restart: it is written
as `warmup_switched` and read back when the live screen opens (D81). Another exercise
still starts with its own warm-ups.

A generated bodyweight warm-up shows "BW" also on an exercise loaded with held plates or the belt, and "Bodyweight
only" or "+ Add weight" on a warm-up card change that warm-up only (D104). A warm-up done heavier than planned
drops the planned warm-ups at or below it; "Warm-up i of n" counts the warm-ups done, the one on the card and the
planned ones still heavier than the load on the card, so it follows the load as it is edited (D135). A warm-up
prefills from last time's warm-up at the same position, never lighter than today's last warm-up (D105). Warm-up
loads sit on a coarser grid (D106), and the exercise page's "Warm-up sets" (Auto, None, 1, 2, 3) caps their count;
after two sessions in a row with all warm-ups skipped or fewer done than planned, the Session Summary offers to set
it (D107).

**Challenge block.** Materialized by `challenge.materialize` for the current phase and mode
(deload, test pending, injury). Items excluded by rules are shown, not hidden ("Calibration
negative: skipped today, elbow trace reported").

**General / add-on block.** Built by `select` (+ `order`, `rx`, `warmup`, `rest`). Exercises in it
follow the user's preferences and the contract (forbidden muscles never appear).

### 11.6 The current-set card: common anatomy

From top to bottom:

1. **Title row**: exercise name (Title L, wraps to 2 lines rather than truncating), "Set 2 of 4"
   ("Set 2 of 4 each side" for unilateral work, where an L+R pair is one set, C7), side badge for
   unilateral work, `:` exercise menu (D132: Swap · Skip exercise · Do later · Add/remove sets (C63) · Log a warm-up set (working-set cards) · End
   exercise · load-mode switches · Stack setup (machines with a kg or
   lb stack, D43: unit, step, lightest and heaviest of this machine; the card rebuilds on the new
   stack, and an exercise on that machine without a working set is prescribed again on it, D80) · Note ·
   Exercise details).
2. **Target line**: the prescription from `rx` (or the challenge item in RULE mode, C15), for example
   "Target BW + 22.5 kg x 4 · aim: 2 in reserve", with `(i)` opening the Why sheet for this
   prescription (RX-1 mode MODEL / DOUBLE / RULE, rule id, numbers). An amber dot appears when the
   WarningEngine has a note on this item (for example "3 sets (you prefer 2)", or a challenge rule load
   above the generic load-jump cap, D13 / C45). When a challenge in-session rule changed the remaining
   sets, a "Rule: ... · Undo" line sits directly under the target line (11.10). While the next working set of a
   general exercise waits untouched, its reps follow the last set and the rest (ALGORITHMS B13.7, D69): while the rest timer
   runs, the rest at which it ends, so the target shown during the rest is the one for 0:00; a +/- tap refits at once, a skip
   refits for the rest taken, and in overtime the target follows the rest taken every 30 s (D140). The line ends with
   "· for 3:30 rest". The load never goes up this way; when even the bottom of the range would end more than
   a rep under the aim at the planned load, the target moves to the next lighter load where it does not and the line ends with
   "· lighter for 3:30 rest"; a set planned lighter than the first goes back up (never above the first set's load)
   when the last set shows the range fits there, "· heavier for 3:30 rest" (D129).
3. **Last line** (muted): the last performance of this exercise, same set index first:
   "Last BW + 22.5 x 4 4 4 3 · Thu 1 Oct"; when the load changed between sets each load is named,
   "Last 12 x 6, 10 x 10 10 · Wed 18 Nov" (D129).
4. **Load stepper row** (if the load type has a load) and a secondary line (plate breakdown, assist
   kg, one-arm load).
5. **Reps stepper row** (or the hold result row).
6. **Reason and flag line** (D124): one muted line "Why the change · Flag", each link shown only when
   it applies (reason chips only when deviating, 11.8; flags only for exercises that define them, 6.4).
   A link opens a bottom sheet with the chips; a chosen reason or flag shows as a pill on the line, and
   tapping it opens the sheet again.
7. **Log row** (pinned below the card): label + RIR chips (D9), or Felt chips for holds.

Values are prefilled by `ui.prefill` (section 19.2). A typical set therefore needs zero edits and one
tap.

### 11.7 Card variants by load type

| Variant | Load row | Secondary line | Step | Notes |
|---|---|---|---|---|
| External (barbell, dumbbell, machine, cable) | `( - ) 60 kg ( + )` | plates per side for barbells ("20 + 5 per side"), "per hand" for a pair of dumbbells (also a pair per side on a split squat or lunge, D142), "one dumbbell" on a one-arm row or a goblet squat | loadable increment | Dumbbell loads are per hand |
| Bodyweight only | none; "BW" label with "+ add weight" text button | | | "+ add weight" turns the row into weighted bodyweight |
| Weighted bodyweight (dip belt) | `( - ) BW + 22.5 kg ( + )` | plate breakdown on the belt "20 + 2.5" | next loadable belt combination | System load is never shown here; it is in Why (BW 70.7 + 22.5 = 93.2 kg) |
| Assisted, pin (lb machine) | `( - ) harder  Pin 40 lb  easier ( + )` | "≈ 24.6 kg assist · one-arm load 46.1 kg" or for two-arm "effective 46.1 kg" (1 decimal, C54) | 5 lb | Lower pin = harder; arrow icon + text. Native lb shown, kg secondary (C2, D12) |
| Assisted, fingers (ordinal) | `( - ) harder  3 fingers  easier ( + )` | "towel / finger assist" | 1 finger | Ordinal only, never converted to kg (C2) |
| Timed hold | none or pin / added load if the hold is loaded | implement note ("fixed neutral handle") | | Hold card (11.7.3) |
| Eccentric (negatives) | as weighted or assisted | plate breakdown | as above | Extra "Shortest lowering" stepper (11.7.5) |
| Top-hold rounds | none | "Round 2 of 3 · 4 attempts" | 0.5 s | Round entry (11.7.4) |

#### 11.7.1 Assisted pin, two-arm or one-arm

```
| ASSISTED ONE-ARM PULL-UP  Set 2 of 3 :|
| Target 5 reps/arm · aim: 2 in reserve |
| Last  50 lb  L 5 5 4 · R 5 4 4 · 29 Sep|
|                                     |
| ( - ) harder   Pin 50 lb  easier ( + )|
|   ≈ 29.2 kg assist                  |
|   one-arm load 41.5 kg  (59 % BW)   |
```

The pin applies to both sides by default (one pin per set, set by the program). "Different pin for
right" in the exercise menu allows a per-side pin; each side row stores its own raw pin, unit,
machine id and computed assist kg (C2).

#### 11.7.2 Unilateral pairs (left first, right no more than left)

```
| ASSISTED ONE-ARM PULL-UP  Set 2 of 3 :|
| Target 5 reps/arm · aim: 2 in reserve |
| ( - ) harder   Pin 50 lb  easier ( + )|
|        LEFT (first)      RIGHT      |
| reps  ( - ) 5 ( + )    ( - ) 5 ( + )|
|        active            waiting    |
| [ Torso rotated ]                   |
| LEFT · reps left in the tank?       |
| [ 0 ][ 1 ][ 2 ][ 3 ][ 4 ][ 5+ ]     |
```

Flow:

1. The left side is active (side order from the definition, `sideOrder: [L, R]`; default left first).
2. Tapping a RIR chip logs the left side row (`side = L`, counts 0.5 set, C7). Snackbar "Left logged ·
   Undo".
3. If `rest` returns a between-sides rest of at least 10 s (`timer.minTimerS`, ANDROID section 12.3,
   C54), a short inline countdown runs; otherwise the card shows "Switch to your right arm" for 1.5 s
   (no timer, no alarm). A challenge item's `rest_s_between_sides` (D158) is that rest: from 10 s it runs as the
   normal rest timer (with its alarm) before the right side.
4. The right side becomes active. If the exercise has the side rule "right does no more clean reps
   than left" (the challenge's target-only in-session rule `ins.scap.matchLeft`), the right reps
   prefill becomes `min(target, left reps)` and a hint shows: "Right ≤ left: 4 clean reps".
5. If the user raises the right reps above the left, an advisory line appears: "Right above left
   (program rule: right ≤ left)". It never blocks.
6. Tapping a RIR chip logs the right side row; the pair is complete; the rest timer starts with the
   after-pair rest.

Per-side values and asymmetry are stored per row; the UI never merges sides.

#### 11.7.3 Timed holds (hands on the bar, phone on the floor)

Four phases in one card:

```
READY                                  LEAD-IN
| ONE-ARM DEAD HANG   LEFT  1 of 4  : | |              3                      |
| Target 10 s · stop when your torso  | |   get on the bar · beeps 3, 2, 1    |
| turns · fixed neutral handle        | |            [ Cancel ]               |
| Last  L 10 10 9 10 · 1 Oct          |
| [====== START (5 s lead-in) ======] |

HOLDING                                RESULT
|             00:07                   | | Result   ( - )  10 s  ( + )         |
|   ==========-----  target 10 s      | |   (timer ran 12.4 s)                |
|   TAP ANYWHERE TO STOP              | | [ Torso rotated ]                   |
|   beep every 5 s, double at 10 s    | | How did it feel?                    |
|                                     | | [ Max ][ Hard ][  OK  ][ Easy ]     |
```

* **Lead-in.** Default 5 s with audible and haptic 3-2-1 for the last three seconds (the user needs
  time to put the phone down and grip the bar). Options 3 / 5 / 10 s in You > Rest and alerts.
* **Always in view.** When the lead-in starts and again when holding starts, the set column snaps
  (no animation) so the countdown or the hold timer is fully on screen. A timed item's countdown
  (11.7.6) does the same by snapping the column to its top, where the rest card shows it.
* **Holding.** Count-up in the 96 sp hold timer style (4.2), a bar filling toward the target, a beep and 40 ms tick every 5 s, a
  double beep and double pulse at the target. While holding, the whole screen except the header is
  one stop target ("tap anywhere"), because the user taps with a chalky or sweaty hand after
  letting go. Beeps stop after the target.
* **Result prefill.** For prescribed holds that do not go to failure: if the timer ran at least as
  long as the target, the result is prefilled with the target (the double beep is the release cue);
  otherwise with the elapsed time rounded down to the step. For maximum holds (test day, or items
  marked `toFailure`): the elapsed time rounded down. The user corrects with the stepper; the raw
  timer value is logged too (`hold_timer_s`) so reaction delay can be studied.
* **Step.** 0.5 s when the target is below 10 s, otherwise 1 s.
* **Felt chips log the hold** (D9): Max = 0 s in reserve, Hard = 2 s, OK = 5 s, Easy = 10 s or more
  (lower bound) for `hold` (HOLD-1).
* **Stop condition.** The stop condition from the definition is printed in the target line ("stop
  when your torso turns"); the torso-rotation flag is offered in the result phase.
* Unilateral holds run left then right, as in 11.7.2.
* A hold longer than 300 s auto-stops (`hold.maxHoldS` of `PlatformConfig`, ANDROID section 25.5,
  19.9, C54).

#### 11.7.4 Top-hold rounds x attempts

OAP session A has top holds as 3 rounds x 4 short attempts per arm. Running a lead-in for every
0.5-8 s attempt would be slower than the attempts themselves, so rounds use a compact entry:

```
| ONE-ARM TOP HOLD   LEFT · round 2/3 :|
| 4 short attempts · no help          |
| Attempt  1      2      3      4      |
|        (-)1.0(+) (-)0.5(+) ...        |
| [ Count seconds aloud: off ]        |
| How did the round feel?             |
| [ Max ][ Hard ][  OK  ][ Easy ]     |
```

Attempt fields are prefilled from the previous round of the same arm (or 0), step 0.5 s; the
optional "count aloud" plays one beep per second while the user does the round. The felt chip logs
four rows with `round_index` and `attempt_index`. The deload transform of rounds is decided by
`challenge.materialize`: rounds are halved and rounded up like sets (CHALLENGE_ENGINE section 6.4), so
the 3 rounds become 2 in the deload and test-pending weeks.

**Assisted rounds (D158).** Since `oap@1.18.0` session A's top hold is 2 rounds of 2 holds per arm on the assisted
machine (`oa_top_hold_machine`). The round card then shows the pin row of 11.7.1 above the holds (the pin logs with
every hold of the round) and the line reads "2 holds · aim 5-8 s" (the item's `hold_s`); the fields are "hold 1",
"hold 2". On the bar (`topBar`) the card has no pin and reads "2 holds · no help · aim 5-8 s". The setup review and the
calendar text say "2 rounds × 2 holds 5-8 s · pin 20 lb". After the left arm's round a 60 s rest timer runs before the
right arm (`rest_s_between_sides`, 11.7.2); the test day's top hold has the same 60 s between the arms.

#### 11.7.5 Eccentric sets (negatives)

```
| WEIGHTED NEGATIVE   Set 1 of 3     : |
| Target 2 reps · lower in 5 s or more |
|  ( - )    BW + 47.5 kg     ( + )    |
|           20 + 20 + 5 + 2.5         |
|  ( - )       2 reps        ( + )    |
|  Shortest lowering ( - ) 6 s ( + )  |
| [ Count 1 per second ]  [ Jerky ]   |
| How did the set feel?               |
| [ Max ][ Hard ][  OK  ][ Easy ]     |
```

* "Shortest lowering" stores the minimum lowering time over the set's reps in `set_logs.ecc_s_actual`,
  because the program's rules use the minimum (`min(ex.neg.ecc_s) >= 8` to progress, `< 5` to reset);
  CHALLENGE_ENGINE section 3.7 maps `ecc_s` to this value.
* "Count 1 per second" plays a lead-in and then one beep per second, to pace the lowering.
* The flags come from the item (`flagsOffered`): `jerky` on the weighted negatives, `jerky` and
  `hand_shift` ("Hand shifted") on the one-arm negative.
* Negatives are logged by lowering time plus the effort chips Max / Hard / OK / Easy, like holds; there
  is no RIR chip, because RIR is meaningless for negatives (C66; D9 covers dynamic working sets). The
  effort chip is the log action, as on hold cards (`set_logged.log_control = felt_chip`); the shortest
  lowering goes to `set_logs.ecc_s_actual` and the `jerky` flag to the set's flags.
* Eccentric sets never enter SSE-1 (C8); that is the engine's concern, not the UI's.

#### 11.7.6 Timed cardio item

No challenge warm-up holds one since `oap@1.5.0` (D44); the behaviour stays for a timed item a definition
may add. "Row 3:00 [Start 3:00]" runs a countdown in the block card with the rest-end alert at zero. It is
alarm-backed (D33): `RestTimerController` with `purpose = interval` (ANDROID 12.3), so the alert arrives
with the screen off and the session notification shows "Row · 1:12 left" with −15 s / Skip / +15 s. At zero
the row is logged done with its seconds; a Done tap before zero (on the card or in the notification, where
Done replaces Skip) logs the measured seconds, and so does logging another set while the row counts down.

### 11.8 Logging, deviation and reason chips

**What one RIR tap stores** (domain row in `set_logs`, written in one Room transaction together with
the `set_logged` event, C23/C24):

* targets (`planned_*`) and actuals: load in native value + unit + kg, machine id and computed assist
  kg (C2), added kg, reps or hold seconds, side (`both | L | R`), set kind (`working`), round and
  attempt index where relevant, eccentric seconds, flags[].
* `rir_reported` exactly as tapped (0-5; "5+" stored as 5 with `rir_is_lower_bound = true`),
  `rir_source = chip`. The raw value is what challenge rules evaluate (C17); the general engine applies
  RIRCAL-1's bias itself.
* bodyweight snapshot (C32) and the timestamps `completed_at` (the tap) and `started_at` (11.13.8).
* rest fields with the DATA_MODEL section 9.6.4 `set_logs` column names, which are canonical (C55):
  `rest_timer_planned_s`, `rest_adjust_s`, `rest_timer_overridden`, `rest_before_s`, `rest_source` and
  `rest_end_reason` (11.13.8).
* `deviation_reason_code` if a reason chip was chosen (null when untouched, counted as `none` in
  reviews).
* Column names, set kinds, sides and set flags are the DATA_MODEL section 8 codes (C38).

**Deviation detection** is computed by `ui.prefill` (`deviation(set)`, section 19.2): the load is at
least half a step away from the target, reps outside the target (or the range), a hold below 80 % of
the target, or the side rule broken. A load that is only the default placeholder (no target, no
history) or that the card asks the user to pick (a probe set without a system load) is no target, so
choosing a weight there is not a deviation (D127). When the user changes a value so that the set deviates, reason
chips appear above the flags, ordered by `ui.reasonchips` (section 19.3):

```
| > Why the change?                   |
| [Too easy] [Feeling good] [Other]   |
```

After a set is logged, a RIR at least 2 away from the target RIR also counts as a deviation; the
optional chips then appear in the rest card for that logged set ("4 in reserve, aim 2. Why?").
Untouched chips are logged as `none`. Chips never block logging. Since D124 the chips sit in a bottom
sheet opened from the "Why the change" link of the card's reason and flag line (11.6 item 6), not inline.

**Undo.** "Set 2 logged · Undo" for 6 s. Undo soft-deletes the row, cancels the rest timer it started,
restores the card with the same values, and emits `set_undone`.

**Edits later.** Tapping a logged set in the list opens Set edit (16.14). Edits are stored
(last-writer-wins row, C23) and every edit emits `set_edited {field, from, to}`.

### 11.9 Flags

Flags offered depend on the exercise (catalog `flags` or challenge exercise `flags`):

| Flag | Stored code (E6, C38) | Shown for | Effect owner |
|---|---|---|---|
| Grip slipped before the last rep | `grip_slip_before_last` | weighted pull-up and other grip-limited pulls | `challenge.eca` (`prog.gripSlip.lock`: no increase this time; in-session `ins.wpu.gripStop`: "end the set" info line) |
| Torso rotated | `torso_rotation` | one-arm hangs, scap pulls, finger-assisted one-arm pulls (not the assisted machine: the knee platform prevents rotation) | challenge rules (`ins.rotationStop` info line) and `hold` |
| Jerky lowering | `jerky` | negatives | challenge (`prog.B.neg.reset`) |
| Hips rotated | `hip_rotation` | one-arm plank | challenge (`prog.plank`; `ins.plank.hipStop` info line) |
| Hand shifted | `hand_shift` | one-arm negative | challenge (the negative is not controlled, for example on test day: `oa_neg5_unassisted` = no) |

A flag implied by the chosen reason chip (11.8, `implies_flag`) is not shown as its own chip while that
reason is chosen; it is stored with the set anyway (D89).

When grip slip is flagged, the rest card shows an info line: "Grip slip noted: no load increase from
this session (rule prog.gripSlip.lock)". Rule ids are rendered from the definition, never hardcoded.

### 11.10 In-session suggestions (C16) and challenge in-session rules (D14, C46)

Two different mechanisms change the remaining sets of an exercise during a session. General
(non-challenge) items get **suggestions** that the user applies or keeps (D10, C16). Items of the
active challenge get the user's approved **challenge rules**, which apply automatically with an Undo
(D14, C46). The two never mix: challenge items run in RULE mode (C15), so `autoreg` runs only in shadow
for them and shows no suggestion card.

**Engine suggestions (general items only).** After each logged working set of a general item,
`autoreg` (AUTO-1 with the UI-06 trigger) decides whether to suggest a change for the remaining sets.
Trigger and amount are the engine's (C16: first set |ΔRIR| >= 2, comparing the bias-corrected reported
RIR with the model-predicted RIR (C57); two consecutive sets with the same sign >= 1; >= 2 reps short;
TOO_EASY / TOO_HARD reason; clamp -8 % / +6 %; hysteresis 1.5 RIR; at most one suggestion per exercise
per session, general items only, C46). A proposal that changes only the reps shows no card: the rest refit already
sets the next set's reps (B13.7, D129). The UI renders it inside the rest card:

```
| SUGGESTION                      (i) |
| Next sets: BW + 25 kg x 4           |
| You had 4 in reserve, aim was 2.    |
|      [ Apply ]        [ Keep ]      |
```

* The second line gives the reason that set the proposal (D97): the trigger ("Set 1 went better than the
  model expected (about 3.5 more in reserve).", "8 reps, short of the target.", "You marked the set too easy.")
  or, for a safety drop, the predicted next set ("At 20 kg the next set is predicted to reach failure; aim is
  1 in reserve."). The ΔRIR is against the model, never shown on the set card, so the text names it (D148).
  When the proposed load is below the load of the set just logged (a planned back-off set), a third line names
  both: "Plan: 25 lb · set 1: 35 lb" (D148). The Why sheet's row reads "Last set vs model".
  A proposal never goes against its trigger: after easier sets no lighter load and no fewer reps.
* Never auto-applied (D10, C16). "Keep" is the default: if the user logs the next set without
  tapping either button, that counts as Keep (`suggestion_kept {implicit: true}`).
* Apply sets the accepted adjustment that `ui.prefill` uses for the remaining sets of that exercise.
  No confirmation banner or Undo (D115): the new targets on the set card are the confirmation, and a
  load or reps the user prefers is changed on the card itself.
* Pain reason bypass: a Pain reason does not produce a suggestion; it opens the Pain sheet (11.11).
* Not a suggestion (C57): after a first-exposure calibration set, `rx` plans the remaining sets of
  that exercise from it automatically, because it fills an undetermined plan rather than changing one.
  The target line then reads "Planned from your first set" with a Why.

**Challenge in-session rules (D14, C46).** The in-session rules of the user's approved challenge
change the remaining sets of that item immediately; there is no Apply / Keep choice. For OAP these are
the session-A calibration `ins.A.oaa.calibrate` (first assisted pair: 1-2 reps -> pin +5 lb, 5 or more
-> pin -5 lb, tag A), `ins.h90.fail` (a 90-degree hold below 6 s -> remaining sets pin +5 lb, tag A)
and, only when their proposals are approved, `ins.A.oaa.fail` (P13, pin +5 lb after a failed set) and
`ins.B.wpu.grind` (P12, -2.5 kg on B after a grind). The rule ids, texts and amounts are rendered from
the definition, never hardcoded. The current-set card shows one line under the target (and the rest
card shows the same line for the set that triggered it):

```
| ASSISTED ONE-ARM PULL-UP  Set 2 of 3 :|
| Target 3 reps/arm · aim: 1 in reserve |
| Rule: pin 40 -> 45 lb (easier) for    |
|   the remaining sets (A)   [ Undo ] > |
| ( - ) harder   Pin 45 lb  easier ( + )|
```

* The prefill of every remaining set of that item already shows the new value; the "Rule: ..." line
  stays on each of those sets so the user always sees why the value changed. It shows only on that
  item's card, never on another exercise, and goes away once the item's last planned working set is
  logged or the item is ended, skipped, swapped or removed (D156). An X beside Undo dismisses it for
  the rest of the session without undoing the rule: the values stay, nothing is logged and Undo is no
  longer offered for that application (D156). Tapping the line (`>`)
  opens the Why sheet with the rule text, its tag (A = from your program, P = approved proposal), the
  bindings it read and the rule id (for example `ins.A.oaa.calibrate`).
* Every application is logged as `challenge_rule_applied {rule_id, rule_tag, proposal_id?,
  session_exercise_id, field, from, to, sets_affected}` (DATA_MODEL section 9.8.1 registry, C39); the
  changed rows carry `planned_source = challenge_rule`.
* **Undo** restores the previous targets of the remaining sets and is logged as an override with a
  reason (C46). Tapping Undo turns the line into "Undo this rule? Why:" with the reason chips of 19.3
  for the direction of the undone change (for example `too_easy`, `too_hard`, `other`) and "Cancel";
  one tap on a reason performs the Undo with that reason, so every Undo carries one. The line then reads
  "Rule undone (too hard)". The Undo is available until the item's last set is logged. It sets the
  session exercise's `user_override` with `override_reason_code` and is logged as
  `challenge_rule_undone {rule_id, session_exercise_id, reason_code, ms_since}` (DATA_MODEL sections
  9.6.3 and 9.8.1; CHALLENGE_ENGINE section 6.10).
* Limits (owner CHALLENGE_ENGINE section 6.10): each in-session rule applies at most once per item per
  session, notify-only rules may fire once per logged row, and a rule that was undone does not fire
  again on that item in that session. Different rules may each act once on the same item (for example
  the session-A calibration on pair 1 and P13 on a later pair). The "one suggestion per exercise" limit
  of C16 does not apply to challenge items.
* A load from a challenge rule that jumps more than the generic load-jump cap is applied anyway (D13,
  C45); the target shows the amber dot of the WarningEngine note WE-S2 at WARN severity ("Bigger jump
  than the general cap; your program rule applies") with a Why. It never blocks.
* Target-only rules (the right-side rep cap `ins.scap.matchLeft`) set the prefill and show their hint
  (11.7.2); they need no Undo because the user can still change the value. Notify-only rules
  (`ins.wpu.gripStop`, `ins.rotationStop`, `ins.plank.hipStop`) show an info line in the rest card.
* Safety rules are not in-session challenge rules: the pain protocol and the other SAFETY rules are
  enforced and cannot be undone here (C33, C45).

### 11.11 Pain during a session

* Entry: the Pain reason chip, the session menu "Report pain", or the flag-less "Something hurts"
  link in the exercise menu.
* The Pain sheet (16.2) collects location, side, severity and (for elbows with an active challenge
  pain rule) the symptom kind.
* After submit, enforced by `safety` (C33, D10), with a 10 s "Undo (wrong tap)":
  1. The current exercise ends; its remaining sets are marked skipped with reason `pain`.
  2. Severity moderate or sharp (mapped to 5 or 8 on 0-10, C64; at or above REASON-1's stop threshold
     of 4/10; mild maps to 2): remaining exercises that load the same joint are removed from today's
     plan, listed in a red banner.
  3. A challenge stop-signal kind (OAP: medial elbow ache, crease pain on extension, ulnar tingling)
     starts the challenge's pain protocol (rule `safety.elbow.stop`): the remaining challenge items
     are re-materialized in injury mode and the banner says "Elbow protocol started · 14 days".
* The disclaimer is shown in the banner and the sheet.

### 11.12 Skip, occupied, do later, swap, add, remove, reorder

**Skip** (exercise menu > Skip exercise, D176): skips at once, without a reason. A bar says "Leg press skipped ·
Undo" for 8 s (6.5); Undo gives the exercise its earlier status and the focus back. Skip on the add-on header
works the same for the block and its open exercises ("Add-on skipped · Undo"). In a visit with a friend the friend hears of
a skip or a swap once its Undo has gone (28.7).

**Occupied** is a chip in the Swap sheet (16.5, D176). Choosing it lists only candidates away from the busy station and shows
"Do leg curl now, come back after" above them:

* "Do k now, come back after" (D88) comes from `substitute` (SUB-1: k is the first remaining exercise in
  ORD-1 order that is not pinned and on another station, also when it is the next one). k takes the
  occupied exercise's place and the occupied exercise follows it, so exercises on the same station that
  came next wait behind both; k gets the focus and the occupied exercise's defer count rises. When there is
  no k, the line is absent.
* There is no "Do later" here (D88): the next exercise is often on the same station. The exercise
  menu's Do later (UI-05) stays; a challenge exercise without a Swap has only that.
* An occupied event is logged with station, weekday and hour so SUB-1 can learn busy times.

**Add** opens the Add exercise sheet (16.6). In a challenge session, added exercises go into the
general block (never the challenge block). Exercises that a hard rule forbids today (for example
biceps work in the protected window before Session A, D5 / C12) are shown with a red "Not today"
label; adding one needs a second tap "Add anyway" and is logged as `rule_override {rule_id}` (the app
never recommends it; logging is never blocked). The consequences are the challenge engine's (a
warning and the `rule_override` record, CHALLENGE_ENGINE section 8.5).

**Add/remove sets** (exercise menu, C63, D132) opens a dialog with a stepper on the planned working sets (an
L/R pair is one set), from the working sets done (at least 1) to 10. OK writes the count; an added set takes
the targets of the last set, a count equal to the sets done ends the exercise as done, a higher count reopens a
done exercise. A finished exercise opens this dialog from its row in "N done" (D141, 11.4). It is logged as `override_applied {field: sets, from, to}`. Inside a challenge block the extra set is logged as a
deviation from the program; the challenge rules decide whether it affects the session's validity. It
never changes the general engine's plan for other exercises.

**Remove** left the menu (D132): an exercise with no logged sets is skipped (D176). For exercises
with logged sets the menu offers **End exercise**: logged sets stay and the exercise is done, at once and without a reason,
with "Leg press ended · Undo" for 8 s (D176). A challenge exercise ended with planned sets left keeps its weights for
next time.

**Reorder**: drag (long-press) on the Schedule view (11.4, D132).

### 11.13 Rest timer

#### 11.13.1 When it starts and how long

* Logging a working set (or the second side of a pair) starts the rest timer automatically.
* The duration is `rest` (REST-1, C18): 180 s strength-heavy, 150 s lower compound, 120 s upper
  compound, 90 s isolation and holds, 60 s core, 45-60 s warm-ups, with modifiers, clamped to
  60-300 s; challenge rest values override (for example OAP session C weighted pull-ups 150 s); between
  the members of a superset (F13) it is 60 s (C56). The UI never has its own rest table (C18).
* Between sides of a unilateral pair: `rest` returns a separate between-sides value; 0 means "switch
  now" without a timer.
* Rest is presented as a trade-off, not a requirement: the Why sheet says "Longer rest keeps the next
  set stronger; for muscle growth, rest beyond about 1-2 minutes matters little (ACSM 2026). Skip it
  if you're short of time." (C18).

#### 11.13.2 Inline rest card

```
+-------------------------------------+
|  .----.                             |
| ( 2:18 )  [ -15 s ]    [ +15 s ]    |
| ( Rest )  [       Skip        ]     |
|  '----'                             |
+-------------------------------------+
| WEIGHTED PULL-UP   ( Set 2 of 2 ) : |   next set's card, adjustable
| BW + 22.5 kg x 4 · 2 in reserve     |   during the rest
| ...                                 |
```

* A compact row (D124): the countdown digits inside a 112 dp depleting ring (an `accent` arc on a
  `raised` track), the -15 s / +15 s buttons beside it with Skip under them as 52 dp tonal pills (not primary), a
  small "Rest" label (or the interval's name) inside the ring and the inexact-alarm note under the row. The buttons ignore
  input for 500 ms after the tile appears (input guard, P5).
* No "Up next" box: the next set's card sits directly under the tile (its exercise, set count, load and
  reps), so the user can change the next set during the rest. The last-set summary with Undo is the undo
  bar at the bottom while its window is open.
* Slot for an engine suggestion card or a challenge "Rule: ... · Undo" line (11.10) and for post-log
  reason chips (11.8).
* Tapping the countdown toggles **focus mode**: a full-screen dark rest view with the same digits and
  buttons (useful with the phone on a bench). Default off; remembered per user.
* **Overtime**: when the time is up, the rest card disappears on its own (no Skip needed) and the next
  set's card moves to the top, so the user can log the next set immediately. The timer stays in
  overtime underneath: the notification counts up from the rest end, one reminder pulse at +60 s, and
  the next logged set closes it with the actual rest.

#### 11.13.3 Notification during the session (foreground service)

The session runs a foreground service (type `health` when ACTIVITY_RECOGNITION is granted, otherwise
`specialUse`, C28) with one ongoing notification on channel `session_ongoing`
(IMPORTANCE_LOW, silent). Its structure, modes and behaviour are owned by ANDROID section 13.3 (C54);
its wording is this document's (strings of 24.6; ANDROID section 13.1 says its own texts illustrate
structure only). The rows below are the content for the Thursday fixture (Session A, weighted
pull-up):

| Session state | Title | Text | Chronometer | Actions |
|---|---|---|---|---|
| Between sets, no rest | "Session A · OAP" | "Set 2 of 2 · Weighted pull-up" | count-up from the session start | Open |
| Resting | "Rest · next: Weighted pull-up 2/2" | "BW + 22.5 kg × 4" | countdown to the rest end (`setUsesChronometer(true)`, `setChronometerCountDown(true)`, `setWhen(end_wall)`) | -15 s · Skip · +15 s |
| Overtime | "Rest over · Set 2 of 2" | "Weighted pull-up · BW + 22.5 kg × 4" | count-up from the rest end | Skip |

* There is deliberately **no "log set" action** on the notification: logging must capture RIR (D9),
  which three notification buttons cannot do. Tapping the notification opens Live Session at the
  current set (internal route `fitapp://session/current`, 3.4; no deep links, C54).
* A challenge rule that changed the remaining sets (11.10) only changes the next-set text; the
  notification has no Undo action (ANDROID section 12.5). Undo lives on the set card.
* `setOnlyAlertOnce(true)`; the notification is updated only on state changes (the system draws the
  countdown).
* **Live Update (Android 16+).** When `canPostPromotedNotifications()` is true, the same notification
  requests promotion: `setRequestPromotedOngoing(true)`, `setOngoing(true)`, content title set,
  standard style, not colorized, no custom views, channel importance above MIN, manifest permission
  `POST_PROMOTED_NOTIFICATIONS`. The status-bar chip then shows the countdown (chronometer). If the
  user dismisses promotion or the OEM build lacks it, the standard ongoing notification is used.
  Whether the user's phone supports it is unknown until the model is confirmed (D2, Open issue
  OI-01).

#### 11.13.4 Rest-end alert

* An exact alarm at the rest end Instant: `AlarmManager.setAlarmClock` by default (exact, never
  deferred in Doze; side effect: an alarm icon in the status bar during rest), C28. The user may
  switch to `setExactAndAllowWhileIdle` (no icon) in You > Rest and alerts, but the option is offered
  only after at least 30 alarm-clock rest alarms have been logged on this device with a p95 latency
  of at most 2 s (`timer.exactIdleMinSamples` = 30, ANDROID section 12.4, C28, C54). While it is on,
  the app reverts to the alarm clock by itself if the p95 of the last 20 alarms of that mode exceeds
  2 s, and says why.
* When the alarm fires: the app vibrates the waveform `[0, 300, 150, 300, 150, 600]` ms itself with
  alarm usage (always, F20, independent of channel settings), plays the optional tone with ducking
  (6.8), and the session notification switches to overtime (11.13.3): title "Rest over · Set 2 of 2",
  text "Weighted pull-up · BW + 22.5 kg × 4", count-up from the rest end. No separate heads-up is
  posted (D46, ANDROID section 12.4): the session notification is the only one, and the vibration is
  the alert.
* Pre-warning at 10 s left: one short haptic tick, only while the app UI is in the foreground, driven
  by the UI's own countdown (no alarm). There is no pre-warning in the background (ANDROID section
  12.4, C54); the end alarm covers that case.
* If `canScheduleExactAlarms()` is false: inexact `setAndAllowWhileIdle`, the rest card shows "Alarm
  may be late (exact alarms off)" and Today keeps the warning row.

#### 11.13.5 Keep screen on and lock screen

* Keep screen on (F20, default on): `During session` (default) / `During rest only` / `Off`.
* "Show session on lock screen" (default on): while a session runs, the Live Session window may show
  over the lock screen (`setShowWhenLocked`), so pressing the power button after the rest alert shows
  the set card without unlocking. Turning it off requires unlocking to log.

#### 11.13.6 Adjust, skip, limits

| Action | Effect | Limits |
|---|---|---|
| -15 s | end moves 15 s earlier | at least 5 s must remain (`timer.minLeftAfterAdjustS`, ANDROID section 25.1) |
| +15 s | end moves 15 s later | total rest at most 900 s (C18 timer hard max); +15 disabled with `REJECT` beyond it |
| Long-press -15 / +15 | repeats in 60 s steps (one ±60 s adjustment per repeat, `timer.longPressStepS` = 60, with the stepper repeat timing of 6.1); taps and notification actions send ±15 s (ANDROID sections 12.3 and 25.1, C54) | same limits |
| Skip | rest ends now, next set card shows | logged with remaining seconds |
| Logging or starting the next set during rest | rest ends as "next set early" | |
| Undo of the set that started the rest | timer cancelled, not logged as a rest | |

All adjustments are applied to the persisted absolute end time and re-schedule the alarm and the
notification.

#### 11.13.7 Robustness

* State is stored as timestamps, never as a counter: `{timer_id, set_id, planned_s, start_wall_ms,
  start_elapsed_ms, boot_count, end_wall_ms, adjustments[]}`, written before the UI updates.
* Remaining time = `start_elapsed + (end_wall - start_wall) - now_elapsed` while the boot count is
  unchanged, otherwise `end_wall - now_wall` (tech_stack RestTimerScheduler).
* On process restart: a timer whose end has passed is shown as overtime and closed as
  `ELAPSED_WHILE_DEAD` if its alarm never fired; a future end is re-scheduled.
* All arithmetic uses epoch milliseconds and `elapsedRealtime`; local wall-clock time is used only for
  display. A rest that spans the DST change on 2026-10-25 (F18) shows the correct remaining time
  (golden test GF-UX-08).

#### 11.13.8 Logged rest data

Column names are the DATA_MODEL section 9.6.4 `set_logs` names (C55); the values are written by the
rest-timer reducer of ANDROID section 12.3 (C54) when the next set is logged:

* `rest_timer_planned_s` = the prescribed duration of the rest that preceded this set (after clamping,
  before user adjustments), `rest_adjust_s` = the net sum of adjustments, `rest_timer_overridden` = any
  adjustment or skip happened (a pair that nets to 0 still counts), `rest_end_reason` = how the rest
  ended (DATA_MODEL E44: `elapsed`, `skipped`, `next_set_early`, `elapsed_while_dead`, `none`),
  `rest_before_s` = the actual rest before this set and `rest_source` = how it was obtained (E56).
* Actual rest: the formula is `setStartEstimate` of 19.8, which this document owns (DATA_MODEL section
  9.6.4 and ANDROID section 12.3 reference it). For holds it is measured (the hold start,
  `rest_source = measured`); for dynamic sets it is estimated from the earliest of the first touch on
  the set card after the rest, the Skip tap and the log time minus the TIME-1 set-duration estimate
  (`time`, C19), never earlier than the previous set's log time (`rest_source = estimated`). The raw
  instants (`first_touch_at`, `skip_at`, `rest_end_at`, `completed_at`) are also in the `rest_ended`
  and `set_logged` payloads, so a review can evaluate another estimate without changing the stored
  column.

### 11.14 Finish and abandon

* **Finish** (header): if every exercise is done, the session finishes and the Session Summary opens.
  If exercises remain, the Finish sheet (16.13) lists them with one-tap reasons ("No time" preselected)
  and two actions: "Finish (mark as no time)" and "Keep going".
* Finishing stops the foreground service, cancels alarms, runs the post-session pipeline (L8:
  estimators, challenge `session.completed` rules, readiness, replan, snapshot) and opens the Summary.
* **Abandon** (session menu): immediate, snackbar "Session abandoned, 8 sets kept · Undo" for 10 s.
  Logged sets are kept; the session status becomes `abandoned`; Today returns. History allows
  "Reopen" on the same local date.

### 11.15 States

| State | Behaviour |
|---|---|
| Normal | as above |
| Restored after process death | opens at the current set; snackbar "Session restored. Rest timer kept running." |
| Safety interrupt | red banner under the header; items removed by safety are shown as excluded, not hidden |
| Offline | no difference (cloud-off icon in the header if changes are pending) |
| Engine unavailable mid-session | the set card falls back to "last time" values (prefill source `last_same_index`); no suggestions; a muted line "Suggestions unavailable" |
| Empty session (no plan) | the action area shows "Add your first exercise" with the Add sheet open |
| Home mini-session (`kind = home`) | same screen, title "Home · 2-arm hang", no add-on blocks, no Finish sheet (auto-finishes after the last item) |

### 11.16 Fed by

`challenge.materialize` (challenge block, modes, in-session rules via `challenge.eca`), `select` /
`order` / `rx` / `warmup` / `rest` / `time` (general block, prescriptions, rests, time), `autoreg`
(suggestions), `reason` (reason semantics), `substitute` (reorder and swaps), `elig` / `pref` /
`injury` (what may be added), `safety` (pain, exclusions), `load` + `bodyweight` (loadables, assist
kg, BW snapshot), `warnings` + `ui.warndisplay` (amber dots), `ui.prefill`, `ui.reasonchips`,
`ui.prompts` (pre-session sheet).

### 11.17 Emits

`session_started`, `session_minimised`, `session_resumed`, `session_restored`, `exercise_focused`,
`set_logged`, `set_undone`, `set_edited`, `set_deleted`, `log_double_tap_dropped`, `deviation_shown`,
`reason_selected`, `flag_toggled`, `hold_started`, `hold_stopped`, `hold_corrected`,
`suggestion_shown`, `suggestion_applied`, `suggestion_kept`, `challenge_rule_applied`,
`challenge_rule_undone`, `override_applied` ("Add a set"), `exercise_skipped`, `exercise_deferred`,
`exercise_swapped`, `swap_sheet_shown`, `exercise_added`, `exercise_removed`, `exercise_ended`,
`exercise_reordered`, `block_addon_skipped`, `warmup_item_done`, `rest_started`, `rest_adjusted`,
`rest_skipped`, `rest_prewarn`, `rest_alarm_fired`, `rest_overtime_reminder`, `rest_ended`,
`focus_mode_toggled`, `session_overrun_shown`, `pain_reported`, `rule_override`, `session_finished`,
`session_abandoned`, `session_abandon_undone`, `notification_action`. Names, categories and payload
keys are those of the DATA_MODEL section 9.8.1 registry (C39); triggers and value details in section
20.

---

## 12. Screens: Session Summary (`session.summary`)

### 12.1 Purpose

Close the session in under 20 seconds: show what was achieved, what changes next time and why, and
collect the optional post-session feedback (F15).

### 12.2 Wireframe

```
+-------------------------------------+
| Session A done                      |
| 68 min · 13 sets · Thu 8 Oct        |
| Linked to: Gym - sessie A 19:45  >  |
|                                     |
| NEW BEST                            |
| Top hold R 1.5 s (was 1 s)          |
|                                     |
| NEXT TIME                           |
| Assisted 1-arm: stays pin 40 lb (i) |
|   deload week: progression frozen   |
| Weighted pull-up: stays BW + 22.5(i)|
|   deload week: no progression       |
| 90-degree hold: stays pin 35 lb (i) |
|                                     |
| QUICK CHECK (optional)              |
| Whole session effort, 0-10          |
| [0][1][2][3][4][5]                  |
| [6][7][8][9][10]                    |
| Any joint pain?                     |
| [None][Elbow][Shoulder][Wrist]      |
| [Knee][Back][Other]                 |
| Note ...                            |
| [============== Done ==============]|
+-------------------------------------+
```

### 12.3 Content

| Section | Content | Source |
|---|---|---|
| Header | session name, duration (start to finish Instants), working sets, date | session store |
| Calendar link | event linked post hoc (same local date, +/- 3 h, C35) or "Not in your calendar"; "Change" opens a picker of today's events | `calendar.classify`, C35 |
| New best | at most 3 PRs: e1RM PR (engine-logged e1RM), rep PR at a load, hold PR per side, assistance PR (lowest effective assist for a clean rep) | `ui.progress` PR detection (19.7) |
| Next time | for each exercise whose next prescription changed, and for every challenge item: "from -> to" plus one line of reason with the rule or mode id; `(i)` opens the Why sheet | `rx` (next prescriptions), `challenge.eca` rule firings (`challenge_rule_events` after `session.completed`), `stall` |
| Quick check | sRPE 0-10 chips (Foster 2001), joint pain chips -> side + severity (Pain sheet), note | `ui.prompts` |
| Done | saves and returns to Today | |

* "Next time" shows changes only, plus a "stays" line for challenge items so the user sees that the
  program was evaluated (for example "stays: deload week"; in deload, test-pending, extra-deload and
  injury modes progression is frozen except protective rules, C47). At most 6 lines; more behind
  "Show all".
* A challenge rule change that jumps more than the generic load-jump cap is shown as decided by the
  program (D13) with the amber WarningEngine dot (WE-S2, WARN, C45) and a Why; it never blocks.
* STALL-1 actions that would change user-owned fields (sets, reps or reserve) appear as suggestion
  lines with Apply / Keep, not as decided changes (C57, D10).
* Effort and pain are optional. Pain answers other than "None" open the Pain sheet; a stop-signal kind
  starts the protocol exactly as in 11.11.
* The quick check can be edited in History for 24 h after the session (for example if the user
  prefers to rate effort 30 min later, as Foster 2001 recommends).
* The note is free text stored on the session; it is never copied into telemetry payloads.

### 12.4 States

* Post-session pipeline still running (rare, it is local and fast): "Next time" shows a small
  progress indicator; the rest of the screen is usable.
* Post-session pipeline failed: "Next-time changes will appear when ready" and an `engine_error`
  event.
* Abandoned sessions do not show a Summary.

### 12.5 Fed by and emits

Fed by `rx`, `challenge.eca`, `stall`, `ui.progress`, `ui.prompts`, `calendar.classify`. Emits
`session_summary_shown {prs, next_changes_count, pipeline_ms}`, `prompt_shown`, `prompt_answered` (srpe, joint_pain),
`prompt_skipped`, `pain_reported`, `calendar_link_changed`, `why_opened`.

---

## 13. Screens: Exercises (`exercises`)

### 13.1 Purpose

Browse and search the catalog (about 150 curated exercises plus custom ones, CAT-1), set a
preference per exercise with one tap, see how an exercise trains which muscles, its history, how it
is loaded and what can replace it, and create custom exercises.

### 13.2 Catalog list

```
+-------------------------------------+
| Exercises                           |
| [ Search exercises               ]  |
| [Muscle v][Equipment v]             |
| [Preference v] [x Available here]   |
|                                     |
| * Leg press          Quads Glutes M |
|   Leg extension      Quads        M |
|   Seated calf raise  Calves       M |
|   Bulgarian split sq Quads Glutes DB|
|                      Dislike        |
|   Weighted pull-up   Lats Biceps  B |
|                      OAP challenge  |
| x Smith squat        not available  |
| ...                                 |
| + Create custom exercise            |
+-------------------------------------+
| Today  Week  Exercises  Chall.  You |
+-------------------------------------+
```

* **Search**: matches English names and aliases, plus Dutch names when the phone's language is Dutch
  (D12; the placeholder then reads "Search exercises (EN / NL)"), case- and diacritic-insensitive
  (`één` = `een`). Ranking: exact name, then name prefix, then word prefix, then exact alias, then
  alias prefix or word prefix, then substring, then a loose substring (spaces, a lone "s" and a final
  plural "s" ignored, so "pushups" finds "Push-up", D139), then all words; ties by name. Every
  exercise has aliases for the other names it goes by (D139). Results update 150 ms after the last keystroke. The query text is never
  logged (only its length).
* **Filters** (chips with menus): muscle group (the 18 groups of C9), equipment (barbell, dumbbell,
  machine, cable, bodyweight, assisted machine, belt), preference (Favorite, Like, Neutral, Dislike, Never), "Done" (default on, D114;
  only exercises with at least one logged set in any session; off shows the whole catalog), "Available here" (default on; hides
  exercises whose `requires_station` is missing from the gym profile), "Custom". With "Done" on and nothing logged yet,
  the list says "No exercises logged yet." with a "Show all exercises" link that turns the chip off.
* **Sort**: A-Z (default), most used (last 8 weeks), preference.
* **Row**: name; up to two primary groups (group coefficient 1.0); equipment abbreviation; a
  preference badge when not Neutral (`*` favorite, thumbs-up like, thumbs-down dislike, block icon
  never); "challenge" badge when an active challenge uses it; "not available" when the station is
  missing.
* **Empty search**: "No exercise matches 'xyz'." + "Create a custom exercise".

### 13.3 Exercise detail (`exercises.detail`)

```
+-------------------------------------+
| <  Leg press                        |
|    Beenpers · machine · pattern:    |
|    squat (machine)                  |
|  +-------------------------------+  |
|  |   looping animation, 4:3      |  |
|  +-------------------------------+  |
|  Set-up    Sit with your back ...   |
|  Movement  Lower the plate ...      |
|  Watch     Stop before your ...     |
|                                     |
|  +-------+  +-------+               |
|  | front |  | back  |  muscle map   |
|  |  ##   |  |  ##   |  shaded by    |
|  +-------+  +-------+  coefficient  |
| Quads 1.0 · Glutes 0.5 · Adduct. 0.5|
|                                     |
| YOUR PREFERENCE                     |
| [Fav][Like][Neutral][Dislike][Never]|
| Neutral: no preference.             |
|                                     |
| HISTORY            See progress  >  |
|  ._.-'-._.-''  e1RM 158.7 kg        |
|  Thu 1 Oct  125 x 10 9 8            |
| LOADING                             |
|  Stack, 5 kg steps (Edit)           |
| REST  about 2:30 (lower compound)   |
| SETS AND REPS  your default (3x8-10)|
| ALTERNATIVES                        |
|  Hack squat        same muscles  >  |
|  Bulgarian split sq  disliked    >  |
+-------------------------------------+
```

| Section | Content | Source |
|---|---|---|
| Header | English name, Dutch name (only when the phone's language is Dutch, D12), equipment, pattern | `catalog` |
| Animation and text (D175) | A looping animation of the movement (4:3, no sound, the working muscles lit), and underneath "Set-up", "Movement" and "Watch" with one or two sentences each. A tap pauses or resumes; "Remove animations" keeps the first frame until a tap. Not shown for an exercise the user made. | app assets `exercise_guide/` |
| Muscle map | Front and back silhouettes drawn from the 18 groups (C9) as a custom Compose ImageVector (about 22 regions, including lats, side delts and forearm flexors that off-the-shelf maps lack). Shading: group coefficient 1.0 = full primary colour, 0.75 = 70 %, 0.5 = 45 %, 0.25 = 20 %. Tapping a group shows its regions and coefficients. | `catalog` (group coefficient = max over regions, CAT-1) |
| Coefficients | Group list with values; "Show regions" expands the region-level table with evidence notes | `catalog` |
| Preference | 5-state segmented control with helper text (13.4) | `pref` (C26) |
| History | Sparkline of the SSE-1 estimate (e1RM) or, for holds, best seconds per side; the last 5 sessions | `sse`, `hold`, session store; `ui.progress` |
| Loading | Load type, equipment, increments in native units, bodyweight fraction for bodyweight exercises ("counts 64 % of bodyweight", C1), link to the assisted machine calibration | `load`, equipment profile |
| Rest | REST-1 class default ("about 2:00, upper compound") | `rest` |
| Sets and reps | The effective preference (global, class or exercise override) with "Change for this exercise" | rep preferences + `warnings` notes |
| Flags | Unilateral (L/R), timed, stop flags the logger will offer | `catalog`, challenge definitions |
| Alternatives | Up to 5 ranked substitutes with tags ("same muscles", "liked", "free equipment", "disliked") | `substitute` (SUB-1 ranking without "occupied" context) |
| Used by | Challenges that use this exercise | `challenge.cds` |

### 13.4 The 5-state preference (C26)

Segmented control, 48 dp tall, labels "Fav", "Like", "Neutral", "Dislike", "Never". The helper text
under it changes with the selection:

| State | Multiplier (Why sheet) | Helper text |
|---|---|---|
| Favorite | 1.495 | "Picked first whenever it fits the session." |
| Like | 1.15 | "Preferred over similar exercises." |
| Neutral | 1.0 | "No preference." |
| Dislike | 0.6 | "Avoided. Still used if it is the only good way to train a muscle you want to train." |
| Never | 0 | "Never suggested. You can still add it yourself. If this leaves a muscle without options, you'll see a warning." |

* A change applies immediately, without an Undo snackbar: tapping the previous state is the way back (D30).
* Setting **Never** on an exercise that is the last option with a sufficient coefficient for an
  improve or maintain group shows the WarningEngine's coverage note right away ("Adductors (improve)
  now have no exercise that trains them well. Pick another or change the goal.", ELIG-1
  COVERAGE_GAP).
* When a **disliked** exercise is used in a plan (the disliked-necessity gate of ELIG-1: no
  non-disliked option with group coefficient >= 0.75 for an improve group or >= 0.5 for a maintain
  group), the session item carries the chip "Only option for adductors" and its Why explains the gate
  (C26).
* Never-preferred exercises are never auto-used (C26), including as substitutes.
* Emits `preference_changed {exercise_id, from, to, surface: detail|list|session}`.

### 13.5 Custom exercise creation (`exercises.custom`, CAT-1)

A five-step full-screen form; every custom exercise is copied from a pattern prototype so that its
coefficients are valid from the start.

1. **Pattern**: pick one of about 35 patterns, grouped by family with plain names ("Squat", "Hip hinge",
   "Horizontal pull", "Elbow flexion", ...). "Squat" covers `squat` and `squat_machine`; the equipment of step 2
   decides which (D54). Next and Save stay docked at the bottom of every step.
2. **Equipment**: barbell, dumbbell, machine (stack or plate-loaded), cable, bodyweight, assisted
   machine, belt; preselected when the pattern has only one. The gym equipment it needs (`requires_station`), from
   the `equipment_types` list grouped as Machines, Racks, bars and benches, Free weights, and Accessories (D53, D54).
3. **Prototype preview**: the copied group and region coefficients, shown on the muscle map, with the
   note "Estimated from similar exercises (expert estimate). Adjust only if you know better."
4. **Details**: one name (required, stored as `name_en`; D54), load type, unilateral yes/no, timed
   yes/no, flags to offer.
5. **Advanced (optional)**: edit region coefficients; each value is one of 0, 0.25, 0.5, 0.75, 1.0
   (C10, CAT-1 levels).

Validation on save (CAT-1): at least one region at 0.75 or more unless the exercise is tagged prehab,
skill or hang; values only from the allowed levels; a unique name. Errors are shown inline next to
the field. Saved as `custom = true`, synced like other user data. Emits `exercise_custom_created
{exercise_id, pattern, equipment, coefficients_edited}`.

### 13.6 Empty, error and offline

* No results: as in 13.2.
* Catalog newer version not yet pulled: the bundled catalog is used; You > Transparency shows the
  catalog version.
* Offline: no difference.

### 13.7 Fed by and emits

Fed by `catalog`, `pref`, `elig` (availability, unlock reasons), `substitute`, `sse`, `hold`, `load`,
`rest`, `warnings`, `ui.progress`. Emits `screen_viewed`, `catalog_searched {query_length,
results}`, `catalog_filter_changed`, `exercise_opened`, `preference_changed`,
`exercise_custom_created`, `exercise_alternatives_opened`.

---

## 14. Screens: Challenges, Challenge setup, Test-day wizard

### 14.1 Challenges library (`challenges`)

```
+-------------------------------------+
| Challenges                          |
| ACTIVE                              |
| +---------------------------------+ |
| | One-arm pull-up       Test pend.| |
| | Phase 1 of 3 · Block 1 · Wk 5/5 | |
| | Next test: Sun 11 Oct 13:00     | |
| | Gates 1 of 4 met              > | |
| +---------------------------------+ |
| AVAILABLE                           |
| (none other yet)                    |
| PAST                                |
| (none)                              |
+-------------------------------------+
```

* Active enrollments first (a card each), then available definitions (title, one-line summary,
  sessions per week, typical session length, equipment badge: "Equipment OK" or "Needs: wide bar"),
  then past ones (completed, abandoned).
* Definitions carry an evidence note on their card when relevant: "Gate thresholds are coach
  heuristics, not research" (critique; the OAP definition's provenance).
* Starting a second challenge runs the conflict check of `challenge.contract` (combined sessions per
  week, owned-muscle overlap, heavy-unilateral cap) and shows its result before setup.
* An active enrollment whose definition has a newer published version shows "Update available" on its
  card (definition update, 14.2).
* Empty: "No challenge running. Challenges are programs with goals, like the one-arm pull-up."

### 14.2 Active dashboard (`challenges.dashboard`)

```
+-------------------------------------+
| <  One-arm pull-up               :  |
|    Test pending · Phase 1 of 3      |
| (1)----(2)----(3)                   |
| Heavy pulling   Less help  Attempts |
|                                     |
| Block 1 · week 5 of 5 · deload+test |
| Next test: Sun 11 Oct 13:00         |
|   needs a clean session first:      |
|   Session A on Thu counts           |
| THIS WEEK  C v Tue · A Thu · T Sun  |
|                                     |
| GATE TO PHASE 2          0 of 4 met |
| Weighted pull-up e1RM >= +43.96 kg  |
|  +32.5  ################------      |
|  x1.10 rule +35.7 · training est.   |
|  +40.8 (+37.3 to +44.4)        (i)  |
| One-arm hang >= 20 s (both arms)    |
|  L  no valid value                  |
|  R  no valid value                  |
|  latest (not a test): L 15  R 20 s  |
| 5 s negative, no help (both)        |
|  L  not tested   R  not tested      |
| Top hold >= 8 s (both arms)         |
|  L 0.5 #-------   R 1 #-------      |
|                                     |
| [ Log test day ]  [ Report pain ]   |
| Overview | Rules | History | Tests  |
+-------------------------------------+
```

The numbers in this wireframe follow golden fixture GF-UX-10, which defines exact inputs and outputs:
the gate value comes from the 30 Aug test through the personal curve with the class prior `k` = 30,
because no historical set rows are fed to RCM-1 at cutover and the gate uses the prior until RCM-1 has
informative windows (C59).

| Part | Content | Source |
|---|---|---|
| Status and mode | Status (active / paused / completed / abandoned) and mode chip (Normal, Deload, Test pending, Extra deload, Injury) | `challenge.enrollment` |
| Phase stepper | 3 phases with names (from the definition, shown in English where the definition provides it, else the stored name) | `challenge.cds` |
| Block line | block index, week of the block, mode | `challenge.enrollment` (C31: general mesocycle week follows this) |
| Next test | date and time, with its basis: "block-relative" (F9, proposal P07 approved) or "fixed table" (declined), and any precondition ("needs a clean session first"). While no test is planned yet, the expected date: "Next test: expected Sun 6 Dec" (D72, CHALLENGE_ENGINE 7.7); "Test postponed" while postponed; nothing in the elbow protocol | `challenge.plan`, `challenge.enrollment` |
| This week | the week's slots with status | `challenge.plan`, session store |
| Gates | one row per criterion of the current phase's exit gate, per arm where the metric has sides, with progress bars from 0 to the threshold. Each value states its source test date. Values from tests not valid for gates are never used for the bar; the latest non-valid observation is shown on a separate muted line with its reason. | `challenge.eca` (gate evaluation), metric observations |
| e1RM gate row (D7, C4) | Main value = the gate metric `wpu_e1rm_added` computed from the test-day 3RM through the personal rep curve (RCM-1 `k` of the weighted pull-up), shown with its `k` ("k 30, class prior" while the prior is used, C59). Next to it, labelled: the x1.10 value, the 80 % range, and the training estimate from SSE-1 (C4). | `challenge.eca` / `rcm` / `sse` (CHALLENGE_ENGINE section 10.1) |
| Threshold text | "+43.96 kg = 65 % of 70.7 kg - 2.0 kg"; thresholds are stored as a ratio of bodyweight (C32), so the text names the bodyweight used. The met / not met tick is evaluated on the test-day bodyweight; the threshold shown is the forward threshold at the current BW(t) (C62, 19.7.3) | definition params, `bodyweight` |
| Actions | "Log test day" (shown on and after the planned test day and while the test is pending; opens 14.9), "Report pain" | |
| Menu `:` | Pause, Resume, Proposals (P rules; decisions can be changed at any time, D8), Correct a value, Definition version (with "Update available" when a newer version is published), Abandon | `challenge.enrollment` (CHALLENGE_ENGINE sections 4.9, 4.12, 10.3) |

**Correct a value** (CHALLENGE_ENGINE section 4.9): a sheet that lists the correctable values (state
variables such as the session loads and pins, the block week, the planned test date, the phase by one
step forward or back) with their current value; the user picks one, enters the new value with a stepper
or the keypad (snapped to the loadable grid), and must tap one reason chip. The Pallof press load steps by
one stack step and shows its lb next to the kg (D177). An optional note stays in
the local History entry. "Save" writes `manual.override`; the injury mode and the status cannot be
changed here (use the pain protocol, pause, resume or abandon). The change appears in History with its
reason.

**Definition update** (CHALLENGE_ENGINE section 4.12): when a newer version of the definition is
published with a migration from the running version, the Challenges library card says "Update
available: version 1.5.0" and the menu shows "Update available (version 1.5.0)" (otherwise "Program
version 1.4.0", muted). The preview dialog lists, per planned session of this and next ISO week, each
exercise the new version adds, removes or changes (with the old and new prescription), then the rules
added, removed or changed and any new proposals (off until decided), and the migration's note; "Update"
writes `definition.migrated`, "Not now" closes it. If the enrollment changed after the preview was
made, the update is refused with a message and the preview can be opened again. History shows
"Program updated to version 1.5.0".

Since D145 the update applies itself: at app start and after a sync that brought challenge rows, an
`active` or `paused` enrollment takes the newest version Update would offer, majors included, never
while a session is in progress (the check runs again when the session ends). The app makes the same
preview in the background and writes `definition.migrated` with `source: "auto"`. History shows
"Program updated to version 1.17.0 automatically". While the enrollment is `active`, `N-PROGRAM-UPDATE`
says "One-arm pull-up updated to version 1.17.0" with the migration's note, and "1 new proposal waiting for your
decision" when the version brings one (it is off until decided); a paused enrollment updates silently.
The "Update available" entry and its preview stay for a version the app cannot apply by itself (a
migration with a `varMap`); for that version and for one whose engine range excludes this app,
`N-PROGRAM-UPDATE` says once "One-arm pull-up 1.17.0 needs a newer app version".

A gate that is met shows a filled check and, the first time it is met, the expressive "gate
achieved" moment (4.6). A phase change shows a full-width celebration card once ("Phase 2: less
help") and an entry in History.

### 14.3 Rules tab (`challenges.rules`)

* Rules grouped by stage: Safety, Data, Structure, Progression, In-session (C21 stage order).
* Each row: plain-language text from the definition, rule id in monospace, tag `A` ("from your
  program") / `P` ("proposed, your decision") / `A+P`, and status: Active, Not approved (the
  program's original rule applies), or Waiting for your decision (inactive until approved; meanwhile
  the program's original rule applies, D8, C48). A rule switched by a proposal shows the proposal id
  ("via P01"); one proposal may switch several rules, and the decision is stored per proposal (C48).
* Tapping a rule opens its detail: full text, what it replaces, the FitExpr source behind "Show rule
  source" (monospace, read-only), how often it fired and when it last fired.
* A banner "2 proposals waiting for your decision" links to the proposal list (14.4) while any P
  item is undecided.

### 14.4 Proposal list (P rules, D8, D35)

Proposals start at the definition's recommendation (D35); this list is where a user who wants to
change one does so. It opens from "Customize" in setup step 3 and from Proposals in the dashboard
menu. Per C48 a rule tagged `A` runs exactly as written unless the `P` proposal that replaces it is
approved, and an undecided proposal (one added by a later definition version) is inactive. Decisions
are stored per proposal id; one proposal may switch several rules and parameters.

```
| Proposals                           |
| Recommended changes are on. Switch  |
| one off to run your program as      |
| written for that part.              |
|                                     |
| Gate the weekly session-A      [ON] |
| pin decrease                        |
| Definition of a missed week    [ON] |
| ...                                 |
| (tap a title: the rationale and     |
|  "If off: ..." expand under it)     |
```

* One line per proposal: title and a switch. Rule ids, proposal ids and the evidence tag are not
  shown (D35).
* The list is rendered from the definition's proposals (`id`, title, rationale, `ifDeclined`,
  `supersedes`, `affects`); this document does not fix its content. The wireframe text paraphrases
  P01 of `oap.challenge.v1.json`.
* A decision is recorded per proposal id through `challenge.enrollment` (`rules.approval_changed`
  with the proposal id and the decision `approved` or `declined`, one event per proposal, 20.11; the
  format is owned by CHALLENGE_ENGINE section 4.10 and DATA_MODEL section 9.7.1, C48) and applies to
  rule evaluations after it. Emits `challenge_proposal_viewed {proposal_id}` and
  `challenge_proposal_decided {proposal_id, decision, previous?}` (telemetry) in addition to the domain
  event.

### 14.5 History tab (`challenges.history`)

A timeline of `challenge_rule_events` and enrollment events in plain language, newest first:

```
| Thu 8 Oct · Session A                |
|   Assisted pin stays 40 lb           |
|   deload week: progression frozen    |
| Tue 6 Oct · Session C                |
|   Clean session: test can go ahead   |
|   struct.cleanSession                |
| Mon 5 Oct · Week 5 started           |
|   Deload week; test pending          |
| (muted) +2.5 kg on B not applied:    |
|   grip slip (prog.gripSlip.lock)     |
```

* Applied changes show "from -> to"; suppressed proposals are shown muted with the rule that
  suppressed them (first-writer-wins, locks, injury mode, C21).
* Manual overrides, mode changes, block starts, phase changes, pauses and P decisions appear too.
* Tapping an entry opens the Why sheet with the rule bindings (identifier values the rule read).

### 14.6 Tests tab (`challenges.tests`)

| Column | Example |
|---|---|
| Date | Sun 30 Aug |
| Bodyweight | 71.0 kg |
| Weighted 3RM | +26 kg |
| Gate e1RM (personal curve) and x1.10 | computed values |
| Max reps | 18 |
| One-arm hang L / R | 3 / 8 s, flagged "old protocol, not comparable" |
| Top hold L / R | 0.5 / 1 s |
| Least assistance L / R | pin and ≈ kg (1 decimal); the 30 Aug value was recorded without an arm and is imported for both arms, with a note (C59) |
| Validity | "Valid for gates", "Not valid: not a test day", "Not valid: 3RM only" |

Rows are tappable: test detail and the recalculation report of that test (old -> new loads).

### 14.7 Report pain, pause, resume, abandon

* **Report pain** opens the Pain sheet (16.2) with this challenge's symptom kinds. The protocol is
  enforced (D10, C33) with a 10 s "Undo (wrong tap)".
* **Pause**: sheet with reason chips (Holiday, Illness, Injury, Other) and a preview of what happens
  on resume, as computed by `challenge.enrollment`: "Back within 7 days: nothing changes. 7 days or
  more: this week repeats with the same loads, and the next test waits for a clean session. 28 days
  or more: the block restarts from its starting loads (proposal, if accepted)." While paused: no week
  advance, habits muted, the dashboard is greyed with "Paused since Mon 12 Oct (holiday)" and a
  Resume button. App-written calendar events of future paused weeks are removed (D11 write-back).
* **Resume**: a sheet shows the consequence for the actual gap and a Resume button.
* **Abandon**: a confirmation dialog (one of the P6 exceptions): "Abandon One-arm pull-up? Your history
  is kept. Future calendar events the app created will be removed. You can restart later from your
  last block's loads." `[Abandon]` `[Cancel]`.
* These are domain events in `challenge_events` (pause, resume, abandon) plus telemetry
  (`challenge_pause_sheet_shown`, ...).

### 14.8 Challenge setup (`challenge.setup`)

A full-screen wizard of three steps (D35) covering the user decisions D4, D7, D8 and D11. Each step
saves; the wizard can be left and resumed, and the enrollment is created only at Start. It asks only
for what has no default.

| Step | Content |
|---|---|
| 1 Overview | The title, the first sentence of the definition's `summary`, one line "N sessions a week · about M min · short home habits", and the grip chips (the user-editable enum params; the grip is fixed for every test). A collapsed "What counts as a rep" shows the definition's attempt checklist. One safety line: "Stop at elbow pain; the app switches to a recovery protocol. Not medical advice." |
| 2 Starting point | Two choices. **Start with a test week** (default): nothing to type; one line "You start with a test day; it sets your loads." (D38: the test is due from today and comes before C and A). **Enter my numbers**: the onboarding values that the definition's state vars are initialised from (OAP: bodyweight, weighted 3RM, max strict pull-ups, session C load, the three assisted pins); Continue needs all of them. Collapsed: "More test values (optional)" with the other onboarding values (OAP: least assistance, one-arm hang and top hold per arm), and "I'm mid-program" (D4's import): phase, block, week of the block, week of the program, mode (the elbow protocol with its start date, D40), planned test date, one count per item a rule counts per block ("Weighted negative pull-up (two arms): sessions done in this block", from `validInBlock(...)`), "Earlier tests (n)" (date, values with units, the note, "Counts for the gates" and Remove; the list comes from the draft, which the debug build can fill over adb, D40) and the computed current loads, each editable. Past tests are imported as test values only (C59). The review folds the creation day's ticks too, so an imported protocol that is already over shows the week after it. |
| 3 Your first two weeks | The current and next ISO week materialized under the chosen values and decisions: one row per session (name, theme, date and time) whose exercises open on tap, one per line with sets and starting load (warm-up first and prehab last, one line each), plus planner notes. One line "N of M recommended rule changes on · Customize" opens the proposal list (14.4). One line "Starting makes the app the source of truth for this program." and "Start challenge"; pressing it is the cutover confirmation (D4). |

The equipment calibration (You → Equipment), the gate method (test-day report, 14.9), the schedule
(dashboard) and calendar access (calendar setup) are no longer setup steps (D35).

Start creates `enrollment.created` (challenge_events), followed by one `rules.approval_changed` per
proposal (its current decision: the recommendation unless changed under Customize; CHALLENGE_ENGINE
section 10.2), and emits `challenge_cutover_confirmed {definition_id, version, sha256}` (telemetry).
Until Start the existing chat workflow stays in use (D4). Emits `challenge_setup_step {step,
duration_ms}` per step.

### 14.9 Test-day wizard (`test.wizard`)

**Purpose.** Run the test battery in the order the definition prescribes, capture valid, comparable
values, and show what the test changed. It is a session of `kind = test` (C34) with the same foreground
service, rest timer and robustness as Live Session: the current step and side are rebuilt from the
session's logged rows, so the wizard comes back where it was after a restart, and the Today tile and
the session notification reopen it. Built to D35 / P15 (D36, 2026-10-21): one card per step with one
main action, protocol text folded, the review and the report in a few plain lines.

**Entry.** Dashboard "Log test day" (shown on and after the planned test day and while the test is
pending) and the Today tile's "Start test day" when today's planned slot is the test slot. Back keeps
the session open; the menu has Report pain and Stop test (the session is abandoned and nothing reaches
the program).

**Order (F10, C65).** The wizard renders the order of the definition's test template (OAP: `T1`) and
has no order of its own. For OAP that is the Todoist test-day order (tag A): weigh-in, warm-up,
weighted 3RM, max strict reps, one-arm dead hang L/R (fixed neutral handle), one-arm top hold L/R,
least assistance for one rep L/R, plus the unassisted 5 s one-arm negative per arm, which gate
criterion 3 needs and which the program requires on a test day (C65). If proposal P08 is approved,
max reps moves to the end. The negative follows least assistance in the template, whether P20 is
approved or not (P20 no longer changes the order; OAP_CHALLENGE OAP-OI-14). The negative is skipped,
shown as "Skipped today", when an elbow trace was reported (the template's `skipIf`). Items excluded
by `enabledIf` are not shown. Consecutive warm-up items form one step.

```
OVERVIEW                               STRENGTH ATTEMPTS (step 3 of 8)
| Test day                          | | WARM-UP SETS                      |
| This test counts for your goals.  | | BW x 1-3                   Done v |
| 1 Weigh-in                        | | BW + 17.5 kg x 1-3           Done |
| 2 Warm-up                         | | Weighted pull-up 3RM              |
| 3 Weighted pull-up 3RM            | | [Attempt 2 of 3]                  |
| 4 One-arm dead hang · L / R       | | Best so far: +32.5 kg             |
| 5 One-arm top hold · L / R        | | ( - )   BW + 35 kg   ( + )        |
| 6 Least assistance · L / R        | | [ Clean x 3 ]   [ Not clean ]     |
| 7 One-arm 5 s negative · L / R    | | How                             v |
| 8 Max strict pull-ups             | | Undo last     Skip this test      |
| [========= Start test ==========] | | [===== Done with this test =====] |

ATTEMPT CARD                           REVIEW
| One-arm 5 s negative, no help     | | Bodyweight              70.4 kg   |
| [Left]                            | |   vs 30 Aug: -0.3 kg              |
| What counts                     v | | Weighted pull-up 3RM    +35 kg    |
| [  Clean  ]   [ Not clean ]       | |   vs 30 Aug: +2.5 kg              |
| How                             v | | One-arm dead hang  L 16 s · R 21 s|
| Skip this test                    | | Counts for your goals.            |
|                                   | | Goals for phase 2 · 1 of 4 met    |
|                                   | | [========= Submit test ==========]|
```

(Values illustrative; the screenshots `test_*.png` show the built cards.)

| Step type | UI | Logged |
|---|---|---|
| Validity (overview) | "This test counts for your goals." or "This test won't count for your goals." with one line why (for example "First one normal session without pain."), from the engine's dry run of `test.completed` with today's bodyweight. The main action reads "Start test" or "Start anyway"; Back is "not now". Start asks the elbow check first when the template requires it (16.3). | `test_validity_shown {valid, reason_code?}` |
| Weigh-in | Record card: kg stepper (0.1), prefilled with the latest weigh-in; "Record". The raw value is used for gates (C32, C62); after it the plan's protocol numbers are computed again with today's bodyweight. | `bw` observation, `source = test_day`, `test_session_id` |
| Warm-up | The block's items, one line each with "Done" (C63); the main action "Warm-up done" logs the rest as done. | warm-up items |
| Strength attempts | With the protocol's steps (D36; OAP: P21 approved): the ramp sets as "Done" rows, the first attempt at the expected 3RM, the next one the protocol's step heavier after a clean attempt and the same load after a miss, at most the protocol's attempts. Without steps the first attempt prefills from the previous valid test and the stepper moves one loadable point. Record card with the belt-load stepper and "Clean x 3" / "Not clean"; "Done with this test" ends early. The value is the heaviest clean attempt with the required reps (the metric's `<n>rm`). No single attempt is added (D7). | sets with `set_kind = test`, `rir_reported = 0`, `rir_source = protocol` (C63, E5), "Not clean" flagged `technique_breakdown`; metric `wpu_3rm_added` |
| Max reps | Record card: reps stepper, "Record". | set with RIR 0 by protocol; metric `bw_max_reps` |
| Max hold per side | Record card per side and attempt (left first): seconds stepper, "Record"; "Time it" (folded) is a stopwatch that fills the stepper. The best attempt per side counts. | metrics `oa_hang_s.L/R`, `oa_top_hold_s.L/R` |
| Assistance ladder per side | Record card per side: pin stepper (less help / more help) with the help in kg; "Clean rep" moves the pin by the protocol's step (OAP with P21: start at the A pin + 10 lb, -5 lb, at most 5 attempts), "Failed" ends the side, as does the machine's lowest pin. The lowest clean pin counts. | metric `oa_least_assist_pin.L/R` |
| Yes / no attempts per side (C65) | Attempt card: "Clean" / "Not clean" per side and attempt; a side ends at its first clean attempt or when its attempts are used. The same card serves phase 3's attempts block in a live session (the definition's attempt checklist folded under "What counts"), where each attempt also writes `attempt.logged`. | metric `oa_neg5_unassisted.L/R` (yes / no) |
| Every card | The protocol text folded under "How"; "Undo last"; "Skip this test". The rest between attempts is the template's `rest_s` on the usual rest timer, shown as one line with Skip. A finished per-side step shows its result and "Next". | `test_step_completed {step, step_key, duration_ms, skipped}` |
| Review | One line per result with its change against the previous valid test, whether the test counts (with the reason when not) and the goal count after this test (the engine's dry run); "Submit test". | `session.completed`, then `test.completed` (challenge_events); `test_submitted` |

Test-day entries are metric observations, so they use "Record" instead of RIR chips, and the 3RM
attempt sets are stored as sets with RIR 0 by protocol (C63). On Submit every raw value becomes a
metric observation per side with its attempt count and protocol code and `valid_for_gate` from the
engine's validity; the derived gate values (D7) are stored once with `calc_params` when the test is
valid (C3).

**After Submit: recalculation report.**

```
| Test saved                          |
| Weighted pull-up strength  +41.97 kg|
| Other estimates                   v |
| NEW LOADS                           |
| Weighted pull-up, session C +22.5 kg|
|   was +20 kg                        |
| Assisted pin, session A      55 lb  |
|   was 40 lb                         |
| Goals for phase 2 · 1 of 4 met      |
| Next test: Sun 29 Nov               |
| [============== Done ==============]|
```

The headline says whether the test counts ("Test saved, not counted for your goals" and the reason
otherwise). The strength line is the gate value on the personal curve (D7); the x1.10 estimate and the
80 % range sit under "Other estimates" (D35). New loads list every program value the test changed, new
and old; the rule explanations stay in the dashboard's History (P15: no `k`, rule ids or validity terms
here). Notifications of the test rules (for example a new phase) show as banners. Fed by
`challenge.eca`, `challenge.enrollment`, `rcm`, `sse`, `bodyweight`, `load`. Emits
`recalc_report_shown {lines, test_valid}`.

**Pain during the test**: the Pain sheet from the menu; the report reaches the program (C33), whose
safety rules may end the test's validity (the engine decides at Submit).

**Postpone**: Back on the overview creates nothing, so the test stays pending; moving the test day is
done by moving its calendar event (the planner keeps the moved time, C36, M2b.5) or with Correct a value on the
dashboard.

---

## 15. Screens: Settings (`settings`, formerly You)

Since D114 this tab is titled Settings and its first tile also has a Challenges row (the active challenge's name, or
"Browse challenges") that opens the Challenges library of 14.1 as a screen with a back arrow. Its sub-screens keep
their `you.*` ids.

### 15.1 Overview

```
+-------------------------------------+
| You                                 |
| PROGRESS                          > |
|   e1RM, holds, bodyweight, volume   |
| HISTORY                           > |
|   Week 41 · 2 sessions              |
| PREFERENCES                       > |
|   Profile, sets and reps, muscle    |
|   goals, sessions                   |
| EQUIPMENT                         > |
| CALENDARS                         > |
| REST AND ALERTS                   > |
|   ! Battery optimisation is on      |
| PROMPTS                           > |
| APPEARANCE                        > |
| TRANSPARENCY                      > |
|   engine 1.0.0 · params v1          |
| DATA AND SYNC                     > |
|   All changes uploaded              |
| ACCOUNT                           > |
+-------------------------------------+
| Today  Week  Exercises  Chall.  You |
+-------------------------------------+
```

Each row shows one status line only when there is something to say (a warning, a version, a sync
state). The Data and sync row reads "On this phone only" while the phone does not sync, that is for a
local-only phone (D152) and a moved one (D153); it never claims "Everything uploaded" then. The
Account tile changes with the account mode (15.12). The Friends row (28.2, D170) stands under
Challenges and says how many friends there are, or "Add a friend".

### 15.2 Progress (`you.progress`)

**Purpose.** Honest progress charts that put assisted, bodyweight and weighted work on one
continuous scale, show uncertainty, and mark test days and personal bests.

```
+-------------------------------------+
| <  Progress                         |
| [ Weighted pull-up              v ] |
| [Strength] [Reps] [Holds] [Assist]  |
| Axis: (Added kg) [System kg]        |
| Range: [4 w] (12 w) [6 m] [All]     |
|  +45 |- - - - - - - - - gate +43.96 |
|  +40 |        ____----~~~~  <> test |
|  +35 |  .__--~   .  .  .            |
|  +30 |_-~ .  .                      |
|      +-------------------------     |
|       Aug      Sep      Oct         |
| e1RM +40.8 kg (80 %: +37.3 to +44.4)|
| trend +0.3 % per week · 1 new best  |
| Show as table                       |
+-------------------------------------+
```

| Element | Spec | Source |
|---|---|---|
| Exercise picker | search; default = the most-trained exercise of the last 4 weeks, or the challenge's main lift | session store |
| Metric tabs | only those that apply: Strength (e1RM), Reps at a load, Holds (seconds per side), Assistance (lowest effective assist, or one-arm load as % BW) | `ui.progress` |
| Raw points | per session, the best engine-logged per-set e1RM (C3: the UI never recomputes e1RM), drawn small at 60 % opacity | `rcm` / `sse` logged values |
| Trend line and band | the SSE-1 posterior (e1RM level) with its 80 % interval as a 12 % primary fill. There is no UI-side smoothing (C4: SSE-1 is the single general estimator; `ui.progress` as specified in ALGORITHMS_PLANNING section 19.6, C53). | `sse` |
| Test-day points | filled diamonds | metric observations |
| Personal bests | small star markers; list below the chart | `ui.progress` PR detection |
| Gate line | dashed line at the challenge threshold for the gate metric, labelled with its bodyweight basis | `challenge.eca` |
| Axis toggle | "Added kg" (default) or "System kg" (19.7) | `ui.progress` |
| Range | 4 weeks / 12 weeks (default) / 6 months / all | |
| Side toggle | L / R / both for unilateral metrics | |
| Point tooltip | date, the set that produced it, BW snapshot, values | |
| Table view | the same data as an accessible table | |

**This mesocycle card** (D86), above the tabs: "Mesocycle {n} · block {b} · week {w} of {W}" (without a challenge:
"week {w} of 5"), one line per family with main lifts ("Legs  Leg press · Romanian deadlift"; a family the challenge
owns reads "Pull  covered by OAP"), tapping a lift opens its chart, the rotated pairs ("Rotated: leg extension → sissy
squat (stalled 3 sessions)"; "Rotated out: ..." without a replacement), and "Change" on a main lift, which opens a sheet
listing the family's eligible compound exercises; picking one writes a new mesocycle revision with Undo, and "Turn
off" (D100). Mesocycles are opt-in (D100, device-local, default off): while off the card reads "This mesocycle · Off"
with "Pick main lifts for each family and keep them for a block of weeks, so their progress is easy to track. Main lifts
come first in every session that trains their muscles." and a "Turn on" button, which starts a fresh mesocycle from
today's preferences and goals (`settings_changed`, `key: mesocycles_enabled`). While a
challenge is active, the current phase's gate rows of the dashboard (14.2) follow the Exercise tab's chart.

Other charts on the same screen (tabs above the picker): **Bodyweight** (weigh-ins as points, the
EWMA used for prescriptions as a line, C32; test-day weigh-ins as diamonds), **Weekly volume** (per
group, the last 12 ISO weeks, bars against the target, from `setcredit` and `targets`), **Personal
bests** (list).

Empty: "Log 2 sessions of an exercise to see a trend." Offline: no difference.

Emits `progress_viewed {exercise_id, metric, axis, range}`, `progress_axis_toggled`,
`progress_point_opened`.

### 15.3 History (`you.history`) and session detail (`you.session_detail`)

* List grouped by ISO week ("Week 41 · 2 sessions"), rows: date, session name, duration, working
  sets, badges (new best, pain, abandoned, home, test).
* Session detail: every exercise with targets vs actuals per set (load, reps or seconds, RIR, reason,
  flags, rest), pre- and post-session answers, the note, the calendar link, and a Why per exercise
  (the recommendation that prescribed it).
* Actions: edit a set (Set edit sheet), add a forgotten set, add a forgotten exercise with its sets (session menu "Add exercise")
  (D28; it stays "not done" until a set is added), delete a set (undo), change the calendar link,
  edit the quick check (within 24 h), reopen an abandoned session (same local date), delete the
  session (undo, 10 s).
* Quick check: one layout before and after the 24 h window; empty values are not shown (D35), and while the window is open "Add effort", "Add pain" and "Add note" links fill them. "Session effort: 7"
  with a "Change" link that opens the 0-10 chips; each pain report as "Pain: elbow lateral (moderate)"
  with "Add pain" (the Pain sheet, context `history`); the note with "Change"; and the hint "Editable
  until Mon 12 Oct 11:10". After 24 h the links and the hint disappear and the values stay as text.
  Pain is add-only here: a report can only be retracted by its 10 s "Undo (wrong tap)" (C33).
* Copy: "Edits update future recommendations." Engines rebuild from facts; no other confirmation.
* Emits `history_session_opened`, `set_edited`, `set_added_later`, `set_deleted`,
  `session_deleted`, `session_reopened`.

### 15.4 Preferences (`you.preferences`)

| Section | Content |
|---|---|
| Profile | bodyweight history (link to the Bodyweight chart, "Weigh in" button), experience, age (optional) |
| Sets and reps | the global default, class overrides, a list of per-exercise overrides; each with its evidence note from `warnings` (D10: the preference is kept). The editor opens full height, scrolls, and keeps Clear and Save pinned at the bottom. Presets Muscle growth and Strength fill reps and reserve from the engine defaults (D50). Rest is a multiplier of each exercise's own rest for the broad scopes ("×1.2", with the resulting rests underneath, such as "upper compound 144 s · isolation 108 s · heavy sets 216 s"; only the heavy-set rest when the reps target is 5 or fewer, as with the Strength preset) and seconds for an exercise override |
| Muscle goals | the same editor as onboarding (8.9) plus the resulting weekly target per group from `targets` ("Improve · 12 sets/week"; "Maintain · 4 sets/week, at least 1 hard set at normal load"; covered by challenge) |
| Sessions | default time budget without a calendar event (75), changeover subtracted from a calendar gym event (5; the event is training time, F11, C49), maximum gym visits per week (4, D5), usual training windows, supersets (F13), RIR check sets (F14), running priority (F6) |

Emits `goal_changed`, `rep_preference_changed`, `settings_changed {key, from, to}`.

### 15.5 Equipment (`you.equipment`)

The onboarding checklist (8.7) as an editable page, plus: per-machine stack steps (built first as the
live exercise menu's "Stack setup", D43), assisted machines
(several are allowed, each with its own calibration; if more than one exists, a session using one asks
"Which assisted machine today?" once), belt plates, the profile's version history and "Confirm".
Changes are versioned (prescriptions record the profile version). Emits `equipment_changed {key,
from, to}`, `equipment_confirmed`. Saving keeps the gym's location keywords and opening hours as they
are (D154), and saving an unchanged page writes no row.

**Use the Basic-Fit setup (D154).** Under the gym name, the link "Use the Basic-Fit setup" opens a
confirmation: "This replaces your stations and loads with the Basic-Fit ones. Your gym name and hours
stay, and so do your logged sets." The dialog carries the same switch as onboarding, "I bring my own
dip belt", which starts at the belt's current availability. "Use Basic-Fit setup" applies the preset
exactly as onboarding does (8.7): every station and load takes the preset's value (a station whose
load scheme changes gets a new calibration revision and an `equipment_calibration_changed` event, a
station switched on or off an `equipment_changed` event), every row is confirmed, the gym keeps its
name and, when they are set, its keywords and opening hours, and the app records `gym_preset_applied`.
Logged sets keep the calibration revision they were logged with. The page then reloads from the saved
rows and shows "The Basic-Fit setup is in place."; "Cancel" changes nothing. Edits on the page that
were not saved yet are replaced by the preset.

### 15.6 Calendars (`you.calendars`)

Calendar selection (8.10), the fixed write target, a list of app-written events for the current and
next week (with "Remove"), the adopt list, the list of per-event and per-title classification
overrides (C20) with "Remove override", a "This week as the app sees it" preview with the features
and score of each event (from `calendar_classified` events), and "Refresh".

### 15.7 Rest and alerts (`you.rest`)

| Setting | Values | Default |
|---|---|---|
| Rest-end vibration | always on (F20); shown as information | on |
| Rest-end tone | Off / On, with "Play test" | Off |
| Hold timer cues (beeps) | Off / On | On |
| Hold lead-in | 3 / 5 / 10 s | 5 s |
| Keep screen on | During session / During rest only / Off | During session (F20) |
| Show session on lock screen | Off / On | On |
| Rest focus mode by default | Off / On | Off |
| Alarm mode | Alarm clock (most reliable, shows an alarm icon) / Standard exact (no icon) | Alarm clock (C28); "Standard exact" enabled only after at least 30 logged alarm-clock rests with p95 latency <= 2 s, and reverted automatically when the p95 of its last 20 alarms exceeds 2 s (ANDROID section 12.4, C54) |
| Reliability | status of notifications, exact alarms, battery optimisation, activity recognition, phone-maker settings confirmation; last self-test result; alarm latency p50 / p95 / max of the last 30 alarms (ANDROID section 12.7); "Run timer test" | |

### 15.8 Prompts (`you.prompts`)

| Prompt | Default | Can be turned off | Notes |
|---|---|---|---|
| Readiness (Worse / Normal / Better) before gym sessions | on | yes | F15 |
| Elbow check (0-3) before gym sessions | on | not while an active challenge has an elbow pain rule ("Required while your challenge's elbow rule is active") | F15 |
| Soreness for muscles about to be trained | on | yes | asked only for muscles trained within 96 h |
| Session effort (0-10) after the session | on | yes | Foster 2001 |
| Joint pain after the session | on | not within 14 days of a pain report or while a challenge pain rule is active | UI-07 PAIN_GUARD_D |
| Weigh-in reminder | every 14 days (C32) | yes | |

Also shows the adaptive state ("Readiness is asked every 3rd session because it was skipped 3 times
in a row. Reset"). Emits `settings_changed`.

### 15.9 Appearance (`you.appearance`)

High contrast (off). The app is dark only (D31): there is no theme, dynamic colour or pure-black
setting. Reduced motion follows the system setting (information line).

### 15.10 Transparency (`you.transparency`)

* `ENGINE_VERSION` of `:algo`; the list of modules with `id@version` and a short params hash (C30);
  the active params version and, during a session, the pinned one; catalog version; each active
  challenge definition `id@version` and short sha256.
* **Export review bundle**: a gzip-compressed JSON file (`.json.gz`, C40) for a chosen date range
  with `session_events`, `recommendations`, sessions, sets, metric observations, wellness and pain
  events, preferences,
  goals, equipment profile versions, `challenge_events`, `challenge_rule_events`, params and
  algorithm versions. Free-text notes are excluded unless "Include notes" is ticked. The file is
  handed to the Android share sheet; the user chooses where it goes (no automatic upload). Emits
  `export_completed {export_id, kind: review_bundle, rows, bytes, from, to, notes_included}`.
* "How the app decides": a short static explainer of the pipeline (safety, challenge, your
  constraints, general advice) and the three explanation layers.
* **Your personal parameters**: the active `user_algo_params` with their source (`default`, `fitted`,
  `review`, `user`) and, for review changes, the reason. Changes proposed by a Claude Code review are
  written only after the user approves the listed batch (F26); the screen shows them, it does not
  edit them.

### 15.11 Data and sync (`you.data`)

Sync state (7.1), outbox depth, last push and pull times, dead-letter rows with details, "Sync now";
the data export (F4) with the last export date, no reminder (D128); "Export
all data" (one gzip-compressed JSON file, `.json.gz`, C40); storage used on the phone; "Upload
everything again" under Recovery (user-triggered recovery after the server lost data, for example a
restored or reset project: it queues every local row of every synced table again in dependency order;
the action of ANDROID open issue OI-25 for DATA_MODEL restore scenario R1, shown with one line that
explains when to use it). Signing out, which keeps the phone's data and stops sync, is on Account (15.12). Emits
`sync_now_tapped`, `export_completed {export_id, kind: manual_full, rows, bytes}` (`monthly_full` only on exports before D128).

Android Auto Backup is off (D16, F21): the app's data are never in the phone's Google backup. The
screen says where the copies are instead: "The export is your offline copy; signing in after a
reinstall restores the rest."

**Signed out (D155).** The sync tile says "Signed out: not syncing", one line about what waits ("Your
data stays on this phone. New changes upload when you sign in again." or "N changes wait on this phone
and upload when you sign in again.", plus the failed uploads if any) and "Sign in", which opens the
sign-in form (8.2). "Sync now", "Retry failed uploads", "Sign in again" and the Recovery section are
hidden; the export keeps the line of a syncing phone. The Data and sync row on Settings reads "Not
syncing: signed out".

**Without sync (D152, D153).** A local-only phone and a moved one do not sync, so the sync tile is
replaced by one that says so: "Not synced: no account" (moved: "Not synced: no account on the new
server"), one line ("Your data stays on this phone only. Create an account to back it up."; moved: the
moved text of 15.12) and "Create account or sign in", which opens the move flow (15.12). "Sync now",
"Retry failed uploads", the waiting-upload and "All changes uploaded" lines, "Sign in again" (D94) and
the Recovery section are hidden. The export stays, with the line "The export is your only copy outside
this phone."

**Sandbox build (F27).** A build without sync has accounts that need no move. Its sync tile says "Sync is
off in this build" and "Your changes stay on this phone." without a button; the move flow is never offered
there. Which tile shows follows the account (local-only or moved), not whether the phone syncs (ANDROID
9.9).

### 15.12 Account (`you.account`)

The Account tile on Settings depends on the account mode (D152, D153, D155):

* **Signed in.** "Signed in as y***@e***.com" and "Sign out". A confirmation dialog asks "Sign out?":
  "Your data stays on this phone and the app keeps working offline. Nothing syncs until you sign in
  again; changes you make meanwhile upload then.", with "Sign out" and "Cancel". Signing out ends the
  session and stops sync at once (D155); the app stays where it is and keeps working offline with the
  same data. Nothing has to be uploaded first: changes that wait, and the ones made while signed out,
  upload when the account signs in again.
* **Signed out (D155).** "Signed out: not syncing" with "y***@e***.com · your data stays on this phone.",
  "Sign in" and "Erase this phone's data". "Sign in" opens the sign-in form of 8.2: the same account picks
  up where it left off, and another account first gets the erase warning there. "Erase this phone's data"
  opens the dialog "Erase this phone's data?": "This phone holds the data of y***@e***.com. Erasing removes
  it from this phone; y***@e***.com keeps its copy on the server.", followed by "N changes were never
  uploaded and will be lost." when the outbox or the dead letters hold any, with "Erase" and "Cancel".
  "Erase" shows "Erasing this phone's data…" while the phone's fitness data goes (every Room table and the
  per-account preferences; device preferences stay, and the phone gets a new device id so that signing in
  again brings back everything this phone uploaded), then ends the session and opens the welcome screen
  (8.2) for a fresh start: Create account, Sign in or Use without an account, each beginning empty.
* **Erase that did not finish.** If the phone's data cannot be erased, the screen stays on "Erasing didn't
  finish" with "The app finishes removing this phone's data when you try again, or the next time it
  opens." (after the rejection screen's sign-out, 8.3: "Signing out didn't finish" with "Your data is safe
  in your account. The app finishes removing it from this phone when you try again, or the next time it
  opens."), the error line "Couldn't remove this phone's data. Try again." and "Try again". The account is
  already gone from the phone at that point, so the screen never returns to the app; "Try again" runs the
  whole erase again and then continues (the welcome screen, local mode, or the other account's sign-in),
  and the next start finishes the erase if the app is closed or dies mid-way.
* **No account (local-only, D152).** "No account" with "Your data stays on this phone only." and
  "Create account or sign in".
* **Moved (D153).** "Not backed up" with "The app moved to a new server, and logins from before the move
  don't work there. Tap Create account (the same email and password are fine) and your data moves into the
  new account. Until then it stays on this phone." and the same button. A moved
  account has no sign-out; one that signed out in an older build shows this tile too and still moves.

Below the tile: the disclaimer, About (app version, build, licences including Manrope OFL and
free-exercise-db Unlicense, and "Check for updates", 15.13) and "Redo setup".

**Move flow (D153).** "Create account or sign in" (on this tile or on Data and sync) and the Today
banner of a moved phone (9.2) open a full-screen flow over the app. It moves everything on the phone
into an account on this build's server:

1. **Choose.** "Back up your data" (moved: "Set up your account"), the explanation ("Create an
   account, or sign in, and everything on this phone moves into it and is backed up."; moved: the
   moved text above), "Use an account that has no fitness data yet.", then "Create account" (only with
   `SIGNUP_ENABLED`, D151), "Sign in" and "Not now".
2. **Authenticate** with the sign-up or sign-in form of 8.2, on this build's server: the CAPTCHA only
   with a site key, the authenticator code when the account has one (D116). Any account is accepted;
   D94's "same account only" rule is for an expired sign-in, not for this flow. A moved phone's form
   starts with the old account's email. The old server's logins do not exist on the new one, so on a moved
   phone a wrong email or password reads "Email or password is wrong. Logins from before the move don't
   work here: go back and tap Create account."
3. **"Moving your data…"** The access check of 8.3 runs, then every row moves into the account
   (DATA_MODEL 11, D153) and the upload starts. Back is blocked until it ends.
4. **Outcome.**
   * Moved: "Your data is in your account" / "Everything on this phone is now in your account and is
     uploading." with "Done". From then on the phone is a normal signed-in account: the tile shows
     "Signed in as", Data and sync shows the sync state, and the Today banner is gone.
   * The account already has fitness data: "This account already has fitness data" / "Use a new
     account, or keep using the app without one." with "Use another account" (back to step 1) and "Not
     now". Nothing moved and the session is signed out.
   * The server could not be reached: "Your data didn't move" / "Couldn't reach the server. Try
     again." with "Try again" (the session is kept for the retry) and "Cancel".
   * No access (registration closed, 8.3): "This account can't use the app right now" / "Registration
     is closed at the moment. Your data stays on this phone." with "Close".

Leaving the flow before the data moved (back, "Not now", "Cancel" or "Close") signs out any session it
started, so the phone stays exactly as it was. The move itself records `account_adopted`
(DATA_MODEL 9.8.1); a failed sign-in or sign-up in the flow records `signin_failed` or `signup_failed`.

---

### 15.13 App updates (D98)

The release build checks the repository's GitHub releases (`/releases/latest`) when the app comes to
the foreground, at most once per 24 h, and once a day in the background (N-UPDATE). Debug and sandbox
builds check only when asked.

* **Prompt.** A release whose version code (the last number of its tag `v0.<m>.<versionCode>`) is
  above the installed one opens the dialog "Update available": "Version 0.0.170 is out. You have
  0.0.163. Download: 4.8 MB.", the release notes' "What's new" section as plain text in a scrollable block (D150: the install and verify sections stay on the GitHub page), and the buttons
  "Update" and "Later". It appears only on the main tabs, never over a live session, test day or
  summary. "Later" closes it until a check finds the release again (the next day at the earliest).
* **Download.** "Update" shows "Downloading… 45%" with a progress bar and Cancel. The APK is checked
  against the SHA-256 GitHub lists for it, then Android's installer opens; Android asks once to allow
  installs from FitnessApp. A failed or mismatched download shows "The download failed. Try again."
  If the installer is closed without installing, the dialog reads "Update downloaded" with "Install".
* **Manual check.** You > About has "Check for updates" in every build: "Checking…", then "Up to
  date", the prompt, or "Couldn't check for updates. Check your connection." After "Later" the line
  reads "Version 0.0.170 is available"; checking again reopens the prompt.

No telemetry event of its own: N-UPDATE uses `notification_posted` and `notification_opened`.

## 16. Bottom sheets

### 16.1 Why sheet (`sheet.why`, F19 layer 2)

```
+-------------------------------------+
|            ----                     |
| Why BW + 25 kg for session B?       |
|                                     |
| Your program rule raised the load   |
| because all 6 sets of 2 were done   |
| with 2 or more in reserve.          |
|                                     |
| NUMBERS                             |
| Last B   6 x 2 @ +27.5, RIR 2 2 2 3 |
| Rule     +2.5 kg, rounded to belt   |
| BW used  70.7 kg (test day)         |
|                                     |
| RULE   prog.B.wpu (A, your program) |
| MODULE challenge.eca@1.0.0 · p 3f2a |
| EVIDENCE Program rule (coach        |
|   heuristic), not research          |
|                                     |
| [ Use suggested ] [ Use mine anyway]|
| Copy trace                          |
+-------------------------------------+
```

Sections, in order; empty sections are omitted:

1. **Title**: the question in plain words ("Why ...?").
2. **Summary**: one or two sentences, from the module's reason template.
3. **Your preference vs the app's choice** (when a preference is involved).
4. **Numbers**: the key inputs and outputs with units (from the recommendation's trace).
5. **Rule / module**: rule id with tag A / P, module `id@version`, short params hash, recommendation
   id.
6. **Evidence**: grade label (Strong evidence / Moderate evidence / Weak evidence / Expert opinion /
   Program rule (coach heuristic) / Engineering) and citations as text with links.
7. **Actions**, only where meaningful: "Use suggested" and "Use mine anyway" (warnings, D10), "Apply"
   (a suggestion).
8. **Copy trace / Export trace** (layer 3): the recommendation's trace JSON to the clipboard or the
   share sheet.

Fed by `recommendations` (trace), `warnings`, `challenge_rule_events` (bindings). Emits
`why_opened {subject_kind, subject_id, codes}` (the screen is the envelope column), `trace_exported`,
`warning_use_suggested`, `warning_use_mine_toggled`.

### 16.2 Pain sheet (`sheet.pain`)

```
+-------------------------------------+
| Where does it hurt?                 |
| [Elbow][Shoulder][Wrist][Knee]      |
| [Lower back][Hip][Neck][Other]      |
| Side   [Left] [Right] [Both]        |
| How bad?  [Mild] [Moderate] [Sharp] |
| What does it feel like? (elbow)     |
| [ Ache inside the elbow, hours      |
|   after training ]                  |
| [ Pain in the elbow crease when     |
|   straightening ]                   |
| [ Tingling in ring or little finger]|
| [ Something else ]                  |
| This app does not give medical      |
| advice.                             |
| [============= Report ==============]|
+-------------------------------------+
```

* Location chips, side, severity (Mild = 2, Moderate = 5, Sharp = 8 on the 0-10 scale used by
  REASON-1, whose stop threshold is 4; C64, params key `ui.prompts.pain_severity_map`), and symptom
  kinds when an active challenge's pain rule defines kinds for that location (OAP elbow stop signals).
* Context is filled automatically (during set X, after the session, from the Challenges tab, from the
  post-session check).
* Report writes one `PainEvent` fact (C33) that `safety` evaluates before anything else; challenge
  pain rules receive it as `pain.reported` (challenge_events). The sheet then shows what was enforced
  ("Today's remaining elbow work removed. Elbow protocol: 14 days.") with "OK" and "Undo (wrong
  tap)" for 10 s.
* Emits `pain_reported {wellness_log_id, body_region, side, severity, pain_score, symptom_codes,
  context}`, `pain_retracted {wellness_log_id, ms_since}`.

### 16.3 Readiness sheet (`sheet.readiness`, pre-session)

```
+-------------------------------------+
| Before you start (optional)         |
| How do you feel today?              |
| [ Worse ] [ Normal ] [ Better ]     |
| Elbows right now?                   |
| [0 None][1 Trace][2 Mild][3 Pain]   |
| Still sore from last time?          |
| Lats    [No] [Was, fine now] [Yes]  |
| Biceps  [No] [Was, fine now] [Yes]  |
| [============= Start ===============]|
| Skip questions                      |
+-------------------------------------+
```

* Shown items and their number come from `ui.prompts` (19.4).
* Elbow check: 0 none, 1 trace, 2 mild, 3 pain (F15). At 2 or more the sheet asks the kind (the stop
  signals). Answers go to the challenge as `readiness.checked` (challenge_events) and to `safety`.
* Soreness answers feed `readiness` (C5 check-in; the soreness-driven adaptation goes to the offline
  tuner, not the live model).
* Start is always enabled, except before a session whose template requires the elbow check
  (`requiresReadiness: ["elbow"]`, CHALLENGE_ENGINE 11.1, C33) and none was logged today: then Start waits for
  that one answer, and "Skip questions" is hidden. Unanswered items are logged as skipped.

### 16.4 Skip sheet (removed)

Removed by D176: Skip exercise, End exercise and Skip on the add-on header act at once, without a reason, and offer
Undo for 8 s (6.5, 11.12). The number stays so that later sections keep theirs.

### 16.5 Swap sheet (`sheet.swap`)

```
| Replace leg press (occupied)        |
| Hack squat     same muscles · free >|
|   start 80 kg x 10, aims 4 in reserve|
| Leg extension + leg curl  liked    >|
| Bulgarian split squat  disliked:    |
|   closest option                  > |
| Search catalog                    > |
| Skip instead                        |
```

* Up to 3 ranked candidates from `substitute` (SUB-1): similarity at least 0.6; disliked candidates
  only if no non-disliked candidate qualifies (labelled); Never-preferred candidates never appear.
* Each shows tags and the starting prescription: the user's own history, or a calibration first set
  aimed at target RIR + 2 when there is no history.
* Challenge items (D118): only an item with an `anyOf` exercise choice offers Swap, and its sheet
  lists only the item's other options available at the gym (no similarity floor, no "Search
  catalog"); fixed challenge items have no Swap.
* The chips "Occupied" and "Equipment missing" are optional. Choosing or clearing one loads the candidates again and logs
  `swap_sheet_shown` with that `trigger_reason`; "Occupied" also shows "Do k now, come back after" (11.12, D176).
* "Skip instead" skips at once with the same Undo bar as the menu, and with the chip's reason when one is chosen (D176).
* The sheet has no half-height stop: one back closes it (D163). "Search catalog" opens the search sheet of 16.6.
* Emits `swap_sheet_shown {from_exercise_id, candidates, trigger_reason}`, `exercise_swapped
  {from_exercise_id, to_exercise_id, rank?, similarity?, via: list|search, reason_code?}`. A swap made along with a friend
  (28.7) has `via` = `friend` and none of the optional fields.

### 16.6 Add exercise sheet (`sheet.add_exercise`)

Search field; "Suggested for what's left this week" (exercises that cover the week's remaining
deficits, from `select`); "Recent"; then the catalog. Search results and the catalog list favorites
first, then liked exercises, then the rest, each by the match rank of 13.2, then name (D60); the same
list is the Swap sheet's "Search catalog". Each result shows availability and, if a hard
rule forbids it today, a red "Not today" label with the reason (adding needs "Add anyway", logged as
`rule_override`). Added exercises join the end of the general block, or "after the current exercise"
by a toggle, with 3 sets or the user's sets preference (D125). Emits `exercise_added {exercise_id, source, position, block_kind, rule_override}`.

The sheet opens at full height and has no half-height stop (D163): the results fill the space between
the search field and the keyboard and scroll while the keyboard is open, the search field keeps its
place whatever the number of results, and one back closes the sheet (with the keyboard open, the
first back closes the keyboard).

### 16.7 Keypad sheet (`sheet.keypad`)

```
| Load for weighted pull-up           |
|               BW + 23 kg            |
| Loadable: [ 22.5 ]  [ 25 ]          |
| [ 1 ][ 2 ][ 3 ]                     |
| [ 4 ][ 5 ][ 6 ]                     |
| [ 7 ][ 8 ][ 9 ]                     |
| [ . ][ 0 ][ <- ]                    |
| [ Use target ]  [====== Set =======]|
```

* 64 dp keys, a decimal-point key (a comma typed on a hardware keyboard becomes a point), the unit
  label, chips with the nearest lower and higher loadable values, "Use target".
* "Set" snaps to the nearest loadable value; ties go to the easier load (lower external load or more
  assistance, C2) and play `REJECT` if snapping changed the value, with a line "Set to 22.5 kg
  (nearest you can load)".
* Out-of-range values show an inline error and a `REJECT` haptic.
* Emits `keypad_used {field, typed, snapped_to, changed}` (counted in `set_logged.input_method` too).
* Limits (D165): the reps stepper stops at 100, the seconds stepper at 3600 (60 for a lowering). In the test-day
  wizard "Set" is enabled only for 0-100 reps, 0-3600 seconds or a bodyweight of 20-300 kg.

### 16.8 Weigh-in sheet (`sheet.weigh_in`)

Keypad in kg with 0.1 step, prefilled with the last weigh-in, "Save". Context: routine / test day.
Copy: "Weigh yourself at a similar time of day, on the same scale." Writes a bodyweight observation;
`bodyweight` recomputes the EWMA (C32). Emits `prompt_answered {prompt: weigh_in}`.

### 16.9 Change sheet and custom session (`sheet.template`)

See 9.5 (D166). It replaces the template picker and the New session sheet (D62): suggested sessions, the custom session,
the time, "Do session C today", an empty session, "Repeat past session" and "Add to calendar". Emits `template_picked {kind, slot_or_type, rank}`.

### 16.10 Day sheet (`sheet.day`)

See 10.9.

### 16.11 Calendar event sheet (`sheet.cal_event`)

```
| Gym — sessie A (één arm zwaar)      |
| Thu 8 Oct 19:45-21:15 · primary     |
| The app reads this as: OAP A (0.9)  |
| This is:                            |
| [OAP C][OAP A][OAP B][OAP test]     |
| [Gym: push][pull][legs][other]      |
| [Run] [Not a gym session]           |
| Apply to: (this event) [same title] |
| [ Adopt (let the app update it) ]   |
```

* Shows the event, the current classification and score (C20), correction choices, the scope of the
  override (this event, or all events with the same title fingerprint), and Adopt for unmarked
  challenge events.
* Emits `calendar_correction {instance_key, from, to, scope}`, `calendar_event_adopted`.

### 16.12 Warnings list sheet (`sheet.notes`)

All current warnings for the screen's scope, sorted like `ui.warndisplay`; each row expands to its
Why; "Dismiss" on every row, enforced SAFETY rows included (D131: the clamp stays, only the note goes). A
dismissed row leaves the list for the snooze period of 19.6 (D126). Opened from the "N more notes" row.

### 16.13 Finish sheet (`sheet.finish`)

```
| Finish session?                     |
| 2 exercises not done:               |
| Leg press        [No time] [Other]  |
| Calf raise       [No time] [Other]  |
| [==== Finish (mark as no time) ====]|
| Keep going                          |
```

### 16.14 Set edit sheet (`sheet.set_edit`)

The logged values with steppers; RIR chips that select (not log) the value; reason chips; flags; for
holds, seconds and felt chips; "Delete set" (undo); "Save". Emits `set_edited {field, from, to}` per
changed field.

### 16.15 Session note sheet (`sheet.session_note`)

A text field for the session's note (also reachable from the Summary). Stored on the session; never
copied into telemetry.

---

## 17. Warnings UI (UI-10 display policy)

There is one WarningEngine (`warnings`, C14). It produces violations with a rule id, a severity
(`INFO`, `WARN`, `STRONG`, `SAFETY`), an entity (muscle group, exercise, preference, session), a
magnitude (0-1, relative distance from the evidence bound), an evidence grade, citations, the numbers
and, where possible, a suggested alternative. `ui.warndisplay` (19.6) decides where each one appears.

| Surface | What | Rules |
|---|---|---|
| Banner | One per screen, below the header (after the safety banner, which is separate) | The highest-ranked visible warning; actions: Why, "Use suggested" (STRONG only, or when an alternative exists), dismiss |
| "N more notes" row | under the banner | opens the Warnings list sheet; reads "N notes" ("1 note") when no banner shows above it (D130) |
| Inline dot | an amber dot next to the affected value (a target, a goal row, a volume bar, a preference control) | always for WARN and STRONG on that entity; INFO uses a muted dot |
| "Your choice" marker | a small text "your choice" next to the value | when the user tapped "Use mine anyway" for this rule and entity |
| Why sheet | full explanation | from any banner, dot or marker |

Severity styling:

| Severity | Colour | Banner eligible | Dismissable | Example (C14 thresholds) |
|---|---|---|---|---|
| SAFETY | safety red | always, persistent until acknowledged | acknowledge only | "Weighted pull-up: target raised to 1 rep in reserve. Safety rule: no sets to failure on this exercise." |
| STRONG | advisory amber | yes (magnitude rule) | yes, snoozed | "Lats (improve): about 2 hard sets per week planned. Below 3 per week gives little growth." |
| WARN | advisory amber | yes (magnitude rule) | yes, snoozed | "Quads (improve): 5 sets per week planned; fewer than 6 is well below the growth range." |
| INFO | muted | no (dot and list only) | yes | "Chest: 12 sets in one session; above about 11 per session adds little (preliminary evidence)." |

Example banner (non-blocking):

```
| ! Lats (improve): 2 sets per week   |
|   planned. Below about 3 per week   |
|   gives little growth.              |
|   [Why] [Use suggested] [Dismiss]   |
```

Copy rules for warnings: state the number, the bound and the consequence; name the evidence level in
the Why sheet; never say "you must". Preprint-based thresholds (per-session caps, the +20 % ramp cap)
are labelled "preliminary evidence" (C29).

---

## 18. Notifications and reminders catalogue

ANDROID is authoritative for notification behaviour, channel ids, importances, notification ids and
scheduling (C54; ANDROID sections 11.5, 12.4, 13 and 17); this section owns the catalogue ids, the
timing rules of the reminders and the user-visible wording (ANDROID section 13.1 leaves the wording to
this section and 24.6). The channel ids are those of ANDROID section 13.1: `session_ongoing`,
`rest_done`, `habit_reminders`, `challenge`, `safety`, `app_status`, `friends`; they are final and cannot be
renamed after the first install. `rest_done` is retired (D46): no notification uses it and new installs
do not create it.

| Id | Channel (importance) | When | Title / text | Actions | Tap opens (route, 3.4) |
|---|---|---|---|---|---|
| `N-SESSION` | `session_ongoing` (LOW, silent) | whole session (foreground service) | see 11.13.3 (ANDROID section 13.3) | -15 s, Skip, +15 s (during rest) | Live Session (`fitapp://session/current`) |
| `N-REST-DONE` | `rest_done` (retired, D46) | not posted: the rest end only switches `N-SESSION` to overtime (11.13.3) and vibrates | none | none | none |
| `N-IDLE` | `app_status` (LOW) | no set, rest or exercise event for 60 min during a session (`session.idlePromptMin`, ANDROID section 11.5); after 240 min (`session.idleStopFgsMin`) the service stops itself and the session stays in progress | "Session C still running. Finish it?" | Finish, Keep open | Live Session (`fitapp://session/current`) |
| `N-HABIT` | `habit_reminders` (DEFAULT) | habit time (17:15 hang, 17:30 plank on Tue/Thu), skipped on days the definition skips; only after the D4 cutover | "Two-arm hang" · "4-5 sets, 2-3 min total" (the deload prescription when halved) | Start, Snooze 30 min, Skip today (never "Done": completion is logged only through the session, ANDROID section 17) | home mini-session (`fitapp://habit/<habit_id>`) |
| `N-WEIGH` | `habit_reminders` (DEFAULT) | morning after the weigh-in becomes 14 days stale, at most once per week | "Time to weigh in (last: 70.7 kg, 15 days ago)" | Weigh in | Today (`fitapp://today`); its weigh-in row opens the Weigh-in sheet |
| `N-TEST-DAY` | `challenge` (DEFAULT) | 08:00 on a test day | "Test day today 13:00 · weigh in before warming up" | Open | Today (`fitapp://today`) |
| `N-PROGRAM` | `challenge` (DEFAULT) | after a rule changes future loads outside a session (test recalculation, protocol exit), deduplicated per message per day (C21) | "New loads from Monday after your test" | Open | Challenges dashboard, History tab (`fitapp://challenge/<enrollment_id>`) |
| `N-SAFETY` | `safety` (HIGH) | rule notifications of kind `stop` or `warn` (protocol day 14 exit or extension) | "Elbow protocol: 3 pain-free days needed before you go back. See a physio if it persists. Not medical advice." | Open | Challenges dashboard (`fitapp://challenge/<enrollment_id>`) |
| `N-PROGRAM-UPDATE` | `challenge` (DEFAULT) | the enrollment took a newer definition version by itself while `active` (D145, 14.2); or, once per version, a newer version needs a newer app | "One-arm pull-up updated to version 1.17.0" · the migration's note, plus "1 new proposal waiting for your decision"; or "One-arm pull-up 1.17.0 needs a newer app version" · "Install the latest FitnessApp to get it" | Open | Challenges dashboard (`fitapp://challenge/<enrollment_id>`) |
| `N-CELEBRATE` | `challenge` (DEFAULT) | phase gate passed | "Phase 2 unlocked: less help" | Open | Challenges dashboard (`fitapp://challenge/<enrollment_id>`) |
| `N-EXPORT` | removed (D128) | never; one left on screen by an older version is cleared at app start | | | |
| `N-SYNC` | `app_status` (LOW) | dead-letter rows, when their count is higher than at the last dead-letter notice (D160); or no sync for 7 days | "3 changes could not be uploaded" | Retry (dead letters only: every dead letter is tried again at once, D160), Open | You > Data and sync (`fitapp://you/data`) |
| `N-UPDATE` | `app_status` (LOW) | release build, daily background check finds a newer GitHub release not yet notified or shown (D98, 15.13) | "Update available" · "FitnessApp 0.0.170 is ready to install" | none | update prompt (`fitapp://update`) |
| `N-INVITE`, `N-TERMS`, `N-AGREED`, `N-KEPT`, `N-DECLINED` | `friends` (HIGH) | a friend's step about a visit that the user has not seen yet (D173); one notification per visit | 28.8 | none | the visit (`fitapp://visit/<visit_id>`) |
| `N-SWAP` | `friends` (HIGH) | the friend swaps or skips an exercise in the gym while the live session is not on the screen (D174) | 28.8 | none | Live Session (`fitapp://session/current`) |

* Habit reminders use `setExactAndAllowWhileIdle` with a `setWindow` 10 min fallback, scheduled 48 h
  ahead (ANDROID section 17); the weigh-in and test-day notifications use the same reminder path. Only
  the rest timer uses `setAlarmClock`.
* Taps and actions open the app through internal route names (3.4), never deep links (C54).
* All channels can be changed by the user in Android settings, except that the rest-end vibration is
  played by the app itself (F20).
* Every notification emits `notification_posted {notification_id, channel, latency_ms?}` (the latency
  for scheduled reminders: delivery time minus due time); actions and taps emit `notification_action
  {notification_id, channel, action}` / `notification_opened {notification_id, channel}`, and a
  dismissed session notification emits `notification_dismissed`. The idle prompt also emits
  `session_idle_prompted {idle_min, action}` (`posted`, then `finish` or `keep_open`); scheduling the
  reminder horizon emits `reminder_scheduled {kind, count, horizon_h}` (DATA_MODEL section 9.8.1
  registry, payloads owned by ANDROID sections 11.5, 13 and 17).

---

## 19. Deterministic UI functions and platform controllers

The seven pure UI-side modules of the registry (`ui.todaycard`, `ui.prefill`, `ui.reasonchips`,
`ui.prompts`, `ui.volumebars`, `ui.warndisplay`, `ui.progress`) are **specified in
`docs/ALGORITHMS_PLANNING.md` section 19** (C53): their inputs, outputs, decision logic and unit tests
are defined there, and their constants are registered in ALGORITHMS_PLANNING section 23.19 under lower
snake_case keys (C41). This section does not restate that logic. It adds only display details: how
each output is rendered on the screens of sections 8 to 17, the English copy templates, the display
requirements a screen depends on, what is logged about the rendered result, and the golden fixtures of
section 25 that check the rendering. ALGORITHMS_PLANNING section 19 itself names what it leaves to this
document: the copy templates, titles, start labels, preview lines, the week strip, the secondary
actions, chart ranges and opacities, the personal-best list of the Session Summary and the layout of
the gate rows. The behaviours the screens once requested from the owner (hold prefill step, right-side
cap, post-log RIR deviation, hold ranges, no history across load modes, the `substitute` context, the
elbow follow-up tap outside the tap budget, and the personal-best rules) are adopted in
ALGORITHMS_PLANNING section 19 by C69; the subsections below only reference them.

The three platform controllers that the screens depend on (`RestTimerController`,
`HoldTimerController`, `TelemetryWriter`) are described in 19.8 to 19.10 as far as the user sees them
and as far as they log; their mechanics and constants are owned by `docs/ANDROID.md` (sections 12 to 14
and 25, C54). The ui modules live in `:app` (package `dev.fitnessapp.app.uidet`, section 27) but are
written exactly like `:algo` code.

| Module | Specification (owner, C53) | Registered constants (ALGORITHMS_PLANNING 23.19) | Display details | Used on |
|---|---|---|---|---|
| `ui.todaycard` | ALGORITHMS_PLANNING 19.1, with the `today` verdict of its section 9 and the reason codes of its section 0.6 (C53) | `ui.todaycard.close_rel`, `max_chips`, `max_alts` | 19.1 | Today (9), template picker (16.9), week strip (9.7) |
| `ui.prefill` | ALGORITHMS_PLANNING 19.7 | `ui.prefill.hold_delay_ms`, `repeat_ms`, `accel_after`, `accel_factor`, `hold_short_frac`, `post_rir_delta` (C69) | 19.2 | set card (11.6), keypad (16.7), Set edit (16.14) |
| `ui.reasonchips` | ALGORITHMS_PLANNING 19.2 | `ui.reasonchips.max_visible`, `max_defers` | 19.3 | set card (11.8) and Finish sheet (16.13) |
| `ui.prompts` | ALGORITHMS_PLANNING 19.3 | `ui.prompts.sore_window_h`, `sore_max`, `tap_budget`, `skip_streak`, `reduced_every`, `restore_after`, `pain_guard_d`, `pain_severity_map` | 19.4 | Readiness sheet (16.3), Summary quick check (12.2), Pain sheet (16.2) |
| `ui.volumebars` | ALGORITHMS_PLANNING 19.4 | `ui.volumebars.bar_cap` | 19.5 | Week (10.8), Progress weekly volume (15.2) |
| `ui.warndisplay` | ALGORITHMS_PLANNING 19.5 | `ui.warndisplay.min_magnitude`, `snooze_d`, `worsen_factor`, `max_banners` | 19.6 | banners, dots and the Warnings list (17, 16.12) |
| `ui.progress` | ALGORITHMS_PLANNING 19.6; gate evaluation CHALLENGE_ENGINE section 10.1 (C62) | `ui.progress.pr_min_gain`, `window_weeks`, `hold_pr_min_gain_s`, `pr_min_history` (C69) | 19.7 | Progress (15.2), Summary bests (12.3), gate rows (14.2) |

Display constants that this section owns (layout values, list lengths, opacities) have params keys under
the same module prefix (for example `ui.todaycard.preview_max_lines`) and are listed in the constants
paragraph of each module below; they never change a training decision.

### 19.0 Rules shared by all ui modules

These are the properties the screens and the telemetry rely on. They agree with the introduction of
ALGORITHMS_PLANNING section 19 (pure Kotlin, injected `now`, engine outputs only); the precedence classes
below are the numbering that ALGORITHMS_PLANNING section 0.6 uses for its reason codes.

| Rule | Detail | Grade |
|---|---|---|
| Purity | No `android.*`, no system clock, no randomness, no IO, no `HashMap` iteration order. `now: Instant` and `zone: ZoneId` are parameters. The `:algo` purity test (ANDROID.md 6.3) also scans `dev.fitnessapp.app.uidet`. | engineering-fact (C22, C31) |
| Inputs are engine outputs | A ui module never recomputes what an engine module owns: it never computes e1RM (C3), set credit (C6), readiness (C5), targets (C14), rest durations (C18), time estimates (C19) or warnings (C14). It only selects, orders, formats and lays out. | decision (C3, C6, C14, C18, C19) |
| Stable ordering | Every sort has an explicit final tie-break on a stable id (option id, exercise id, rule id, the group order of C9). | engineering-fact |
| Numbers | Every number is on the canonical grid before comparison or hashing: kg 0.01, s 0.1, ratio 1e-4, reps 0.01, HALF_EVEN (C22, C42). Display rounding follows section 5 (for example assist kg with 1 decimal, C54) and is applied only at the last step. | engineering-fact (C22, C42) |
| Versioning and keys | Each module is `ui.<name>@1.0.0`. Its constants live in the versioned params JSON under `<module>.<constant>` with a lower snake_case constant name (C41, DATA_MODEL E53), for example `ui.todaycard.close_rel`; pseudo-code and Kotlin may write the same constant in upper case (`CLOSE_REL`). Pure layout values that never change what is decided or logged as a decision (chip widths, gaps) are display constants of `:app` (`InteractionConfig`), named where they are used. | decision (C30, C41) |
| Result envelope | Every module returns `UiResult<T>(value, moduleId, moduleVersion, inputsHash)`. `inputsHash` is SHA-256 over the RFC 8785 JCS form of the module's input (C24). | engineering-fact |
| No snapshot rows | ui modules do not write `recommendations` rows (they would multiply the table without adding information). Instead, the telemetry event that records what was shown (for example `today_card_shown`) carries `module_id`, `module_version`, `inputs_hash` and the ids of the engine recommendations it was built from. `:sim replay` rebuilds the input from those recommendation snapshots and the timestamped facts and must reproduce the logged output. | decision (C24, C30) |
| Precedence | Whenever ui modules rank messages of different origin they use the pipeline precedence safety > challenge > user hard constraint > general (P11). The precedence class is a property of the reason or warning code (ALGORITHMS_PLANNING section 0.6), not something the ui module guesses. | decision |
| Params pinning | During a session the params pinned at session start are used (ANDROID.md 7.6), so a chip order cannot change in the middle of a session. | engineering-fact |

Precedence classes: `SAFETY = 0`, `CHALLENGE = 1`, `USER = 2` (the user's own hard constraints:
calendar plans, maximum visits, time budget), `GENERAL = 3`.

### 19.1 `ui.todaycard` (UI-01): Today card display

**Owner.** ALGORITHMS_PLANNING section 19.1 specifies the composer, its section 9 specifies `today`
(the verdict and the ranked options) and its section 0.6 the reason-code enum with typed parameters and
precedence classes (C53). The card states, titles and actions are section 9.3 of this document.

**What the screen relies on (C53).**

1. `today` outputs a verdict `TRAIN`, `REST_SOFT` or `REST_HARD` with typed reason codes. The card shows
   that verdict and never re-thresholds it (the research lens's own `REST_SCORE` is dropped).
2. OPTIONAL is CLOSE when the best other option's score is at least `(1 - ui.todaycard.close_rel)` times
   the primary option's score, with `close_rel` = 0.10; otherwise CLEAR. The test is relative because `today` scores are
   unnormalised utilities. GF-UX-01 fixes the boundary (1.6560 is CLOSE, 1.6559 is CLEAR against 1.8400).
3. At most `ui.todaycard.max_chips` = 3 reason chips (F19 layer 1) and `ui.todaycard.max_alts` = 3
   alternatives.
4. The primary option is the engine's choice (`primaryOptionId` of `today`); the card does not re-sort the
   options. Planned events, the DONE state, the test card that ignores a hard-rest verdict (C36) and the
   soft and hard rest variants follow the owner's composer.

**Display details.**

* State to title, primary button and secondary actions: the table of 9.3 (normative for the copy).
* Chip order on screen is the owner's: precedence class (SAFETY, CHALLENGE, USER, GENERAL), then the
  absolute weight, then the code; one chip per code and subject. GF-UX-25 checks it (a SAFETY chip with
  weight 0.10 beats a GENERAL chip with weight 0.90); the wireframes of section 9 show chips in an
  illustrative order.
* "Not today" lines (OPTIONAL and REST cards): the excluded families with the rule or protected window that
  excludes them, at most `not_today_max` lines, ordered by precedence class, then family order.
* Option preview: the first `preview_max_lines` exercise lines of the primary option plus "..." when more
  follow.
* DONE card: "Next: <date>, <slot> <time>" from `weekplan` when the next fixed session lies within
  `next_lookahead_days`.
* Selecting another option row in the OPTIONAL CLOSE card moves the Start target to that option. This is
  a UI state change logged as `today_action {action: select_alt, rank}`; it does not re-run the module. Since D166 the
  options stand as tiles in the Change sheet (9.5) and the card shows the close call as one sentence.
* A reason code that this document has no template for (19.1.1) is rendered as `{code}` in muted style
  and listed in `today_card_shown.unknown_codes`, so the app keeps working when the engine is newer than
  the strings.
* Consequences of the owner's composer that the user sees: with two planned events today the card shows
  the first one not yet linked to a finished session, and after it is done PLANNED for the second (a
  session finished today plus a later planned event shows PLANNED, not DONE); a planned event whose end
  has passed without a session stays PLANNED until local midnight, so the user can still log late; a
  safety state on a test day is shown by the safety banner and the wizard's validity step, not by hiding
  the test.
* A TEST card shows no budget chips (the test is a fixed protocol).

#### 19.1.1 Reason-chip templates

Codes, their typed parameters and their precedence classes are the versioned enum `today.reason_codes`
of ALGORITHMS_PLANNING section 0.6 (C53). The English templates below are the normative display strings
(ALGORITHMS_PLANNING section 0.6 marks its own templates as indicative and refers here). Templates are
versioned app strings keyed by code (section 24); `{...}` parameters are formatted with the rules of
section 5. Chips are short; longer explanations live in the Why sheet.

| Code | Class | Template | Example |
|---|---|---|---|
| `SAFETY_PROTOCOL` | SAFETY | `{protocol} · day {day} of {days}` | "Elbow protocol · day 3 of 14" |
| `SAFETY_JOINT` | SAFETY | `{joint} rests today` | "Elbow rests today" |
| `REST_BEFORE` | CHALLENGE | `Rest before {slot} {when}` | "Rest before test tomorrow" |
| `PROTECT_REST` | CHALLENGE | `{family} rests for {slot} {when}` | "Pull rests for A tomorrow" |
| `GAP_DAY` | CHALLENGE | `Gap day next to {slot}` | "Gap day next to A" |
| `CHALLENGE_DUE` | CHALLENGE | `{slot} due ({done}/{total} this week)` | "A due (1/3 this week)" |
| `NEXT_FIXED` | CHALLENGE | `{slotShort} {weekday} {time}` | "Test Sun 13:00" |
| `DELOAD_WEEK` | CHALLENGE when synced to a challenge block (F8), else GENERAL | `Deload week` | "Deload week" |
| `COVERED_BY_CHALLENGE` | CHALLENGE | `{group} covered by {challenge}` | "Lats covered by One-arm pull-up" |
| `RUN_ON_REST_DAY` | CHALLENGE | `Run before {slot}: take it easy` | "Run before test: take it easy" |
| `PLANNED_CAL` | USER | `Planned {time}` | "Planned 19:45" |
| `MAX_VISITS` | USER | `{used} of {max} gym visits used` | "4 of 4 gym visits used" |
| `BUDGET_FIT` | USER | `Fits {minutes} min` | "Fits 60 min" |
| `NO_SLOT` | USER | `No free slot ({reason})` | "No free slot (busy evening)" |
| `TIME_SHORT` | USER | `Shortened to fit {budget} min` | "Shortened to fit 60 min" |
| `VOLUME_DEFICIT` | GENERAL | `{group} {done}/{target} wk` | "Quads 0/6 wk" (the `after` parameter is shown in the Why sheet) |
| `RECOVERED` | GENERAL | `{family} {pct} % recovered` | "Legs 100 % recovered" |
| `RECOVERING` | GENERAL | `{group} still recovering ({pct} %)` | "Quads still recovering (70 %)" |
| `HOURS_SINCE` | GENERAL | `{subject} {hours} h ago` | "C 48 h ago" |
| `REENTRY` | GENERAL | `Lighter start for {group}` | "Lighter start for abductors" (D71: the cause, never logged, early in the history or back after a break, is left to the Why sheet) |
| `BETTER_OTHER_DAY` | GENERAL | `{type} fits better on {day}` | "Legs fits better on Friday" |
| `BETTER_THIS_DAY` | GENERAL | `Better today than {day}` | "Better today than Friday" |
| `SORE` | GENERAL | `{group} still sore` | "Quads still sore" |
| `LOW_SYSTEMIC` | GENERAL | `Whole-body readiness {pct} %` | "Whole-body readiness 85 %" |
| `HEAVY_LOWER_GAP` | GENERAL | `Heavy legs {hours} h ago` | "Heavy legs 30 h ago" |
| `RUN_NEAR` | GENERAL | `Run {when}` | "Run tomorrow 08:00" |
| `CONSECUTIVE` | GENERAL | `{days} days in a row` | "4 days in a row" |
| `TARGETS_MET` | GENERAL | `{group} target reached` | "Chest target reached" |
| `ONLY_OPTION` | GENERAL | `Only option for {group}` | "Only option for adductors" |
| `PREF_LIKED` | GENERAL | `You like {exercise}` | "You like leg press" |
| `FREQ_BONUS` | GENERAL | `{group}: 2nd session this week` | "Quads: 2nd session this week" |
| `ADDON` | GENERAL | `{family} add-on after {slot} (~{minutes} min)` | "Legs add-on after A (~15 min)" |
| `NOT_NEEDED` | GENERAL | `Targets on track` | "Targets on track" |
| `PAST_DAY` | GENERAL | `Past` | "Past" |

`{when}` is "today", "tomorrow" or the weekday name for dates within the next 6 days, else the date
(`Wed 14 Oct`). Percentages are integers with a space before the sign (section 5).

#### 19.1.2 Time-budget chips (F11)

The budget value is decided by F11 and C49 (a calendar gym event is training time; budget = event
duration - 5 min changeover; without an event the user's default of 75 min); trimming to the budget is
`time` (TIME-1, C19). The chip row is a display rule of this document:

```
fun budgetChips(e: ClassifiedEvent?, b: BudgetContext): BudgetChips
  standard = [45, 60, 75, NO_LIMIT]                                   # F11; NO_LIMIT is the "90+" chip
  if e != null and e.durationMin != null:
      cal = floorTo(e.durationMin - b.changeoverMin, budget_round_min)   # changeover 5 min (F11, C49)
      cal = max(cal, budget_min_chip)
      if cal >= 90:            chips = standard;       calChip = NO_LIMIT   # the "90+ min" chip preselected
      elif cal in standard:    chips = standard;       calChip = cal        # an 80-min event: "75 min" preselected
      else:                    chips = [cal] + standard; calChip = cal      # a 90-min event: "85 min", shown first
      selected = b.userSelected ?: calChip; source = if b.userSelected != null then chip else calendar
  else:
      chips = standard
      selected = b.userSelected ?: b.defaultBudgetMin                # 75 by default (F11)
      source = if b.userSelected != null then chip else default
```

`b.userSelected` survives recomposition and process death (saved state) and is cleared at local
midnight. Selecting a chip re-runs session build (L6) for the selected option with that budget (`select`
then `time`, C19) and logs `time_budget_selected`. The ui module never trims anything itself (C19).

#### 19.1.3 Week strip

```
fun weekStrip(in): List<StripCell>                  # Monday..Sunday of the ISO week of in.localDate (F18, C31)
  for d in isoWeekDays(in.localDate):
     sym = when {
        doneOn(d)          -> DONE         # "v": a finished gym or test session on d
        conflictOn(d)      -> CONFLICT     # "!": calendar slot type contradicts challenge state (C36)
        testOn(d)          -> TEST         # "T"
        hardBlocked(d)     -> BLOCKED      # "x": weekplan rest day caused by a hard rule
        plannedOn(d)       -> PLANNED      # "*": a gym event in the calendar
        recommendedOn(d)   -> RECOMMENDED  # "o": weekplan recommends a session that is not in the calendar
        else               -> REST }       # "-"
     cell = StripCell(d, sym, isToday = d == in.localDate, a11yLabel = label(d, sym))
```

The precedence of the symbols is the order of the `when` branches; the day kinds themselves come from
`weekplan`. A day that is both done and a test day shows `v`, with the accessibility label "Sunday 11
October, test day, done". The day before session A is an ordinary gap day (D15, C50): it shows `o` or
`*` when a legs or push session is recommended or planned there; session A alone never makes it `x`.

#### 19.1.4 Constants

Registered in ALGORITHMS_PLANNING section 23.19 (owner): `ui.todaycard.close_rel` 0.10 (C53),
`ui.todaycard.max_chips` 3, `ui.todaycard.max_alts` 3. Display constants owned by this document (the
preview lines, the "Not today" lines, the DONE line and the budget chip row are display details, see the
owner's section 19.1):

| Key | Default | Bounds | Evidence | Tunable, tuned by |
|---|---|---|---|---|
| `ui.todaycard.preview_max_lines` | 3 | 1-5 | expert-opinion (card height at font scale 2.0) | Yes: rate of option-preview opens (`today_action.action = preview`) |
| `ui.todaycard.not_today_max` | 2 | 0-3 | expert-opinion | Yes: Why opens on exclusion lines |
| `ui.todaycard.next_lookahead_days` | 7 | 1-14 | expert-opinion | No data needed |
| `ui.todaycard.budget_round_min` | 5 | fixed | engineering-fact (display grid) | No |
| `ui.todaycard.budget_min_chip` | 20 | 10-45 | assumption | Yes: sessions started with a calendar chip below 30 min |
| Standard budget chips | 45 / 60 / 75 / 90+ | fixed | decision | F11; not tunable |
| Changeover, default budget | 5 min, 75 min | user settings | decision | F11, C49; user setting |

**Logged data.** `today_card_shown` (registry payload: state, verdict, variant, options with scores
rounded to 1e-4, chip codes and classes, confidence, primary option id, calendar instance keys, unknown
codes, `inputs_hash`; the envelope carries `module_id = ui.todaycard` and the `recommendation_id` of the
`today.options` snapshot), `today_action` (action, rank, milliseconds since the card was shown),
`time_budget_selected`, `why_opened`. Review questions: how often does the user start a non-primary
option, and after which reason codes; how often is a REST SOFT card followed by "Train anyway", and what
were that session's sRPE and pain answers (this tunes `today`'s rest decision, not this module).

### 19.2 `ui.prefill` (UI-04): set-card values display

**Owner.** ALGORITHMS_PLANNING section 19.7 specifies the prefill order, the steps, the long-press
timing (`ui.prefill.hold_delay_ms` 400, `repeat_ms` 120, `accel_after` 8, `accel_factor` 5), keypad
snapping through `LOAD.nearestLoadable` and the deviation test (`ui.prefill.hold_short_frac` 0.8). The
loadable sets, the next loadable value in each direction, assist kg and plate breakdowns come from
`load` (the single LOAD function, C1, C2); the ui module only compares and formats them.

**What the screen relies on.**

* Prefill order: a load the user chose over the plan on today's previous working set of the exercise and side
  (D136: load only, the reps follow the plan; it ends when a set is logged at its target's load or a suggestion
  is applied; not for warm-ups or challenge items), then an accepted adjustment of this session (11.10), then
  the target (`rx` or the challenge
  item, including a change made by a challenge in-session rule, D14), then the last value at the same
  set index, then the previous index, then the default. The source is logged as `prefill_source`
  (`accepted_adjustment`, `engine_target`, `last_same_index`, `last_prev_index`, `default`).
* RIR chips and felt chips are never prefilled and never highlighted (D9).
* No unloadable value is ever shown; ties go to the easier load (lower external load or more
  assistance, C2). For assisted pins "harder" is the next lower pin.
* A deviation has a direction `UP`, `DOWN` or `NONE` and a list of fields; mixed changes count as `DOWN`
  (safety first). The direction selects the reason-chip context of 19.3 (`UP` -> `easier`, `DOWN` ->
  `harder`).

**Display details.**

* Values are formatted with section 5: native pin unit first, then "≈ 24.6 kg assist · one-arm load
  46.1 kg" (1 decimal, C54); "BW + 22.5 kg" with the belt breakdown "20 + 2.5 on belt"; "20 + 5 per
  side" for barbells; "per hand" for a pair of dumbbells (`implement_count` 2, a pair per side on the lifts tagged
  `two_dumbbells`, D142), "one dumbbell" on a one-arm row or a lift tagged `one_dumbbell` such as the goblet squat
  (`implement_count` 1). Breakdowns and kg values are `load` outputs (`breakdown`,
  `assistKg`, `effectiveKg`), never computed in the UI.
* Assisted machines label the stepper buttons by effect, "( - ) harder" and "easier ( + )" (6.1).
* When the right side's reps are capped by the side rule (`ins.scap.matchLeft`, 11.7.2) the hint
  `side_cap_hint` (24.6) is shown and `side_cap_applied` is logged.
* Keypad: chips with the nearest lower and higher loadable values; if "Set" snapped the typed value, a
  `REJECT` haptic and the line "Set to 22.5 kg (nearest you can load)".
* RIR chip row layout (6.2): a row of six chips, or a 2 x 3 grid when `chipWidth < 52 dp` or the font
  scale is 1.5 or more, with `chipWidth = (width - 2 x 12 - 5 x 6) / 6`. These are layout values of
  `InteractionConfig` in `:app`, not params.
* An empty loadable set (unconfirmed equipment, F7) shows the target as text with "Is X kg available?";
  the first answer updates the equipment profile, and `snapped = false` is logged.

**Owner rules the screens rely on** (adopted in ALGORITHMS_PLANNING section 19.7 by C69; listed here
only as references for the screens and fixtures):

* Hold step 0.5 s below a 10 s target, otherwise 1 s; the top-hold attempt fields use the same step
  (11.7.4).
* Right-side prefill capped at the left side's logged reps when the item has the side rule.
* Post-log RIR deviation at `ui.prefill.post_rir_delta` (2) or more from the target, so the optional
  chips appear in the rest card (11.8).
* Hold ranges `[lo, hi]` judged against `lo` (GF-UX-06 "hold range").
* No prefill history across load modes (for example after "+ add weight" on a bodyweight exercise).

**Constants.** Registered in ALGORITHMS_PLANNING section 23.19: the five listed under Owner and
`ui.prefill.post_rir_delta` 2 (C69). Display
constants of `InteractionConfig` (not params): RIR row padding 12 dp, chip gap 6 dp (below the M3 8 dp,
deliberate, 6.2), minimum chip width 52 dp (Parhi 2006; WCAG 2.5.8), grid from font scale 1.5; tuned by
immediate one-step RIR edits (`set_edited.field = rir` within 30 s, delta 1). The double-tap debounce is
`ui.doubleTapDebounceMs` = 300 ms of ANDROID section 25.1; the input guard after a card appears is
500 ms (`InteractionConfig`, P5). The hold felt-chip seconds (Max 0, Hard 2, OK 5, Easy 10+) are owned by
`hold` (HOLD-1).

**Logged data.** In `set_logged` (registry payload): `prefill_source`, `side_cap_applied`,
`deviation_direction`, `deviation_fields`, `input_method` (`none`, `stepper`, `keypad`, `mixed`), `taps`
(taps on the card before the log tap), `snapped`, `ms_from_card_shown` and `ms_from_rest_end`.
`keypad_used` and `log_double_tap_dropped` are separate events. Review questions: a high deviation rate
for one exercise or one prefill source means the targets are off; keypad use on a stepper field means
the step is too small; one-step RIR edits right after logging mean the chips are too close together.

### 19.3 `ui.reasonchips` (UI-05): reason chips, skip and do-later display

**Owner.** ALGORITHMS_PLANNING section 19.2 specifies the chip orders per context, the routing of the
chosen code and do-later (`ui.reasonchips.max_visible` 6, `ui.reasonchips.max_defers` 2). Reason
semantics (what a reason does to estimators and future prescriptions) belong to `reason` (REASON-1,
C16); the codes and labels are the DATA_MODEL `reason_codes` vocabulary (`code`, `label`,
`ui_contexts`, `is_safety`, `implies_flag`).

**Display details.**

* Deviation chips are optional: they never block logging, and untouched chips are stored as
  `deviation_reason_code = null` (counted as `none` in reviews). Skipping or ending an exercise and skipping an add-on ask for no
  reason (D176).
* At most `max_visible` chips are visible (two rows of three 48 dp chips); the rest sit behind "More".
  The Finish sheet shows all chips.
* Labels are the English `reason_codes.label`. Choosing `torso_rotation` or `technique_breakdown` also
  sets the matching set flag (DATA_MODEL `implies_flag`). While such a reason is chosen, that flag's own chip is hidden
  under "Flag something" (D89).
* Follow-ups: `pain` opens the Pain sheet (safety path, C33); `occupied` in the Swap sheet
  shows Do k now (11.12, D88, D176); `other` offers optional free text that stays on the set
  row and never reaches telemetry.
* Do later (exercise menu) moves the exercise after the next not-done exercise and raises its defer
  count; with no not-done exercise after it, Do later is disabled. The Swap sheet's "Occupied" chip offers "Do k now,
  come back after" instead (D88, D176).
  The k suggestion and the swap candidates come from `substitute` (SUB-1).
* The order is static (not adaptive), so the same deviation always shows the same chips; reordering
  happens only through a reviewed params or module version change.

**Chip orders as rendered** (the owner's orders of ALGORITHMS_PLANNING section 19.2; each list holds
exactly the codes whose DATA_MODEL `ui_contexts` contain that context, C38):

| Context (`ui_contexts` value) | Order (owner) | Visible | Required |
|---|---|---|---|
| `easier` (deviation `UP`: more load or reps than the target, or RIR at least target + 2) | `too_easy`, `feeling_good`, `other` | all | no |
| `harder` (deviation `DOWN`: less load or reps, hold short, or RIR at most target - 2) | `too_hard`, `feeling_bad`, `too_tired`, `pain`, `grip_failure`, `torso_rotation` (only when the exercise offers that flag, C74), `technique_breakdown`, `no_time`, `occupied`, `other` | first `max_visible`, rest behind "More" | no |
| `skip` (not shown since D176) | `no_time`, `occupied`, `pain`, `feeling_bad`, `too_tired`, `equipment_missing`, `other` | all | yes, exactly one tap |
| `session_end` (Finish sheet, 16.13) | `no_time` (preselected), `pain`, `other` | all | no |
| `substitute` (swap from the exercise menu without a skip, 16.5; owner context adopted by C69) | `occupied`, `equipment_missing` | all | no |

**Logged data.** `deviation_shown {context, direction, fields, codes_shown, visible_count}`,
`reason_selected {reason_code, context, chip_position, via_more}`, `exercise_skipped {reason_code,
chip_position, sets_done}`, `exercise_deferred {defer_count, from_position, to_position}` (registry
payloads). Review: `chip_position` of chosen chips and the untouched rate per context; defer-to-done
versus defer-to-skip.

### 19.4 `ui.prompts` (UI-07, F15): feedback prompt display

**Owner.** ALGORITHMS_PLANNING section 19.3 specifies which prompts are asked before and after a
session, the tap budget, the priority order (pain > elbow check > sRPE > readiness > soreness), the
adaptive reduction and the prompts that are never reduced (constants `ui.prompts.sore_window_h` 96,
`sore_max` 3, `tap_budget` 6 (F15), `skip_streak` 3, `reduced_every` 3, `restore_after` 3,
`pain_guard_d` 14, `pain_severity_map` {mild 2, moderate 5, sharp 8}, C64). Subjective measures track
training response well (Saw, Main and Gastin 2016, strong) and session RPE is a valid single question
(Foster 2001); the budget itself is expert opinion.

**Display details.**

* Pre-session items appear in one optional Readiness sheet (16.3) in this order: readiness, elbow check,
  soreness rows (in the order the module returns). Start is always enabled, except that a template
  requiring the elbow check waits for that answer (16.3); unanswered items are logged as skipped.
  Post-session items are the Summary's quick check (12.2).
* Labels and stored codes:

| Item | Labels | Stored as |
|---|---|---|
| `readiness` | Worse / Normal / Better | `wellness_logs` readiness `worse`, `normal`, `better` |
| `elbow_check` | 0 None / 1 Trace / 2 Mild / 3 Pain; at 2 or more the symptom kinds of the active pain rule | `elbow_check` 0-3, symptom codes |
| `soreness[g]` | No / Was, fine now / Yes | E19 `never_sore`, `healed`, `still_sore` (the readiness mapping is the `readiness.soreness_points` param, OI-05) |
| `srpe` | 0-10 in two chip rows | `srpe` 0-10 |
| `joint_pain` | None, or location, then side, then Mild / Moderate / Sharp | `wellness_logs` kind `pain`; E20 `mild`, `moderate`, `sharp` with `pain_score` 2 / 5 / 8 (C64; stop threshold 4) |
| `weigh_in` | kg keypad, 0.1 step (Today row and N-WEIGH, not budgeted) | `metric_observations` `bw` |

* Answers are applied before the first exercise appears (9.8): an elbow score of 1 or more and a
  stop-signal kind are evaluated by `safety` and the challenge rules (C33); "Worse" readiness shows the
  suggestion card produced by `reason` (REASON-1 `feeling_bad` semantics: "1 set fewer per exercise
  today? Apply / Keep"), never an automatic change (D10).
* Home habit sessions show no pre-session prompts (owner).
* You > Prompts (15.8) shows the adaptive state, for example "Readiness is asked every 3rd session
  because it was skipped 3 times in a row. Reset".
* The weigh-in row is shown on Today while the weigh-in is stale (the `bodyweight` staleness threshold,
  14 days, C32); N-WEIGH follows the timing of section 18.

**Owner rule the screens rely on** (C69): the elbow symptom-kind follow-up (score 2 or more) is a
safety tap outside `tap_budget`. GF-UX-11 checks this.

**Logged data.** `prompt_shown {prompt, group?, phase, position, budget_used, reduced}`,
`prompt_answered {prompt, group?, value_code, latency_ms, wellness_log_id?, observation_id?}`,
`prompt_skipped {prompt, group?, cause: user|budget|reduced}`. Review questions: does readiness predict
the first-set residual of SSE-1; does soreness predict performance or volume tolerance; is any prompt
answered so rarely that it should go.

### 19.5 `ui.volumebars` (UI-09): weekly muscle-volume bars display

**Owner.** ALGORITHMS_PLANNING section 19.4 specifies the rows, fills, states and sort
(`ui.volumebars.bar_cap` 1.25). Done and planned numbers come from `setcredit` (one `SetCredit.v1`
table, C6, C44) and `weekplan`, targets and MRV from `targets` (C14); the module never counts sets.
Deficit and overshoot warnings come from the single WarningEngine (C14), not from bar thresholds.

**Display details.**

* One row per muscle group with goal Improve or Maintain: group name, bar (done solid, planned remaining
  dotted, target tick, MRV marker; in deload weeks the normal target is a faint tick next to the
  effective one), the text `done (+planned) / target` with fractional sets to one decimal and ".0"
  dropped (section 5), for example "9.5 (+3) / 12" ("(+planned)" omitted when planned is 0), and the
  goal tag.
* Colours follow 4.1: improve primary, improve with focus primary with an outline, maintain muted.
  Skip groups collapse into one line "Not trained: ...". Groups owned by an active challenge show
  "covered by challenge" instead of a bar (D6); their credited sets appear in the row's detail sheet,
  and challenge volume is exempt from MRV warnings.
* Row states are the owner's: `DEFICIT` (the WarningEngine reports a WARN or STRONG volume deficit for
  the group; none in a deload week, where WE-V1 is not raised, D61), `OVER` (done + planned above the MRV), `OK`; both `DEFICIT` and `OVER` carry the `!` flag.
  Display detail: the `!` of a `DEFICIT` row is in the advisory colour, the `!` of an `OVER` row is
  muted (it is not an evidence warning); never colour alone (text tag and accessible text of 23.2).
* Row order: the owner's sort (improve rows, then maintain rows, each by (done + planned) / target
  ascending, then canonical group order; covered rows next; the skip line last).

**Logged data.** `volume_row_opened {group, state}`; once per local date and ISO week the Week tab's
`weekplan_shown` event carries `volume_rows[{group, done, planned, target, state, marker}]` (at most 18
rows, well under the 8 KB payload limit). Review question: are deficits caused by skips (reason codes)
or by planning (planned remained below target)?

### 19.6 `ui.warndisplay` (UI-10): warning display policy

**Owner.** ALGORITHMS_PLANNING section 19.5 specifies where each WarningEngine violation appears: safety
violations always, a "your choice" marker after "Use mine anyway", INFO only in the list with a muted
dot, an amber dot for every WARN or STRONG violation, the banner only above `min_magnitude`, snoozing and
resurfacing after a dismissal (`ui.warndisplay.min_magnitude` 0.2, `snooze_d` 28, `worsen_factor`
0.25, `max_banners` 1). Whether a violation exists, and its severity, is the engine's (`warnings`, C14).

**Display details.**

* Surfaces and severity styling are section 17. SAFETY violations use the red safety banner of 7.3
  with an "Understood" action (the acknowledgement is logged), never the advisory banner.
* "Use suggested" is offered on the banner for STRONG violations or when the violation carries an
  alternative (D10 one tap). "Use mine anyway" keeps the user's value and shows the "your choice" marker
  next to it.
* When several violations hit one entity, the strongest marker is drawn: advisory dot over "your
  choice" over muted dot (GF-UX-12: chest keeps its advisory dot although an INFO note also applies).
* A violation that disappears (the plan changed) simply stops showing; its dismissal record is kept for
  `snooze_d` days.

**Screen scopes** (which entities each screen shows; a display decision of this document):

| Screen | Entities in scope | Global violations shown |
|---|---|---|
| Today | today's primary option and its exercises | SAFETY only |
| Week | all muscle groups, week-level rules | SAFETY, STRONG and WARN of week scope |
| Live Session | the session's exercises and blocks | SAFETY |
| Exercises detail | the exercise, its preference and its set/rep override | none |
| You > Preferences | preferences, goals, set/rep schemes | week-level coverage rules (for example ELIG-1 COVERAGE_GAP) |
| Onboarding set/rep and goals steps | the edited preference or goal | none (notes appear under the control, 8.8, 8.9) |

**Logged data.** `warning_shown {rule_id, severity, entity, magnitude, surface}` (once per rule, entity
and local date per surface), `warning_dismissed`, `warning_use_mine_toggled`, `warning_use_suggested`,
`warning_why_opened`, `safety_acknowledged`. Review: outcomes in the following weeks (e1RM slope, weekly
sets, pain) for warnings kept versus accepted.

### 19.7 `ui.progress` (UI-11): progress charts, personal bests and gate bars display

**Owner.** ALGORITHMS_PLANNING section 19.6 specifies the chart series from the engine-logged per-set
e1RM (C3: never recomputed in the UI), the SSE-1 band (C4: no UI-side smoothing), the axis toggle with
the per-set bodyweight snapshot (C32), personal-best detection and the labelled challenge-gate series
(`ui.progress.pr_min_gain` 0.005, `window_weeks` 12). The gate evaluation (`met` per criterion and side
on the test-day bodyweight, and `thresholdAt(bw)` for the forward threshold) is CHALLENGE_ENGINE section
10.1 (C62). The owner leaves the chart ranges, the opacities, the personal-best list of the Session
Summary and the gate-row layout to this section.

#### 19.7.1 Chart display

* Raw points: per session, the best engine-logged per-set e1RM (holds: best seconds per side; assistance:
  lowest assist kg with a clean rep, or one-arm load as % BW), drawn small at `raw_point_opacity` (60 %).
* Trend: the SSE-1 posterior level (e1RM) with its 80 % interval as a `band_opacity` (12 %) primary fill,
  exactly the engine-logged values (C4).
* Test days as filled diamonds, personal bests as small stars with a list below the chart, the gate as
  a dashed line labelled with its bodyweight basis.
* Axis toggle: "Added kg" (default) subtracts the bodyweight part of each set's own snapshot (C32), so
  assisted sets appear as a negative added load on the same continuous axis as weighted sets (one-arm
  work at pin 40 lb: -24.6 kg) and a later bodyweight change does not move old points; "System kg" shows
  the engine's system load.
* Range chips 4 weeks / 12 weeks (default, `window_weeks`) / 6 months / all; side toggle L / R / both for
  unilateral metrics; "Show as table" gives the same data as an accessible table.

#### 19.7.2 Personal bests display

The Session Summary (12.3) shows at most `max_prs_summary` = 3 new bests ("Show all" for more), ordered
by relative gain, then kind (e1RM, assistance, hold, reps), then exercise and side. The detection is the
owner's (an e1RM best above the previous maximum by `pr_min_gain`; hold bests on seconds per side;
assistance bests on the lowest effective assistance for one clean rep; no e1RM best from eccentric-only,
isometric or finger-assisted sets, C8). The owner also applies these rules (adopted by C69), which
GF-UX-21 checks:

* a rep best: more reps than ever before at the same effective load (0.01 kg grid);
* a hold best needs a gain of at least `hold_pr_min_gain_s` = 0.5 s per side; an assistance best needs at
  least one pin step less with a clean rep (no `failed_rep` flag);
* no best before `pr_min_history` = 1 previous session of that metric (no best on the first exposure);
* sets with a pain reason never produce a best.

#### 19.7.3 Gate rows (Challenges dashboard)

The bar of each gate row is a display computation of this document (CHALLENGE_ENGINE section 10.1
refers here for the display and bar logic):

```
fun gateRows(g: GateStatus, bwNow: BodyweightSummary): List<GateRow>
  for c in g.criteria (definition order):
    thrNow = c.thresholdAt(bwNow.ewmaKg)                 # e.g. 0.65 x 70.7 - 2.0 = 43.955 -> 43.96 (C22, C32, C62)
    for side in c.sides:                                  # ["none"] or ["L", "R"]
      v = c.lastValid[side]                               # from the latest test valid for gates, per metric comparability
      fraction = when {
         c.met[side]                       -> 1.0         # the engine's evaluation (test-day bodyweight, C62) wins
         v == null                         -> 0.0
         c.valueType == BOOL               -> if v then 1.0 else 0.0
         c.better == HIGHER and thrNow > 0 -> clamp(v / thrNow, 0, 1)
         c.better == LOWER and v > 0       -> clamp(thrNow / v, 0, 1)
         else                              -> 0.0 }
      rows += GateRow(c.id, side, label = c.label, thresholdText = thresholdText(c, bwNow),
                      value = v, valueDate = c.lastValidDate, fraction = round4(fraction), met = c.met[side],
                      extras = c.extras,                    # x1.10 value, 80 % range, SSE-1 training estimate (D7, C4)
                      nonValid = c.latestNonValid?.takeIf { it.date > c.lastValidDate })
  return rows
```

The threshold shown is the forward threshold at the current bodyweight (BW(t) EWMA, C32), because that
is what the next test has to reach; the label names that bodyweight ("+43.96 kg = 65 % of 70.7 kg -
2.0 kg"). The met / not-met tick is the challenge engine's evaluation on the test's own bodyweight (C62),
so a row can show a full bar with a tick even if today's bodyweight would give a slightly higher
threshold. Values from tests that are not valid for gates never fill the bar; the newest such
observation is shown on a muted line with its reason (14.2). CHALLENGE_ENGINE section 10.1 exposes both
`met` and `thresholdAt` (C62).

#### 19.7.4 Constants

Registered in ALGORITHMS_PLANNING section 23.19 (owner): `ui.progress.pr_min_gain` 0.005,
`ui.progress.window_weeks` 12 (the research lens's EWMA `alpha` is dropped, because the band is
SSE-1's), and the detection constants `ui.progress.hold_pr_min_gain_s` 0.5 and
`ui.progress.pr_min_history` 1 (C69). Display constants owned by this document:

| Key | Default | Bounds | Evidence | Owner | Tunable, tuned by |
|---|---|---|---|---|---|
| `ui.progress.max_prs_summary` | 3 | 1-5 | expert-opinion (section 12.3) | this document (display) | Yes: "Show all" taps |
| `ui.progress.raw_point_opacity` | 0.60 | 0.3-1.0 | expert-opinion | this document (display) | No |
| `ui.progress.band_opacity` | 0.12 | 0.05-0.3 | expert-opinion (15.2) | this document (display) | No |
| Band probability | 80 % | fixed | decision (C4, D7) | | No |

**Logged data.** `progress_viewed {exercise_id, metric, axis, range}`, `progress_axis_toggled`,
`progress_point_opened`, `pr_detected {exercise_id, kind, side, value, previous}` (once per best at
session finish), `session_summary_shown {prs, next_changes_count, pipeline_ms}`. Review: best rate (a high
rate on one exercise means noise), bodyweight staleness at the time of each point.

### 19.8 `RestTimerController` (platform, C28 and C18)

**Ownership.** The rest *duration* is `rest` (REST-1, C18); the UI never has a rest table. Persistence,
alarms, notifications, recovery, latency logging and the timer constants are owned by ANDROID.md
sections 12 and 25.1 (pure `RestTimerReducer` plus `RestTimerController`; authoritative for platform
behaviour, C54). This subsection fixes the user-visible behaviour, the display functions, the wording,
and the `rest_before_s` estimate (`setStartEstimate`, which DATA_MODEL section 9.6.4 and ANDROID
section 12.3 reference).

**When a timer starts.**

| Logged item | Timer | Duration source |
|---|---|---|
| Working set (`working`, `top`, `backoff`, `amrap`, `calibration`) | yes | `rest.after(set)`: REST-1 table and modifiers, clamp 60-300 s, challenge rest overrides (C18) |
| Left side of a unilateral pair | only if the between-sides rest is at least `timer.minTimerS` (10 s, ANDROID.md) | `rest.betweenSides(item)`; below 10 s the card shows "Switch to your right arm" for `SWITCH_HINT_MS` |
| Right side (pair complete) | yes | `rest.after(pair)` |
| Specific warm-up set (`warmup`, WARMUP-1) | yes | REST-1 warm-up values (45-60 s; 90 s before the first working set) |
| General warm-up block item (row, face pulls) | no | the block card has its own Done taps |
| Test-day attempt (`test`, `attempt`) | yes | the protocol's `rest_s` from the challenge test template |
| Timed hold | yes, after the felt chip | `rest.after(set)` |
| The working set that finishes the last open item's planned sets (no other open item has sets left) | no: there is no next set to rest for; the session notification returns to the count-up (user feedback 2026-10-09) | — |

Every timer is capped at the timer hard maximum of 900 s from its start (C18).

**Display (pure functions, unit-tested).**

```
fun restDisplay(t: RestTimerState, nowWall, nowElapsed, bootCount): RestDisplay
  r = remainingMs(t, nowWall, nowElapsed, bootCount)        # ANDROID.md 12.3: elapsed-based while the boot count is unchanged
  if t.state == RUNNING and r > 0:
      return Countdown(digits = mmss(ceilDiv(r, 1000)),     # "2:18"; shows 0:01 until the end, never 0:00
                       barFraction = clamp(r / (t.endWall - t.startWall), 0, 1),
                       colour = ON_SURFACE)
  overtimeS = floorDiv(max(0, -r), 1000)
  return Overtime(digits = "+" + mmss(overtimeS), bar = HIDDEN, colour = ADVISORY)   # "+0:23"
# The UI switches to overtime at r <= 0 even if the end alarm has not been delivered yet.

fun miniBarRest(t, ...) = when (restDisplay(t, ...)) { is Countdown -> "Rest " + digits; is Overtime -> digits; else -> "" }
```

**Controls.** -15 s, Skip, +15 s (64 dp, tonal), with the 500 ms input guard after the rest card
appears (P5). A tap or a notification action sends ±15 s (`timer.adjustStepS`); a long-press on -15 /
+15 repeats in ±60 s steps (`timer.longPressStepS`, ANDROID sections 12.3 and 25.1). Limits: at least
5 s must remain after an adjustment (`timer.minLeftAfterAdjustS`), and the end can never be later than
start + 900 s (+15 disabled with `REJECT` at the cap). Tapping the digits toggles focus mode. Logging
the next set, starting a hold or tapping Skip ends the rest.

**Alerts.** Pre-warning: one light tick at 10 s left (`timer.prewarnS`), only while the app UI is in
the foreground (ANDROID.md 12.4, C54). End: alarm-clock alarm by default (C28), vibration waveform
`[0, 300, 150, 300, 150, 600]` ms with alarm usage always (F20), optional ducking tone (default off),
the session notification switches to overtime "Rest over · Set 2 of 2" (11.13.3; no separate heads-up,
D46, ANDROID section 12.4). One overtime reminder pulse at +60 s (`timer.overtimeReminderS`). Alarm modes:
`ALARM_CLOCK` (default), `EXACT_IDLE` (user option, offered only after `timer.exactIdleMinSamples` = 30
alarm-clock rests with p95 latency at most 2000 ms and reverted when the p95 of the last
`timer.exactIdleRevertWindow` = 20 alarms of that mode exceeds it, C28, C54), `INEXACT` (fallback when
exact alarms are not allowed, with the "Alarm may be late" line on the rest card).

**Rest fields written on the next set** (DATA_MODEL section 9.6.4 column names, canonical, C55; written
by the ANDROID section 12.3 reducer):

| `set_logs` column | Value |
|---|---|
| `rest_timer_planned_s` | the prescribed duration after clamping, before user adjustments; null when no timer ran |
| `rest_adjust_s` | the net sum of adjustments in seconds (+15, -15, +60, ...) |
| `rest_timer_overridden` | any adjustment or skip happened during that rest (a pair that nets to 0 still counts) |
| `rest_end_reason` | E44: `elapsed` (alarm or display reached 0 and the user started later), `skipped`, `next_set_early` (logged before the end), `elapsed_while_dead`, `none` (first set of an exercise block with no preceding timer) |
| `rest_before_s` | actual rest, from the previous set's `completed_at` to this set's start estimate (below) |
| `rest_source` | E56: `measured` (holds) or `estimated` (below) |

```
fun setStartEstimate(prevCompletedAt, restEndedAt, firstTouchAfterRest, skipTapAt, completedAt, estSetDurationS, holdStartAt)
  if holdStartAt != null: return holdStartAt                       # holds: measured (rest_source = measured)
  candidates = listOfNotNull(firstTouchAfterRest, skipTapAt, completedAt - estSetDurationS)
  return max(prevCompletedAt, candidates.min())                     # rest_source = estimated
# estSetDurationS from `time` (TIME-1: 3 s per rep + 5 s per set, C19). firstTouchAfterRest counts only
# touches on the set card after the rest ended or was skipped; touches during the rest (adjusting the
# weight) do not count.
rest_before_s = round1((setStartEstimate - prevCompletedAt) / 1000)      # stored within 0-99999.9 (D165)
```

The raw instants (`prev_completed_at`, `rest_end_at`, `first_touch_at`, `skip_at`, `completed_at`) are in
the `rest_ended` and `set_logged` payloads, so a review can recompute rest with any formula.

**Events.** `rest_started`, `rest_adjusted`, `rest_skipped`, `rest_prewarn`, `rest_alarm_fired`,
`rest_alarm_stale`, `rest_overtime_reminder`, `rest_ended`, `rest_recovered`, `rest_alarm_failed`,
`rest_tone_skipped`, `focus_mode_toggled` (DATA_MODEL section 9.8.1 registry; triggers in 20.6).

**Constants.** The rest-timer constants are platform constants in `PlatformConfig`, outside
`params_hash` and logged in event payloads (C54); ANDROID section 25.1 is their register:
`timer.adjustStepS` 15, `timer.longPressStepS` 60, `timer.minLeftAfterAdjustS` 5, `timer.minTimerS` 10,
`timer.prewarnS` 10, `timer.overtimeReminderS` 60, `timer.vibrationWaveformMs`,
`timer.exactIdleMinSamples` 30, `timer.exactIdleP95MaxMs` 2000, `timer.exactIdleRevertWindow` 20. They are
not repeated here. Two display constants of the rest card are specified here and registered in ANDROID
section 25.5 (the same `PlatformConfig`, C54):

| Key (ANDROID 25.5) | Name in pseudo-code | Default | Bounds | Evidence | Tunable, tuned by |
|---|---|---|---|---|---|
| `timer.switchHintMs` | `SWITCH_HINT_MS` | 1500 | 800-3000 | assumption | Yes: time from left log to first right touch |
| `timer.focusModeDefault` | `FOCUS_MODE_DEFAULT` | off | | expert-opinion | User setting |

### 19.9 `HoldTimerController` (platform): lead-in, hold, result

**Purpose.** Time holds while the user's hands are on the bar and the phone is on the floor (11.7.3):
a lead-in countdown with 3-2-1 cues, an audible count-up, a tap-anywhere stop, and a correctable result
that is then logged with the felt chips (D9).

**States.** `READY -> LEAD_IN -> HOLDING -> RESULT -> (logged)`, with `LEAD_IN -> READY` on Cancel and
`HOLDING -> RESULT` on stop or auto-stop. Process death during `LEAD_IN` returns to `READY`; during
`HOLDING` it returns to `RESULT` with an empty value and the line "Timer was interrupted, enter the
time" (`hold_interrupted`).

**Timing.** Cues are scheduled against the monotonic clock (`elapsedRealtime`, injected) as absolute
offsets from the lead-in start, so they never drift. Keep-screen-on is forced during `LEAD_IN` and
`HOLDING` regardless of the user's keep-screen-on setting, because the session service holds no wake
lock (ANDROID.md 11.4) and a sleeping CPU would delay the cues.

```
start(leadInS, mode, targetS, previousBestS, rangeLoS = null):
  # A hold prescribed as a range [lo, hi] (for example the 90-degree hold, 6-8 s) uses targetS = hi and
  # rangeLoS = lo: a TICK at lo ("minimum reached") and the TARGET_DOUBLE at hi.
  t0 = monotonicNow()
  cues = [ (t0 + (leadInS - k) * 1000, LEAD_TICK) for k in 3 downTo 1 if leadInS - k >= 0 ]
       + [ (t0 + leadInS * 1000, GO) ]                          # higher beep + CONFIRM haptic
  goAt = t0 + leadInS * 1000
  if mode == PRESCRIBED:
      cues += [ (goAt + n * BEEP_EVERY_S * 1000, TICK) for n >= 1 while n * BEEP_EVERY_S < targetS ]
      if rangeLoS != null: cues += [ (goAt + rangeLoS * 1000, TICK) ]   # deduplicated if it coincides with a tick
      cues += [ (goAt + targetS * 1000, TARGET_DOUBLE) ]        # replaces a regular tick at the same instant
                                                                # no cues after the target
  if mode == MAX:                                              # test day, `toFailure` items
      cues += [ (goAt + n * BEEP_EVERY_S * 1000, TICK) for n >= 1 while n * BEEP_EVERY_S <= MAX_HOLD_S ]
      if previousBestS != null: cues += [ (goAt + previousBestS * 1000, TARGET_DOUBLE) ]   # "passed your best"
  autoStopAt = goAt + MAX_HOLD_S * 1000

stop(atMonotonic):                                             # tap anywhere, ignored before goAt + STOP_GUARD_MS
  elapsedS = round1((atMonotonic - goAt) / 1000)               # 0.1 s grid (C22): hold_timer_s
  -> RESULT(prefill = resultPrefill(mode, elapsedS, targetS, previousBestS))

fun resultPrefill(mode, elapsedS, targetS, previousBestS): Seconds
  step = if (targetS ?: previousBestS ?: 10.0) < 10.0 then 0.5 else 1.0
  if mode == PRESCRIBED and elapsedS >= targetS: return targetS          # the double beep was the release cue
  return max(0, floorTo(elapsedS - REACTION_OFFSET_S, step))
```

Cue output: a short beep plus a 40 ms tick per `TICK`; two 120 ms pulses 100 ms apart plus a double
beep for `TARGET_DOUBLE` (6.7, 6.8). Beeps use the ducking audio path of ANDROID.md 14.2; in silent mode
or with hold cues off only the haptics play.

**Compact modes without lead-in.**

| Mode | Used for | Behaviour |
|---|---|---|
| Count aloud | top-hold rounds (11.7.4) | one beep per second for up to `COUNT_ALOUD_MAX_S`, started and stopped by a toggle; attempts are entered with steppers |
| Eccentric pacing | negatives (11.7.5) | the configured lead-in, then one beep per second for up to `ECC_PACE_MAX_S`, stopped by tap; the shortest lowering is entered with its stepper |
| Interval | the warm-up row (11.7.6) | `RestTimerController` with `purpose = interval` (alarm-backed, no `set_logs` rest fields; ANDROID 12.3, D33) |

**Constants.** The behaviour and the values are this document's (ANDROID section 14.2 leaves the cue
timing to it); the keys are `PlatformConfig` keys registered in ANDROID section 25.5, outside
`params_hash` and logged in event payloads, because they change no recommendation (C54). The pseudo-code
above uses the upper-case names.

| Key (ANDROID 25.5) | Name in pseudo-code | Default | Bounds | Evidence | Tunable, tuned by |
|---|---|---|---|---|---|
| `hold.leadInS` | `LEAD_IN_S` | 5 (options 3, 5, 10) | 3-10 | expert-opinion (time to put the phone down and grip) | User setting; `hold_lead_in_cancelled` rate |
| `hold.beepEveryS` | `BEEP_EVERY_S` | 5 | 1-10 | expert-opinion | User feedback |
| `hold.maxHoldS` | `MAX_HOLD_S` | 300 | 60-600 | assumption | Auto-stops that the user corrects |
| `hold.stopGuardMs` | `STOP_GUARD_MS` | 500 | 200-1500 | assumption | Holds stopped within 1 s and then corrected upwards |
| `hold.reactionOffsetS` | `REACTION_OFFSET_S` | 0.0 | 0.0-2.0 | assumption | Yes: mean of `hold_timer_s - duration_s` over max holds (`hold_corrected`); set to that mean when it is stable over 20 holds |
| `hold.countAloudMaxS` | `COUNT_ALOUD_MAX_S` | 30 | 10-60 | assumption | No data needed |
| `hold.eccPaceMaxS` | `ECC_PACE_MAX_S` | 30 | 10-60 | assumption | No data needed |
| Tick, double pulse | | 40 ms; 2 x 120 ms, 100 ms apart | | expert-opinion | User feedback |

**Events.** `hold_started {mode, side, target_s, lead_in_s}`, `hold_lead_in_cancelled`, `hold_stopped
{elapsed_s, via: tap|auto_max}`, `hold_corrected {timer_s, logged_s, delta_s}`, `hold_interrupted`,
`hold_count_aloud_toggled`, `hold_ecc_pacing_started` (DATA_MODEL section 9.8.1 registry).

### 19.10 `TelemetryWriter` (platform, C24)

**Purpose.** Write every UI, lifecycle, rest-timer, calendar and sync event into the single
`session_events` stream (C24; DATA_MODEL.md 9.8.1), so that reviews can replay what the user saw and did.
There is no `ui_event`, `rest_event` or `calendar_classification_log` table (C24).

**Write path.**

1. An event that describes a domain write (a set log, a skip, a preference change, a calendar write) is
   inserted in the **same Room transaction** as that write and its outbox entry (ANDROID.md 7.3, C23).
   If the domain write fails, the event is not written, and vice versa.
2. The payload is built *before* the transaction. If building the payload throws (a bug), the domain
   write still commits with the event payload `{"error": "payload_build_failed", "event_schema": "<ui_version>"}`
   so that logging is never blocked (P10).
3. Events without a domain write (`screen_viewed`, `why_opened`, `progress_viewed`, ...) are buffered in
   memory and flushed in one transaction when `BUFFER_MAX` events are queued, after `FLUSH_MS`, or on
   `onStop` of the activity. A crash can lose at most these view events, never a domain event.
4. Rows are append-only and synced with ignore-duplicates (C23); the id is a UUIDv7.

**Envelope** (columns of `session_events`; S-APP standard columns plus):

| Column | Value |
|---|---|
| `id` | UUIDv7 from the injected clock and `SecureRandom` |
| `occurred_at` | the Instant of the user action or system callback (not the write time) |
| `tz_offset_min` | the zone offset at `occurred_at` (120 before 2026-10-25 03:00 CEST, 60 after; disambiguates the repeated hour) |
| `event_type`, `category` | the DATA_MODEL section 9.8.1 registry (canonical, C39); triggers in section 20 |
| `screen` | screen id of section 1 (`today`, `session.live`, `sheet.swap`, ...), or null for background events |
| `session_id` | the active session, if any |
| `entity_type`, `entity_id` | the domain row the event is about (`set`, `session_exercise`, `session`, `block`, `recommendation`, `calendar_event`, `enrollment`, `exercise`, `gym_equipment`, `wellness_log`, `export`, `none`) |
| `recommendation_id` | the engine snapshot whose output was shown or acted on |
| `module_id`, `module_version` | for events that record a ui module's output (`ui.todaycard@1.0.0`, ...) or an engine output |
| `ui_version` | the version of this telemetry catalogue (`1.0.0`); bumped (semver) whenever an event's payload changes |
| `app_version`, `device_id` | S-APP columns |
| `payload` | JSON object, at most 8192 bytes (DATA_MODEL check) |

**Payload rules.**

| Rule | Detail |
|---|---|
| No free text | Never notes, never "Other" free text, never search queries (only their length), never calendar titles (only the 64-hex `instance_key` of DATA_MODEL section 9.7.3 and the classification), never e-mail or names. Notes are referenced by the id of the row that holds them. |
| Codes and numbers only | Enum values lower snake case; ids as UUID strings; kg on the 0.01 grid, seconds on the 0.1 grid, ratios on the 1e-4 grid (C22); durations in integer milliseconds where named `*_ms`. |
| Keys | snake_case; the same key always means the same thing across events (glossary in 20.1). |
| Bounded arrays | Arrays hold at most `MAX_ARRAY` (50) items, the limit of the DATA_MODEL section 9.8.1 payload rules; longer lists are truncated and `truncated: true` is added. |
| Hashes | `inputs_hash` is SHA-256 of the RFC 8785 JCS form (C24), lower-case hex. |
| Determinism | Payload maps are serialised with sorted keys, so the same event always has the same bytes (needed for golden test GF-UX-17). |

**Constants** (`TelemetryConfig` in `:app`, outside `params_hash`, C54):

| Constant | Default | Bounds | Evidence | Tunable, tuned by |
|---|---|---|---|---|
| `BUFFER_MAX` | 20 events | 1-100 | assumption | View events lost after crashes (crash log vs gaps) |
| `FLUSH_MS` | 2000 | 500-10 000 | assumption | Same |
| `MAX_ARRAY` | 50 | fixed by the registry payload rules | decision (DATA_MODEL section 9.8.1) | Truncation counts (a change needs the registry first) |
| `SCREEN_VIEW_MIN_GAP_MS` | 1000 | 0-5000 | assumption | Duplicate `screen_viewed` from recompositions |

**Volume.** About 150 events per gym session at about 300 bytes each is roughly 45 kB per session, or
about 7 MB per year at three sessions a week: small against the Free plan's 500 MB (F4).

---

## 20. Telemetry event catalogue

The event registry of DATA_MODEL.md section 9.8.1 is canonical for every `session_events.event_type`
value, its category and its payload keys (C39): it is the union of the UX and ANDROID event names,
renamed to the snake_case `<area>_<event>` scheme (E48), and migration 005 seeds it. This section
references that registry and adds what the registry leaves to this document: when the UI emits each
event (trigger), the entity it is about, and value details (enum values, units). The payload keys
listed below repeat the registry's keys for convenience and must match them exactly; if they ever
differ, the registry wins and this section is corrected. The section also lists the `challenge_events`
the UI originates (20.11), whose payloads are owned by CHALLENGE_ENGINE section 4.2. The envelope and
payload rules are in 19.10. Categories are exactly the 14 values allowed by the
`session_events.category` CHECK in DATA_MODEL.md 9.8.1 (`lifecycle`, `logging`, `today`, `week`,
`autoreg`, `warning`, `prompt`, `rest`, `calendar`, `sync`, `config`, `system`, `challenge`, `export`).
Names used by earlier drafts of this document are listed in 20.13 for traceability.

No payload contains free text (19.10). "Optional" fields are omitted when not applicable rather than
sent as null.

### 20.1 Shared payload keys

| Key | Type | Meaning |
|---|---|---|
| `set_id`, `session_exercise_id`, `exercise_id`, `block_id`, `enrollment_id`, `timer_id`, `wellness_log_id`, `recommendation_id` | uuid | ids of domain rows |
| `side` | `both`, `L`, `R` | E1 |
| `set_index`, `round_index`, `attempt_index` | int | as in `set_logs` |
| `set_kind` | E2 | |
| `reason_code` | `fitness.reason_codes.code` | 13 canonical codes |
| `context` | `easier`, `harder`, `skip`, `session_end`, `substitute` | reason-chip context (19.3); the DATA_MODEL `reason_codes.ui_contexts` values (C38) |
| `chip_position` | int, 1-based | position of the chosen chip in its displayed order |
| `rank` | int, 1-based | position in a ranked list |
| `latency_ms` | int | time from the element being shown to the user's action |
| `duration_ms` | int | time spent on a step or screen |
| `via` | enum per event | how the action was performed |
| `from`, `to` | code or number on the C22 grid | previous and new value |
| `instance_key` | text | the full 64-hex `calendar_events.instance_key` (SHA-256, DATA_MODEL section 9.7.3), so telemetry joins to stored events; never the title |
| `inputs_hash` | hex sha256 | JCS hash of a ui module's input (19.0) |
| `rule_id` | text | rule id exactly as in the challenge definition or WarningEngine |
| `entity` | text | WarningEngine entity key (`group:quads`, `exercise:<uuid>`, `pref:<uuid>`, `session:<uuid>`) |

### 20.2 Lifecycle (`lifecycle`)

| event_type | Emitted when | Entity | Payload |
|---|---|---|---|
| `session_started` | Start tapped (any template) and the session row is created | session | `kind` (gym, home, test), `template_source` (E9), `challenge_slot`?, `families[]`, `budget_min`? (null = no limit), `budget_source` (calendar, chip, default), `started_from` (today_primary, today_alt, template_picker, week_day, test_wizard, habit_row, habit_notification), `plan_recommendation_id`?, `enrollment_mode`?, `params_hash`, `engine_version`, `catalog_version`, `source_session_id`? (the session a Repeat copied, D49) |
| `session_minimised` | chevron or system back in Live Session | session | `via` (chevron, back) |
| `session_resumed` | return to Live Session | session | `via` (mini_bar, today_card, notification, relaunch, visit) |
| `session_restored` | app relaunched with a session in progress (3.4) | session | `rest_state` (none, running, overtime), `ms_since_last_event` |
| `session_finished` | Finish completes (11.14) | session | `duration_s`, `working_sets_done`, `working_sets_planned`, `exercises_not_done`, `not_done_reason_codes[]`, `outbox_depth` |
| `session_abandoned` | Abandon in the session menu | session | `working_sets_done`, `reason_code`? |
| `session_abandon_undone` | Undo within 10 s | session | `ms_since` |
| `session_reopened` | Reopen an abandoned session (same local date) | session | `ms_since_abandon` |
| `session_deleted` | Delete in History (undo 10 s) | session | `working_sets`, `kind` |
| `block_started`, `block_finished` | first set of a block / last item of a block done or skipped | block | `block_id`, `block_kind` (E10), `origin`, `status`? |
| `block_addon_skipped` | Skip on an add-on block header | block | `block_id`, `reason_code`? (absent since D176), `exercises_skipped` |
| `exercise_focused` | the current exercise changes | session_exercise | `via` (auto, list_tap, reorder, deferred_return) |
| `session_overrun_shown` | the session header shows the overrun line (elapsed plus remaining estimate more than 10 min above the budget, C63) | session | `elapsed_min`, `remaining_est_min`, `budget_min` |
| `session_idle_prompted` | N-IDLE is posted or answered (emitted by ANDROID section 11.5) | session | `idle_min`, `action` (posted, finish, keep_open) |
| `session_summary_shown` | Session Summary rendered | session | `prs` (list of `{kind, exercise_id, side}`), `next_changes_count`, `pipeline_ms` |
| `recalc_report_shown` | recalculation report after a test submit | enrollment | `lines`, `test_valid` |

### 20.3 Logging (`logging`)

| event_type | Emitted when | Entity | Payload |
|---|---|---|---|
| `set_logged` | RIR chip, felt chip, Record or Done tap writes a `set_logs` row (same transaction) | set | `set_id`, `session_exercise_id`, `set_index`, `side`, `set_kind`, `round_index`?, `attempt_index`?, `prefill_source` (accepted_adjustment, engine_target, last_same_index, last_prev_index, default), `side_cap_applied`, `deviation_direction` (none, up, down), `deviation_fields[]` (load, reps, hold, side_rule, rir), `input_method` (none, stepper, keypad, mixed), `taps`, `snapped`, `log_control` (rir_chip, felt_chip, record, done, interval_end: a warm-up interval reached zero, D33), `chip_value` (0-5, max, hard, ok, easy; the "`rir_chip`" of 6.2)?, `ms_from_card_shown`, `ms_from_rest_end`?, `first_touch_at`?, `completed_at` |
| `set_undone` | Undo in the snackbar | set | `set_id`, `ms_since_logged` |
| `set_edited` | Set edit sheet or History saves a changed field (one event per field) | set | `set_id`, `field` (load, reps, duration_s, rir, flags, reason, ecc_s, side), `from`, `to`, `surface` (set_edit_sheet, history), `ms_since_logged` |
| `set_deleted` | Delete set | set | `set_id`, `surface` |
| `set_added_later` | a forgotten set added in History | set | `set_id`, `hours_after_session` |
| `log_double_tap_dropped` | a second tap within 300 ms (`ui.doubleTapDebounceMs`) on a log control is ignored | none | `control` (rir_chip, felt_chip, record, done, button), `gap_ms` |
| `deviation_shown` | reason chips become available (19.3; since D35 they sit in the collapsed "Why the change?" row, so this no longer means the user saw them) | set or session_exercise | `context`, `direction`, `fields[]`, `codes_shown[]`, `visible_count` |
| `reason_selected` | a reason chip is tapped | set or session_exercise | `reason_code`, `context`, `chip_position`, `via_more` |
| `flag_toggled` | a flag chip changes | session_exercise | `flag` (E6), `on` |
| `keypad_used` | the Keypad sheet sets a value | session_exercise | `field` (load, reps, hold_s, ecc_s, bodyweight), `typed`, `snapped_to`, `changed` |
| `hold_started` | lead-in begins (19.9) | session_exercise | `mode` (prescribed, max), `side`, `target_s`?, `lead_in_s` |
| `hold_lead_in_cancelled` | Cancel during lead-in | session_exercise | `ms_into_lead_in` |
| `hold_stopped` | stop tap or auto-stop | session_exercise | `elapsed_s`, `via` (tap, auto_max) |
| `hold_corrected` | the logged duration differs from the timer | set | `timer_s`, `logged_s`, `delta_s` |
| `hold_interrupted` | process death during a hold | session_exercise | `ms_since_go`? |
| `hold_count_aloud_toggled`, `hold_ecc_pacing_started` | compact timer modes (19.9) | session_exercise | `on` / `lead_in_s` |
| `warmup_item_done` | Done on a warm-up block item or specific warm-up set | block or set | `item_key`, `block_id` |
| `warmup_load_mode` | "Bodyweight only" / "+ Add weight" on a warm-up card (11.5, D104) | session_exercise | `to` |
| `warmup_switched` | "Skip warm-ups" on the warm-up card or during the rest before it, "Log a warm-up set" in the set card's menu (11.5, D81, D104, D132) | session_exercise | `on`, `auto` |
| `exercise_skipped` | Skip exercise, or "Skip instead" in the Swap sheet (D176) | session_exercise | `reason_code`? and `chip_position`? (absent without a reason), `sets_done` |
| `exercise_deferred` | Do later | session_exercise | `defer_count`, `from_position`, `to_position` |
| `swap_sheet_shown` | Swap sheet opened | session_exercise | `from_exercise_id`, `candidates[{exercise_id, score}]`, `trigger_reason` (occupied, equipment_missing, user) |
| `exercise_swapped` | a substitute is chosen | session_exercise | `from_exercise_id`, `to_exercise_id`, `rank`? (absent when chosen by search), `similarity`?, `via` (list, search, friend: 28.7), `reason_code`? |
| `exercise_added` | Add exercise sheet adds an exercise | session_exercise | `exercise_id`, `source` (suggested, recent, search, catalog), `position` (end, after_current), `block_kind`, `rule_override` |
| `exercise_removed` | Remove (no logged sets; not offered since D132) | session_exercise | `exercise_id` |
| `exercise_ended` | End exercise (logged sets kept) | session_exercise | `sets_done`, `sets_planned`, `reason_code`? (only from an applied stop suggestion or pain, D176) |
| `exercise_reordered` | drag (Move up / down left the menu, D132) | session_exercise | `from_position`, `to_position`, `via` (drag, menu), `left_program_order` |
| `override_applied` | "Add/remove sets" (C63, D132) or another prescription change at exercise level made by the user | session_exercise | `field` (sets, rest_s), `from`, `to`, `reason_code`? |
| `rule_override` | the user does something a hard rule forbids ("Add anyway", "Log a session anyway") | session_exercise or session | `rule_id`, `enrollment_id`?, `action` (add_exercise, log_anyway), `exercise_id`? |
| `action_undone` | Undo of a skip, end, add-on skip, remove, defer, swap, suggestion or Plan it | as the undone event | `undone_event_type`, `undone_event_id`, `ms_since` |
| `habit_toggled` | habit row checkbox or home session finish (a notification never completes a habit, ANDROID section 17) | session | `habit_id`, `done`, `via` (checkbox, session) |
| `pain_reported` | Pain sheet Report (same transaction as the PainEvent `wellness_logs` row) | wellness_log | `wellness_log_id`, `body_region`, `side`, `severity` (E20), `pain_score`, `symptom_codes[]`, `context` (set, session_menu, skip_sheet, summary, history, challenges, test, readiness) |
| `pain_retracted` | "Undo (wrong tap)" within 10 s | wellness_log | `wellness_log_id`, `ms_since` |
| `pr_detected` | a personal best is found at session finish (19.7.2) | set | `exercise_id`, `kind` (e1rm, reps, hold, assist), `side`, `value`, `previous` |

### 20.4 Today and Week (`today`, `week`)

| event_type | Category | Emitted when | Entity | Payload |
|---|---|---|---|---|
| `today_card_shown` | today | the Today card is rendered with a new state or new inputs (not on every recomposition) | recommendation | `state`, `verdict` (TRAIN, REST_SOFT, REST_HARD, C53), `variant`, `options[{option_id, type, score}]`, `chips[{code, class}]`, `confidence` (clear, close)?, `primary_option_id`?, `calendar_instance_keys[]`, `unknown_codes[]`, `inputs_hash` (module `ui.todaycard`) |
| `today_action` | today | any Today card action | recommendation | `action` (start_primary, start_alt, select_alt, start_anyway, rest_today, train_anyway, log_anyway, plan_it, other_options, preview, postpone, retry, start_empty, start_custom, view_summary, continue_setup, resume), `rank`?, `latency_ms` |
| `time_budget_selected` | week | a budget chip is selected (or preselected at Start) | block | `minutes`? (absent = no limit), `source` (calendar, chip, default), `trimmed_count`, `core_does_not_fit` |
| `session_trimmed` | week | `time` trims a block to its budget (C19) | block | `block_id`, `budget_min`, `trimmed[{exercise_id, sets_removed, removed}]`, `core_does_not_fit` |
| `template_picked` | today | Template picker selection | none | `kind` (ranked_option, challenge_slot, family_combo, empty), `slot_or_type`, `rank`? |
| `why_opened` | today | Why sheet opened on any screen | recommendation | `subject_kind` (today_card, option, prescription, rest, warning, rule, gate, volume_row, calendar_event, preference), `subject_id`?, `codes[]` |
| `trace_exported` | today | Copy trace / Export trace in the Why sheet | recommendation | `via` (clipboard, share) |
| `weekplan_shown` | week | Week tab rendered for a week (once per local date and ISO week) | recommendation | `iso_week`, `iso_week_offset`, `days[{date, kind, type}]`, `volume_rows[{group, done, planned, target, state, marker}]` |
| `week_day_opened` | week | Day sheet opened | none | `date`, `row_kind` (done, visit, challenge, test, planned, recommended, blocked, rest, past) |
| `plan_it_tapped` | week | Plan it (10.4) | recommendation | `date`, `type`, `recommendation_id` |
| `volume_row_opened` | week | a volume row is tapped | none | `group`, `state` |

### 20.5 Suggestions, warnings and prompts (`autoreg`, `warning`, `prompt`)

| event_type | Category | Emitted when | Entity | Payload |
|---|---|---|---|---|
| `suggestion_shown` | autoreg | an engine suggestion card appears (AUTO-1 with the UI-06 trigger, C16; or the readiness "Worse" card) | session_exercise or session | `trigger` (first_set_delta, consecutive, reps_short, reason, readiness_worse), `deltas[]` (RIR deltas of the sets that triggered), `proposed{load_native, unit, reps, sets}`, `recommendation_id` |
| `suggestion_applied` | autoreg | Apply | session_exercise or session | `recommendation_id`, `latency_ms` |
| `suggestion_kept` | autoreg | Keep, or the next set logged without a choice | session_exercise or session | `implicit` |
| `warning_shown` | warning | a warning reaches a banner, list or inline marker (once per rule, entity, surface and local date) | none | `rule_id`, `severity`, `entity`, `magnitude`, `surface` (banner, list, inline, your_choice) |
| `warning_dismissed` | warning | Dismiss | none | `rule_id`, `entity`, `magnitude` |
| `warning_why_opened` | warning | Why from a warning | none | `rule_id`, `entity` |
| `warning_use_suggested` | warning | "Use suggested" (D10) | none | `rule_id`, `entity`, `field`, `from`, `to` |
| `warning_use_mine_toggled` | warning | "Use mine anyway" switched | none | `rule_id`, `entity`, `on` |
| `safety_acknowledged` | warning | "Understood" on a SAFETY warning (7.3) | none | `rule_id`, `entity` |
| `prompt_shown` | prompt | a prompt item is displayed (19.4; on the Summary the srpe and joint-pain prompts sit in the collapsed "Add effort, pain or a note" row since D35, so the event marks availability) | session | `prompt` (readiness, elbow_check, soreness, srpe, joint_pain, weigh_in), `group`?, `phase` (pre, post, standalone), `position`, `budget_used`, `reduced` |
| `prompt_answered` | prompt | an answer is saved | wellness_log | `prompt`, `group`?, `value_code` (for example worse, 2, still_sore, 7, elbow), `latency_ms`, `wellness_log_id`? or `observation_id`? |
| `prompt_skipped` | prompt | not answered when the sheet closes, or not shown | session | `prompt`, `group`?, `cause` (user, budget, reduced) |

### 20.6 Rest timer (`rest`)

Payload details of `rest_alarm_fired` are owned by ANDROID.md 12.7; they are repeated here only by name.

| event_type | Emitted when | Entity | Payload |
|---|---|---|---|
| `rest_started` | a timer starts (19.8) | set | `timer_id`, `set_id`, `planned_s`, `purpose` (rest, between_sides, interval), `duration_source` (rest_module, challenge, protocol), `alarm_mode` (alarm_clock, exact_idle, inexact) |
| `rest_adjusted` | -15 / +15 / long-press / notification action | set | `timer_id`, `delta_s`, `new_end_wall_ms`, `capped`, `via` (button, long_press, notification) |
| `rest_skipped` | Skip in the card, focus mode or notification | set | `timer_id`, `remaining_ms`, `via` (button, focus_mode, notification) |
| `rest_prewarn` | the 10 s pre-warning tick fires (foreground only) | set | `timer_id` |
| `rest_alarm_fired` | the end alarm is delivered | set | `timer_id`, `scheduled_end_wall_ms`, `fired_wall_ms`, `latency_ms`, `alarm_mode`, `app_state`, `screen_interactive`, `device_idle`, `power_save`, `battery_opt_exempt`, `standby_bucket`, `fgs_type`, `sdk_int`, `manufacturer`, `build_display`, `platform_config_hash` (ANDROID.md 12.7) |
| `rest_alarm_stale` | an alarm arrives for a timer that is no longer running | none | `timer_id` |
| `rest_overtime_reminder` | the +60 s reminder pulse | set | `timer_id`, `overtime_ms` |
| `rest_ended` | the next set starts, rest skipped or session finished | set | `timer_id`, `end_reason` (E44, plus `session_finished` when the session ends during a rest), `planned_s`, `adjust_s`, `actual_s`, `rest_source` (measured, estimated), `prev_completed_at`, `rest_end_at`?, `first_touch_at`?, `skip_at`?, `completed_at`? |
| `rest_recovered` | recovery after process death finds a running timer (ANDROID.md 12.6) | set | `timer_id`, `missed_by_ms`? |
| `rest_alarm_failed` | the alarm could not be scheduled (7.5) | set | `timer_id`, `error_class` |
| `rest_tone_skipped` | the tone could not play (audio focus denied, silent mode) | set | `timer_id`?, `reason` (focus_denied, silent_mode, setting_off) |
| `focus_mode_toggled` | focus mode on or off | none | `on` |

### 20.7 Calendar (`calendar`)

| event_type | Emitted when | Entity | Payload |
|---|---|---|---|
| `calendar_classified` | `calendar.classify` classifies an instance (C20) | calendar_event | `instance_key`, `kind` (challenge_session, planned_gym, run, busy, ignored), `slot`?, `type`?, `score`, `features{title_pattern, gym_word, location, duration, all_day, marker, override}`, `classifier_version`, `method` (E23) |
| `calendar_selection_saved` | calendar selection saved (8.10, 15.6) | none | `count_selected`, `primary_selected` |
| `calendar_correction` | the user corrects a classification (16.11) | calendar_event | `instance_key`, `from`, `to`, `scope` (event, title_fingerprint) |
| `calendar_event_written` | the app executed an insert, update or delete of one of its own events (D11; written by ANDROID sections 16.7-16.8) | calendar_event | `op` (insert, update, delete), `kind` (challenge, general), `instance_key`?, `marker_key` (the C37 slot key, for example `oap/A/2026-W42` or `gen/2026-W41/3`), `cause` (auto, plan_it, undo, postpone, pause, abandon, user_create, user_move, user_remove, user_change), `provider_rows` |
| `calendar_event_adopted` | Adopt (10.5, 16.11) | calendar_event | `slot`, `instance_key` |
| `calendar_conflict_resolved` | the user chooses Rename or Keep on an unmarked conflicting event (C36, 10.3) | calendar_event | `instance_key`, `choice` (rename, keep) |
| `calendar_link_changed` | the post-hoc link of a session to an event is set or changed (C35, 12.3) | session | `from_instance_key`?, `to_instance_key`?, `method` (auto, manual) |
| `calendar_write_failed` | a write is refused or fails (7.5) | calendar_event | `op`, `error_class` (for example `marker_missing`, `week_guard`, `provider_error`) |
| `calendar_unavailable` | permission missing or provider error; degraded mode starts (10.6) | none | `reason` (permission, provider_error) |

### 20.8 Configuration and onboarding (`config`)

| event_type | Emitted when | Entity | Payload |
|---|---|---|---|
| `onboarding_step_completed` | an onboarding step is completed or skipped | none | `step` (signin, about, profile, permissions, equipment, setrep, goals, calendars, defaults, challenge, done), `duration_ms`, `skipped`, `fields_set[]` |
| `disclaimer_acknowledged` | the disclaimer checkbox is confirmed (8.4) | none | `version` |
| `equipment_confirmed` | Confirm equipment (8.7, 15.5) | gym_equipment | `profile_version`, `changed_from_default[]` (keys only) |
| `equipment_changed` | an equipment value is edited | gym_equipment | `key`, `from`, `to` |
| `equipment_calibration_changed` | a calibration field of a machine changes (DATA_MODEL 9.3.3) | gym_equipment | `gym_equipment_id`, `from_scheme`, `to_scheme`, `from_rev`, `to_rev` |
| `gym_preset_applied` | a bundled gym preset is applied: "I train at Basic-Fit" (8.7) or "Use the Basic-Fit setup" (15.5) (D154) | none | `preset` (basic-fit), `preset_version`, `own_belt` |
| `rep_preference_changed` | set and rep preference saved (8.8, 15.4, exercise detail) | none | `scope` (global, class_compound, class_isolation, exercise), `exercise_id`?, `field` (sets, rep_range, rir, scheme, rest), `from`, `to`, `warning_rule_ids[]`, `preset_id`? (hypertrophy, strength; D50) |
| `goal_changed` | a muscle goal or focus changes (8.9, 15.4) | none | `group`, `from`, `to`, `focus_from`, `focus_to`, `via` (preset, manual), `preset_id`? |
| `preference_changed` | 5-state preference changed (13.4) | exercise | `exercise_id`, `from`, `to`, `surface` (detail, list, session) |
| `exercise_custom_created` | custom exercise saved (13.5) | exercise | `exercise_id`, `pattern` (E36), `equipment`, `coefficients_edited` |
| `settings_changed` | any other setting (time budget, changeover, max visits, windows, supersets, RIR check sets, running priority, prompts, rest and alerts, appearance) | none | `key`, `from`, `to` |
| `params_activated` | newly pulled params become active at a session start | none | `params_hash`, `params_version`, `session_id`? |
| `params_rejected` | params or a definition fail validation (7.5) | none | `params_version`, `kind` (params, catalog, definition), `error_class` |

### 20.9 System and navigation (`system`)

| event_type | Emitted when | Entity | Payload |
|---|---|---|---|
| `app_opened` | process start or return to foreground | none | `cold_start` |
| `screen_viewed` | navigation to a screen or sheet (not on recomposition; at most once per `SCREEN_VIEW_MIN_GAP_MS`) | none | `iso_week_offset`? (Week), `tab_reselected`? |
| `signin_failed` | sign-in error (8.2), written only when the phone has a user id | none | `error_class` (credentials, offline, rate_limited, captcha, captcha_widget, mfa_code, server) |
| `signup_failed` | sign-up error (8.2, D151), written only when the phone has a user id (in practice the move flow of 15.12) | none | `error_class` (offline, captcha, already_registered, weak_password, invalid_email, signup_disabled, rate_limited, server) |
| `local_mode_started` | "Use without an account" on the welcome or the no-access screen (8.2, 8.3, D152) | none | (empty; the new local user id is in the envelope) |
| `allowlist_rejected` | the account has no access (8.3) | none | (empty; the user id is in the envelope) |
| `account_adopted` | the phone's rows moved into a new account in the move flow (15.12), or a move left unfinished completes at the next app start (DATA_MODEL 11.14, D153) | none | `from_mode` (local, moved), `rows`, `rederived` |
| `permission_requested` | a runtime permission or settings page is requested | none | `permission` (notifications, exact_alarm, activity_recognition, calendar_read, calendar_write, battery_optimization, promoted_notifications) |
| `permission_result` | the result returns (8.6) | none | `permission`, `granted`, `can_ask_again` |
| `exact_alarm_status`, `battery_optimization_status` | checked on onboarding and on each app start | none | `allowed` / `ignoring` |
| `oem_settings_opened`, `oem_settings_confirmed` | phone-maker settings step (8.6) | none | `maker`, `intent_ok?` (only on opened) |
| `timer_selftest` | the 20 s self-test completes (8.6) | none | `latency_ms`, `felt`, `screen_off`, `alarm_mode`, `passed`, `platform_config_hash` |
| `notification_posted` | a notification of section 18 is posted (for scheduled reminders, when it is delivered) | none | `notification_id` (N-SESSION, N-IDLE, N-HABIT, N-WEIGH, N-TEST-DAY, N-PROGRAM, N-PROGRAM-UPDATE, N-SAFETY, N-CELEBRATE, N-EXPORT, N-SYNC, N-UPDATE, N-INVITE, N-TERMS, N-AGREED, N-KEPT, N-DECLINED, N-SWAP), `channel` (ANDROID 13.1 channel id), `latency_ms?` (scheduled reminders), `platform_config_hash?` (reminder deliveries) |
| `notification_action` | a notification action is tapped | none | `notification_id`, `channel`, `action` (minus_15, plus_15, skip, start, snooze, skip_today, finish, keep_open, weigh_in, export, open) |
| `notification_opened` | a notification body is tapped | none | `notification_id`, `channel` |
| `engine_error` | an engine module throws (7.5) | recommendation | `module_id`, `module_version`, `inputs_hash`, `error_class` |
| `catalog_searched` | search results update (13.2) | none | `query_length`, `results` |
| `catalog_filter_changed` | a catalog filter or sort changes | none | `filter` (muscle, equipment, preference, available_here, custom, sort), `value` |
| `exercise_opened` | exercise detail opened | exercise | `exercise_id`, `from` (list, session, alternatives, history, add_sheet) |
| `exercise_alternatives_opened` | Alternatives section expanded | exercise | `exercise_id`, `count` |
| `progress_viewed` | Progress chart shown | exercise | `exercise_id`, `metric`, `axis`, `range` |
| `progress_axis_toggled` | axis toggle | exercise | `axis` |
| `progress_point_opened` | a chart point tooltip opened | set | `set_id`?, `kind` (raw, test, pr) |
| `history_session_opened` | History session detail opened | session | `days_ago` |

### 20.10 Challenge UI events (`challenge`)

| event_type | Emitted when | Entity | Payload |
|---|---|---|---|
| `challenge_setup_step` | each setup step is left (14.8) | enrollment | `step` (1-3), `step_key`, `duration_ms`, `action` (next, back, leave) |
| `challenge_cutover_confirmed` | Start challenge after the cutover checkbox (D4) | enrollment | `definition_id`, `version`, `sha256` |
| `challenge_proposal_viewed` | a proposal is opened (14.4) | enrollment | `proposal_id` |
| `challenge_proposal_decided` | Approve or Decline on a proposal (D8, C48) | enrollment | `proposal_id`, `decision` (approved, declined), `previous`? |
| `challenge_rule_viewed` | a rule detail opened (14.3) | enrollment | `rule_id` |
| `challenge_rule_applied` | a challenge in-session rule changes the remaining sets automatically (11.10; D14, C46) | session_exercise | `rule_id`, `rule_tag` (A, P), `proposal_id`?, `session_exercise_id`, `field`, `from`, `to`, `sets_affected` |
| `challenge_rule_undone` | Undo on the "Rule: ... · Undo" line (C46: an override with a reason) | session_exercise | `rule_id`, `session_exercise_id`, `reason_code`, `ms_since` |
| `challenge_pause_sheet_shown`, `challenge_resume_sheet_shown`, `challenge_abandon_dialog_shown` | 14.7 | enrollment | `gap_days`? |
| `test_validity_shown` | the validity line of the test wizard (14.9) | session | `valid`, `reason_code`? |
| `test_step_completed` | a test wizard step is finished | session | `step`, `step_key`, `duration_ms`, `skipped` |
| `test_submitted` | Submit test | session | `valid`, `steps_completed`, `steps_skipped` |
| `celebration_shown` | gate achieved or phase change moment (14.2) | enrollment | `kind` (gate, phase), `phase`, `criterion_id`? |

### 20.11 `challenge_events` originated by the UI

These are domain input events of an enrollment (DATA_MODEL.md 9.7.1), not telemetry. They are written
in the same transaction as the domain rows they summarise. Their payload format (stored keys in
snake_case, coded values from DATA_MODEL, raw RIR as reported, C17, never free text) is owned by
CHALLENGE_ENGINE section 4.2; this table gives only the UI trigger and the main fields as a reading aid.
The tick events (`day.tick`, `week.closed`, `week.started`, `test.due`) are synthesised by the app's
challenge scheduler, not by a user action.

| challenge_event | UI trigger | Main fields (owner: CHALLENGE_ENGINE section 4.2) |
|---|---|---|
| `enrollment.created` | Challenge setup step 10 "Start challenge" (D4) | `params`, onboarding values, the `import` block (D4: baseline state and imported tests with validity flags, C59), `definition_version`, `jcs_sha256`; no proposal decisions (those are the separate events below) |
| `rules.approval_changed` | Approve / Decline on a proposal (setup Start: one event per proposal right after `enrollment.created`; later from the Proposals screen of the dashboard menu) (D8) | `proposal_id`, `decision` (`approved`, `declined`), `previous?`, `decided_at`; one event per proposal, not per rule (C48) |
| `session.started` | Start of a session with a challenge slot (C35) | `session_id`, `slot`, `template_id`, `mode`, `local_date`, `started_at` |
| `session.completed` | Finish of that session (fires on the template slot, C35) | `session_id`, `slot`, `template_id`, `kind`, `local_date`, `completion_ratio`, `pain_reported`, the logged rows per item key under their `set_logs` column names (CHALLENGE_ENGINE section 6.12), `engine_facts` |
| `session.amended` | an edit in History to a session whose `session.completed` exists | same as `session.completed`, plus `supersedes_event_id` |
| `set.logged` | each logged set of an item that has in-session rules (`ins.*` rules of the definition) | `session_id`, `item_key` and the row |
| `habit.completed` | habit checkbox (quick done) or the home mini-session finishing | `habit_id`, `local_date`, rows (none for a quick done), `measure` value if any |
| `readiness.checked` | Readiness sheet Start (16.3) before a challenge session | `elbow_score`, `symptom_codes[]`, `readiness_level?` |
| `pain.reported` | Pain sheet Report (16.2) while a challenge is active | `wellness_log_id`, `body_region`, `side`, `symptom_codes[]`, `severity`, `pain_score` (C64), `context` |
| `test.completed` | Test wizard Submit (14.9) | `test_session_id`, `bw_kg`, metric values per side, validity inputs (the engine decides validity), attempts, `engine_facts` |
| `attempt.logged` | a phase 3 attempt entry (OAP `oa_rep`) | `metric`, `side`, `success`, checklist answers, `session_id?` |
| `pause` | Pause sheet confirm (14.7) | `reason_code` (holiday, illness, injury, other) |
| `resume` | Resume sheet confirm | `gap_days` |
| `abandon` | Abandon dialog confirm | `reason_code?` |
| `manual.override` | "Correct a value" in the dashboard menu (14.2; CHALLENGE_ENGINE section 4.9) | `target`, `value`, `reason_code` (required); an optional note stays in the local History entry and never enters the payload |
| `definition.migrated` | "Update" in the definition-update preview (14.2; CHALLENGE_ENGINE section 4.12) | `from_version`, `to_version`, `var_map` result, `preview_hash` |

A `pain.reported` retraction ("Undo (wrong tap)" within 10 s) is written as a supersession: a new
`pain.reported` event with `retracted: true` and `supersedes_event_id`, so the fold replays without the
pain (CHALLENGE_ENGINE section 4.11).

### 20.12 Sync, export and platform-owned events (`sync`, `export`, `system`)

UI-triggered:

| event_type | Category | Emitted when | Payload |
|---|---|---|---|
| `sync_now_tapped` | sync | "Sync now" (15.11) | `outbox_depth` |
| `export_completed` | export | "Export all data" (F4) or "Export review bundle" (15.10) | `export_id`, `kind` (monthly_full, manual_full, review_bundle), `rows`, `bytes`, `from?`, `to?`, `notes_included?` (the last three for review bundles) |

Emitted by the platform layer (triggers and payloads in ANDROID.md, names and keys in the DATA_MODEL
section 9.8.1 registry; listed so the catalogue is complete): `sync_run`, `sync_conflict`, `sync_error`,
`sync_dead_letter` (sync); `calendar_classified` (calendar); `session_idle_prompted` (lifecycle);
`app_startup_failed`, `app_crash`, `fgs_started`, `fgs_stopped`, `fgs_restart_failed`,
`notification_dismissed`, `notification_promotion_state`, `permission_state`, `reminder_scheduled`,
`tick_catchup`, `challenge_definition_auto_update` (system); `platform_config_logged`, `params_override_rejected` (config). Reminder
deliveries and their actions are logged as `notification_posted` (with `latency_ms`) and
`notification_action`. `permission_state` is the snapshot taken at each app start; `permission_result`
(20.9) is the result of a request in onboarding.

### 20.13 Names adopted from the DATA_MODEL 9.8.1 registry (C39)

The registry is canonical (C39), so this document uses its names. For traceability, the names that
earlier drafts of this document used and that the merge renamed:

| Earlier name in this document | Registry name | Reason (registry) |
|---|---|---|
| `time_overrun_shown`, `summary_shown`, `addon_block_skipped` | `session_overrun_shown`, `session_summary_shown`, `block_addon_skipped` | area prefix |
| `double_tap_dropped`, `count_aloud_toggled`, `ecc_pacing_started` | `log_double_tap_dropped`, `hold_count_aloud_toggled`, `hold_ecc_pacing_started` | area prefix |
| `custom_exercise_created`, `alternatives_opened`, `calendars_selected` | `exercise_custom_created`, `exercise_alternatives_opened`, `calendar_selection_saved` | area prefix |
| `use_suggested_tapped`, `use_mine_anyway_toggled` | `warning_use_suggested`, `warning_use_mine_toggled` | area prefix |
| `rule_suggestion_shown`, `rule_suggestion_applied`, `rule_suggestion_kept` | `challenge_rule_applied`, `challenge_rule_undone` | D14: challenge in-session rules apply automatically with Undo (C46) |
| `p_rule_viewed`, `p_rule_decided` (payload `item_id`, decisions `accept` / `decline`) | `challenge_proposal_viewed`, `challenge_proposal_decided` (payload `proposal_id`, decisions `approved` / `declined`) | area; decisions per proposal id (C48) |
| `cutover_confirmed` | `challenge_cutover_confirmed` | area prefix |
| `data_exported`, `review_bundle_exported` | `export_completed` with `kind` | one event per export |
| `session_idle_prompt` (ANDROID) | `session_idle_prompted` | event verb |
| `reminder_delivered`, `reminder_action` (listed as platform events) | `notification_posted` (with `latency_ms`), `notification_action` | reminders are logged as notifications |
| `calendar_event_written` with a `result` key | `calendar_event_written` (executed ops) and `calendar_write_failed` (refused or failed ops, with `error_class`) | the event type carries the outcome |
| `promoted_notification_state`, `reliability_test`, `alarm_capability` (ANDROID or the first registry draft) | `notification_promotion_state`, `timer_selftest`, `exact_alarm_status` | area or same content as the UX event |
| `instance_key` as the first 16 hex characters of a hash | the full 64-hex `calendar_events.instance_key` | telemetry joins to stored events |

### 20.14 Friends and visits (`system`)

Written by the friends pages (28.2, D170) and for visits (28.3-28.6, D171). No event holds a name, a code or the id of the
other person or of a visit.

| event_type | Emitted when | Entity | Payload |
|---|---|---|---|
| `friend_added` | somebody became a friend, on each of the two phones | none | `via` (shown: the friend used the code on this phone, scan, typed) |
| `friend_code_refused` | an entered code did not add a friend; not written when there was no answer | none | `via` (scan, typed), `reason` (wrong, own, too_many_codes, too_many_friends) |
| `friend_removed` | "Remove" on the friends page, once the server has done it; the other phone writes nothing | none | (empty) |
| `visit_step` | the user took a step to agree on a visit and the server did it or refused it; not written when there was no answer | none | `step` (invite, propose, accept, keep, close), `result` (ok, or the refusal of DATA_MODEL 9.10.2), `days_ahead`, `minutes`, `challenge` (none, stays, other), `wish[]` (the user's own parts) |
| `visit_planned` | the week starts to count with a new joint plan | none | `version`, `made_here`, `minutes`, `value` (the share of the user's own best session), `left_out[]`, and the percent of the time `same`, `station`, `near`, `apart` |
| `visit_change_answered` | a change of the friend's in the gym is answered (28.7) | none | `kind` (`swap`, `skip`), `offered` (`same` exercise, `beside` them, or `none`, which is answered without a question), `answer` (`same`, `keep`) |

---

## 21. Screen to module map

For every screen and sheet: the engine modules it reads (with the `recommendations.kind` snapshot
where one exists, DATA_MODEL.md 10.1), the ui modules and controllers it uses, what it writes or
triggers, and the pipeline layer (L0 normalise, L1 safety, L2 challenge, L3 accounting / estimation,
L4 targets, L5 planning, L6 session build, L7 in-session, L8 post-session). Events are listed in the
screen sections and in section 20.

### 21.1 Tabs and full-screen flows

| Screen id | Reads (engine, snapshot kind) | ui modules, controllers | Writes or triggers | Layers |
|---|---|---|---|---|
| `onboarding.welcome` | none | TelemetryWriter | "Use without an account": a local user id and an empty profile (D152) | none |
| `onboarding.signup`, `onboarding.signin`, `onboarding.rejected` | Supabase auth, access probe (a read on a seeded reference table, ANDROID 10.4; `:data`) | TelemetryWriter | session token; nothing else until the access check passes | none |
| `onboarding.about` | none | | disclaimer acknowledgement (profile) | none |
| `onboarding.profile` | `bodyweight` | | profile, first `bw` observation | L0 |
| `onboarding.permissions` | none (platform checks) | RestTimerController (self-test) | permission state, OEM confirmation, self-test result | none |
| `onboarding.equipment` | `load` (loadable sets preview), `catalog` (`requires_station`) | | versioned gym profile, `gym_equipment` | L0 |
| `onboarding.setrep` | `warnings` (preference-only evaluation) | ui.warndisplay | `rep_preferences` | L6 (validation only) |
| `onboarding.goals` | `targets` (preview), `challenge.contract` (covered groups), `warnings` | ui.warndisplay | `muscle_goals` | L4 |
| `onboarding.calendars` | `calendar.classify` (current ISO week preview) | | calendar selection, per-event overrides | L0 |
| `onboarding.defaults` | none | | settings | none |
| `onboarding.challenge` | `challenge.cds` (published definitions) | | opens `challenge.setup` | L2 |
| `today` | `today` (`today.options`), `weekplan` (`weekplan.plan`), `calendar.classify`, `challenge.calendar`, `challenge.plan` (`challenge.weekplan`), `challenge.materialize` (habits, preview), `safety` (`safety.state`), `select` / `rx` / `time` (option previews, `session.plan`), `bodyweight` | ui.todaycard, ui.warndisplay, ui.prompts (weigh-in row) | session start (with Readiness sheet), habit quick-done, Plan it, budget selection | L0-L6 |
| `week` | `weekplan`, `challenge.plan`, `challenge.contract` (`challenge.contract`), `calendar.classify`, `challenge.calendar`, `today` (today's row), `setcredit` (`accounting.week`), `targets` (`targets.weekly`), `warnings` (`warnings.evaluation`), `runs`, `readiness` (day sheet preview) | ui.volumebars, ui.warndisplay, ui.todaycard (week strip shares its symbol rules) | calendar writes (Plan it, adopt, rename), classification corrections | L0-L5 |
| `session.live` | `challenge.materialize` (`challenge.session_plan`), `challenge.eca` (in-session rules), `select` / `elig` / `order` / `time` (`session.plan`), `rx` (`rx.prescription`), `warmup` (`warmup.sets`), `rest`, `autoreg` (`autoreg.suggestion`), `reason`, `substitute`, `pref`, `injury`, `safety`, `load`, `bodyweight`, `readiness` (`readiness.snapshot` at start), `warnings` | ui.prefill, ui.reasonchips, ui.prompts (pre-session sheet), ui.warndisplay, RestTimerController, HoldTimerController, TelemetryWriter | `workout_sessions`, `session_blocks`, `session_exercises`, `set_logs`, `wellness_logs`, `challenge_events` (`session.started`, `set.logged`, `readiness.checked`, `pain.reported`), rest timers, notifications | L1, L6, L7 |
| `session.summary` | post-session pipeline (L8): `sse` (`estimation.sse`), `rcm`, `rircal`, `hold` (`estimation.hold`), `stall`, `rx` (next prescriptions), `challenge.eca` (rule firings after `session.completed`), `calendar.classify` (link) | ui.progress (PRs), ui.prompts (post items) | sRPE and pain `wellness_logs`, calendar link, `challenge_events` `session.completed` (written at Finish) | L8 |
| `exercises` | `catalog`, `pref`, `elig` (availability) | | preference changes | L6 (filters only) |
| `exercises.detail` | `catalog`, `pref`, `elig` (coverage gap on Never), `substitute` (alternatives without "occupied" context), `sse`, `hold`, `load`, `rest`, `warnings`, `challenge.cds` (used by) | ui.progress (sparkline), ui.warndisplay | preference, per-exercise set/rep override | L3, L6 |
| `exercises.custom` | `catalog` (CAT-1 prototype and validator) | | custom exercise (`exercises`, `exercise_stimulus`) | L0 |
| `challenges` | `challenge.cds`, `challenge.enrollment`, `challenge.contract` (conflict check for a second challenge) | | opens setup or dashboard | L2 |
| `challenges.dashboard` | `challenge.enrollment`, `challenge.plan`, `challenge.eca` (gate evaluation), `rcm`, `sse`, `bodyweight`, `challenge.cds` (newer definition versions) | ui.progress (gate rows) | pause / resume / abandon, Correct a value (`manual.override`), definition update (`definition.migrated`), all as `challenge_events`; Report pain | L1, L2 |
| `challenges.rules` | `challenge.cds` (rules, tags), `challenge.eca` (firing counts from `challenge_rule_events`) | | P decisions (`rules.approval_changed`) | L2 |
| `challenges.history` | `challenge_rule_events`, `challenge_events` | | none | L2 |
| `challenges.tests` | `metric_observations`, `challenge.eca` (recalculation reports) | | none | L2 |
| `challenge.setup` | `challenge.cds` (definition, onboarding steps, proposals, import spec), `challenge.materialize` (two-week review), `challenge.contract`, `warnings`, `challenge.calendar` (adopt list) | | `enrollment.created`, `rules.approval_changed`, adopt, cutover confirmation | L2 |
| `test.wizard` | `challenge.materialize` (test template T1), `challenge.enrollment` (validity), `load` (belt and pin loadables), `bodyweight` | RestTimerController, HoldTimerController, ui.prefill | test session, sets (`test`, `attempt`), `metric_observations`, `test.completed`; then L8 recalculation report (`challenge.eca`, `rcm`, `sse`) | L1, L2, L7, L8 |
| `you` | sync state (`:data`), reliability status (ANDROID.md 15.5), versions | | none | none |
| `you.progress` | `sse` (states and per-set logged e1RM), `rcm`, `hold`, `metric_observations`, `bodyweight` (EWMA series), `setcredit` + `targets` (weekly volume history), `challenge.eca` (gate line) | ui.progress, ui.volumebars | none | L3, L4 |
| `you.history`, `you.session_detail` | session store, `recommendations` (Why per exercise), `challenge_events` | ui.prefill (edit steppers), ui.reasonchips | set edits, added sets, deletes, reopen, calendar link, quick-check edits, `session.amended` | L8 rebuild |
| `you.preferences` | `targets`, `warnings`, `bodyweight` | ui.warndisplay | goals, rep preferences, settings | L4 |
| `you.friends`, `you.friends.add` | none (requests of ANDROID 9.10) | | friends and codes on the server | none |
| `together.invite` | `challenge.plan` and `challenge.materialize` (the days that can be chosen, how long a session takes, where it goes), `today` (the usual training time) | | steps on the server; from the yes on: `together` (the joint plan), `weekplan`, `challenge.calendar` | L2, L5 |
| `you.equipment` | `load` | | gym profile versions, calibration changes | L0 |
| `you.calendars` | `calendar.classify` (preview with features and scores), `challenge.calendar` (app-written events, adopt list) | | selection, overrides, removals | L0, L2 |
| `you.rest` | rest-alarm latency statistics (`session_events`) | RestTimerController (self-test) | settings | none |
| `you.prompts` | `local_prompt_state` | ui.prompts (state display) | settings, prompt state reset | none |
| `you.appearance` | none | | settings | none |
| `you.transparency` | `algorithm_versions`, params, catalog and definition versions | TelemetryWriter (bundle export) | review bundle export (`exports`) | none |
| `you.data`, `you.account` | outbox and sync state (`:data`) | | sync now, exports, sign out (keeps the phone's data, D155), sign in, erase this phone's data | none |

### 21.2 Sheets

| Sheet | Reads | ui modules | Writes |
|---|---|---|---|
| `sheet.why` | `recommendations` (trace of the subject), `warnings`, `challenge_rule_events` (bindings), `challenge.cds` (rule text, tag) | ui.warndisplay (actions) | use suggested / use mine anyway, trace export |
| `sheet.pain` | `safety` (enforcement preview), `challenge.cds` (symptom kinds of the active pain rule), `body_regions`, `symptom_codes` | ui.prompts (`ui.prompts.pain_severity_map`, C64) | PainEvent `wellness_logs`, `pain.reported`, safety evaluation (L1) |
| `sheet.readiness` | session plan groups, `setcredit` (last hard sets) | ui.prompts | `wellness_logs` (readiness, elbow_check, soreness), `readiness.checked` |
| `sheet.swap` | `substitute` (top 3, SUB-1), `rx` (start prescription), `pref`, `elig` | | substitution (`session_exercises.substitutes_id`) |
| `sheet.add_exercise` | `catalog`, `select` (suggested for remaining deficits), `elig` / `injury` / `challenge.contract` (Not today) | | new session exercise, `rule_override` |
| `sheet.keypad` | `load` (loadable set, snapping) | ui.prefill (`snap`) | none (returns a value) |
| `sheet.weigh_in` | `bodyweight` | ui.prompts | `metric_observations` (`bw`) |
| `sheet.template` | `today`, `challenge.plan` (slot statuses), `select` (family combinations on demand), `warnings`, `safety` | ui.todaycard (ranked options) | session start |
| `sheet.day` | `weekplan`, `calendar.classify`, `readiness` (family preview) | | Plan it, adopt, remove app event, correct classification |
| `sheet.cal_event` | `calendar.classify` | | override, adopt |
| `sheet.notes` (warnings list) | `warnings` | ui.warndisplay | dismissals |
| `sheet.finish` | session store | ui.reasonchips (`SESSION_END`) | not-done reasons, Finish |
| `sheet.set_edit` | `load` | ui.prefill, ui.reasonchips | set row edits |
| `sheet.session_note` | none | | `workout_sessions.notes` (never telemetry) |

### 21.3 Notifications

| Notification | Built from |
|---|---|
| N-SESSION | RestTimerController, session store, `rx` / `challenge.materialize` (next-set text, including a change by a challenge in-session rule) |
| N-IDLE | session store, the session service's idle protection (ANDROID section 11.5) |
| N-HABIT | `challenge.materialize` (habits for the day, skip and scale rules), ReminderScheduler (ANDROID.md 17) |
| N-WEIGH | `bodyweight` (staleness), ui.prompts |
| N-TEST-DAY | `challenge.plan` |
| N-PROGRAM, N-SAFETY, N-CELEBRATE | `challenge.eca` rule notifications (deduplicated per message per day, C21), `safety` |
| N-PROGRAM-UPDATE | `:data` `ChallengeRepository.autoUpdate` (CHALLENGE_ENGINE 4.12, D145) |
| N-SYNC | `:data` (outbox, dead letters) |
| N-UPDATE | `:app` UpdateManager / UpdateWorker (GitHub releases, D98) |

---

## 22. Interfaces the UI requires from engine modules

These are the fields and calls the screens of this document need, written as Kotlin-style signatures.
They are a *requirement* on the owning specifications (`docs/ALGORITHMS.md`,
`docs/ALGORITHMS_PLANNING.md`, `docs/CHALLENGE_ENGINE.md`, `docs/DATA_MODEL.md`, `docs/ANDROID.md`):
the owning spec may choose other names, but it must provide every field listed here, or the gap is an
open issue for that spec. Every engine call goes through the engine gateway (ANDROID.md 7.6), which
stores the `recommendations` snapshot (C24) and returns `Snapshot<T>`; the UI only ever sees outputs.

### 22.1 Shared boundary types (C22)

```kotlin
package dev.fitnessapp.algo.core

@JvmInline value class Kg(val centi: Long)          // 0.01 kg grid, HALF_EVEN on construction (C22)
@JvmInline value class Seconds(val deci: Long)      // 0.1 s grid
@JvmInline value class Ratio(val e4: Long)          // 1e-4 grid
enum class InputUnit { KG, LB, LEVEL, FINGERS }     // E4
data class NativeLoad(val value: java.math.BigDecimal, val unit: InputUnit)
enum class Side { BOTH, L, R }                      // E1
enum class PrecedenceClass { SAFETY, CHALLENGE, USER, GENERAL }   // P11, 19.0
enum class EvidenceGrade { STRONG, MODERATE, WEAK, EXPERT_OPINION, PROGRAM_RULE, ENGINEERING_FACT }

sealed interface ParamValue {                        // typed template parameters, never free text
    data class Num(val v: java.math.BigDecimal, val unit: String?) : ParamValue
    data class Code(val code: String) : ParamValue  // group id, family, slot, weekday code
    data class Time(val at: java.time.Instant) : ParamValue
    data class Date(val d: java.time.LocalDate) : ParamValue
}
data class Reason(val code: String, val cls: PrecedenceClass, val weight: Double,
                  val params: Map<String, ParamValue>, val ruleId: String? = null)

data class Snapshot<T>(val recommendationId: java.util.UUID, val kind: String,      // DATA_MODEL 10.1
                       val moduleId: String, val moduleVersion: String, val engineVersion: String,
                       val paramsHash: String, val inputsHash: String, val output: T)

data class Citation(val label: String, val url: String?, val grade: EvidenceGrade, val preprint: Boolean)
```

### 22.2 Core: `clock`, `load`, `bodyweight`, `calendar.classify`, `safety`

```kotlin
interface ClockWeek {                                                    // clock (C31)
    fun localDate(at: Instant, zone: ZoneId): LocalDate
    fun isoWeek(date: LocalDate): IsoWeek                               // "2026-W41" (E52)
    fun weekDays(week: IsoWeek): List<LocalDate>                        // Monday..Sunday
    fun offsetMinutes(at: Instant, zone: ZoneId): Int                   // for session_events.tz_offset_min
    fun mesocycleWeek(date: LocalDate, contract: ChallengeContractView?): Int
}

interface LoadModule {                                                   // load (C1, C2, LOAD-1)
    fun loadableSet(exerciseId: UUID, mode: LoadMode, equipment: EquipmentProfile): LoadableSet
    fun effectiveKg(input: LoadInput, bodyweight: Kg?, fBw: Ratio?, calibration: AssistCalibration?): Kg
    fun assistKg(pinNative: BigDecimal, calibration: AssistCalibration): Kg       // pin x unit_kg x ratio + offset
    fun breakdown(addedKg: Kg, scheme: LoadScheme): List<Kg>?                     // belt plates or plates per side
    fun localStep(at: NativeLoad, set: LoadableSet, direction: Int): BigDecimal    // used by ui.prefill deviation
}
data class LoadableSet(val values: List<BigDecimal>,      // sorted ascending, native unit
                       val unit: InputUnit, val harderIsLower: Boolean,   // true for assisted pins
                       val maxGap: BigDecimal, val maxOrdinal: Int?, val confirmed: Boolean)

data class BodyweightSummary(val ewmaKg: Kg?, val lastWeighInKg: Kg?, val lastWeighInAt: Instant?,
                             val isStale: Boolean, val staleDays: Int?)              // bodyweight (C32)

data class ClassifiedEvent(                                             // calendar.classify (C20) + challenge.calendar
    val instanceKey: String, val start: Instant, val end: Instant, val durationMin: Int?,
    val kind: EventKind,                       // CHALLENGE_SESSION, PLANNED_GYM, RUN, BUSY, IGNORED
    val slot: String?, val familyType: String?, val score: Ratio,
    val marker: MarkerStatus,                  // APP_MARKED, UNMARKED
    val adoptable: Boolean, val conflict: ConflictKind?,   // C36: TEST_POSTPONED_APP_REWRITTEN, TEST_POSTPONED_NEEDS_RENAME
    val linkedSessionId: UUID?, val linkedToFinishedSession: Boolean,
    val displayTitle: String)                  // shown on screen, never logged (19.10)

data class SafetySummary(                                               // safety (C33)
    val protocols: List<ActiveProtocol>,      // e.g. elbow, day 3 of 14, rule id safety.elbow.stop
    val hardRestToday: Boolean, val forbiddenTags: Set<String>,
    val bannerRuleId: String?, val disclaimerRequired: Boolean = true)
data class ActiveProtocol(val code: String, val ruleId: String, val day: Int, val days: Int,
                          val consequence: List<Reason>)
interface Safety {
    fun preview(event: PainEventDraft, state: SafetyState): SafetyDecision     // what the Pain sheet will enforce
}
data class SafetyDecision(val endCurrentExercise: Boolean, val removedSessionExerciseIds: List<UUID>,
                          val protocolStarted: ActiveProtocol?, val messages: List<Reason>)
```

### 22.3 Challenge modules

```kotlin
data class ChallengeTodayView(val enrollmentId: UUID, val slotToday: String?, val mode: EnrollmentMode,
                              val blockIndex: Int, val blockWeek: Int, val blockLength: Int,
                              val testValid: Boolean?, val testInvalidReason: String?,
                              val postponeAllowed: Boolean, val habitsToday: List<HabitToday>)

data class HabitToday(val habitId: String, val time: LocalTime, val state: HabitState,  // DUE, DONE, SKIPPED, SCALED, OFF
                      val reason: Reason?, val quickDoneAllowed: Boolean, val measureToday: Boolean,
                      val prescription: List<SetTarget>)

data class ChallengeDashboard(                                          // challenge.enrollment + challenge.plan + challenge.eca
    val enrollmentId: UUID, val status: EnrollmentStatus, val mode: EnrollmentMode,
    val phase: PhaseRef, val phases: List<PhaseRef>, val blockIndex: Int, val blockWeek: Int, val blockLength: Int,
    val nextTest: NextTest?, val week: List<SlotStatus>, val gate: GateStatus,
    val pendingProposals: Int, val pausedSince: LocalDate?)
data class NextTest(val at: Instant, val basis: TestDateBasis /* BLOCK_RELATIVE, FIXED_TABLE */,
                    val precondition: Reason?)
data class SlotStatus(val slot: String, val date: LocalDate?, val state: SlotState /* DUE, DONE, PLANNED, NOT_ALLOWED_TODAY, REPLACED */,
                      val reason: Reason?)

data class GateStatus(val phaseId: Int, val criteria: List<GateCriterion>, val metCount: Int, val total: Int)
data class GateCriterion(
    val id: String, val label: Map<String, String>, val metric: String,           // label from the definition (en, nl)
    val sides: List<Side>, val valueType: ValueType, val better: Better,
    val threshold: ThresholdParts,                     // ratio, gapKg, fixed value; evaluated by thresholdAt()
    val lastValid: Map<Side, BigDecimal?>, val lastValidDate: LocalDate?, val lastValidBodyweight: Kg?,
    val met: Map<Side, Boolean>,                       // evaluated on the test's own bodyweight (D7)
    val latestNonValid: NonValidObservation?,          // value, date, reason code ("not_a_test_day", "3rm_only", "old_protocol")
    val extras: GateExtras?) {
    fun thresholdAt(bodyweight: Kg): BigDecimal         // decimal arithmetic (C21, C22); the forward threshold (C62, CHALLENGE_ENGINE 10.1)
}
data class GateExtras(val multiplier3rmValue: Kg?,      // the x1.10 value (D7 transparency)
                      val ci80: Pair<Kg, Kg>?,          // 80 % range of the gate value
                      val kUsed: BigDecimal?,           // RCM-1 k of weighted_pullup
                      val sseEstimate: Kg?, val sseCi80: Pair<Kg, Kg>?)    // training estimate (C4)

data class ChallengeSessionPlan(val slot: String, val templateId: String, val mode: EnrollmentMode,
                                val blocks: List<PlannedBlock>, val excluded: List<ExcludedItem>,
                                val estMinutes: Int, val addOn: AddOnSlot?)          // challenge.materialize, kind challenge.session_plan
data class PlannedItem(val key: String, val exerciseId: UUID, val role: String, val sets: List<SetTarget>,
                       val restS: Int, val betweenSidesS: Int?, val perSide: Boolean, val sideOrder: List<Side>,
                       val sideRule: SideRule?, val flags: Set<String>, val stopCondition: Map<String, String>?,
                       val roundsAttempts: Pair<Int, Int>?, val note: Map<String, String>?,
                       val progressionMode: ProgressionMode)                          // RULE for challenge items (C15)
data class ExcludedItem(val key: String, val reason: Reason)                          // "skipped today: elbow trace"

interface ChallengeInSession {                         // challenge.eca in-session rules (CHALLENGE_ENGINE 6.10)
    fun afterSet(set: LoggedSet, state: SessionChallengeState): List<RuleApplication>
    fun undo(applicationId: UUID, reasonCode: String?): UndoResult        // restores the previous planned rows (C46)
}
data class RuleApplication(val applicationId: UUID, val ruleId: String, val tag: RuleTag /* A, P */,
                           val proposalId: String?, val itemKey: String,
                           val action: RuleAction,   // SUGGEST (applied automatically to the remaining sets, D14),
                                                     // CAP_TARGET (the side cap, 11.7.2), NOTIFY (info line)
                           val field: String?, val from: ParamValue?, val to: ParamValue?,
                           val setsAffected: Int, val loadJumpWarning: Violation?,     // WE-S2 at WARN (D13, C45)
                           val message: Reason)                                       // "Rule: ... · Undo" (11.10)

data class RuleFiring(val ruleId: String, val tag: RuleTag, val stage: RuleStage, val outcome: RuleOutcome, // E28, E29
                      val itemKey: String?, val from: ParamValue?, val to: ParamValue?,
                      val reason: Reason, val bindings: Map<String, ParamValue>, val at: Instant)

data class ProposalItem(val proposalId: String, val group: String, val title: Map<String, String>,
                        val ifDeclined: Map<String, String>, val whyProposed: Map<String, String>,
                        val switches: List<String>, val supersedes: List<String>,   // rule ids (C48)
                        val evidence: EvidenceGrade,
                        val decision: Decision? /* APPROVED, DECLINED; null = undecided (inactive, D8) */)

data class TestProtocol(val steps: List<TestStep>, val validity: TestValidity)       // template T1 (F10 order + P items)
data class TestStep(val key: String, val metric: String?, val exerciseId: UUID?, val perSide: Boolean,
                    val sideOrder: List<Side>, val attempts: Int?, val record: RecordRule, val restS: Int,
                    val protocolText: Map<String, String>, val skipReason: Reason?)
data class RecalcReport(val valid: Boolean, val gateValue: GateExtras?, val loadChanges: List<RuleFiring>,
                        val gateMet: Int, val gateTotal: Int, val nextBlockStart: LocalDate?, val nextTest: NextTest?)
data class PauseConsequence(val gapDays: Int, val consequence: List<Reason>)          // pause and resume sheets

data class ChallengeContractView(val ownsGroups: Set<String>, val blockedDays: List<BlockedDay>,
                                 val protectedWindows: List<ProtectedWindowView>, val addOnSlots: List<AddOnSlot>,
                                 val gapRuleScope: String)                             // challenge.contract (C11, C12)
```

### 22.4 Accounting, estimation, targets

```kotlin
data class WeekAccounting(val isoWeek: IsoWeek, val groups: Map<String, GroupCredit>)  // setcredit, accounting.week
data class GroupCredit(val vhypDone: Double, val vstrDone: Double, val fatigueDone: Double, val committed: Double)

data class WeeklyTargets(val isoWeek: IsoWeek, val groups: Map<String, GroupTarget>)   // targets, targets.weekly
data class GroupTarget(val goal: Goal, val focus: Boolean, val target: Double, val mrv: Double?,
                       val capS: Double?, val coveredByChallenge: Boolean, val reentry: Boolean, val deload: Boolean)

data class FamilyReadiness(val family: Family, val readiness: Ratio, val readyAt: Instant?)   // readiness (C5)

data class SseState(val exerciseId: UUID, val side: Side, val date: LocalDate,         // sse, estimation.sse
                    val mKg: Kg, val ci80Lo: Kg, val ci80Hi: Kg, val gPerWeek: Ratio)
data class SetEstimate(val setId: UUID, val e1rmKg: Kg?, val e1rmAddedKg: Kg?, val kUsed: BigDecimal?)
data class HoldState(val exerciseId: UUID, val side: Side, val capacityS: Seconds, val date: LocalDate)
data class StallStatus(val exerciseId: UUID, val status: String /* progressing, stall, regress */, val action: Reason?)
```

### 22.5 Planning: `today`, `weekplan`, `allocator`

```kotlin
data class TodayOutput(                                                 // today, today.options
    val verdict: Verdict,                     // TRAIN, REST_SOFT, REST_HARD (C53; ALGORITHMS_PLANNING section 9)
    val primaryOptionId: String?,             // the engine's choice; the card does not re-sort (ALGORITHMS_PLANNING 19.1)
    val options: List<TodayOption>,           // ranked; scores on the 1e-4 grid
    val restReasons: List<Reason>, val excluded: List<Exclusion>)
data class TodayOption(val optionId: String, val type: SessionType, val score: Double, val estMinutes: Int,
                       val reasons: List<Reason>, val template: TemplateRef)
// SessionType: LEGS, PUSH, PULL, PUSH_LEGS, PULL_LEGS, UPPER, FULL, CORE, CHALLENGE(slot), CHALLENGE_ADDON(slot, family), REST
data class Exclusion(val family: Family, val reason: Reason)                       // "Pull: protected window before A"

data class WeekPlan(val isoWeek: IsoWeek, val days: List<DayPlan>, val recommendedN: Int,
                    val maxVisits: Int, val plannedVisits: Int,
                    val projectedRemaining: Map<String, Double>)                   // per group, for ui.volumebars
data class DayPlan(val date: LocalDate, val kind: DayKind,
                   // DONE, CHALLENGE, TEST, RECOMMENDED, PLANNED_USER, REST_SOFT, REST_HARD, FREE_LIMITED, BUSY, RUN, CONFLICT
                   val type: SessionType?, val slot: String?, val estMinutes: Int?, val reasons: List<Reason>,
                   val allowedFamilies: Set<Family>, val suggestedStart: Instant?, val calendarInstanceKeys: List<String>)
data class NextFixedSession(val at: Instant, val label: Reason)                     // for DONE ("Next: Sun 11 Oct, Test day 13:00")
```

### 22.6 Session build and in-session modules

```kotlin
interface SessionBuilder {        // select + elig + order + time + rx + warmup + rest + warnings, one call per block (L6)
    fun build(template: TemplateRef, budget: Budget, ctx: BuildContext): Snapshot<SessionPlan>
}
data class Budget(val minutes: Int?, val source: BudgetSource)                     // null = no limit (90+ chip)
data class SessionPlan(val blocks: List<PlannedBlock>, val estMinutes: Int, val budgetMin: Int?,
                       val trimmed: List<TrimLine>, val coreDoesNotFit: Boolean, val shortVersion: SessionPlan?)
data class TrimLine(val exerciseId: UUID, val setsRemoved: Int, val removed: Boolean, val reason: Reason)

data class Prescription(val sessionExerciseId: UUID, val mode: ProgressionMode /* MODEL, DOUBLE, RULE, FIXED, NONE */,
                        val sets: List<SetTarget>, val capsApplied: List<String>, val why: List<Reason>)   // rx, rx.prescription
data class SetTarget(val setIndex: Int, val side: Side, val setKind: SetKind,
                     val reps: Int?, val repMin: Int?, val repMax: Int?, val rir: BigDecimal?,
                     val load: NativeLoad?, val effectiveKg: Kg?, val durationS: Seconds?, val durationLoS: Seconds?,
                     val eccS: Seconds?, val toFailure: Boolean, val source: PlannedSource)

data class NextTimeLine(val exerciseId: UUID, val itemKey: String?, val from: ParamValue?, val to: ParamValue?,
                        val stays: Boolean, val reason: Reason, val ruleId: String?)   // Summary "Next time" (rx, stall, challenge.eca)

interface WarmupModule { fun sets(item: PlannedItem, ctx: BuildContext): Snapshot<List<SetTarget>> }   // warmup.sets

interface RestModule {                                                     // rest (C18)
    fun after(set: LoggedSet, ctx: RestContext): RestDuration
    fun betweenSides(item: PlannedItem, ctx: RestContext): RestDuration
}
data class RestDuration(val seconds: Int, val source: RestSource /* REST_MODULE, CHALLENGE, PROTOCOL */,
                        val restClass: String /* E41 */, val modifiers: List<String>, val why: List<Reason>)

interface ReasonModule {                                                   // reason (REASON-1, C16)
    fun readinessSuggestion(level: ReadinessLevel, plan: SessionPlan): SessionSuggestion?   // "1 set fewer per exercise?"
    fun painStopThreshold(): Int                                            // 4 (out of 10)
}

interface AutoregModule {                                                  // autoreg (AUTO-1 + UI-06 trigger, C16)
    fun afterSet(set: LoggedSet, ctx: AutoregContext): Snapshot<AutoregDecision>   // autoreg.suggestion when shown
}
data class AutoregDecision(val show: Boolean, val trigger: String?, val deltas: List<BigDecimal>,
                           val proposed: ProposedChange?, val stop: Reason?)
data class ProposedChange(val load: NativeLoad?, val reps: Int?, val sets: Int?, val why: List<Reason>)

interface SubstituteModule {                                               // substitute (SUB-1)
    fun candidates(sessionExerciseId: UUID, reason: String, ctx: SubContext, limit: Int = 3): List<SubCandidate>
    fun reorderHint(sessionExerciseId: UUID, ctx: SubContext): ReorderHint?   // "Do leg curl now, come back after"
    fun alternatives(exerciseId: UUID, limit: Int = 5): List<SubCandidate>    // exercise detail, no occupied context
}
data class SubCandidate(val exerciseId: UUID, val score: Ratio, val similarity: Ratio, val tags: Set<String>,
                        val dislikedFallback: Boolean, val start: List<SetTarget>)

interface AddExerciseModule {                                              // elig + injury + challenge.contract + select
    fun candidates(query: String?, ctx: SessionContext): List<AddCandidate>
}
data class AddCandidate(val exerciseId: UUID, val available: Boolean, val forbidden: Reason?,   // red "Not today"
                        val suggestedFor: List<String>, val recent: Boolean)

interface WarningsModule {                                                 // warnings (C14, one WarningEngine)
    fun evaluate(scope: WarningScope): Snapshot<List<Violation>>             // warnings.evaluation
    fun evaluatePreference(draft: PreferenceDraft): List<Violation>         // onboarding and preferences notes
}
data class Violation(val ruleId: String, val severity: Severity /* INFO, WARN, STRONG, SAFETY */,
                     val entity: String, val magnitude: Ratio, val evidence: EvidenceGrade,
                     val citations: List<Citation>, val numbers: Map<String, ParamValue>,
                     val alternative: ProposedChange?, val message: Reason)
```

### 22.7 Selection and catalog

```kotlin
interface CatalogModule {                                                  // catalog (CAT-1)
    fun search(query: String, filters: CatalogFilters, locale: Locale): List<CatalogRow>    // EN + NL names, diacritic-insensitive
    fun detail(exerciseId: UUID): ExerciseDetail
    fun prototype(pattern: String, equipment: String): CoefficientDraft
    fun validateCustom(draft: CustomExerciseDraft): List<ValidationError>
}
data class ExerciseDetail(val id: UUID, val nameEn: String, val nameNl: String?, val equipment: String,
                          val pattern: String, val groupCoefficients: Map<String, BigDecimal>,
                          val regionCoefficients: Map<String, BigDecimal>, val loadMode: LoadMode,
                          val fBw: Ratio?, val flags: Set<String>, val unilateral: Boolean, val timed: Boolean,
                          val requiresStation: String?, val usedByChallenges: List<String>)
interface PreferenceModule { fun multiplier(p: Preference): BigDecimal }   // pref (C26): 0 / 0.6 / 1.0 / 1.15 / 1.495
interface EligibilityModule {                                              // elig (ELIG-1)
    fun coverageGapIf(exerciseId: UUID, newPreference: Preference): Violation?      // COVERAGE_GAP note on Never
    fun unlockReason(sessionExerciseId: UUID): Reason?                             // "Only option for adductors"
}
```

### 22.8 ui modules and platform controllers (provided by `:app`)

The ui modules are specified in ALGORITHMS_PLANNING section 19 (C53); the signatures below are the
calls the screens make and must match the owner's inputs and outputs. The controllers follow ANDROID
sections 12 to 14 (C54).

```kotlin
package dev.fitnessapp.app.uidet

data class UiResult<T>(val value: T, val moduleId: String, val moduleVersion: String, val inputsHash: String)

object UiTodayCard   { fun compose(input: TodayCardInput, p: TodayCardParams): UiResult<TodayCard> }
object UiPrefill     { fun prefill(slot: SetSlot, ctx: PrefillContext, p: PrefillParams): UiResult<Prefill>
                       fun step(v: StepValue, dir: Int, kind: StepKind, set: LoadableSet?, target: SetTarget?): StepValue
                       fun snap(typed: BigDecimal, set: LoadableSet): SnapResult
                       fun deviation(draft: SetDraft, target: SetTarget, set: LoadableSet?, p: PrefillParams): Deviation
                       fun rirChipLayout(widthDp: Float, fontScale: Float, p: PrefillParams): ChipLayout }
object UiReasonChips { fun chipsFor(context: ChipContext, exercise: ExerciseFlags, vocab: ReasonVocabulary, p: ReasonChipParams): UiResult<ChipSet>
                       fun doLater(order: List<SessionExerciseRef>, exerciseId: UUID, p: ReasonChipParams): MoveResult }
object UiPrompts     { fun plan(ctx: PromptContext, p: PromptParams): UiResult<PromptPlan>
                       fun update(state: PromptState, item: PromptItem, answered: Boolean, p: PromptParams): PromptState
                       fun weighInDue(bw: BodyweightSummary): Boolean }
object UiVolumeBars  { fun rows(input: VolumeInput, p: VolumeParams): UiResult<VolumeLayout> }
object UiWarnDisplay { fun display(vs: List<Violation>, scope: ScreenScope, store: DismissalStore, now: Instant, p: WarnParams): UiResult<WarnDisplay> }
object UiProgress    { fun chartSeries(req: ChartRequest, data: ProgressData, now: Instant, zone: ZoneId, p: ProgressParams): UiResult<ChartSeries>
                       fun personalBests(sets: List<LoggedSet>, history: PrHistory, p: ProgressParams): UiResult<List<PersonalBest>>
                       fun gateRows(gate: GateStatus, bw: BodyweightSummary): UiResult<List<GateRow>> }

package dev.fitnessapp.app.timer
interface RestTimerControl {
    fun observe(): Flow<RestTimerState?>
    suspend fun startAfter(setId: UUID, duration: RestDuration, purpose: TimerPurpose)
    suspend fun adjust(deltaS: Int, via: AdjustVia)           // ±15 s (tap, notification) or ±60 s (long-press), ANDROID 12.3
    suspend fun skip(via: SkipVia)
    fun display(state: RestTimerState, nowWall: Long, nowElapsed: Long, bootCount: Int): RestDisplay   // pure
}
interface HoldTimerControl {
    fun observe(): Flow<HoldTimerState>
    fun start(mode: HoldMode, targetS: Seconds?, rangeLoS: Seconds?, previousBestS: Seconds?, leadInS: Int)
    fun stop(); fun cancel()
}

package dev.fitnessapp.app.telemetry
interface TelemetrySink {
    suspend fun <T> withDomainWrite(event: EventDraft, write: suspend (Transaction) -> T): T   // same Room transaction
    fun view(event: EventDraft)                                                               // buffered (19.10)
}
data class EventDraft(val type: String, val category: String, val screen: String?, val entityType: String,
                      val entityId: UUID?, val recommendationId: UUID?, val moduleId: String?, val moduleVersion: String?,
                      val occurredAt: Instant, val payload: Map<String, Any?>)
```

### 22.9 Interface gaps known today

| Needed field | Owner | Why the UI needs it | Open issue |
|---|---|---|---|
| `TodayOutput.verdict` and reason codes with precedence classes and typed params | `today` (ALGORITHMS_PLANNING section 9) | Today card states without UI re-thresholding | Resolved by C53 (ALGORITHMS_PLANNING sections 9 and 19.1) |
| `GateCriterion.thresholdAt(bw)` and `met` on the test-day bodyweight | `challenge.eca` | forward threshold vs test-day evaluation | Resolved by C62 (CHALLENGE_ENGINE section 10.1) |
| `SetTarget.durationLoS` (hold ranges) | `rx`, `challenge.materialize` | hold-timer range cues | none (added here) |
| `RuleApplication` (automatic application with Undo, side cap, notify) | `challenge.eca` | "Rule: ... · Undo" line and the side-cap hint | Resolved by D14 / C46 (CHALLENGE_ENGINE section 6.10) |
| `RestTimerControl.adjust` with ±60 s long-press steps | ANDROID.md reducer | long-press adjust | Resolved: ANDROID sections 12.3 and 25.1 (`timer.longPressStepS`) |
| Timer `purpose = interval` | ANDROID.md | warm-up row countdown that survives screen-off | Specified in ANDROID 12.3 (D33) |
| Display requirements of 19.2 to 19.7 not yet in ALGORITHMS_PLANNING section 19 / 23.19 | ALGORITHMS_PLANNING | prefill details, best detection, the elbow follow-up tap, the substitute context | Resolved by C69 |

---

## 23. Accessibility

The app is used one-handed, with sweaty or chalky fingers, under fluorescent light, often in the
evening, sometimes with earbuds; the same design choices that make it work in the gym (big targets,
no precision gestures, undo instead of confirm, sound plus vibration plus visuals) also make it
accessible. The target is WCAG 2.2 level AA where the criteria apply to a native app, plus Android's
own accessibility guidance.

### 23.1 Criteria and how the app meets them

| Criterion | Requirement | How | Evidence |
|---|---|---|---|
| WCAG 1.4.3 / 1.4.11 contrast | text 4.5:1, UI parts and chart lines 3:1 | verified token pairs in 4.1; high-contrast option | engineering-fact |
| WCAG 1.4.1 use of colour | colour never the only carrier | every state has icon + text; warnings have a `!` or icon; goal bars have text tags | engineering-fact |
| WCAG 1.4.4 / 1.4.10 resize and reflow | usable at 200 % text | font scale 2.0 tested (4.8, 25); 2 x 3 RIR grid; wrapping instead of truncation; no horizontal scroll | engineering-fact |
| WCAG 2.5.8 target size | at least 24 x 24 CSS px; Android 48 x 48 dp | 48 dp minimum, 56-64 dp in session (P4) | moderate (Parhi 2006) |
| WCAG 2.5.1 pointer gestures, 2.5.7 dragging | no path or drag-only gestures | swipe never required; drag-to-reorder has no single-pointer alternative since D132 (user's choice) | engineering-fact |
| WCAG 2.2.1 timing adjustable | time limits can be extended | undo snackbars use `AccessibilityManager.getRecommendedTimeoutMillis` (at least 6 s or 10 s, longer when the user's accessibility timeout is longer); the rest timer never forces an action | engineering-fact |
| WCAG 3.3.1 error identification | errors in text | inline field errors with `error()` semantics and a `REJECT` haptic | engineering-fact |
| WCAG 4.1.2 name, role, value | every control exposes them | semantics table below | engineering-fact |
| Android reduced motion | honour "Remove animations" | 4.6 | engineering-fact |

### 23.2 Screen-reader (TalkBack) semantics

| Element | Role | Accessible name / state (examples) | Notes |
|---|---|---|---|
| RIR chip | Button | "Log set, 2 reps in reserve"; "5+" reads "Log set, 5 or more reps in reserve" | the row is a group labelled "Reps left in the tank"; no chip is pre-selected (D9) |
| Felt chip | Button | "Log hold, felt hard" | group "How did it feel?" |
| Load stepper value | Adjustable (`stateDescription`) | "Load, body weight plus 22.5 kilograms"; custom actions "Increase to 25 kilograms", "Decrease to 20 kilograms" | volume keys or swipe up / down adjust when focused |
| Assisted pin stepper | Adjustable | "Assistance pin 40 pounds, about 24.6 kilograms of help"; actions "Harder, pin 35 pounds", "Easier, pin 45 pounds" | "lower = harder" is spoken, never only shown by an arrow; kg with 1 decimal as on screen (C54) |
| Reps stepper | Adjustable | "Reps, 4"; actions "5 reps", "3 reps" | |
| Rest countdown | Text with a separate announcer | announced at 60 s, 30 s and 10 s left and at the end ("Rest over, set 2 of 2 next"), not every second | the digits node is not a live region, to avoid chatter |
| Overtime | Text | "Rest over 23 seconds ago" | |
| Hold timer, holding | Button covering the screen | "Stop hold, 7 seconds" (state updates every 5 s) | with TalkBack on, phase changes are spoken ("Holding", "Target reached") and the beeps still play |
| Exercise list row | Button | "Weighted pull-up, current, 1 of 2 sets done"; custom actions Move up, Move down, Skip, Do later | |
| Week strip cell | Button | "Tuesday 6 October, done" / "Saturday 10 October, rest day, day before test" | 19.1.3 labels |
| Volume bar row | Button | "Quads, improve, 0 sets done, 3 planned, target 6, below target, warning" | |
| Gate row | Text + progress | "One-arm top hold, left, 0.5 seconds of 8, not met, last valid test 30 August" | progress range info 0-1 |
| Chart | Image with summary + "Show as table" | "Weighted pull-up estimated max, last 12 weeks, latest plus 40.8 kilograms, trend up 0.3 percent per week, 1 new best" | the table is the full equivalent |
| Muscle map | decorative image | none; the group list with coefficients next to it is the accessible equivalent | |
| Banners | Text with heading | "Safety. Elbow protocol, day 3 of 14. No one-arm work. Not medical advice." | safety banner is announced once when it appears |
| Snackbar | live region (polite) | "Set 2 logged. Undo" | focusable; Undo reachable before it times out |

Headings (`semantics { heading() }`) on screen titles and section labels. Focus order follows the
visual order; when the Live Session opens, focus goes to the current-set card title, not to the
exercise list. Sheets trap focus and close with Back. Dutch calendar titles and Dutch exercise names
are wrapped in a `LocaleSpan("nl")` so TalkBack pronounces them in Dutch. Units are spelled out in
content descriptions ("kilograms", "pounds", "seconds"); "×" reads as "times".

### 23.3 Non-visual and non-audio equivalents

| Signal | Visual | Haptic | Audio |
|---|---|---|---|
| Set logged | chip micro-confirm, card changes, snackbar | `CONFIRM` | none |
| Rest end | digits turn to "+0:00" in advisory colour, session notification switches to overtime | waveform (always, F20) | optional tone |
| Hold cues | digits flash for `CUE_FLASH_MS` (150 ms) on each cue | 40 ms tick / double pulse | beep / double beep |
| Safety banner | red banner with icon | `REJECT` once | none |
| Invalid entry | inline error text | `REJECT` | none |

No information is carried by haptics or sound alone, so the app works with the phone muted, with
vibration off (except the rest-end alarm vibration, which is deliberate, F20) and for deaf users.

### 23.4 Constants

| Constant (`A11yConfig` in `:app`) | Default | Bounds | Evidence | Tunable |
|---|---|---|---|---|
| `REST_ANNOUNCE_AT_S` | 60, 30, 10 | | expert-opinion | user feedback |
| `HOLD_STATE_EVERY_S` | 5 | 1-10 | expert-opinion | user feedback |
| `CUE_FLASH_MS` | 150 | 100-400 | expert-opinion | no data |
| Snackbar base durations | 6 s / 10 s | | expert-opinion (6.5) | `action_undone` latency distribution |

### 23.5 Testing

* Compose semantics tests for every component in 23.2 (`A11ySemanticsTest`).
* Accessibility Test Framework checks enabled in the Robolectric/Roborazzi screenshot tests
  (`roborazzi` accessibility check option), failing on missing labels, small targets and low contrast.
* A manual TalkBack pass of the M1 logging flow and the M2 challenge flow on the user's phone, with the
  screen locked between sets.

---

## 24. Copy guidelines

### 24.1 Language and tone

* English only in the UI (D12); Dutch appears only as data (calendar titles shown verbatim; Dutch
  exercise names as secondary text and search terms, and only when the phone's language is Dutch).
* Sentence case everywhere, section labels included (4.2).
* Second person, plain words, short sentences. The app states facts and options; it never scolds and
  never says "you must". No exclamation marks and no emoji, except the two celebration moments ("Phase 2
  unlocked") which may use one.
* One idea per line on gym screens; anything longer goes to the Why sheet (F19).
* Verbs on buttons ("Start Session A", "Log test day", "Use suggested"), never "OK" for a consequential
  action.

### 24.2 Numbers and units (D12, section 5)

* Decimal point always, regardless of the phone's locale: "42.8 kg", never "42,8 kg". Input accepts a
  comma and normalises it.
* A space between number and unit ("22.5 kg", "90 s", "65 %"); "BW + 22.5 kg" for weighted
  bodyweight; "Pin 40 lb" with "≈ 24.6 kg assist" as secondary text (1 decimal, C54); never a negative weight in an
  input field.
* The multiplication sign "×" between sets, reps and loads in rendered UI ("3 × 5", "BW + 22.5 kg × 4");
  the ASCII wireframes in this document write "x" only because they are ASCII.
* Times in 24-hour format ("19:45"), dates as "Wed 7 Oct", weeks as "Week 41".

### 24.3 Vocabulary

| Use | Avoid | Why |
|---|---|---|
| "reps left in the tank", "2 in reserve" | "RIR 2" on gym screens | plain language; "RIR" is allowed in the Why sheet with its definition |
| "0 in reserve" | "to failure", "failure" | the app never prescribes failure on high-risk lifts (D10); the word invites it |
| "estimated max" (Why and Progress may add "e1RM") | "your 1RM" for an estimate | an estimate is not a measured single (D7) |
| "Session A", "Test day" | "OAP-A", "testdag" (except when quoting the calendar title) | English UI |
| "Rest today" | "Day off", "Recovery day" | one term |
| "hard sets" | "working sets" in volume contexts | matches SetCredit (C6) |
| "program rule" | "law", "must" | rules come from the user's program (tag A) or a proposal (tag P) |
| "suggestion" | "correction", "fix" | suggestions are optional (D10) |
| "your estimate" (assisted-machine offset) | "the machine weighs 6.5 kg" | the offset is the user's estimate, not measured (C2, critique) |
| "Not medical advice." | "consult a doctor" alone | exact disclaimer (C33); referral text may follow |

### 24.4 Evidence labels: never present coach heuristics as research

Every Why sheet shows exactly one of these labels per claim (P8, F19):

| Grade | Label shown | Use for |
|---|---|---|
| strong | "Strong evidence" | meta-analyses and position stands (for example ACSM 2026 on weekly sets) |
| moderate | "Moderate evidence" | several consistent studies |
| weak | "Weak evidence" | single studies, extrapolations |
| preprint | "Preliminary evidence (preprint)" | Camargo 2026, Remmert per-session volume, Marzagao 2026 (C29) |
| expert-opinion | "Expert opinion" | coaching conventions with a rationale |
| program rule | "Program rule (coach heuristic), not research" | OAP thresholds (65 / 70 / 75 % of bodyweight), the x1.10 rule, pin schedules, gate criteria |
| engineering-fact | "How the app works" | rounding, alarms, calendar behaviour |

Rules:

1. Never write "science says", "studies show", "proven" or "optimal". Name the source instead
   ("ACSM 2026 position stand").
2. Citations in the Why sheet use author, year and venue as text with a link: "Coleman et al. 2024,
   PeerJ" (C29). Citations marked "from memory" in the research (Lasevicius 2018, Schoenfeld 2017
   volume, Sanchez-Medina 2011, the APRE table) are not shown until verified (C29).
3. Fragile personal estimates are shown as ranges, not corrections: the personal rep curve carries its
   80 % range next to the single value, for example "+39.4 kg (80 % range +37.2 to +41.7)" as in the
   illustrative report of 14.9 (D7, critique); while the class prior `k` = 30 is used (C59), the line
   says so ("class prior until enough data").
4. Rest is presented as a trade-off: "Longer rest keeps the next set stronger; for muscle growth, rest
   beyond about 1-2 minutes matters little (ACSM 2026). Skip it if you're short of time." (C18).
5. Preprint-based thresholds (the per-session cap around 11 sets, the +20 % weekly ramp cap) always
   carry "preliminary evidence" (C14, C29).

### 24.5 Message patterns

| Kind | Pattern | Example |
|---|---|---|
| Evidence warning | number, bound, consequence; evidence in Why | "Quads (improve): 5 sets per week planned; fewer than 6 is well below the growth range." |
| Safety | what is enforced, why, disclaimer | "Today's remaining elbow work removed. Elbow protocol: 14 days. Not medical advice." |
| Program rule change | from -> to, rule id | "Assisted pin 40 -> 35 lb · prog.A.pin.gated" |
| Challenge in-session rule (D14) | "Rule:" + what changed for the remaining sets + Undo | "Rule: pin 40 -> 45 lb (easier) for the remaining sets · Undo" |
| Error | what happened, what still works, action | "Couldn't work out a recommendation (module today@1.0.0). You can still train." |
| Undo | past-tense action + Undo | "Leg press skipped · Undo" |
| Empty state | what is missing, how to fill it | "Log 2 sessions of an exercise to see a trend." |
| Reliability | consequence first | "Rest alerts may be late: exact alarms are not allowed." |

### 24.6 Canonical strings

These strings appear in several places (screens, notifications, ANDROID.md examples); this table is
canonical for the wording. ANDROID section 13.1 leaves the user-visible wording of notifications to this
document; the structure of each notification mode (which fields, chronometer, actions) is ANDROID
section 13.3's (C54).

| Key | Text |
|---|---|
| `disclaimer` | "This app does not give medical advice." |
| `disclaimer_short` | "Not medical advice." |
| `rest_over_title` | "Rest over" (overtime title in the session notification; was also the retired N-REST-DONE, D46) |
| `rest_over_text` | "Set {n}: {load} × {reps}" (for example "Set 2: BW + 22.5 kg × 4") |
| `session_set_title` | "{session} · {challenge}" (for example "Session A · OAP"; the session name alone for general sessions) |
| `session_set_text` | "Set {n} of {total} · {exercise}" |
| `rest_running_title` | "Rest · next: {exercise} {n}/{total}" (for example "Rest · next: Weighted pull-up 2/2") |
| `rest_running_text` | "{load} × {reps}" |
| `rest_overtime_title` | "Rest over · Set {n} of {total}" |
| `rest_overtime_text` | "{exercise} · {load} × {reps}" |
| `rule_applied` | "Rule: {change} for the remaining sets" with the action "Undo" |
| `rule_undo_prompt` | "Undo this rule? Why:" (followed by reason chips and "Cancel") |
| `rule_undone` | "Rule undone ({reason})" |
| `alarm_late` | "Alarm may be late (exact alarms off)" |
| `alarm_unavailable` | "Alarm unavailable: keep the app open" |
| `session_restored` | "Session restored. Rest timer kept running." |
| `switch_side` | "Switch to your right arm" |
| `side_cap_hint` | "Right ≤ left: {n} clean reps" |
| `logged_offline` | "Offline. {n} changes are saved on this phone and will upload automatically." |

### 24.7 String management

* All strings live in `app/src/main/res/values/strings.xml` with stable ids; reason-chip templates
  (19.1.1), warning messages and rule texts are keyed by code. Templates use typed positional
  arguments formatted by `format/Numbers.kt` and `format/Dates.kt` (ANDROID.md 27.1), never string
  concatenation, and plurals use plural resources.
* Challenge texts come from the definition's `en` fields (the definition is data, so its texts are
  versioned with the definition); a missing `en` text falls back to the stored name.
* The version of the string set is part of `ui_version` (19.10) when a change alters what a template
  says, so a review can tell which wording the user saw.

---

## 25. Golden fixtures and tests

The wireframes of sections 8 to 16 use illustrative numbers. The fixtures below are **normative**: each
lists exact inputs and the exact expected output of a ui module, controller or screen. They use the
user's real week (ISO week 2026-W41, Monday 5 to Sunday 11 October 2026) plus the end of daylight
saving time on Sunday 25 October 2026 (F18). Inputs that are engine outputs (for example `today`
scores or `challenge.materialize` items) are fixture values chosen to be plausible; they test the UI,
not the engine. When an owning spec publishes its own golden output for the same day, the UX fixture
input is regenerated from it and the expected UI output is re-derived with the owner's specification of
the ui module (ALGORITHMS_PLANNING section 19, C53, C69) and the display rules of section 19. Values marked "synthetic" are not in the user's
real data.

Fixture files live in `app/src/test/resources/fixtures/ux/` (one JSON file per fixture, named after the
id); epoch values were computed with fixed offsets (+02:00 before 2026-10-25 01:00Z, +01:00 after) and
match ANDROID.md 24.1.

### 25.1 The fixture world (shared by all fixtures)

| Item | Value |
|---|---|
| Zone, week | Europe/Amsterdam; ISO week 2026-W41 = Mon 2026-10-05 .. Sun 2026-10-11; "Week 41" |
| Today | Wed 2026-10-07 (ISO weekday 3) |
| Bodyweight | BW(t) EWMA 70.7 kg, last weigh-in 70.7 kg on Sun 2026-10-04 (not stale, C32) |
| Profile | experience 1-3 years (intermediate; set explicitly, the default without an answer is novice, C64), changeover 5 min (F11, C49), default budget 75 min, maximum gym visits 4 (D5), all prompts on |
| Calendar (primary, all unmarked) | C Tue 2026-10-06 19:45-21:15 (`1791308700000`-`1791314100000`) "Gym — sessie C (volume en techniek)"; A Thu 2026-10-08 19:45-21:15 (`1791481500000`-`1791486900000`) "Gym — sessie A (één arm zwaar)"; TEST Sun 2026-10-11 13:00-15:00 (`1791716400000`-`1791723600000`, 2 h assumed) "Gym — testdag 1 (meten)"; synthetic busy Mon 2026-10-05 19:30-22:00 "Schaken" |
| Challenge | OAP, phase 1, block 1, week 5 of 5, mode `test_pending` (deload transform), test planned Sun 11 Oct 13:00, gap-rule scope per C11, rest-day-before-TEST scope `all_gym` |
| Challenge loads | weighted pull-up C 20 / A 22.5 / B 27.5 kg; weighted negatives 47.5 kg (reset 45); assisted pins A 40 lb / C 50 lb; 90-degree hold 35 lb |
| Assisted machine | `{unit lb, step 5, min 0, max 100 (fixture assumption), offsetKg 6.5, ratio 1.0}` (F7, C2) |
| Belt loadable set (input from `load`) | every multiple of 2.5 kg from 0 to 60 kg (gym plates 25, 20, 15, 10, 5, 2.5, at most two per size; the dip belt maximum is 60 kg) |
| Assisted values (from `load`, C2, HALF_EVEN) | pin 30 lb: 20.11 kg; 35: 22.38; 40: 24.64; 45: 26.91; 50: 29.18; 55: 31.45. One-arm load at BW 70.7: 50.59 / 48.32 / 46.06 / 43.79 / 41.52 / 39.25 kg |
| Session C (synthetic) | started Tue 19:52 (`1791309120000`), finished 21:00 (`1791313200000`), 68 min, 13 working sets, linked to the C event |
| Past tests (import, D4) | 2026-08-30: BW 71.0, 3RM +26 kg, max reps 18, hang L 3 / R 8 s ("old protocol, not comparable"), top hold L 0.5 / R 1.0 s, valid for gates; 2026-09-19: 3RM +32.5 kg at BW 70.7, not valid (3RM only); 2026-09-29: hang L 15 / R 20 s, not valid (not a test day) |
| Personal curve | `k_used` = 30 for `weighted_pullup`: the class prior, because no historical set rows are fed to RCM-1 at cutover and the gate uses the prior until RCM-1 has informative windows (C59) |
| DST | 2026-10-25 03:00 CEST -> 02:00 CET (01:00Z); W43 = Mon 19 .. Sun 25 Oct, 169 h long |

### 25.2 Today card (`ui.todaycard`)

**GF-UX-01 Wednesday 7 October 12:00 (`1791367200000`): OPTIONAL CLOSE (synthetic inputs).** The `today`
and `weekplan` inputs are synthetic: they describe a week in which Wednesday is the recommended day.
With the owner's real-week inputs Wednesday is a soft rest day (GF-UX-27, ALGORITHMS_PLANNING section
21.9); the fixture still tests the OPTIONAL CLOSE composition and its boundary.

Inputs: no event today; `today.verdict = TRAIN`; options `legs_push` 1.8400 (est 55 min), `legs`
1.7100 (45 min), `push` 1.1200 (40 min); reasons of `legs_push`: `PROTECT_REST {family: pull, slot: A,
when: tomorrow}` weight 0.90, `VOLUME_DEFICIT {group: quads, done: 0, target: 6}` 0.62, `RECOVERED
{family: legs, pct: 100}` 0.40, `DELOAD_WEEK` 0.30 (synced to the challenge, class CHALLENGE); excluded
`pull` with `PROTECT_REST {slot: A, at: Thu 19:45, groups: [lats, biceps, forearms]}`; weekplan: Mon
REST (busy), Tue DONE, Wed RECOMMENDED, Thu CHALLENGE, Fri FREE_LIMITED, Sat REST_HARD, Sun TEST.

| Output | Expected |
|---|---|
| state, variant | `OPTIONAL`, `CLOSE` (1.7100 >= 1.8400 x 0.90 = 1.6560) |
| primary, start label | `legs_push`, "Start legs + push" |
| alternatives (inline) | `legs`, `push` |
| chips | "Pull rests for A tomorrow", "Deload week", "Quads 0/6 wk" |
| not today | "Not today: Pull. Session A is tomorrow 19:45; lats, biceps and forearms are protected." |
| budget chips | 45, 60, 75, 90+; selected 75; source `default` |
| block line | "OAP block 1 · week 5 · deload + test" |
| week strip | `- v o * - x T`, Wednesday outlined |
| secondary | Other options, Plan it in calendar |

Boundary variants: `legs` = 1.6560 gives `CLOSE`; `legs` = 1.6559 gives `CLEAR` with no inline
alternatives.

**GF-UX-02 Thursday 8 October 12:00 (`1791453600000`): PLANNED CHALLENGE (Session A).** The option set
is synthetic (Session A without an add-on); in the owner's real week the primary option is "Session A +
legs add-on (~14 min)" with the same budget chip "85 min" (ALGORITHMS_PLANNING section 21.10).

Inputs: A event 19:45-21:15 (90 min), matched slot A; `today.verdict = TRAIN`; option `challenge_A`
reasons `PLANNED_CAL {at: 19:45}` 1.00 (USER), `NEXT_FIXED {slot: test, at: Sun 13:00}` 0.50,
`CHALLENGE_DUE {slot: A, done: 1, total: 3}` 0.40, `HOURS_SINCE {subject: C, hours: 48}` 0.30; preview
items from `challenge.materialize` (fixture input, deload transform): assisted one-arm pull-up 3 x 3/arm
at pin 40 lb; weighted pull-up 2 x 4 at BW + 22.5 kg; top hold 2 rounds x 4 attempts/arm; 90-degree hold
2 x 6-8 s/arm at pin 35 lb.

| Output | Expected |
|---|---|
| state, variant | `PLANNED`, `CHALLENGE` |
| title, mode line | "Gym today 19:45 · OAP Session A"; "Deload week: sets halved, loads kept" |
| chips | "Test Sun 13:00", "A due (1/3 this week)", "Planned 19:45" |
| preview | "Assisted one-arm pull-up 3 × 3/arm · Pin 40 lb", "Weighted pull-up 2 × 4 · BW + 22.5 kg", "Top hold 2 rounds × 4/arm", more = true |
| budget chips | 85, 45, 60, 75, 90+; selected 85 labelled "85 min" (90 - 5, F11, C49), shown first because it is not a standard value; source `calendar` |
| start label | "Start Session A" |
| week strip | `- v - * - x T` |

**GF-UX-03 Saturday 10 October 10:00 (`1791619200000`): REST HARD.** Session A finished Thu
(synthetic). `today.verdict = REST_HARD`, `restReasons = [REST_BEFORE {slot: test, when: tomorrow},
rule restDayBefore(TEST), scope all_gym]`. Expected: state `REST`, variant `HARD`, chips "Rest before
test tomorrow", no primary button, secondary Why and overflow "Log a session anyway", week strip
`- v - v - x T`.

**GF-UX-04 Sunday 11 October.** At 08:00 (`1791698400000`) N-TEST-DAY is posted: "Test day today 13:00 ·
weigh in before warming up". At 10:00 (`1791705600000`): state `PLANNED`, variant `TEST`, title "Test
day today 13:00", validity line "This test counts for your gates" (`testValid = true`: Session A on
Thursday was the clean session), start label "Log test day", secondary Postpone (`postponeAllowed`), no
budget chips. Variant **GF-UX-04b**: Session A was not logged, so `needsCleanSession` is true and the
challenge postponed the test (C36); the unmarked "testdag" event becomes a conflict: week strip Sunday
shows `!` (conflict wins over `T`), the Week row reads "Test postponed: no clean session yet" with
"Rename to session B" and "Keep".

**GF-UX-05 Tuesday 6 October 21:30: DONE.** Session C finished (synthetic values), the C event is linked
to it, `nextFixed` = A Thu 19:45. Expected: state `DONE`, title "Session C done · 68 min · 13 sets",
line "Next: Thu 8 Oct, Session A 19:45", "View summary".

**GF-UX-20 Template picker on Saturday 10 October.** Expected slot rows: "C · done Tue", "A · done Thu",
"Test · Sun 13:00 · not today (rest day before test)"; every family combination row carries "Not today:
rest day before test"; "Empty session" is enabled and starting it shows the red rule banner and logs
`rule_override {rule_id: restDayBefore(TEST) rule id from the definition, action: log_anyway}` (P10).

**GF-UX-22 Week strips (synthetic weekplan of GF-UX-01 to 05; the real-week strip is in GF-UX-27).**
Wed `- v o * - x T`; Thu (before A) `- v - * - x T`; Sat (A done)
`- v - v - x T`; Sun after the test is submitted `- v - v - x v` with Sunday's label "Sunday 11 October,
test day, done".

**GF-UX-25 Chip precedence beats weight.** Reasons `VOLUME_DEFICIT` 0.90, `PLANNED_CAL` 0.50,
`PROTECT_REST` 0.20, `SAFETY_PROTOCOL {protocol: Elbow protocol, day: 3, days: 14}` 0.10. Expected chips:
"Elbow protocol · day 3 of 14", "Pull rests for A tomorrow", "Planned 19:45" (SAFETY, CHALLENGE, USER;
the heaviest GENERAL reason is dropped).

**GF-UX-27 Wednesday 7 October 12:00, the real week: REST SOFT (inputs from ALGORITHMS_PLANNING section
21.9).** Inputs: no event today; `today.verdict = REST_SOFT`; `restReasons = [NEXT_FIXED {slot: A, at:
Thu 19:45} (CHALLENGE), BETTER_OTHER_DAY {type: Legs + push + rear delts, day: Fri} (GENERAL)]`; options
in the engine's order FULL 0.441 (~49 min), PUSH_LEGS 0.438 (~48 min), PULL_LEGS 0.274 (~47 min), UPPER
0.260, PUSH 0.128, LEGS 0.125, PULL -0.492; excluded `PROTECT_REST` (pull; lats, biceps, forearms;
Session A Thu 19:45) and `GAP_DAY` (upper back, light pull only); weekplan Mon PAST, Tue DONE, Wed
REST_SOFT, Thu CHALLENGE (with a legs add-on), Fri RECOMMENDED, Sat REST_HARD, Sun TEST.

| Output | Expected |
|---|---|
| state, variant | `REST`, `SOFT`; no primary Start button |
| chips | "A Thu 19:45", "Legs + push + rear delts fits better on Fri" (CHALLENGE before GENERAL) |
| not today | "Not today: Pull. Session A is tomorrow 19:45; lats, biceps and forearms are protected.", "Upper back: light pull only." |
| secondary | "Train anyway", which lists "Legs + push + rear delts ~49 min", "Legs + push ~48 min", "Legs + rear delts ~47 min" with the time chips 45, 60, 75 (selected, source `default`), 90+ |
| week strip | `- v - * o x T`, Wednesday outlined |
| Week tab | the rows of 10.2 (ALGORITHMS_PLANNING section 21.7) |

### 25.3 Set card (`ui.prefill`)

**GF-UX-06 Prefill, steps, snapping, deviation and layout.**

| Case | Input | Expected |
|---|---|---|
| A weighted pull-up set 1 | target BW + 22.5 kg × 4, `planned_source = challenge_rule` | values BW + 22.5 kg, 4 reps; source `engine_target`; secondary line from `load.breakdown` "20 + 2.5 on belt" |
| Step up / down from 22.5 | belt set | 25 / 20 |
| B weighted pull-up | 27.5 kg | up 30, down 25 |
| Negatives | 47.5 kg, breakdown input [20, 20, 5, 2.5] | "BW + 47.5 kg", "20 + 20 + 5 + 2.5"; up 50, down 45 |
| C weighted pull-up | 20 kg | "BW + 20 kg" |
| Keypad 23 | belt set | 22.5, `changed = true`, `REJECT`, line "Set to 22.5 kg (nearest you can load)" |
| Keypad 23.75 (tie) | belt set | 22.5 (the easier load) |
| Keypad 61 | belt set (max 60, max gap 2.5) | 60, changed |
| Keypad 63 | belt set | out of range: "Not loadable here (maximum 60 kg on the belt)" |
| A assisted pin | pin 40 lb (assist 24.64 kg, one-arm load 46.06 kg on the 0.01 grid) | "Pin 40 lb", "≈ 24.6 kg assist · one-arm load 46.1 kg (65 % BW)" (1 decimal, C54); harder 35, easier 45 |
| C assisted pin | pin 50 lb (29.18 / 41.52 kg) | "≈ 29.2 kg assist · one-arm load 41.5 kg (59 % BW)" |
| 90-degree hold pin | 35 lb (22.38 / 48.32 kg) | "≈ 22.4 kg assist · one-arm load 48.3 kg (68 % BW)" |
| Pin keypad 42 / 42.5 | pins 0-100 step 5 | 40 / 45 (tie goes to more assistance, C2) |
| Deviation: load up | target 22.5 × 4, draft 25 × 4 | fields [load up], direction `UP` |
| Deviation: reps down | draft 22.5 × 3 | [reps down], `DOWN` |
| Deviation: mixed | draft 25 × 3 | [load up, reps down], `DOWN` (safety first) |
| Deviation: post-log RIR | target RIR 2, chip 4 / chip 1 | `UP` / none |
| Deviation: hold range | 90-degree hold 6-8 s, logged 4.5 s / 5.0 s | `DOWN` (4.5 < 0.8 x 6 = 4.8) / none |
| RIR layout | 393 dp at 1.0 / 1.3 / 1.5; 360 dp at 1.0 | row (56.5 dp) / row / grid / grid (51.0 dp) |

**GF-UX-07 Unilateral side cap (assisted one-arm, Session A).** Target 3 reps/arm at pin 40 lb, target
RIR 1, side rule right <= left. Left logged 2 reps at RIR 0: left deviation `DOWN` (reps 2 < 3), post-log
RIR delta 1 (no RIR deviation), chips `too_hard, feeling_bad, too_tired, pain, grip_failure,
technique_breakdown` visible (the machine row offers no `torso_rotation` flag, C74) (the `harder` order of ALGORITHMS_PLANNING section 19.2). Right prefill 2 reps,
`side_cap_applied = true`, hint "Right ≤ left: 2 clean reps".
If the user raises the right side to 3: deviation field `side_rule` (UP), advisory line "Right above
left (program rule: right ≤ left)", logging not blocked.

**GF-UX-26 Challenge in-session rule with Undo (Session A, Thursday 8 October; D14, C46).** Inputs:
assisted one-arm pull-up, 3 pairs planned at pin 40 lb, target 3 reps/arm; rule `ins.A.oaa.calibrate`
(tag A) with the definition defaults `calLowReps` 2 and `pinDropLb` 5. Pair 1 logged L 2 / R 2 (the
minimum, 2, is at most 2). Expected: pairs 2 and 3 are planned at pin 45 lb with `planned_source =
challenge_rule` and prefilled with `prefill_source = engine_target`; the rest card and the cards of pairs
2 and 3 show "Rule: pin 40 -> 45 lb (easier) for the remaining sets · Undo"; one `challenge_rule_applied`
with `rule_id = ins.A.oaa.calibrate`, `rule_tag = A`, from 40 lb, to 45 lb, `sets_affected = 2`; no
suggestion card and no `suggestion_shown` (C46). Undo before pair 2, then the reason chip "Too easy":
pairs 2 and 3 return to pin 40 lb, the line reads "Rule undone (too easy)", the session exercise gets
`user_override = true` with `override_reason_code = too_easy`, one `challenge_rule_undone {rule_id:
ins.A.oaa.calibrate, reason_code: too_easy}`, and the rule does not fire again on this item in this
session (CHALLENGE_ENGINE GF-CE-24 tests the engine side). The notification's next-set text follows the
change and has no Undo action.

### 25.4 Timers

**GF-UX-08 Rest display and DST.**

| Case | Input | Expected |
|---|---|---|
| Countdown | running, total 180 000 ms, r = 138 000 | "2:18", bar 0.7667 |
| Last second | r = 1 | "0:01" |
| End | r = 0 | "+0:00" in advisory colour, bar hidden |
| Overtime | r = -23 000 / -23 999 | "+0:23" / "+0:23" |
| DST rest | start_wall `1792889940000` (02:59 CEST), start_elapsed 1 000 000, 180 s; now_elapsed 1 060 000, same boot | end_wall `1792890120000` (02:02 CET); display "2:00" |
| DST events | `rest_started` at `1792889940000`; `rest_ended` at `1792890150000` | `tz_offset_min` 120 and 60 |
| Session elapsed over DST | started `1792888200000` (02:30 CEST, first occurrence), now `1792892400000` (02:40 CET) | header "1:10:00" (not "0:10:00") |
| G3 alignment | set logged `1791482280000`, 180 s | end `1791482460000`; +15 then -15 return to it; -15 at 6 s left gives `1791482459000` (5 s minimum); cap `1791483180000` (ANDROID.md G3) |

**GF-UX-09 Sunday 25 October 2026 (DST end): Today and Week 43.** Inputs (synthetic weekplan, block 2
week 2 after a valid test on 11 October): an app-written (marked) B event Sun 25 Oct 11:00-12:30 CET
(`1792922400000`-`1792927800000`), slot B; `today.verdict = TRAIN`. At 09:00 CET (`1792915200000`):
state `PLANNED`, variant `CHALLENGE`, title "Gym today 11:00 · OAP Session B", budget chip "85 min"
(90 - 5), block line "OAP block 2 · week 2", week label "Week 43", strip cells Monday 19 to Sunday 25
October, `today_card_shown.tz_offset_min` = 60. N-HABIT for the daily hang fires at 17:15 CET =
`1792944900000` (ANDROID.md G8). Two `session_events` rows written at 02:30 local before the change
(`1792888200000`, offset 120) and at 02:30 local after it (`1792891800000`, offset 60) sort correctly by
`occurred_at` and are told apart by `tz_offset_min`.

**GF-UX-15 Hold timer cues and result prefill.**

| Case | Input | Expected |
|---|---|---|
| Straight-arm hold (A), prescribed 6 s, lead-in 5 s | t0 = 0 | LEAD_TICK at 2000, 3000, 4000 ms; GO at 5000; TICK at 10 000; TARGET_DOUBLE at 11 000; no later cues |
| Stop at go + 7400 ms | | `hold_timer_s` 7.4; prefill 6 s (target reached) |
| Stop at go + 4730 ms | step 0.5 s (target < 10 s) | 4.7 -> prefill 4.5 s |
| Tap at go + 300 ms | `STOP_GUARD_MS` 500 | ignored, still HOLDING |
| 90-degree hold range 6-8 s | | TICK at go + 5000 and at go + 6000 (range minimum), TARGET_DOUBLE at go + 8000 |
| Test-day one-arm hang L, max mode, previous best 15 s (29 Sep, informative) | | TICK every 5 s, TARGET_DOUBLE at go + 15 000 replacing that tick |
| Stop at go + 16 730 ms | step 1 s (15 >= 10) | 16.7 -> prefill 16 s |
| Auto-stop | no tap | stop at go + 300 000 ms, `via = auto_max` |

**GF-UX-19 Session notification content (Thursday, after set 1 of the weighted pull-up).** Rest running
(structure of ANDROID section 13.3, wording of 24.6): title "Rest · next: Weighted pull-up 2/2", text
"BW + 22.5 kg × 4", `when` `1791482460000`, countdown chronometer, actions in the order "-15 s", "Skip",
"+15 s" (the order of the rest card). At the end: no heads-up (D46); the ongoing notification switches to
overtime with title "Rest over · Set 2 of 2" and text "Weighted pull-up · BW + 22.5 kg × 4". Tapping it
opens the route `fitapp://session/current`.

**GF-UX-23 Debounce and input guard.** Taps on the RIR chip "2" at t = 0 and t = 250 ms: one set
logged, one `log_double_tap_dropped {control: rir_chip, gap_ms: 250}`. A tap at t = 320 ms on the place
where "-15 s" appears is ignored by the 500 ms input guard (no `rest_adjusted`); a tap at t = 600 ms is
applied.

### 25.5 Challenges dashboard (`ui.progress` gate rows)

**GF-UX-10 Gate to phase 2, Wednesday 7 October.** Inputs from `challenge.eca` (phase 1 exit gate of
`oap.challenge.v1.json`; values computed in decimal, C21/C22): latest valid test 2026-08-30 (BW 71.0 kg);
gate value `wpu_e1rm_added` with the class prior `k` = 30 (C59) = (71.0 + 26) x (1 + 2 / 30) - 71.0 =
32.4666... -> **+32.47 kg** (displayed +32.5 kg); x1.10 value = 97.0 x 1.10 - 71.0 = **+35.70 kg**;
threshold on the test's bodyweight 0.65 x 71.0 - 2.0 = 44.15 (not met, C62); forward threshold at BW(t)
70.7: 0.65 x 70.7 - 2.0 = 43.955 -> **+43.96 kg**; latest non-valid observation 2026-09-19 (3RM only):
(70.7 + 32.5) x (1 + 2 / 30) - 70.7 = **39.38** -> **+39.4 kg** displayed, x1.10 103.2 x 1.10 - 70.7 =
42.82 -> **+42.8 kg**; fixture extras (synthetic engine outputs): gate value 80 % range +30.9 to +33.8
kg, SSE-1 training estimate +40.8 kg (80 %: +37.3 to +44.4).

| Row | Expected text | Bar fraction | Met |
|---|---|---|---|
| Header | "Gate to phase 2 · 0 of 4 met" | | |
| e1RM title | "Weighted pull-up e1RM ≥ +43.96 kg (65 % of 70.7 kg - 2.0 kg)" | | |
| e1RM value | "+32.5 kg (k 30, class prior) · test 30 Aug · x1.10 rule +35.7 · 80 % range +30.9 to +33.8" | 0.7386 (32.47 / 43.96) | no |
| e1RM training line | "Training estimate +40.8 kg (80 %: +37.3 to +44.4)" | | |
| e1RM muted line | "Latest, not valid for gates (19 Sep, 3RM only): +39.4 kg (x1.10 +42.8)" | | |
| Hang L / R | "no valid value" (the 30 Aug hang values are flagged "old protocol, not comparable") | 0 / 0 | no |
| Hang muted line | "Latest, not valid for gates (29 Sep, not a test day): L 15 s · R 20 s" | | |
| 5 s negative L / R | "not tested" | 0 / 0 | no |
| Top hold L / R | "0.5 s of 8 s" / "1 s of 8 s" | 0.0625 / 0.125 | no |

### 25.6 Prompts, warnings, volume bars, reason chips

**GF-UX-11 Prompt plan for Session A, Thursday 8 October 19:45.** Inputs: template A1 requires the elbow
check; the OAP elbow pain rule is active; no pain report in 14 days; no prompt in reduced mode; planned
groups with planned credited sets (fixture): lats 5.5, upper_back 4.0, biceps 3.0, forearms 2.5; all
four had hard sets in Tuesday's Session C (48 h before, within 96 h).

| Step | Items | Taps used |
|---|---|---|
| Guarded (never dropped) | `elbow_check`, `joint_pain` | 2 |
| Priority 2 | `srpe` | 3 |
| Priority 3 | `readiness` | 4 |
| Priority 4 | `soreness(lats)`, `soreness(upper_back)` | 6 |
| Dropped for budget | `soreness(biceps)` (`prompt_skipped {cause: budget}`); `forearms` was never a candidate (`ui.prompts.sore_max` 3) | |

Expected sheet order (16.3): readiness, elbow check, soreness lats, soreness upper back. Post (Summary):
session effort, joint pain. Answer "2 mild" on the elbow check adds the symptom-kind chips (one extra
tap, not budgeted).

**GF-UX-12 Warning display on the Week tab, Wednesday 7 October 12:00.**

| Id | Rule | Severity | Entity | Magnitude | Dismissal | Expected surface |
|---|---|---|---|---|---|---|
| v1 | `targets.improve_low` | WARN | `group:quads` | 0.50 | none | list, advisory dot |
| v2 | `targets.improve_low` | STRONG | `group:chest` | 0.83 | none | **banner** with "Use suggested" |
| v3 | `warn.session_cap` | INFO | `group:chest` | 0.10 | none | list only; chest keeps the advisory dot (stronger marker wins) |
| v4 | `targets.improve_low` | WARN | `group:triceps` | 0.15 | none | list, advisory dot (below `ui.warndisplay.min_magnitude`) |
| v5 | `targets.improve_low` | WARN | `group:hamstrings` | 0.40 | 2026-09-20 at 0.35 | advisory dot only, snoozed out of banner and list (17 days < 28; 0.40 < 0.4375; D126) |
| v6 | `targets.improve_low` | WARN | `group:glutes` | 0.60 | 2026-09-20 at 0.40 | list, resurfaced (0.60 >= 0.50) |
| v7 | `rep.range_high` | WARN | `pref:leg_press` | 0.70 | use mine anyway | "your choice" marker, not listed |

Expected: banner v2; list order v2, v6, v1, v4, v3; "4 more notes".

**GF-UX-13 Volume bars, Wednesday 7 October (deload week, Balanced preset, lats covered by the
challenge).**

| Input group | Goal | Target | MRV | Done | Planned |
|---|---|---|---|---|---|
| chest | improve | 6 | 12 | 2 | 2 |
| side_delts | improve | 6 | 12 | 1 | 2 |
| quads | improve | 6 | 12 | 0 | 3 |
| hamstrings | improve | 6 | 10 | 0 | 0 |
| calves | maintain | 2 | 8 | 0 | 2 |
| abs | maintain | 2 | 2.5 | 3 | 0 |
| lats | covered | | | 9.5 | |
| abductors | skip | | | | |

| Expected row (in order) | Text | Fill done / planned | State (owner) | Flag (warnings of GF-UX-12) |
|---|---|---|---|---|
| hamstrings | "0 / 6" | 0 / 0 | DEFICIT (WARN, a snoozed warning still counts) | `!` advisory |
| side_delts | "1 (+2) / 6" | 0.1667 / 0.3333 | OK (no WarningEngine deficit) | none |
| quads | "0 (+3) / 6" | 0 / 0.5 | DEFICIT (WARN) | `!` advisory |
| chest | "2 (+2) / 6" | 0.3333 / 0.3334 | DEFICIT (STRONG) | `!` advisory |
| calves | "0 (+2) / 2" | 0 / 1.0 | OK | none |
| abs | "3 / 2" | 1.25 / 0 (MRV marker at 1.25) | OVER | `!` muted |
| lats | "covered by challenge" | | covered (no bar) | none |
| Skip line | "Not trained: abductors" | | | |

Order: improve rows by (done + planned) / target ascending (hamstrings 0, side_delts and quads 0.5 in
canonical group order, chest 0.67), then maintain rows (calves 1.0, abs 1.5), then covered rows, then the
skip line (ALGORITHMS_PLANNING section 19.4).

**GF-UX-14 Reason-chip orders.**

| Exercise (flags offered) | Context | Visible | Behind "More" |
|---|---|---|---|
| weighted pull-up (two arms, `grip_slip_before_last`) | harder | too_hard, feeling_bad, too_tired, pain, grip_failure, technique_breakdown | no_time, occupied, other |
| finger-assisted one-arm pull-up (unilateral pull, `torso_rotation`) | harder | too_hard, feeling_bad, too_tired, pain, grip_failure, torso_rotation | technique_breakdown, no_time, occupied, other |
| assisted one-arm pull-up on the machine (no flag offered) | harder | too_hard, feeling_bad, too_tired, pain, grip_failure, technique_breakdown | no_time, occupied, other |
| leg press (none) | harder | too_hard, feeling_bad, too_tired, pain, grip_failure, technique_breakdown | no_time, occupied, other |
| any | easier | too_easy, feeling_good, other | |
| any | skip (sheet) | no_time, occupied, pain, feeling_bad, too_tired, equipment_missing, other | |
| any | session_end | no_time (preselected), pain, other | |

Do later: order [warm-up done, A: assisted done, weighted pull-up current, top hold pending, 90-degree
hold pending]; "Do later" on the weighted pull-up moves it between the top hold and the 90-degree hold,
`defer_count` 1; a second "Do later" moves it after the 90-degree hold, `defer_count` 2, and Swap
becomes the primary action.

### 25.7 Formatting, telemetry, summary

**GF-UX-16 Number and date formatting with the phone locale forced to `nl-NL`.** 70.7 -> "70.7 kg";
20.0 -> "20 kg"; 1.25 -> "1.25 kg"; assist 24.6436948 (stored 24.64) -> "24.6 kg"; e1RM 39.38 -> "+39.4 kg";
fractional sets 9.5 -> "9.5", 12.0 -> "12"; ratio 0.6515 -> "65 %"; `parse("42,8")` = 42.8; 2026-10-07 ->
"Wed 7 Oct", ISO week "Week 41"; 19:45 -> "19:45"; rest 138 s -> "2:18"; overtime 23 s -> "+0:23";
session 1930 s -> "32:10", 3852 s -> "1:04:12"; holds 0.5 -> "0.5 s", 8.0 -> "8 s", 90 -> "1:30". These
agree with ANDROID.md G7, including assist kg with 1 decimal ("≈ 24.6 kg", C54).

**GF-UX-17 Telemetry envelope and payload bytes.** Session A, Thursday 8 October, weighted pull-up set
1 logged at `2026-10-08T17:58:00Z` with the chip "2", no edits. Fixture ids: session
`0199c3a0-0000-7000-8000-00000000a001`, session exercise `...a011`, set `...a111`, timer `...a211`.

```json
{"event_type":"set_logged","category":"logging","occurred_at":"2026-10-08T17:58:00Z","tz_offset_min":120,
 "screen":"session.live","session_id":"0199c3a0-0000-7000-8000-00000000a001","entity_type":"set",
 "entity_id":"0199c3a0-0000-7000-8000-00000000a111","module_id":"ui.prefill","module_version":"1.0.0",
 "ui_version":"1.0.0",
 "payload":{"chip_value":2,"completed_at":"2026-10-08T17:58:00Z","deviation_direction":"none",
  "deviation_fields":[],"input_method":"none","log_control":"rir_chip","ms_from_card_shown":41250,
  "ms_from_rest_end":23000,"prefill_source":"engine_target",
  "session_exercise_id":"0199c3a0-0000-7000-8000-00000000a011","set_id":"0199c3a0-0000-7000-8000-00000000a111",
  "set_index":1,"set_kind":"working","side":"both","side_cap_applied":false,"snapped":false,"taps":0}}
```

The next event is `rest_started` with payload `{"alarm_mode":"alarm_clock","duration_source":"challenge",
"planned_s":180,"purpose":"rest","set_id":"...a111","timer_id":"...a211"}` and the end instant of
GF-UX-08's G3 row. Assertions: the payload serialises to exactly these bytes (sorted keys, JCS); every
key is in section 20; the payload is under 8192 bytes; the session note "elleboog voelt raar" written in
the same session appears in no `session_events` payload (free-text scan over all events of the fixture).

**GF-UX-21 Session Summary after Session A (synthetic firings, rule ids from `oap.challenge.v1.json`).**
Inputs: `NextTimeLine` for `oaa` stays pin 40 lb (reason deload week, rule `prog.A.pin.gated`), `wpu`
stays BW + 22.5 kg (reason deload week, rule `prog.wpu.A`), `h90` stays pin 35 lb; top hold R best 1.5 s
(previous best 1.0 s). Expected: NEW BEST "Top hold R 1.5 s (was 1 s)" (gain 0.5 s >= `ui.progress.hold_pr_min_gain_s`);
NEXT TIME lines "Assisted one-arm pull-up: stays Pin 40 lb · deload week (prog.A.pin.gated)", "Weighted
pull-up: stays BW + 22.5 kg · deload week (prog.wpu.A)", "90-degree hold: stays Pin 35 lb · deload week".

### 25.8 Screens (Roborazzi) and accessibility

**GF-UX-18 Screenshot matrix.** Each screen state below is captured in three configurations, 393 x 873 dp
at font scale 1.0, 1.3 and 2.0 (dark only, D31); the two narrow configurations of 4.8 (360 x 800
dp at 1.0 and 1.3) are added for the Live Session states. This extends the reduced matrix of
4.8; ANDROID.md G14 is a subset of this list.

| # | Screen state | Fixture |
|---|---|---|
| 1 | Today, OPTIONAL CLOSE | GF-UX-01 |
| 1b | Today, REST SOFT (the real Wednesday) | GF-UX-27 |
| 2 | Today, PLANNED CHALLENGE | GF-UX-02 |
| 3 | Today, REST HARD | GF-UX-03 |
| 4 | Today, PLANNED TEST | GF-UX-04 |
| 5 | Today, DONE | GF-UX-05 |
| 6 | Today, IN_PROGRESS with mini-bar "Session A · 32:10 · Rest 1:42" | synthetic |
| 7 | Today and Live Session with the safety banner "Elbow protocol · day 3 of 14" | GF-UX-25 |
| 8 | Week 41 with volume bars and the STRONG banner | GF-UX-12, GF-UX-13 |
| 9 | Live Session set card: weighted pull-up set 2 of 2, BW + 22.5 kg × 4, grip flag | GF-UX-06 |
| 10 | Rest card 2:18 with an engine suggestion card | GF-UX-08 |
| 11 | Overtime: rest card gone, next set card at the top | GF-UX-08 |
| 12 | Unilateral assisted card, pin 40 lb, left active | GF-UX-07 |
| 13 | Hold card READY, HOLDING (00:07), RESULT | GF-UX-15 |
| 14 | Top-hold round entry | synthetic |
| 15 | Negative card, BW + 47.5 kg | GF-UX-06 |
| 16 | Session Summary | GF-UX-21 |
| 17 | Exercises list and leg press detail | synthetic |
| 18 | Challenges dashboard | GF-UX-10 |
| 19 | Test wizard: overview, assistance ladder, review | synthetic |
| 20 | Proposal item | synthetic |
| 21 | Why sheet for a program rule | synthetic |
| 22 | Pain sheet with elbow kinds | synthetic |
| 23 | Readiness sheet | GF-UX-11 |
| 24 | Swap sheet | GF-UX-14 |
| 25 | Keypad sheet with the snapping line | GF-UX-06 |
| 26 | You > Rest and alerts with one amber reliability row | synthetic |
| 27 | Progress chart, weighted pull-up, 12 weeks | synthetic |
| 28 | Onboarding: permissions (exact alarms) and equipment | synthetic |
| 29 | Live Session set card with the challenge rule line "Rule: pin 40 -> 45 lb (easier) for the remaining sets · Undo" (D14) | GF-UX-26 |
| 30 | Test wizard: unassisted 5 s negative step, left side (C65) | synthetic |

Assertions in every configuration: no text has visual overflow; the RIR row is a 2 x 3 grid exactly when
19.2 says so; no horizontal scroll; the Accessibility Test Framework reports no missing label, no target
below 48 dp and no text contrast below 4.5:1.

**GF-UX-24 Accessibility semantics.** For the GF-UX-06 card: RIR chip "2" has the name "Log set, 2 reps
in reserve"; the pin stepper has the state "Assistance pin 40 pounds, about 24.6 kilograms of help" and
the actions "Harder, pin 35 pounds" and "Easier, pin 45 pounds"; the rest countdown announces only at 60,
30 and 10 s left; the week strip cell for Saturday reads "Saturday 10 October, rest day, day before test".

### 25.9 Test classes

| Test class (package `dev.fitnessapp.app`) | Fixtures | Kind |
|---|---|---|
| `uidet.TodayCardGoldenTest` | GF-UX-01 to 05, 09, 20, 22, 25, 27 | JVM unit |
| `uidet.PrefillGoldenTest` | GF-UX-06, 07 | JVM unit |
| `uidet.GateRowsGoldenTest` | GF-UX-10 | JVM unit |
| `uidet.PromptPlanGoldenTest` | GF-UX-11 | JVM unit |
| `uidet.WarnDisplayGoldenTest` | GF-UX-12 | JVM unit |
| `uidet.VolumeBarsGoldenTest` | GF-UX-13 | JVM unit |
| `uidet.ReasonChipsGoldenTest` | GF-UX-14 | JVM unit |
| `uidet.SummaryNextTimeGoldenTest` | GF-UX-21 | JVM unit |
| `uidet.UiDeterminismTest` | all ui fixtures run twice, and once with shuffled input list order: identical outputs and `inputs_hash` | JVM unit |
| `timer.RestDisplayDstTest` | GF-UX-08 | JVM unit |
| `timer.HoldTimerScheduleTest` | GF-UX-15 | JVM unit (fake monotonic clock) |
| `format.UxNumberFormatTest` | GF-UX-16 | JVM unit |
| `telemetry.TelemetryPayloadGoldenTest` | GF-UX-17 | JVM unit |
| `notify.SessionNotificationContentTest` | GF-UX-19 | Robolectric |
| `ui.live.InputGuardTest` | GF-UX-23 | Compose UI test (Robolectric) |
| `ui.live.ChallengeRuleLineTest` | GF-UX-26 | Compose UI test (Robolectric) with a fake `challenge.eca` |
| `ui.A11ySemanticsTest` | GF-UX-24 | Compose UI test |
| `ui.GoldenScreensScreenshotTest` | GF-UX-18 | Roborazzi (Robolectric) |

---

## 26. Open issues

Items this document needs but DECISIONS.md does not decide, interpretations of a decision that the user
should confirm, and differences with the other specs (ALGORITHMS_PLANNING.md, ANDROID.md,
CHALLENGE_ENGINE.md, DATA_MODEL.md, the OAP definition) that must be aligned. Each row names the default
this document uses until it is resolved. None of them contradicts DECISIONS.md. Items closed by the
2026-10-07 decisions (D13-D16, F21-F27, C37-C65) or by the owning documents are kept for traceability
and marked "Resolved by ...".

| Id | Status | Issue | Default used in this document | Needs |
|---|---|---|---|---|
| OI-01 | Open | The phone model and Android version are unknown (D2). They decide whether Android 16 Live Updates exist (11.13.3) and which phone-maker battery instructions apply (8.6). | Live Update requested and silently ignored when unsupported; OEM texts from dontkillmyapp.com, verified on the phone at M1. | User: phone model and Android version. |
| OI-02 | Resolved by C65 | Test-day order: F10 does not list the unassisted 5 s one-arm negative that gate criterion 3 needs on a test day. | The wizard renders the order of the definition's test template, which includes the negative per arm after least assistance (14.9); P08 moves max reps to the end, P20 no longer changes the order (OAP_CHALLENGE OAP-OI-14). | User: the P08 decision in challenge setup (no open question for this document). |
| OI-03 | Resolved by D14 / C46 | In-session program rules tagged A were rendered as one-tap suggestions because of D10. | Challenge in-session rules apply automatically with "Rule: ... · Undo"; general items keep Apply / Keep suggestions (11.10). | — |
| OI-04 | Resolved by C63 | D9 "on every set" versus warm-ups logged with "Done". | D9 applies to working sets; warm-ups use Done with `rir_source = missing` (11.5). | — |
| OI-05 | Open | Soreness chips "No / Was, fine now / Yes" map to `never_sore`, `healed`, `still_sore` (E19); their mapping to the readiness scale is the `readiness.soreness_points` param, whose values are still open (DATA_MODEL E19; ALGORITHMS_PLANNING open issue on the soreness scale). | Labels as in 16.3, codes as in E19 (19.4). | Readiness spec owner, after about 8 weeks of answers. |
| OI-06 | Resolved by C53 | `today` had to output a verdict and the close call needed a relative margin. | Verdict `TRAIN / REST_SOFT / REST_HARD` from `today`, `ui.todaycard.close_rel` = 0.10 (19.1, 22.5); ALGORITHMS_PLANNING sections 9, 19.1 and 23.19 now say the same. | — |
| OI-07 | Resolved by C63 | Test-day entries use "Record"; a 3RM is stored with RIR 0. | As in 14.9 (`rir_source = protocol`). | — |
| OI-08 | Resolved by C54 | Platform controller constants outside the params JSON. | `PlatformConfig` (ANDROID section 25, including the hold-timer and display keys of 25.5); telemetry, accessibility and interaction constants of this document are also outside `params_hash`. | — |
| OI-09 | Resolved by F25 | Language of calendar titles the app writes. | Challenge events use the definition's title template (Dutch for OAP, switchable at setup); general sessions English labels; descriptions English (8.10, 10.4, 14.8). | — |
| OI-10 | Resolved by D159 | No "forgot password" in v1. | D151 had no password reset; since D159 every sign-in form of a build on the dedicated project offers a reset by emailed code (8.2). | — |
| OI-11 | Resolved by CHALLENGE_ENGINE §8.5 | What logging against a hard rule means for a challenge ("Log a session anyway", "Add anyway"). | A warning and a `rule_override` record; any further consequence is decided by the definition's rules (9.3, 11.12). | — |
| OI-12 | Resolved by C64 | Pain severity mapping Mild 2 / Moderate 5 / Sharp 8. | `ui.prompts.pain_severity_map` (16.2, 19.4). | — |
| OI-13 | Resolved by CHALLENGE_ENGINE §3.7 | Meaning of "Shortest lowering". | The minimum lowering time of the set in `ecc_s_actual` (11.7.5). | — |
| OI-14 | Resolved by CHALLENGE_ENGINE §6.4 | Deload transform of the top-hold rounds. | Rounds are halved and rounded up (3 -> 2) (11.7.4, GF-UX-02). | — |
| OI-15 | Resolved by D33 (Start chip) | The one-arm plank has a "Start" chip instead of quick-done, because its progression needs per-set seconds and the hip-rotation flag; the daily hang can be quick-done. | 9.6. | User confirmation. |
| OI-16 | Resolved by C41 | Params key casing. | Lower snake_case constant names (`ui.todaycard.close_rel`, 19.0); platform keys keep their ANDROID names. | — |
| OI-17 | Resolved by C39 | Event names had to be reconciled with the DATA_MODEL registry. | The DATA_MODEL section 9.8.1 registry is canonical; section 20 uses its names and keys (earlier names in 20.13). | — |
| OI-18 | Resolved by C55 / C54 | Rest column names, the rest formula, the adjust steps and the minimum timer differed between this document and ANDROID. | DATA_MODEL section 9.6.4 column names (11.8, 11.13.8, 19.8); taps ±15 s, long-press ±60 s, no timer below 10 s (ANDROID sections 12.3, 25.1); the `rest_before_s` estimate of 19.8, which ANDROID section 12.3 and DATA_MODEL section 9.6.4 reference. | — |
| OI-19 | Resolved by C54 | Threshold of the "Standard exact" alarm option. | 30 logged alarm-clock rests, revert window 20 (11.13.4, 15.7). | — |
| OI-20 | Resolved by C54 | Rest pre-warning in the background. | Only while the app UI is in the foreground (6.7, 11.13.4, 19.8). | — |
| OI-21 | Resolved by C54 | Notification channel ids, habit-reminder mechanism and copy. | The six channel ids of ANDROID section 13.1; habit reminders as ANDROID section 17 (no Done action); the wording of 24.6 ("Rest over"), which ANDROID section 13.1 leaves to this document (ANDROID 13.3's overtime example still reads "Rest done"; informational). | — |
| OI-22 | Resolved by C54 | `fitapp://` deep links. | Internal route names carried in an intent extra (3.4, ANDROID section 7.4); nothing is exported. | — |
| OI-23 | Resolved by C54 | Assist-kg decimals. | 1 decimal on screen, 0.01 kg stored (section 5). | — |
| OI-24 | Open (informational) | Rule ids of the draft definition (`upd.*`, `guard.gripSlip`, ...) differ from `oap.challenge.v1.json` (`ins.*`, `prog.gripSlip.lock`, `prog.A.pin.gated`, `data.test.loads`, `struct.block.rollover`, ...). | The UI renders ids and texts from the definition and never hardcodes them; wireframes and fixtures now use the v1 ids. | None. |
| OI-25 | Resolved by C62 | Gate threshold basis. | `met` on the test-day bodyweight and `thresholdAt(bw)` for the forward threshold, both exposed by CHALLENGE_ENGINE section 10.1 (14.2, 19.7.3). | — |
| OI-26 | Resolved by C37 | Calendar marker format. | `[fitapp:v1 <uuid> <slotKey>]` as the last description line (10.4). | — |
| OI-27 | Resolved by D33 (alarm-backed, ANDROID 12.3) | The warm-up row countdown should survive screen-off through `RestTimerController` with `purpose = interval`, which the ANDROID section 12.3 reducer does not support in v1 (ANDROID OI-27). | An in-app countdown that keeps the screen on and vibrates at zero only while the app is visible (11.7.6, 19.9). | ANDROID reducer support, or acceptance of the fallback; decided in M2 with the warm-up block (D25). |
| OI-28 | Resolved by C63 | No "Add a set" action. | Exercise menu "Add a set", logged as `override_applied {field: sets}` (11.12). | — |
| OI-29 | Resolved by CHALLENGE_ENGINE §4.9 and §4.11 | `manual.override` had no UI, and the pain-retraction format was undefined. | "Correct a value" in the dashboard menu writes `manual.override` (14.2); a retraction is a superseding `pain.reported` with `retracted: true` (20.11). | — |
| OI-30 | Resolved by C54 | The ANDROID idle prompt was missing from section 18. | N-IDLE on channel `app_status`, event `session_idle_prompted` (18). | — |
| OI-31 | Resolved by C63 | No threshold for the time-overrun line. | 10 min over the budget (`session.overrunLineMin`, 11.3). | — |
| OI-32 | Resolved by ANDROID §7.4 | N-PROGRAM, N-SAFETY and N-CELEBRATE needed a route to the Challenges dashboard. | `fitapp://challenge/<enrollment_id>` (3.4, 18). | — |
| OI-33 | Resolved by C4 (ALGORITHMS_PLANNING §19.6) | The `ui.progress` trend was an EWMA in an earlier owner draft, and the "added kg" axis used the current bodyweight. | The SSE-1 band and the per-set bodyweight snapshot (15.2, 19.7.1). | — |
| OI-34 | Resolved by C69 | ALGORITHMS_PLANNING section 19 lacked the UX display requests (prefill details, `substitute` context, elbow follow-up tap, best rules). | Adopted by the owner (19.2, 19.3, 19.4, 19.7.2). | — |
| OI-35 | Resolved by C66 | Whether eccentric (negative) sets are logged with RIR chips. | Lowering seconds plus the effort chips Max / Hard / OK / Easy, no RIR chip (11.7.5). | — |
| OI-36 | Open (new) | ALGORITHMS_PLANNING open issue OI-21: GF-UX-01 and the earlier Wednesday wireframes assumed a training day, while the owner's real-week engine output for Wednesday 7 October is REST soft with Friday recommended (its sections 21.7, 21.9). | GF-UX-01 is labelled synthetic; GF-UX-27 and the wireframes of 9.3 and 10.2 follow the owner's real week. | ALGORITHMS_PLANNING: close its OI-21. |
| OI-37 | Open (new) | The DATA_MODEL section 9.8.1 trigger note of `rest_prewarn` says "while the app or the service is in the foreground"; ANDROID section 12.4 and this document give the pre-warning only while the app UI is visible (C54 as read by ANDROID OI-30). | UI-visible only. | DATA_MODEL registry note alignment (or the user's confirmation, ANDROID OI-30). |

---

## 27. Implementation notes for Claude Code

### 27.1 Packages and files (consistent with ANDROID.md 27.1)

```
app/src/main/kotlin/dev/fitnessapp/app/
  uidet/                         # pure ui modules (specified in ALGORITHMS_PLANNING 19, display details in section 19); scanned by the :algo purity test
    UiResult.kt
    todaycard/TodayCardComposer.kt, ReasonTemplates.kt, BudgetChips.kt, WeekStrip.kt
    prefill/Prefill.kt, Steps.kt, Snap.kt, Deviation.kt, RirChipLayout.kt
    reasonchips/ReasonChips.kt, DoLater.kt
    prompts/PromptPlanner.kt, PromptState.kt
    volumebars/VolumeBars.kt
    warndisplay/WarnDisplay.kt, ScreenScopes.kt
    progress/ChartSeries.kt, PersonalBests.kt, GateRows.kt
    UiParams.kt                  # typed views of the ui.* params (lower snake_case keys, C41)
  timer/RestDisplay.kt (pure), hold/HoldTimerController.kt, hold/HoldCueSchedule.kt (pure); timer and hold constants come from PlatformConfig.kt (ANDROID 25)
  telemetry/TelemetryWriter.kt, EventDraft.kt, EventCatalog.kt (event types, categories, allowed keys), TelemetryConfig.kt
  ui/theme/, ui/components/ (Stepper.kt, RirChipRow.kt, FeltChipRow.kt, ReasonChipRow.kt, UndoSnackbar.kt, WhySheet.kt)
  ui/today/, ui/week/, ui/live/, ui/summary/, ui/exercises/, ui/challenges/, ui/testwizard/, ui/you/, ui/onboarding/, ui/sheets/
  ui/a11y/A11yConfig.kt, Announcer.kt
  format/Numbers.kt, format/Dates.kt  # decimal point always (D12)
app/src/main/res/values/strings.xml   # all copy (section 24); reason templates keyed by code
app/src/test/resources/fixtures/ux/   # GF-UX-*.json (section 25)
```

### 27.2 Order of work by milestone

| Milestone | UX work |
|---|---|
| M1 (logger) | design tokens and components (4, 6); Live Session with set card, RIR and felt chips, unilateral pairs, hold timer, reason chips, skip / do later / add / remove / reorder, rest timer and notification, Summary (without "Next time"), History, Exercises list and detail (preferences), equipment and permissions onboarding; `ui.prefill`, `ui.reasonchips`, `TelemetryWriter`, `RestDisplay`, `HoldCueSchedule`; fixtures GF-UX-06, 07, 08, 14, 15, 16, 17, 19, 23, 24 |
| M2 (challenge) | Challenges tab, dashboard and gate rows, rules and proposals, Correct a value, definition update, setup wizard with cutover, test-day wizard (including the unassisted negative, C65), Pain and Readiness sheets, home habits, calendar read and app-written challenge events, challenge in-session rules with "Rule: ... · Undo" (D14); `ui.prompts`, `ui.progress.gateRows`; fixtures GF-UX-04, 10, 11, 21, 26 |
| M3 (prescription) | targets on the set card from `rx`, suggestion cards (`autoreg`), Why sheet with traces, warnings display, "Repeat" on the session start (D49), the substitution offer for occupied, missing or unwanted exercises and the exercise detail's Alternatives, custom exercises (D27), Preferences: Sets and reps and RIR check sets (15.4); `ui.warndisplay`; fixture GF-UX-12 |
| M4 (planning) | Today card, Week tab, volume bars, Plan it, template picker, automatic session building (moved from M3 by D49), Preferences: Muscle goals and Sessions (15.4); `ui.todaycard`, `ui.volumebars`; fixtures GF-UX-01, 02, 03, 05, 09, 13, 20, 22, 25, 27 |
| M5 (review) | Progress charts and PRs (`ui.progress`), review bundle export, Transparency screen; full screenshot matrix GF-UX-18 |

### 27.3 Test names to create first

`uidet.PrefillGoldenTest`, `uidet.ReasonChipsGoldenTest`, `timer.RestDisplayDstTest`,
`timer.HoldTimerScheduleTest`, `format.UxNumberFormatTest`, `telemetry.TelemetryPayloadGoldenTest`,
`telemetry.NoFreeTextInPayloadsTest` (scans every event type of `EventCatalog` with fixture sessions that
contain notes), `telemetry.EventCatalogConsistencyTest` (every emitted type is in `EventCatalog`, every
category is one of the 14 DATA_MODEL values, every payload key is allowed), `ui.live.InputGuardTest`,
`ui.A11ySemanticsTest`, `ui.live.ChallengeRuleLineTest`, then `uidet.TodayCardGoldenTest`, `uidet.GateRowsGoldenTest`,
`uidet.PromptPlanGoldenTest`, `uidet.WarnDisplayGoldenTest`, `uidet.VolumeBarsGoldenTest`,
`uidet.SummaryNextTimeGoldenTest`, `uidet.UiDeterminismTest`, `notify.SessionNotificationContentTest`,
`ui.GoldenScreensScreenshotTest`.

### 27.4 Rules for every session that touches the UI

1. Never compute in the UI what an engine module owns (19.0): no e1RM, set credit, readiness, targets,
   rest durations, time estimates or warnings in `:app`.
2. Never hardcode challenge rule ids, texts, thresholds or test order; render them from the definition
   (OI-24). Never hardcode OAP logic in screens (D3).
3. Every user-visible string goes through `strings.xml` and the formatters; decimal point always (D12).
4. Every new or changed event is first added to the DATA_MODEL section 9.8.1 registry (canonical, C39),
   then to `EventCatalog`, section 20 of this document and `ui_version`; no free text in payloads, ever.
5. Every new logic constant of a ui module is registered in ALGORITHMS_PLANNING section 23.19 (C53); a
   new display constant goes into the constants paragraph of its module in section 19; a new timer,
   notification or reminder constant goes into ANDROID section 25 (`PlatformConfig`, C54). Each has a
   default, bounds, evidence grade and the data that tunes it.
6. Wireframes in this document are illustrative; the fixtures in section 25 are normative. When an
   engine spec publishes golden outputs for the same days, regenerate the UX fixture inputs from them.
7. Run the screenshot matrix (six configurations per state) before installing a build that changes a
   screen; at font scale 2.0 nothing may be truncated.
8. Before M1 code, check that the channel ids (ANDROID section 13.1), event names and payload keys
   (DATA_MODEL section 9.8.1), params keys (C41) and route names (ANDROID section 7.4) used in code match
   their owners, because they are hard to change after the first install.

---

## 28. Screens: Train together

Layout chosen on 2026-12-30: draft A, "One sentence", of three. What the feature does and why is in
[`TOGETHER.md`](TOGETHER.md) (D170-D174); this section owns the screens. Each subsection says whether it is built.

### 28.1 Rules for these screens

1. **One sentence, one button.** A visit is a sentence of normal words. The words that can change are tappable, and one
   docked button acts on the whole sentence. This is the rule of the Today card (9.1) carried over.
2. **The friend is named only where it matters.** The plan is one list of the user's own exercises. A second line appears
   only where the friend does something else.
3. **The user's own set card does not change** in the gym. Everything about the friend is one line above it.
4. **Two colours.** `accent` is the user and `friend` is the friend. `friend` is used for nothing else, and never means
   good, bad or done.
5. **The closeness mark** is two circles, one in each colour: overlapping (same exercise), touching (same equipment), a
   small gap (near each other) or a wide gap (apart). It always has a text or a content description beside it.
6. Nothing about the friend goes beyond what D170 (5) allows. No screen shows the friend's loads, reps, needs or reasons.

### 28.2 Friends (`you.friends`, `you.friends.add`)

Built. A row in Settings under Challenges, "Friends", with the number of friends or "Add a friend" as its line.

* The page lists each friend with their initial and name and a menu with "Remove". Removing asks once: "Remove Sanne?
  Visits you planned together are cancelled and leave your calendar. Sessions you already did stay." On the other
  person's phone those visits go as well, and what stands in their calendar becomes a session of their own. Without
  friends it says "Plan gym visits together. Your friend needs this app too. You add each other with a code, once."
  Docked button: "Add a friend".
* Above the friends stand the open and agreed visits: "Thursday at 18:00" with "With Sanne, 75 min", "Waiting for Sanne" or
  "Sanne waits for your answer". A tap opens the visit. With friends the docked buttons are "Plan a visit" (28.3) and, below
  it, "Add a friend".
* The list comes from the phone's own copy at once and is read from the server every time the page shows. Without a
  connection it stays as it is, without a message; removing then says "No connection. Check your internet and try again."
* **Add a friend** first asks "What should your friend see as your name?" when the account has no name, or one a friend
  cannot get (30 characters at most). Then it shows:
  * the QR code on a white card, dark on light with an empty border of four squares, because not every scanner reads it
    otherwise,
  * the code below it in two groups of four ("K7QM 2XRD") and "Let your friend scan this or type the code. It works once,
    until tomorrow 20:10.",
  * "Your friend sees you as Robin." with "Change", which goes back to the name. A new name makes a new code, because the
    code carries the name. Friends from before keep the name they were given,
  * "Share": the Android share sheet with a text that names the code, the way in the app and the date it ends, for somebody
    who reads it later.
* The code stays the same until it is used or has less than half an hour left, so a code that was sent keeps working when the
  page is opened again. While it is on the screen the app looks every three seconds whether somebody used it, and then says
  "Sanne is now your friend". A code that is gone without a new friend is replaced by a new one.
* Docked: **"Scan a code"** opens Google's scanner. It reads only the app's own QR codes: any other gives "This QR code is
  not a friend code. Scan the one on your friend's phone, under Add a friend." Until Google Play services has the scanner:
  "The scanner is not ready yet. Try again in a minute, or type the code." The person's own code keeps coming meanwhile.
* Docked: **"Type a code"** has eight boxes, a keyboard with only the 31 characters a code can have, and "Paste", which
  finds the code in a whole message. The keys are 52 dp high and narrower than the 48 dp of P4, because all characters
  have to be there at once; a wrong one is one tap to delete. The code is sent at the eighth character. A wrong, used or
  expired code gives one message, because the server does not say which it was: "This code does not work. Check it, or
  ask for a new one." The next character starts a new code. The person's own code gives "This is your own code. Enter
  the one on your friend's phone.", and after ten wrong ones "Too many wrong codes. Try again in an hour."
* A lost connection offers "Try again", which sends the same attempt: when the first one did arrive, the answer is still
  "Sanne is now your friend" and not a used code.
* Once somebody was added the page says "Sanne is now your friend" and "You can plan a gym visit together.", with "Done".
* Friends need a signed-in account. A local-only or moved phone (D152, D153) shows "Friends need an account, because your
  phones have to find each other." with "Create account or sign in", and a signed-out one (D155) "Sign in to see your friends
  and to train with them." with "Sign in".

### 28.3 The invite (`together.invite`)

Built. Entered from "With a friend" in the Change sheet (9.5), "Train with a friend" on a day in the Plan tab (10.9) and "Plan
a visit" on the friends page. Somebody without a friend yet gets "Add a friend" first; somebody without an account reads why
they need one (28.2). One page carries a visit from the invite until it is over; `UiVisit` decides what it says, and
`UiVisitTest` and `VisitScreensTest` hold every state below.

> Train with **Sanne** on **Thursday** at **18:00** for **75 min**.
> I would like **legs and push**.

* The bold words are buttons. Tapping one opens its choices in a tile below the sentence, and a choice changes the sentence:
  * the friends, and "Add a friend",
  * the days until the end of next week,
  * six start times, half an hour apart, around the user's usual time, and "Other time" in steps of a quarter of an hour,
  * 45, 60, 75 and 90 minutes,
  * the four parts. Any number can be ticked; none reads "I would like anything". "The app weighs this for both of you and
    tells you what it leaves out."
* It starts with the friend of the last visit, the day it was opened from (else the first day that can be chosen), the time of
  that day's gym event or the usual training time, and the length nearest to the default session length.
* **Days that cannot be chosen** are grey, with their reason below the days: "Sunday is your test day.", "Saturday is the rest
  day before your test." and "You already train with Tim on Monday."
* **On a day with a challenge session** a third sentence says "Session A stays.", "Session A moves to Saturday." or, when its
  week has no other day for it, "Session A is left out this week." Its bold word switches between staying and another
  session. The line below says what that means: "It stays as it is, and Sanne trains along with it." or "You do another
  session with Sanne." The visit cannot be shorter than a session that stays: shorter lengths are grey, "Session C takes 80
  min.", and the length in the sentence grows to the first one that fits. A session that was agreed as part of the visit is
  still there when the visit changes, also when it is too late that day for the app to suggest it by itself.
* On a day with a gym session of the user's own: "It takes the place of your own session on Thursday."
* When the challenge cannot be read, the page works without it and says so: "Your challenge could not be read, so its sessions
  and test day are not counted here."
* What the user has chosen and not sent yet is there again after Android has closed the app (3.4), unless the terms have changed
  in the meantime.
* Button: "Ask Sanne", with "Sanne can say yes or suggest something else." below it.
* While the friend has not answered, the sentence reads "You asked Sanne to train on Thursday at 18:00 for 75 min.", with
  the pill "Waiting for Sanne" and the buttons "Change the invite" and "Cancel the invite".
* The page looks every ten seconds whether something has changed. A button that got no answer from the server sends the same
  step again, so an invite never goes out twice. What the server refuses is said in words, for example "You two already have a
  visit or an invite on that day." or "Sanne changed it in the meantime. Look again."

### 28.4 The answer, and changing a visit

Built. The same sentence from the other side: "Sanne wants to train on **Thursday** at **18:00** for **75 min**. Sanne
would like legs. I would like **anything**."

* An invite that the friend changes before it is answered is still an invite, with the new terms.
* Untouched, the button is "Yes, train together". As soon as the day, time or length differs from the invite, it becomes
  "Suggest Saturday and 60 min". The wish is not part of the terms, so changing it does not change the button.
* When the invite is shorter than the user's challenge session, the sentence shows the longer length at once with "Session C
  takes 80 min, and Sanne asked for 60.", so the button is "Suggest 90 min". On a day the user cannot train, the page gives the
  reason of 28.3 and the button "Suggest another day", which opens the days.
* The other person then sees what changed: "Thursday at 18:00 for ~~75 min~~ **60 min**. The rest is fine for Sanne.", with
  "60 min is fine", "Suggest something else" and "Cancel the invite".
* "Not this time" closes the invite. The other person reads "Sanne can't make it on Thursday at 18:00." When their day and
  calendar have room, "Keep the time for me" plans a session of their own at that time.

**Agreed.** The page then says "You train with Sanne on Thursday at 18:00 for 75 min.", the user's wish, what happens to a
challenge session, and until there is a plan why: "Working out the best session for you two…", "The plan follows as soon as the
phone of Sanne is online.", "Nothing suits you both in 45 min. Suggest a longer visit, or change what you would like." or
"The app of Sanne is newer than yours. Update your app to see the plan." Buttons: "Change" and "Cancel the visit", which asks
once: "Sanne sees that you can't make it, and the session leaves your calendar." On the day of a challenge session that stays it
is "Sanne sees that you can't make it. Session C stays."

* **Change** opens the sentence again. The wish and the choice about the challenge session are the user's own, so "Save" is
  enough. Another day, time or length is a suggestion, and the agreed visit stands until the other says yes: "Until Sanne says
  yes, you train on Thursday at 18:00 for 75 min."
* While it waits, the one who asked has "Change it" and "Take it back". The other person has "60 min is fine", "Suggest
  something else" and "Keep it as it was".
* When the agreed day passes while a change still waits, there is nothing left to keep. The page then asks as it does for an
  invite, without a line about what holds until then, and the other person has "Not this time". A change that nobody answered
  in time is off the table, and what was agreed stands.
* When the friend cancels an agreed visit, the page says so and "Your own session stays in your calendar."
* A visit that is over keeps one sentence about how it ended, and "OK".

### 28.5 On Today and in Plan

Built. **Today.** Whatever waits for somebody has a line in a tile of its own above the notices (9.2). The tile never folds away,
because another person is waiting:

| Situation | Line | Action |
|---|---|---|
| The friend asks | "Sanne wants to train on Thursday at 18:00" | "Answer" |
| The friend suggests other terms | "Sanne suggests 60 min" | "Answer" |
| The user's invite has no answer yet | "You asked Sanne to train on Thursday at 18:00" | "Open" |
| The friend declined or cancelled, until the user has opened it | "Sanne can't make it on Thursday at 18:00" | "Open" |

An agreed visit is one of the coming sessions of the card (9.3) and a planned day in the week strip.

**Plan.** The visit is one block with the friend's initial, for its whole length. Its day sheet (10.9) shows the user's own
session with the pill "With Sanne": the exercises of a challenge session that stays, then those of the joint plan, or "The
plan for you two follows." "Open the visit" goes to its page. A tap on an empty spot of that day, or a session dropped there,
gives "You already train with Sanne that day." A challenge session can be dropped there: it then becomes part of the visit
(D171). The visit itself cannot be dragged, because its time is agreed with the friend.

**The day itself.** The card carries the visit, whatever the engine would have suggested, because two people have agreed on
it. It has the pill "Today 18:00", the session's name, "With Sanne · ~75 min", how much of it is together ("Together the
whole session." or "Together for 17 of 59 min, close for 22 more."), the user's exercises, the chips "Change" and "See the
plan", and the button "Start with Sanne".

* **The friend has begun.** The card gets the pill "Sanne has started" in `friend`.
* **After the agreed time** the pill reads "Planned 18:00, still open". A visit that nobody started stays open until the end
  of its day.
* **Without a plan** the card shows the user's own session for that time, with the reason there is none ("The plan follows as
  soon as the phone of Sanne is online.") and the chip "Open the visit". That session still belongs to the visit: the friend
  sees how far it is.
* **Another choice.** Whatever the user picks in Change (9.5) takes the card's place when there is no plan. Next to a plan it
  is a session of its own, and the tile "With Sanne" leads back.
* **What goes first.** A running session, a test day, the rest day before a test and a challenge that could not be read keep
  the card.
* **A visit of today that the card is not about** has a line in the tile above the notices, with "Open", for as long as the user
  has not begun it: "You train with Sanne today at 18:00.", or "…, but it is your test day." So does a second visit on the same
  day, which two friends can agree to at the same moment. The card is about the first of them, or about the one the user asked
  to start on its page.
* **The start.** The app looks at the server once more, for at most three seconds. When the visit changed a moment ago, nothing
  starts and the app says "The visit has just changed. Look at it before you start." More than an hour before the agreed time
  it asks "Start now?" first, because the start fixes the plan of both. Then come the questions of 16.3, and the user's own
  half of the plan is checked once more by what they answered.
* The page of the visit (28.4) has the same "Start with Sanne". It leads to Today, because every session starts there, and it
  goes before a choice the user had made for that day.

### 28.6 The joint plan (`together.plan`)

Built, as the page of a visit (28.4) once it has a plan. From top to bottom:

1. The session's name, and "With Sanne · 18:00 · 75 min".
2. On a day with a challenge session, a switch with "Session A" and "Another session". Only the person whose challenge it
   is sees it. The lines below say what the choice does, "Session A stays as it is, and Sanne trains along with it." or
   "Session A moves to Saturday.", and what the other one would bring: "With another session you would do 52 of 60 min
   together." The other plan is made only for this line and never leaves the phone. A challenge session that is longer than the
   agreed time cannot be chosen, and the page says how long it is.
3. Two lines, one in each colour, that run from the start to the end of the session. They touch while both do the same
   exercise and drift apart by the levels of 28.1. Below them the start and end time, and the sentence of 28.5. A change that
   lasts less than two minutes is not drawn.
4. What was left out: "You wished for pull. It is left out, because your challenge trains it already." The reason is only given
   for the user's own side, and only when the part is closed to them that day: its muscles are still recovering, the challenge
   needs them rested or trains them already, or there is no exercise for it that they can do. Everything else, and always the
   friend's side, reads "It did not fit the two of you this time."
5. The user's exercises in order, each with the closeness mark and its sets. Where the friend does something else for three
   minutes or more, a line in `friend` names it: "Sanne: cable crunch, same cable station". An exercise the friend made
   themself is "an exercise of their own" (D174).

### 28.7 In the gym

Built. The live session (11) gets one line above the set card, in `friendContainer`:

| Situation | Line |
|---|---|
| Same exercise or same equipment, the friend rests and the user does not | "Your turn" · "Sanne is resting after set 2" |
| The friend is on a set | "Sanne is doing set 1 now" · "Cable crunch, set 1 of 3" |
| The friend rests | "Sanne is resting after set 1" · "Cable crunch, set 1 of 3" |
| The friend warms up | "Sanne is warming up" · "Leg press" |
| The friend has not started | "Sanne has not started yet" · "You can begin on your own." |
| The friend has finished | "Sanne is done" · "Your own session goes on." |
| Nothing has been read yet | "With Sanne" · "Their progress shows here." |
| No connection for twenty seconds | "No connection to Sanne" · "Set 2 of bench press at 18:15. Your own session goes on." |
| Ten minutes without anything new from the friend's phone | "No news from Sanne" · the same |

The last two stand on `tile` with a crossed-out cloud, not in `friend`. The mark at the end of the line shows the closeness of
the two current exercises, and the line below the card ("Next Bulgarian split squat") has the mark of the next pair, as far
as the plan and what the friend changed can tell.

**The question.** When the friend swaps an exercise that the user still has to do, a sheet asks "Sanne swapped bench press for
the chest press machine" · "Do the same? It suits you as well.", with "Do the same" and "Keep bench press". When that exercise
does not suit the user, the app offers one on the same equipment: "You could do cable curl on the same cable station.", with
"Do cable curl". For a skip it is "Sanne skips leg extension" · "Skip it too?", with "Skip it too" and "Keep leg extension",
and skips that arrive together are one question.

* It comes up in the rest between two sets, or at once when its exercise is on the card and nothing has been entered for it;
  never during a hold, over another sheet or over the bar with Undo of the set that was just logged. The change from one side to
  the other is no rest. Taps in its first half second do nothing, because it comes up by itself. Closing it means "Keep".
* A yes does what the exercise menu does, with the same Undo (6.5, D176); skips together have one Undo. An exercise the user has
  done a set of by the time they answer is not skipped.
* The app answers "keep" by itself, without asking, when the user does the exercise for a challenge, has done a set of it, does
  not have it any more, or when there is nothing to offer.
* What the user changes is told to the friend once its Undo has gone, and never sooner than nine seconds. What they did because
  the friend did it is not passed on again, and is no sign that they dislike the exercise (ALGORITHMS_PLANNING 11.3).

### 28.8 Notifications

Built. Channel "Friends" (`friends`, HIGH). The app writes a notification itself, after it has read the visit with its own
sign-in (ANDROID 9.10).

| Id | When | Text | Tap opens |
|---|---|---|---|
| `N-INVITE` | A friend asks | "Sanne wants to train together" · "Thursday at 18:00 for 75 min" | The answer (28.4) |
| `N-TERMS` | Another proposal comes back | "Sanne suggests 60 min" · "Thursday at 18:00. Tap to answer." The title says what is different: the day, the time, the length, or all of it. For an invite that was not answered yet "Sanne changed the invite" · "Thursday at 19:00 for 75 min. Tap to answer." | The answer (28.4) |
| `N-AGREED` | The friend says yes | "Sanne said yes" · "Thursday at 18:00 for 75 min · Legs + push"; the name of the user's session when there is a plan | The visit, with the joint plan (28.6) |
| `N-KEPT` | The friend says no to a change of what was agreed | "Sanne keeps it as it was" · "You train on Thursday at 18:00 for 75 min." | The visit |
| `N-DECLINED` | The friend says no or cancels | "Sanne can't make it" · "Thursday at 18:00", and ". Your own session stays in your calendar." when the app had written one | The visit |
| `N-SWAP` | A swap or skip while the live session is not on the screen | "Sanne swapped an exercise" · the question of 28.7: "Sanne swapped bench press for the chest press machine. Do the same? It suits you as well." For skips "Sanne skips 2 exercises" | The live session, where the question waits |

* **Once.** Each step of the friend is told once. What a page has shown is not told again, and a visit that is on the screen
  gets no notification.
* **One per visit.** The next step takes the place of the one before. The user's own answer takes it away, and so does a friend
  who takes a proposal back.
* **It goes by itself** when it is no news any more: an invite or a proposal half an hour after the time it asks for, a yes at
  the end of the visit, a no at its start, and `N-SWAP` after ten minutes.
* `N-SWAP` only comes when the live session would ask the question of 28.7. The same question is not asked twice.
* Notifications that are off need no extra word here: Today already says so (7.4).
