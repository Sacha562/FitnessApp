# FitnessApp

Personal Android gym app (Kotlin + Jetpack Compose) with a deterministic recommendation engine, Supabase
sync and data-driven challenges. Start with [PLAN.md](PLAN.md); [docs/DECISIONS.md](docs/DECISIONS.md) is
the single source of truth for every decision. Rules for Claude Code sessions are in [CLAUDE.md](CLAUDE.md).

## Modules

| Module | What it is |
|--------|------------|
| `:algo` | Pure Kotlin JVM engine: no Android, no clock, no randomness, no IO (enforced by `AlgoPurityTest` and `verifyAlgoDependencies`). Bundled data under `algo/src/main/resources/fitness/` (params, reference data). |
| `:data` | Android library: Supabase client (publishable key, schema `fitness`), Keystore-encrypted session, sync (from M1). |
| `:app` | Android application (Compose). The debug menu runs the on-device determinism self-test. |
| `:sim` | JVM CLI: `golden` (run golden fixtures), `seedgen` (generate the reference/params seed SQL). |

## Build and install (Windows, PowerShell)

```powershell
.\gradlew.bat check                      # all tests, purity checks, lint
.\gradlew.bat :app:recordRoborazziDebug  # screenshot baselines in app/src/test/screenshots
.\gradlew.bat :app:installDebug          # install over Wi-Fi adb (phone must be connected)
.\gradlew.bat :sim:run --args="golden"   # golden fixtures through :algo on the JVM
```

`local.properties` (git-ignored) holds `sdk.dir`, `supabase.url`, `supabase.publishableKey` and, for push messages,
`firebase.projectId`, `firebase.appId` and `firebase.apiKey` (ANDROID.md 5.3; without them the app has no push). The
release signing properties live in `%USERPROFILE%\.gradle\gradle.properties` (`FITNESS_RELEASE_*`, ANDROID.md
5.4); `debug` and `release` are both signed with that key, and packaging fails clearly when it is missing.

Database migrations live in `supabase/migrations/` and are applied only through the Supabase MCP after
review (CLAUDE.md, DATA_MODEL.md 13). Never run `supabase db push` against the shared project.

## M0 log (2026-10-08)

**Toolchain**

| Item | Value |
|------|-------|
| JDK for Gradle | Temurin 21.0.12.1+1, portable zip in `%LOCALAPPDATA%\Programs\Temurin-21` (the quiet MSI needs admin rights); registered via `org.gradle.java.installations.paths` in the user `gradle.properties`. System Java 25 untouched. |
| Gradle | 9.8.1 wrapper, pinned SHA-256; daemon pinned to Java 21 (`gradle/gradle-daemon-jvm.properties`). |
| Android SDK | `C:\Users\sivuc\Android\Sdk` (not under AppData: the Claude desktop app is MSIX-packaged, and folders its tools create under `AppData\Local` are redirected into its private package cache). cmdline-tools 15859902 (sdkmanager 22.0), platform-tools 37.0.1, platforms android-36 and android-37, build-tools 36.0.0. |
| Library versions | AGP 9.4.1, Kotlin 2.4.21, KSP 2.3.12, Compose BOM 2026.09.00, supabase-kt 3.8.0 (Ktor 3.5.1), Room 2.8.5, Robolectric 4.17, Roborazzi 1.76.0 (full list in `gradle/libs.versions.toml`). |
| SDK levels | minSdk 26, compileSdk 37, targetSdk 36 (F23 as amended 2026-10-08). |

**Phone**: OnePlus CPH2747, Android 16 (API 36), build `CPH2747_16.0.10.500(EX01)`; paired over wireless
debugging. Application id `dev.fitnessapp` (confirmed before the first install).

**Release signing certificate** (not secret; check any APK with `apksigner verify --print-certs`):
`CN=FitnessApp, O=Personal, C=NL`, SHA-256
`2b:96:32:ee:71:09:09:aa:47:ee:c4:1f:bb:3b:c1:41:bc:37:72:32:81:22:f3:ca:40:4b:c9:ce:4c:74:6c:9f`.
Keystore: `%USERPROFILE%\.android-keystores\fitnessapp-release.jks`, backed up by the user.

**Supabase** (project `nuvjdvpqibqeyafzgaye`, shared with the chess app): migrations 001-007 applied via MCP
(005 in seven parts), exposed schemas `public, graphql_public, fitness`, advisors without new fitness
findings, RLS/LWW test in `supabase/tests/fitness_m0_rls_test.sql`, params 1.0.0 (621 keys, `params_hash`
`5ab49a05…77fd`) active, 51 module versions registered.

**Done-when checks**: `gradlew check` green; the app installs on the phone, signs in with the existing
account, passes the allowlist probe and round-trips the profile row; determinism self-test on ART passes
7/7 golden fixtures with the same hashes as the JVM.

## M1a log (2026-10-11)

**Builds**: debug builds signed with the release keystore (certificate above), installed over wireless or USB adb.
Unit tests: `:algo`, `:data`, `:app` green; lint clean.

**Supabase**: migrations 008-015 (M1a batch, checklist notes in `supabase/migrations/notes/`), 019 params 1.0.1 and
020 catalog 1.0.1 (data only). Live RLS suite after 020: `FITNESS_DB_TESTS_PASSED 56 (live)`, residue 0; probes
unchanged.

**Done-when checks**: a full session logged in airplane mode (2026-10-09) arrived complete after reconnecting
(session, exercise, three sets, events); the rest alarm fires on time with the screen off (below).

**On-device rest-timer checklist** (ANDROID 15.6; OnePlus CPH2747, Android 16, battery optimisation exempt, alarm
mode `alarm_clock`; T1-T8 run with the 20 s self-test, which uses the production timer path):

| # | Result | Evidence |
|---|--------|----------|
| T1 screen off | pass | fired 7 ms late, screen off (phone dozing), vibration felt |
| T2 forced Doze | pass | `deviceidle force-idle` (deep IDLE, battery unplugged over USB), fired 4 ms late, felt; state reverted |
| T3 Battery Saver | pass (user report) | not measured |
| T4 `am crash` | pass | fired 8 ms late in a fresh process, screen off, felt (the crash shows up as an `app_crash` event: test-induced) |
| T5 swipe from Recents | pass (user report) | not measured |
| T6 reboot | open | optional, not a done-when item |
| T7 `am force-stop` | pass (expected failure mode) | no alarm while stopped; on relaunch the timer was recovered as 9.1 s late with "Rest over", no stale countdown, no crash |
| T8 lock-screen actions | pass | +15/-15 change the end, Skip ends the rest; `notification_action` events logged (after the self-test cap fix) |
| T9, T10 denied permissions | open | |
| T11 Live Update | pass | countdown in the status-bar chip via `shortCriticalText` (OxygenOS ignores the chronometer) |
| T12 overnight idle | open | read from the first rest of the next session |
| T13 airplane-mode session | pass | 2026-10-09, outbox drained after reconnect |
| T14 determinism self-test | pass | 7/7 golden hashes equal on ART, engine 1.0.0 |
| T15-T17 | n/a | tone, habit reminders and calendar arrive with later milestones |

Real-session alarms (`rest_alarm_fired`): 7, 10 and 9 ms late, app in the foreground or foreground service.


## M1b log (2026-10-11)

**Builds**: debug builds installed over wireless adb. `gradlew check` green: 186 unit tests (`:algo` 74, `:data` 49,
`:app` 63), including the Room 1 -> 2 migration test (a fixture row in every v1 table) and the muscle-map Roborazzi
screenshots. On the phone Room migrated v1 -> v2 in place; the pre-migration backup is in `files/db-backups/`.

**Supabase**: migration 017 (`fitness_review`, 26 security-invoker views, no grants; checklist note in
`supabase/migrations/notes/20261011163142_fitness_017.md`). Live RLS suite `FITNESS_DB_TESTS_PASSED 76 (live)`,
local `89 (local)`, residue 0; advisors unchanged; probes P1-P3 unchanged, `fitness_review` never exposed.

**Done-when checks** (run over adb on the phone, verified read-only on Supabase):

| Check | Result | Evidence |
|-------|--------|----------|
| Correct a past session | pass | 2026-10-09 set 1 reps 8 -> 9: `set_logs` and `v_set_facts` showed 9 within 4 s, one `set_edited {field: reps}`; set back to 8 the same way. Delete set + Undo restored the set (`set_deleted`, `action_undone`). |
| Export your data | pass | `fitnessapp-export-2026-10-11.json.gz`, 22,362 bytes, 370 rows (353 synced, 17 local-only); canonical JSON, one user; the file's SHA-256 equals the synced `exports` row; `export_completed {rows: 370}`. |
| Review views return your sessions | pass | `v_session_summary` returns 2026-10-09 and 2026-10-11. `v_data_quality`: DQ06 x3 at first (the 2026-10-09 ab-crunch sets had no load), cleared by giving them a test load of 30 lb in History; DQ10 x2 remain (params snapshots arrive in M3). |

**Fixed during the phone checks**:
- A sync worker that cold-started the process ran before Supabase auth had loaded the stored session, showed "Sign
  in again to upload" and dropped the run; it now waits for the session (`SyncRemote.awaitAuthLoaded`).
- A write made while a sync run was active (for example the export record) waited for the next trigger, because its
  `KEEP` request was dropped; the run now drains the outbox before it ends, as ANDROID.md 9.3 specifies.
- Set edit sheet: a set logged without a load read "null (as logged)"; it now reads "No weight logged".
- Undo snackbars lasted 4 s; they now follow UX P6 (6 s, 10 s for session actions, longer when the accessibility
  timeout is longer). "Last export" counts calendar days ("today", "yesterday").
- Exercise detail: a preference change no longer shows an Undo snackbar (D30, your call during the checks).
- Dutch exercise names are shown and searched only when the phone language is Dutch (D12 updated, your call).
- Session detail quick check: one layout before and after the 24 h window ("Change" for effort and note, "Add pain",
  "Editable until ..."); the catalog list drops the Pattern filter (your calls, changelog 2026-10-11).
- Debug builds only: `DebugActivity --es action restore_set --es set_id <id>` restores a set deleted in History
  through the same code as Undo (used once when an Undo window ran out during the adb test).

## M2a log (2026-10-20)

**Builds**: `gradlew check` green: 304 unit tests (`:algo` 163, `:sim` 23, `:data` 50, `:app` 68). M2a changes no
screen and no database object (D32).

**Engine** (how it was built: CHALLENGE_ENGINE 16.1): FitExpr, the definition validator (stages 1 and 2, checks
V01-V18), the enrollment fold with tick synthesis and catch-up, the staged rule engine with audit rows, the
materializer with in-session rules and Undo, the week planner with today advice, the contract and the gate criteria.
`oap@1.0.0` validates with 43 rules and 9 review warnings (V14 listings and the P18 fallback, V07).

```powershell
.\gradlew.bat :sim:run --args="challenge validate docs/challenges/oap.challenge.v1.json"
.\gradlew.bat :sim:run --args="challenge simulate --persona all --out build/sim-out"
.\gradlew.bat :sim:test -PupdateGoldens   # rewrite the persona snapshots after a reviewed rule change
```

**Done-when checks**:

| Check | Result | Evidence |
|-------|--------|----------|
| GF-CE fixtures that need no app | pass | GF-CE-01..24b, 28 (postponement), 29-35, 37, 38, 39 in `:algo`; calendar fixtures 25-27 follow in M2b, 36 in M4. |
| Persona snapshots replay byte-identically | pass | 8 personas x proposals approved / declined, 26 weeks each, 16 snapshots in `fixtures/golden/challenge/`; two runs per test and a second JVM produce the same bytes. |
| Global invariants | pass | Every load loadable, no session on an all-gym blocked day, state vars within bounds, an audit row for every changed var, the incremental fold equals a full refold, one `day.tick` per date (also across 2026-10-25). |

**Found and fixed**:
- The validator rejected `struct.resume.interrupt`: `event.gapDays >= 1` compares Days with a plain number; the
  unpublished `oap@1.0.0` now says `1d`.
- The elbow persona showed every new pain report restarting the 14-day protocol, so P14's extension could never
  act; `safety.elbow.stop` now only enters injury from outside it, as OAP_CHALLENGE 4.1 describes.
- The long elbow scenario with the proposals declined showed a block rollover taking the mode out of injury while the
  pain persisted; the engine now keeps injury unless a safety rule ends it.
- Catch-up folded ticks one by one and lost the `test.due` of a test scheduled on `week.started`; it now folds the
  synthesized batch and synthesizes again only when the planned test moves.
- A rule whose actions resolved to nothing was audited as `applied`; it is now `no_effect`.
- An independent review of the engine against the spec found six bugs, now fixed with tests: "train now" ignored
  hard constraints on the tried slot; with P16 approved a right-arm-only rep did not pass the phase-3 gate; a late
  `resume` revived an abandoned or completed enrollment; a non-ASCII letter hung the FitExpr lexer; Undo of an
  in-session rule wiped a later rule's change; an amendment cycle hung the fold. Home habits for a day
  (`HabitPlanner`: skip, deload scale, injury mute, plank days, measure day) were missing and were added.

## M2b log (in progress, from 2026-10-20)

**Builds**: `gradlew test` green after M2b.6: 448 unit tests (`:algo` 224, `:sim` 60, `:data` 68, `:app` 96),
with the Roborazzi screenshots of the test-day cards (`app/src/test/screenshots/test_*.png`).
Room is at version 6 (v3 the challenge tables, v4 the local live plan, v5 the interval columns of `rest_timer`, v6 the
calendar: the synced `calendar_events` and the local `calendar_instance` cache and `calendar_link` table).
How each part was built: CHALLENGE_ENGINE 16.2.

**Steps**:

| Step | State | What is in it |
|------|-------|---------------|
| M2b.1 Storage and sync | built | `oap@1.0.0` published by migration 016 (applied after you saw it), the event codec, challenge tables with sync, refold, tick catch-up at start and in maintenance. |
| M2b.2 Challenges tab and setup wizard | built | The tab, the setup wizard (three steps since D35: overview with grip, starting point, first two weeks with Start; proposals at their recommendation), the dashboard (gate rows, rules, proposals, history, tests), Correct, pause, resume, abandon. |
| M2b.3 Challenge sessions | built | Today's challenge tile with the elbow check, materialized sessions, in-session rules with Undo, the alarm-backed warm-up row, the negative, top-hold round and finger cards, pain forwarding, the home habits (quick-done and the mini-session) and their reminders (off until the cutover). |
| M2b.4 Test day | built | The test-day wizard (UX 14.9, D36): validity at the start, one card per step in the template's order (weigh-in, warm-up, strength attempts, max reps, holds and the assistance ladder per side, yes / no attempts), the review against the previous valid test, Submit with `session.completed`, `test.completed` and the observations, and the recalculation report. Structured test protocols in `oap@1.1.0` (migration 023, engine 1.1.0, migration 024); the attempt card also serves phase 3's attempts block. Entry from the dashboard and Today. |
| M2b.5 Calendar | built (test calendar) | `calendar.classify` and `challenge.calendar` in `:algo` (marker, classifier, slot matching, write plan; ALGORITHMS_PLANNING 1.7 and GF-CE-25 to 28), Room v6 with `calendar_events` sync, the provider reader and the guarded executor, refresh at app start, on calendar changes, at 05:00 and after challenge changes, Adopt / Rename / Remove / Add to calendar, corrections per event or series, You → Calendars, the event sheet and the dashboard's This week status (D39), the calendar budget (C49) and the session link (C35). Writes went to the device-only test calendar until real writes were switched on at the cutover (2026-10-22); T17 passed on 2026-11-03. |
| M2b.6 Cutover | started 2026-10-22 | `oap@1.4.0` (migration 028: Pallof press in A, B, C; P28; P29 lighter week after the elbow protocol), engine 1.3.0 (setup decisions fold with the creation), setup's mid-program import (elbow protocol and start date, week of the program, block counts, earlier tests), debug `setup_draft` / `calendar_delete_test`, the Today banner opening the screen that fixes it. Test data wiped; the real enrollment runs (D40). Engine 1.7.0 corrected the earlier tests' per-arm values (D48). Todoist closed on 2026-10-30 (recurrence removed, the six tasks completed). Real calendar writes on since 2026-10-22, T17 passed on 2026-11-03 (M4 log). Open: the artifact frozen. The schedule editor stays deferred (the definition's times match). |

**M2b.6 cutover (2026-10-22, real data from here on)**: the 11 October test never happened (elbow complaint from 8 October,
pain-free since 12 October), so D40 imports the elbow protocol with the last pre-injury loads from the calendar. A phone
rehearsal with the draft pushed over adb showed the import ending on the setup day into the lighter week (A Fri: pin 50 lb,
2x4 +17.5 kg, no calibration negative; B Sun: 3x2 +22.5 kg, no negatives, Pallof press instead of the plank) and synced
`oap@1.4.0` with engine 1.3.0. Fixed on the way: the block-count field was missing (the count is read in a `let`), the earlier
tests had no units, the Pallof load showed "+11.34 kg", and the Today banner sent a notifications problem to Data & sync.
Then the test calendar was deleted, the app uninstalled (OxygenOS refuses `pm clear` over adb) and reinstalled, and the
server's test rows were deleted (0 left; equipment and preferences kept). The real enrollment was started by you at 69.9 kg;
the server has it in `extra_deload` with the re-entry flag, 29 decisions (P22 declined by you), the three earlier tests
counted for the gates, and the app's events only in the device test calendar (none in your Google calendar). Found after
Start: the setup dropped the earlier tests' per-arm values (fixed in `SetupImport` with a unit test).
Then D41 (2026-10-23): with 29 September counting for the gates, the next test would have compared against a test with
only a hang and no bodyweight; engine 1.4.0 (migration 029) keeps the newest gate-valid value per measurement as `pt`, so
19 September's 70.7 kg and +32.5 kg 3RM and 30 August's max reps stay the baseline. Your enrollment gets it on the next
refold.
Then D44 (2026-10-25): no rowing machine in the warm-up. `oap@1.5.0` (migration 031) drops it; engine 1.6.0 folds
`definition.migrated`, so the running enrollment moves to 1.5.0 when you tap "Update available" in the dashboard menu
and confirm the preview (this and next week's sessions, item by item).
Then D48 (2026-10-25): the server still lacked the earlier tests' per-arm values, because the `SetupImport` fix only helps
a new setup. Engine 1.7.0 (`challenge.enrollment` 1.4.0, migration 035) accepts a second `enrollment.created` that
supersedes the first and changes only the imported earlier tests. On 2026-10-26 the debug action `amend_import` sent it
from the phone with 30 August's hang 3 / 8 s, top hold 0.5 / 1 s and least assistance pin 35 / 35 lb, and 29 September's
hang 15 / 20 s. The server's baseline now holds them (the hang from 29 September, the other two from 30 August), with the
loads unchanged and the phone's state hash equal to the server's.

**M2b.5 phone checks (2026-10-22, test calendar, invented events)**: with calendar access granted, the app read your
main calendar (read-only) and the new "FitnessApp TEST" calendar. Chess and other appointments read as busy, the two
"Gym — ... na elleboog" events as planned gym sessions, and your hand-made "Gym — sessie C in elleboogvorm" on Wednesday
matched slot C (1.0), so nothing was added for it. The app added the test enrollment's remaining sessions of this week and
next to the test calendar only (Dutch titles, English exercise lines, the human line and the marker last), and a second
refresh changed nothing. Edits in the test calendar gave the expected states: a moved event kept its new time (`user_moved`),
a retitled one was no longer updated (`user_edited`), one without its marker was left alone and not offered for adoption
(`released`), a deleted one was not re-created and offered "Add to calendar" (`user_deleted`). An unmarked "testdag" event
was offered for Adopt, adopted, and then rewritten by the app with its own title and lines while keeping its time. Pausing
deleted the two unmodified future events and asked "Remove?" for the moved and the edited one; resuming added the test days
back without duplicates. The rows reached the server (`calendar_events`, `calendar_*` telemetry) without a rejected upload.
Found and fixed: the provider refuses a selection on `events/<id>` (Adopt failed with `provider_error`), so every guard now
selects `_id = ?` on `events` (ANDROID 16.7); the synced rows' `write_state` and `attention` were only written when a link
changed, so new events stayed `none` and a released event drifted back to `unmarked_needs_adopt` (now written on every
refresh). The screens, checked with you after unlocking: You → Calendars (main and test calendar first, the other 12 under "More
calendars"), the event sheet with a correction applied and removed, and the dashboard's This week row ("in calendar",
"moved by you"). Fixed there: the event sheet's chip rows overflowed (now wrapping, sheet fully open), long titles were cut
to one line, "Marker removed" and "Session Test" wording, and "Next test" showed the due date (Thu) while the plan placed
the test on Fri 17:30 (the card and the dashboard now show the planned day and time). Not covered on the phone:
real-calendar writes (covered by T17's primary-calendar half, closed on 2026-11-03, M4 log) and the C36 rename prompt
(unit tests only).

**M2b.4 phone checks (2026-10-21, invented values)**: two full test days from the dashboard, each ending in
`test.completed` and the report: one after "Start with a test week", one after "Enter my numbers" with "I'm
mid-program" (test pending). The elbow check before Start, the weigh-in, the warm-up, three 3RM attempts with the
protocol's +2.5 kg step and the challenge rest, holds with the stopwatch and typed values, the ladder from the A pin
+ 10 lb in -5 lb steps (P21, D36), yes / no negatives, max reps, the review and the report; resuming after the app was
reinstalled mid-test; the second test's 19 sets, 15 observations, both events and the rule audit synced without a
rejected row. Found on the phone and fixed: a logged attempt marked the step done (steps now finish only by Next or
Skip), the weigh-in could finish the warm-up step instead (a race), bodyweight rows carried no load point and ladder
points used the test weigh-in instead of the session's bodyweight (the server rejected them), the ladder stepper ran
backwards, the 0.25 kg belt steps needed a typed value (tap the value), and the rule log rejected the `D` tag
(migration 025). Not covered on the phone: phase 3's attempts block (needs phase 3).
These checks found that a challenge started with "Start with a test week" or "Enter my numbers" kept `e1rmAdded`
and `anchorFraction` empty, so the first test set the pins but not the weighted pull-up loads. Fixed by D37
(`oap@1.2.0`, migration 026): the gate e1RM comes from the entered 3RM, the first valid test fills every empty load
(session C at 5 reps with 2 in reserve on the personal curve), and the setup's facts carry the weighted pull-up's `k`
(the creation's `userK` lacked the grip-dependent exercise). The `test_week_start` persona proves it in `:sim`. D38
(`oap@1.3.0`, engine 1.2.0, migration 027): the test may fall on any day and comes first while there are no loads, so a
test-week start tests on day one and C and A follow with real loads; rest days stay. Checked on the phone on 2026-10-22: a
test-week start set every load in its first test, a numbers start recalculated them on the curve with the 3RM ramp, and
the new test-week setup plans the test today before session A.

**Phone checks (2026-10-20/21, OnePlus CPH2747, Android 16, test data)**: the setup wizard with the import and
all 27 proposals, the dashboard, pause (Holiday, Illness) and resume, abandon, sync of the enrollment and its events to
the server, the Today tile and the elbow check, session C from the warm-up row (interval, notification, Done early)
through the assisted-machine sets with the challenge rest, Finish with `session.completed`, the plank mini-session with
the hip-rotation notice and `habit.completed`, the hang's quick-done with Undo, and the habit reminders' alarms. Found
on the phone and fixed:
- At every start the definition failed to load (Android's ICU regex rejects an unescaped `}`), so the Challenges tab
  was empty; `RegexPortabilityTest` now guards every regex literal.
- Challenge warm-up items never completed (warm-up sets did not count toward their planned sets).
- The dashboard kept the first fold's status after a pause or abandon (a nested `collect`).
- The rest timer used REST-1 instead of the challenge row's `rest_s`.
- Habit reminders: OxygenOS deferred `setExactAndAllowWhileIdle` alarms by up to 1 h; they now arm in two stages
  (a pre-alarm 15 min ahead, then the alarm clock), measured to fire 10 ms late; every recompute re-arms after a
  reboot, update or force stop.
- A rep range had no target (dips 8-10), the wizard review showed "Top hold 3×", the cutover checkbox's label did not
  toggle it, Today showed "00:16:38.240", an Undo that vanished let the next tap open the habit, planks warned about
  an uncalibrated machine, the "Up next" line read "— 20 s", the finish sheet hid its button under the gesture bar,
  and the summary listed warm-up items as "No working sets".

## M3 log (in progress, from 2026-10-27)

D49 fixed the scope: M3 prescribes the exercises you pick, and automatic session building moves to M4.

**M3.1 (2026-10-27)**: the estimators `fatigue`, `rcm`, `rircal`, `sse` and `hold` in `:algo`, with the 15 golden
fixtures of ALGORITHMS Part D. Every worked example of B4-B8 reproduces (GF-SSE-02's 107.65 is 107.655, so 107.66 on
the KG grid).

**M3.2 (2026-10-27)**: Room v7 with `params_snapshots`, `recommendations` and `exercise_model_state` (push-only), the
L8 replay of every finished session, the challenge's `userK` from the cached RCM-1 state, and the e1RM trend on the
exercise detail. Phone checks (OnePlus CPH2747, real data): the update from `0.0.76+91641dc` to `0.0.80+ebc5170`
migrated Room 6 -> 7 with the data kept; at the first start the runner replayed your two finished sessions (session B
of 23 October, the legs session of 24 October) into 14 snapshots (12 RCM-1 fits, 2 SSE-1 sessions) and 22 estimator
states, and all of them reached the server with the params snapshot (`fitness_review.v_set_estimates` lists every
set). The weighted chin-up keeps `k` 30 (no informative window yet, no pooled value in its class), so the OAP gate and
loads are unchanged; the squat's own window gave `k` 37.5 and the leg curl's 32.7, which the leg extension and calf
raise take as the pooled lower-isolation value. The on-device determinism self-test passed 22/22 with the JVM hashes
(the 15 estimator fixtures included). The back squat's detail shows "Estimated 1RM 54.5 kg (51.2 kg to 58 kg)" with its
band above the 24 October row.

**M3.6 (2026-10-28, D53)**: `pref`, `injury`, the `elig` hard filters and `substitute` in `:algo` (the ALGORITHMS_PLANNING
22.3 rankings regenerated on catalog 1.0.1: leg press occupied gives hack squat 0.934, goblet squat 0.857, Bulgarian split
squat 0.848; machine chest press gives dumbbell bench 0.934, push-up 0.920, decline dumbbell press 0.919). In the app:
Swap in the Occupied sheet and the exercise menu (with Undo), "Do {k} now, come back after", the exercise detail's
Alternatives and "Apply to similar", the "Lower your preference?" prompt on the summary, and custom exercises (Room v10,
`exercises` and `exercise_stimulus` synced; the five-step form; the catalog's Custom filter). No server migration and no
engine bump: the modules start at 1.0.0. D54 (after the first install): form fixes and the `core_rotation` pattern
with catalog 1.0.2 (migration 040). Phone checks on `0.0.103+d2379f6` (OnePlus CPH2747, driven over adb, nothing saved):
Room 9 -> 10 kept the data (4 sessions, 69 sets); 160 exercises; the Custom filter; step 1 with one Squat, Core rotation
and "Cardio (bike, rower)" and Next docked; step 2's equipment preselected for knee extension, Squat + Machine copied
from the hack squat, the grouped gym equipment with the prototype's cable station preselected; step 3's "Adjust
muscles" opening Advanced; step 4 with one name field; the leg extension's five Alternatives opening their detail.
Open: Swap in a live session, "Apply to similar", saving a custom exercise and the summary prompt (they write real data).

## M4 log (2026-10-29 to 2026-11-11)

D55 fixed the scope and the order: session building first, then the planner and Today, then the Week tab.

**M4.1 (2026-10-29)**: the pure `:algo` modules `safety` (one `SafetyState` from pain reports, pain clears and the
challenge's safety modes), `setcredit` (per-set FS, Vhyp, strength credit, fatigue, tissue and systemic load; the week
account; the contract coverage from the materialized challenge rows with the definition's `creditRir`), `readiness`,
`targets` (goals and the 5.6 presets in `fitness/presets/goal-presets-1.0.0.json`, the ramp and the reactive triggers at
the week close, the deload policy synced to the challenge, re-entry, the utility `U`) and `runs`. The module tests of
ALGORITHMS_PLANNING 2.7, 3.7, 4.7, 5.8 and 6.7 pass with the spec's numbers; `weightedChinupRir2` uses the spec's
coefficients because catalog 1.0.2 gives the weighted chin-up biceps 0.75, not 0.5. Five new golden fixtures:
GF-W41-ACCOUNTING, GF-W41-READINESS and GF-W41-TARGETS (F-W41 rebuilt on catalog 1.0.2 per D55: the historical week
without the Pallof press and without the test day's measurement sets), GF-DST-W43-READINESS (R 0.5654 after 25 h) and
GF-DST-W43-WEEK. The W41 targets match 21.3 exactly (124 Vhyp for the general engine, deload 0.5 and RIR + 2, abs met by
the challenge). The W41 accounting and readiness match 21.4 for lats, abs, grip and G; biceps, forearms, rear delts and
the elbow channel differ by the catalog's chin-up and joint-stress values and the fixture's prehab rows (face pull,
pronation/supination). Choices where the spec is open, all inside the modules: a fractional imputed RIR indexes the C6
tables at its nearest integer; re-entry counts the sessions after the most recent gap from the dates that trained the
group (the start of the history counts as a gap); the long-run threshold is the classifier's
`calendar.classify.run_long_minutes` (the one 75-minute key); a challenge mode's joint flag has no end and wins a tie of
severity. No app change, no params change and no engine bump: the modules start at 1.0.0 and the app does not call them
until M4.2.

**M4.2 (2026-10-29, phone checks closed 2026-10-30)**: goals, session settings, prompts and this week's volume. Room v11 adds
`muscle_goals` (synced LWW, UUIDv5 per group, pushed after `rep_preferences`); the server table, the profile columns and
`wellness_logs` already existed (migrations 010, 013), so there is no server migration. You → Preferences gains Muscle
goals (the four presets, Improve / Maintain / Skip and Focus per group, the resulting weekly target from `targets`,
groups the OAP owns shown as covered) and Sessions (training experience, age, maximum visits, default length,
changeover, usual training times, running priority, supersets, and the RIR check sets moved there); every change logs
`goal_changed` or `settings_changed`. Today shows "Set your goals" until the goals are saved. `ui.prompts` and
`ui.volumebars` are pure `uidet` functions with their spec tests (GF-UX-11, GF-UX-13, friPrompts, thuPromptsBudget,
elbowNeverReducedWithOap, painGuard, elbowFollowUpOutsideBudget, coveredRowNoBar, deloadUsesEffectiveTarget, sortOrder).
The readiness sheet replaces the elbow-only dialog before challenge sessions and also opens before general sessions
(Start and Repeat): readiness, elbow check and up to three soreness rows, written as `wellness_logs` with the
`prompt_*` events. The Summary's quick check shows only the post prompts the plan keeps. You → Prompts has the
switches (the elbow check and the pain prompt locked while the OAP pain rule is active or within 14 days of a pain
report) and the adaptive state with Reset. The adaptive state is folded from the `prompt_*` events each time, so no
`prompt_state` table exists. The Week tab arrives with the week's header, the runs from the classified calendar and the
volume bars: done Vhyp from the logged sets (`setcredit`), committed Vhyp of the OAP sessions and habits still ahead
(the challenge coverage with the definition's credit RIR), targets with the OAP's owned groups and deload week, WE-V1
for the DEFICIT state, and a row sheet with the per-exercise contributions and the target's Why. Choices where the spec
leaves room: when a template requires the elbow check, the sheet's Start waits for that one answer (the dialog it
replaces did the same, as CHALLENGE_ENGINE requires; UX 16.3 now says so); the target ramp starts at the base target until the week
close is stored (M4.5); the "Worse" readiness suggestion card (REASON-1) and the WE-V7 all-skip note are not built yet.
No params change and no engine bump: the modules run at their 1.0.0 registry versions. Tests: `:algo` 444, `:data` 92,
`:app` 119, `:sim` 60, all green; the APK assembles. Phone, 2026-10-29: Today card, Week header, Preferences goals
and sessions, You > Prompts locks, and both readiness sheets (general optional; OAP with Start waiting for the elbow
answer, soreness for forearms and lats) checked without saving. Closed on 2026-10-30 (`0.0.116+b8a3c81`, real data,
nothing saved): the volume bars of week 44 with the saved custom goals (deload halving, planned in brackets, the `!`
on rear delts, side delts and upper back, lats, biceps and forearms "covered by challenge" without a bar) and the rear
delts row sheet (the target's Why, the WE-V1 text, done and planned contributions); the Summary prompts by the 29
October session, which wrote its readiness and elbow check before and its sRPE after (session-linked, except the
elbow check, which is the enrollment's day check). The row sheet's two citations of the same Pelland study now both
read 2026. The check led to D61: WE-V1 is not raised while the week's DeloadPolicy is active (`warnings@1.1.0`,
ENGINE_VERSION 1.10.0, migration 042, GF-WE-08), so a deload week shows no `!` on its halved targets (checked on
`0.0.118+9e45a08`: no `!` on week 44's rows, the rear delts sheet without the WE-V1 text).

**M4.3 (2026-10-29)**: the session-building engine in `:algo`. `time` (TIME-1: work per set for reps, eccentric reps,
holds, attempts and unilateral pairs, the warm-up per block kind, the session budget from a chip, the calendar or the
default, the allocator's dose estimator, the C49 add-on capacity, UI-02 trimming with the short version, the EWMA
calibration), `allocator` (the per-group FS of one candidate session or add-on: remaining targets over the
opportunities, readiness, caps, indirect credit, the gap-day tag caps, the time fit by utility per minute, the deload and
re-entry transforms, the add-on's set cap, the label and the projected dose), the `elig` necessity gate (C26 unlocks
with `ONLY_OPTION`, coverage gaps), group availability and C50's `onlyIfGoalsAsk` from the goals, `select` (SEL-1's
objective, beam search, set tuning, time fit) and `order` (ORD-1's key, the pre-fatigue, grip and same-station fix-ups,
supersets with REST-1's rests). The allocator reproduces 21.8 exactly on the prototype inputs: Friday's `alloc`,
`normal` (74.8 min) and `direct` (49.6 min), the Thursday add-on (32.5 -> 13.8 min, leg press 2 and seated leg curl 2)
and the Wednesday train-anyway block (74.6 -> 48.6 min); SEL-1 reproduces the 22.2 push day and its chest-press-occupied
variant exactly. The seed's 160 rows squeezed calves, abductors and lateral raises out of SEL-1's top-25 candidate cut,
so D56 (user) takes each target group's two best direct trainers first (`select.per_group_k`, params 1.0.3); with it the
22.1 legs day covers every target (leg press 4 with the calf press chained, single-leg RDL 2, Bulgarian split squat 2,
seated leg curl 4, hip abduction 2). Ten new golden fixtures, regenerated on catalog 1.0.2 and chained from the frozen M4.1
accounting and readiness (OI-16): GF-W41-ALLOC-FRI, GF-W41-ADDON-THU, GF-W41-SELECT-FRI, GF-W41-SELECT-WED and GF-SEL-*
(legs, push and their four variants). Choices where the spec is open: the gap-day tag cap also takes half sets from the
groups that credit the rule groups indirectly (rear delts for upper back); ORD-1 chains and pairs only on equipment of
category `station`, so dumbbells do not chain; pre-fatigue wins over chaining; SEL-1 times an exercise with the caller's
reps (default 10, the middle of RX-1's default range) and REST-1's class base. No app change and no engine bump: the
modules start at 1.0.0 and the app calls them from M4.4. Tests: `:algo` 495, `:app` 119, `:sim` 60, all green.

**M4.4 (2026-10-30, D62, phone checks closed 2026-11-11 except the add-on family chip and the in-session trim)**: building a session in the app. Today's "Start session" opens the New
session sheet: the eight types of ALGORITHMS_PLANNING 0.3 as chips (a type the allocator can give nothing today is
disabled with its reason), the time chips of UX 9.4 (a calendar chip from today's classified general gym event, then
45, 60, 75 and 90+ = `today.max_budget_min`, the default length preselected), and a live preview of the build: the
exercises in ORD-1 order with their sets, the estimated minutes and the trim line ("To fit 60 min: 1 set fewer on
lateral raise; calf raise left out."), with "Empty session" and "Repeat a session" at the bottom. The build is the pure
`Building` pipeline in `:algo` (`allocator`, the `elig` pool and necessity gate, `select` with `order` inside, then
UI-02 trimming of the whole block, since SEL-1 may run over by `select.overrun_cap`), fed by `SessionBuild` in the app
(this week's targets and accounting from the Week tab's `WeekVolume`, readiness from the credited sets, PREF-1, the
day's challenge constraints, the stations and the busy ones). The session is `template_source = family_combo` with one
`standalone` block and a `session.plan` snapshot (`select@1.0.0`, scope `block:<id>`); loads come from RX-1 in the live
session as before. Sessions C and A get their add-on at the start: the materializer now runs twice so the plan carries
TIME-1's estimate of the challenge block (`ChallengeTime`; C1 normal 59.2 min, A1 normal 76.4 min against the spec's
hand figures of 60.8 and 79.7) and its add-on capacity; when the capacity reaches `time.min_addon_min` the engine's
family is built as a second block (`origin = addon`) after the challenge block. The live list shows its header "ADD-ON ·
LEGS · ~15 min" with Skip (the skip reasons, `block_addon_skipped`) and the family chips Legs, Push, Legs + push and
Core that the slot can serve; a chip rebuilds the block (`template_picked` with kind `addon`). When the last challenge
item is done the add-on is rebuilt once from the live capacity (budget minus elapsed), keeping its family. The session
menu has "Time budget": the chips again, and the remaining general work is trimmed with UI-02 (challenge items are tier
0), lowering planned sets or skipping with `no_time` (`time_budget_selected`, `session_trimmed`). The overrun line of
C63 shows under the progress bar when elapsed plus TIME-1's remaining estimate exceeds the budget by more than
`session.overrunLineMin` (10), logged once as `session_overrun_shown`, and opens the time chips. SUB-1's "Do {k} now"
now takes the first remaining exercise in ORD-1 order (not the next in the list), and the Swap sheet from Occupied
ranks candidates on a station busy at this weekday and hour after the others (REASON-1: busy in at least half of the
last four visits within an hour); SEL-1 likewise picks busy-station exercises after the free ones in its candidate
list. Choices where the spec is open: until the week planner (M4.5) every group gets one opportunity, so a session is
asked for what this week still needs within the allocator's per-session caps; the add-on family the engine preselects
is the one whose allocation adds the most of this week's remaining Vhyp; a combined Legs + push add-on is one slot with
both families (`AddOnSlot.family` "PUSH+LEGS"); when the live capacity after the challenge block is below the minimum,
the planned add-on stays as it is for the user to do or skip; the in-session trim prefers to cut later exercises
among equals. `substitute@1.1.0`, ENGINE_VERSION 1.11.0, params 1.0.3 (D56's `select.per_group_k`), migration 043.

**M4.5 (2026-11-02, D70, phone checks closed 2026-11-11)**: the week planner and the Today card. `weekplan@1.0.0` (ALGORITHMS_PLANNING 8)
builds the day model (past, fixed, blocked, free with its slot and budget, no slot), enumerates every plan of up to
`kMax` general sessions with a type each and a family or none for each add-on slot, simulates it in time order with the
allocator and readiness, checks H1-H8 (H6 keeps heavy-legs sessions 40 h apart, H1 keeps gap-rule tags a day apart) and
scores it by the objective of 8.6 (utility, frequency bonus, the marginal protection penalty, runs, consecutive days,
session and add-on costs, no rest day, spill on skip groups, low whole-body readiness, stability against the week's
last plan); the C52 tie band and key pick the plan, and every day without a gym item gets one rest reason.
`today@1.0.0` (9) runs the same enumeration with today pinned: on a challenge day it compares the add-on families, on
another day the eight types against the best week without a session today, and decides the verdict (train, soft rest,
hard rest) with typed reasons, the excluded families and the 9.5 dedupe. `ui.todaycard` maps it to the states of UX 9.3.
Today shows the card under the date and the week strip (D70: the other tiles stay below); the strip has the planner's
symbols and swipes to next week's provisional plan. "Other options" and "Train anyway" open the New session sheet with
today's ranked options on top; a hard rest offers "Log a session anyway" with the rule banner. The week plan picks the
add-on family built at the start of C and A (or the one picked on the card) and gives the New session sheet its
per-group opportunities. Each changed plan writes a `weekplan.plan` snapshot and each changed card a `today.options`
snapshot; `today_card_shown` and `today_action` are logged. Speed: the first planner runs took 11 ms per plan, most of
it in the allocator's time fit (TreeMap churn, decimal parsing of params, exact BigDecimal rounding); the fit now runs
on arrays, `ParamView` caches parsed values and `Grid.round` has an exact double fast path, all with byte-identical
results (every golden unchanged; a 250,000-value property test against the BigDecimal path), so an allocation takes
1.7 ms instead of 24 and the W41 week 38 ms instead of 241. Goldens regenerated on catalog 1.0.2 (D55 (4)):
GF-W41-WEEKPLAN, the GF-W41-TODAY days, GF-W41-TRAIN-ANYWAY-WED, GF-W41-CAPACITY19, GF-W41-NOVICE and
GF-W41-TEST-POSTPONED; W41_elbowCheck2 and DST_W43_windows are not weekplan goldens (the elbow flags act in `select`,
the DST window is the contract builder's) and W41_planItFri belongs to M4.6. The regenerated W41 week differs from 21.6:
the Friday FULL after a Thursday legs add-on now credits 4.2 heavy-leg FS (3.62 in the spec), so H6 forbids that pair
and the planner picks Wednesday FULL with a Thursday push add-on (J 4.856; the best Friday plan is 4.77). No engine
module changed behaviour and the seeded 1.0.0 rows carry params 1.0.3's slice hashes, so ENGINE_VERSION stays 1.13.0
and there is no migration (D70 amended). Tests: `:algo` 534, `:app` 133, `:data` 101, `:sim` 60, all green.

**T17, primary-calendar half (closed 2026-11-03, `0.0.144+93eb1fb`, real data)**: the precondition of M4.6 (D55).
"Write to my own calendar" has been on since the cutover: saving the calendar selection on 2026-10-22 at 16:51 wrote
the first events to the main Google calendar, and the test calendar has been removed. Checked read-only over adb (the
Room database and the calendar provider): the app wrote OAP sessions for W43 to W46 (11 inserts, 6 updates, every op
on its own marked events; no `calendar_write_failed`, no Adopt); the six future events of W45 and W46 carry their
`[fitapp:v1 …]` marker and have a Google sync id with `dirty = 0`, so they reached the server; your own unmarked "Gym"
events of 27, 29 and 30 October and the chess events were not touched. The five events of W43 and W44 you deleted
yourself became `user_deleted` and were not re-created. The planner placed W46's session A at 17:30 instead of 19:45
because of the chess round at 19:30. You confirmed the deletions and the 4 November session C on calendar.google.com
(title, time, exercise lines, human line and marker).

**M4.6 (2026-11-03, D82, D83, D84, phone checks closed 2026-11-11)**: the Week tab and Plan it. `PlanIt` in `:algo` (`planning.weekplan`, part
of ALGORITHMS_PLANNING 8.9, no registry module of its own): the event of an accepted recommended general session (title
`Gym — {session type}`, D84, the planner's start, length = estimate + changeover rounded up to 5 minutes, the English exercise lines,
the human line and the C37 marker `[fitapp:v1 <recommendationId> gen/<isoYear>-W<ww>/<isoDow>]` last), and the reconciliation
of the general links with the edit policy of ANDROID 16.7, which yields title and description updates for unedited future
events only: no insert, delete or time change. The marker's uuid is the stored `weekplan.plan` snapshot of the plan the
item came from (a provisional next-week plan is stored when one of its items is planned). The calendar writer
(`CalendarSync.planIt`, `removeGeneral`, `offerGeneral`) inserts through the guarded executor, logs `plan_it_tapped`,
`calendar_event_written {kind: general, cause: plan_it | undo | user_remove}` and `action_undone`, and on every refresh
reconciles the general links and writes the updates the screens offer (the plan's session on that day built at the
event's own budget). A Plan it event's synced row gets its `recommendation_id` and `link_method = created_from_plan`.
Choices where the spec is open: the classifier reads a session type from the title, and "Legs + push + rear delts" (a
full-body plan) reads as legs and push, so app-written general events are titled by their session type ("Gym — Full
body"), which reads back as that type, and only their exercise lines follow the plan (D84 (3));
"planned (not recommended)" means the current plan gives the planned session no sets, because the planner keeps a
planned event in every plan; past weeks show the logged sessions and their volume, weeks after next only the
challenge's block. The Week tab (D83, replacing D82's stacked rows after the first install) is a calendar time grid:
gym sessions as accent blocks (done ones with a check, the add-on as a line inside its challenge session), the
planner's suggestions outlined with a dashed accent border, every other event muted in the background colour,
overlapping blocks side by side, a current-time line, always 7 days on the screen (D84 (4), after trying 3, 5 and 7).
Like a calendar app (D84): tapping an empty spot of this or next week opens "New gym session" at that time (snapped to
the half hour, ±30 min, the eight types ranked by what the allocator gives then, the length chips, the preview, a
banner on a challenge rest day or a day that already has gym) and writes a general event under a new device uuid; a
long press lifts an app gym event (challenge session, test day, planned general session) or a suggestion, which
follows the finger in 15-minute steps and across the week's days, and the drop writes it with Undo (a moved event is
`user_moved` with its new times, a general event moved to another day takes that day's marker; a dropped suggestion only
moves on the phone, kept per ISO week until it is planned from the day sheet; a dropped block stays at its drop place
while the write and the reload run). The user's own events, done sessions and past times never move. A day header or block opens
the day sheet (the session's exercises, minutes and readiness per family, the day's events with their status and
classification, Plan it, Adopt, Remove from calendar, Correct, Go to Today). Today's card has "Plan it in calendar" with
Undo and its week strip opens the Week tab at the tapped day. You → Calendars' write-switch line now says where
sessions go. Golden GF-W41-PLAN-IT-FRI, regenerated on catalog 1.0.2 from the GF-W41-TODAY-FRI state: Friday's FULL item
(est. 74.9 min) becomes the event "Gym — Full body" 19:45-21:05 with the `gen/2026-W41/5` marker last, read back as
`planned_gym` by marker and as FULL from its title, and Friday's card is PLANNED general with the calendar budget 75 (the spec's
19:45-20:40 and 50 min came from the pre-1.0.2 estimate). Also: D80's engine bump to 1.20.0 had left the 18 challenge
persona goldens of `:sim` at 1.19.0; regenerated, only that line changed. Not fixed: `gradlew check` stops on a lint
error in `PreferencesScreen.kt:138` (a coroutine launched during composition), older than this step. No engine,
params or server change. Tests: `:algo` 556, `:app` 153, `:data` 104, `:sim` 60, all green; screenshot
`week_grid_7.png`.

**M4.7 (2026-11-03, D86, installed `0.0.151+9acddd4` with the uncommitted M4.7 changes, checked on the phone 2026-11-04)**: rotation and progress. `rotate@1.0.0` in `:algo`
(`selection.rotate`, ALGORITHMS_PLANNING 16 with the readings of 16.3): the mesocycle clock on the challenge block (the
first mesocycle starts in 2026-W45, OAP block 2 week 1), two compound main lifts per family from SEL-1's family run (none
for a family the challenge trains: PULL during the OAP; none for CORE, which has no compound rows), keep scores and at
most a third of a family's accessories rotated, replacements by SUB-1 plus the region bonus, overrides as new revisions
of the `rotate.mesocycle` snapshot. `Building` takes the anchors (standalone sessions only), the consistency set and the
rotated-out exercises; ENGINE_VERSION 1.21.0, no migration (the `rotate` and `ui.progress` rows were seeded and their
hashes still match). `ui.progress` in `uidet` with the C69 bests, You → Progress (the "This mesocycle" card with
Change and Undo, Exercise / Bodyweight / Volume / Bests tabs, gate line and gate rows) and the Summary's new bests with
`pr_detected`. The default chart is the most-trained exercise of the last 4 weeks that has an e1RM (the OAP's grip and warm-up items are trained more often but have none). On the real data the first start gave Legs: leg press feet high and wide (one compound only), Push: bench press and chest dip, and rotated back squat and leg extension (both disliked). Golden GF-ROT-01; the 18 `:sim` persona goldens moved to 1.21.0 (engine line only). The phone check over adb
(2026-11-04) went through the card, every tab, the picker, axis, ranges, sides, point detail, table, gate rows, Change
with Undo (revisions 1 and 2 reached the server) and the New session preview, and fixed: one SSE-1 line per side when
both sides show, side points nudged apart so equal values stay visible, no Added / System switch for an exercise
without a bodyweight part, tapping a lift or a best scrolls its chart into view, the bodyweight chart's label, and the
change sheet's wording (a main lift joins a session only when its muscles have sets that day: the Push preview on
4 November had no chest sets after the 3 November push day, so no bench or dip). Tests: `:algo`
570, `:app` 173, `:data` 104, `:sim` 60, all green; screenshots `progress_*.png`, `summary_new_best.png`.

**Done-when checks (2026-11-11)**: M4 is done. `gradlew check` is green, lint included: the `PreferencesScreen` error noted at
M4.6 (a coroutine launched during composition) is fixed by logging `warning_shown` from a `LaunchedEffect`. The W41 goldens
(GF-W41-WEEKPLAN, the GF-W41-TODAY days, GF-W41-PLAN-IT-FRI and the others above) pass. The real week 2026-W46, from the
latest `weekplan.plan` snapshot (ENGINE_VERSION 1.26.0): general session Tue (done), C Wed (done), Legs + push planned Thu,
A Fri, Sat rest with the reason REST_BEFORE (B), B Sun; nothing double-booked and the day before B free. The phone checks
of M4.4 to M4.6 were closed from real use between 2026-10-30 and 2026-11-11, read on the server (`session_events`,
`workout_sessions`): five `family_combo` sessions, one by the second user; an add-on after C on 4 November and one
`block_addon_skipped`; `time_budget_selected` and four `session_overrun_shown`; 177 `today_card_shown` for both users
and `today_action` start, select_alt, budget and log_anyway; five `plan_it_tapped`; general calendar writes for plan_it,
plan_changed, user_move, user_change and user_remove. You checked on the phone on 2026-11-11: Undo after Plan it
removes the event, and tapping an empty spot of the Week grid opens "New gym session". Still open (not done-when items):
the add-on family chip (`template_picked` kind `addon`), which needs a C session with an add-on (A1 normal leaves less
than `time.min_addon_min`, TimeModelTest), and the in-session trim from Time budget (`session_trimmed`).
