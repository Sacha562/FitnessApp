# Bootstrapping the dedicated fitness Supabase project (D151)

The fitness app moves from the shared chess project `nuvjdvpqibqeyafzgaye` to a Supabase project of its own, on a new
Supabase account that the user creates (DECISIONS D151). On that project anyone may create an account in the app, and
`fitness_private.is_allowed()` lets every signed-in, non-anonymous account through while the registration switch
`fitness_private.registration.open` is on (migration 093, DATA_MODEL 5). This folder holds everything needed to build the
fitness schemas on that empty project and to prove that the result matches the shared project: the ordered list of
migrations below, three small replacement files, the list of skipped files (`fresh_skip.txt`), a verification query
(`verify.sql`) and a schema signature query (`schema_signature.sql`).

The shared project keeps its fitness schemas as a read-only archive after the move. Nothing in this folder is ever
applied to the shared project: the three replacement files exist only because the original migrations, which the shared
project already has, also repaired rows of its two real users.

## 1. Before you start

The user creates the new Supabase account and the project (Free plan, PostgreSQL 17, a region in the EU such as
eu-west-1, like the shared project). The Supabase MCP that Claude Code uses is then connected to the new account, so
that `list_projects` shows the new project; until then the MCP only reaches the old account. Everything below goes
through the MCP tools `apply_migration`, `execute_sql` (read-only queries, plus the switch and allowlist writes of steps
4.1 and 4.5) and `get_advisors` on the new project's id.
`supabase db push`, `supabase config push` and `supabase migration repair` are not used on either project, exactly as on
the shared project (DATA_MODEL 13.1).

Rehearse first on the local Docker stack: `supabase/tests/run_local.sh --fresh` replays exactly the list of section 2
on an empty local database (no fixture users, no tests), prints the files it applied and the output of `verify.sql`,
and writes the schema signature to `.localstack/fresh_signature.txt`. It must finish with `FRESH_REPLAY_APPLIED 125
files` and the values of section 5 (with `registration open` false, because the rehearsal does not run the post-steps).
Afterwards `supabase/tests/run_local.sh` (without an option) runs the SQL test suite on the same list plus the local
fixture users and must print `FITNESS_DB_TESTS_PASSED 95 (local)`.

## 2. Migrations to apply, in this order

Apply the 125 files below one by one with the MCP `apply_migration`, in exactly this order, and stop at the first error.
The `name` of each call is the file name without its version prefix and without `.sql` (for example
`fitness_001_schemas_and_roles`, `fitness_045_leg_press_plates_reference`, `fitness_093_open_registration`); the new
project assigns its own versions. The order is the order in which the shared project received the migrations (the
version prefix of each file is the shared project's version, from place 113 on that of one of the two projects; DATA_MODEL
13.2 has both), minus the files of section 3; the three files under
`supabase/bootstrap/` take the place of the original they replace. Every file was applied in one MCP call on the shared
project, so each fits one call here too. Files 7 to 12 build the params set in a `draft` row that file 12 activates,
and files 35 to 39 and 41 to 46 stage the OAP definition text that the last part of each group checks and publishes:
those groups must run complete and in order. Migration 093 was applied to the shared project on 2026-12-16 (version
`20261216170407`); place 111 names its renamed file.

| # | File | `apply_migration` name |
|---|------|------------------------|
| 1 | `supabase/migrations/20261008102857_fitness_001_schemas_and_roles.sql` | `fitness_001_schemas_and_roles` |
| 2 | `supabase/migrations/20261008102927_fitness_002_private_helpers.sql` | `fitness_002_private_helpers` |
| 3 | `supabase/migrations/20261008103010_fitness_004_reference_tables.sql` | `fitness_004_reference_tables` |
| 4 | `supabase/migrations/20261008103038_fitness_006_profiles_gyms.sql` | `fitness_006_profiles_gyms` |
| 5 | `supabase/migrations/20261008103040_fitness_007_jsonschema_extension.sql` | `fitness_007_jsonschema_extension` |
| 6 | `supabase/migrations/20261008104504_fitness_005_reference_seed_part1.sql` | `fitness_005_reference_seed_part1` |
| 7 | `supabase/migrations/20261008104658_fitness_005_reference_seed_part2.sql` | `fitness_005_reference_seed_part2` |
| 8 | `supabase/migrations/20261008104904_fitness_005_reference_seed_part3.sql` | `fitness_005_reference_seed_part3` |
| 9 | `supabase/migrations/20261008105044_fitness_005_reference_seed_part4.sql` | `fitness_005_reference_seed_part4` |
| 10 | `supabase/migrations/20261008105224_fitness_005_reference_seed_part5.sql` | `fitness_005_reference_seed_part5` |
| 11 | `supabase/migrations/20261008105330_fitness_005_reference_seed_part6.sql` | `fitness_005_reference_seed_part6` |
| 12 | `supabase/migrations/20261008105413_fitness_005_reference_seed_part7.sql` | `fitness_005_reference_seed_part7` |
| 13 | `supabase/migrations/20261008152451_fitness_008_catalog_tables.sql` | `fitness_008_catalog_tables` |
| 14 | `supabase/migrations/20261008155626_fitness_009_catalog_seed_part01.sql` | `fitness_009_catalog_seed_part01` |
| 15 | `supabase/migrations/20261008155805_fitness_009_catalog_seed_part02.sql` | `fitness_009_catalog_seed_part02` |
| 16 | `supabase/migrations/20261008160207_fitness_009_catalog_seed_part03.sql` | `fitness_009_catalog_seed_part03` |
| 17 | `supabase/migrations/20261008160338_fitness_009_catalog_seed_part04.sql` | `fitness_009_catalog_seed_part04` |
| 18 | `supabase/migrations/20261008160514_fitness_009_catalog_seed_part05.sql` | `fitness_009_catalog_seed_part05` |
| 19 | `supabase/migrations/20261008160644_fitness_009_catalog_seed_part06.sql` | `fitness_009_catalog_seed_part06` |
| 20 | `supabase/migrations/20261008160753_fitness_009_catalog_seed_part07.sql` | `fitness_009_catalog_seed_part07` |
| 21 | `supabase/migrations/20261008160947_fitness_009_catalog_seed_part08.sql` | `fitness_009_catalog_seed_part08` |
| 22 | `supabase/migrations/20261008161137_fitness_009_catalog_seed_part09.sql` | `fitness_009_catalog_seed_part09` |
| 23 | `supabase/migrations/20261008161329_fitness_009_catalog_seed_part10.sql` | `fitness_009_catalog_seed_part10` |
| 24 | `supabase/migrations/20261008161520_fitness_009_catalog_seed_part11.sql` | `fitness_009_catalog_seed_part11` |
| 25 | `supabase/migrations/20261008161646_fitness_009_catalog_seed_part12.sql` | `fitness_009_catalog_seed_part12` |
| 26 | `supabase/migrations/20261008161730_fitness_010_user_config.sql` | `fitness_010_user_config` |
| 27 | `supabase/migrations/20261008161929_fitness_011_challenge_core.sql` | `fitness_011_challenge_core` |
| 28 | `supabase/migrations/20261008162003_fitness_012_snapshots.sql` | `fitness_012_snapshots` |
| 29 | `supabase/migrations/20261008162157_fitness_013_sessions_sets.sql` | `fitness_013_sessions_sets` |
| 30 | `supabase/migrations/20261008162255_fitness_014_challenge_events_calendar.sql` | `fitness_014_challenge_events_calendar` |
| 31 | `supabase/migrations/20261008162337_fitness_015_telemetry_cache_exports.sql` | `fitness_015_telemetry_cache_exports` |
| 32 | `supabase/migrations/20261009090351_fitness_019_algo_params_1_0_1.sql` | `fitness_019_algo_params_1_0_1` |
| 33 | `supabase/migrations/20261009094829_fitness_020_catalog_1_0_1.sql` | `fitness_020_catalog_1_0_1` |
| 34 | `supabase/migrations/20261011163142_fitness_017_review_views.sql` | `fitness_017_review_views` |
| 35 | `supabase/migrations/20261020161521_fitness_016_oap_definition_v1_part1.sql` | `fitness_016_oap_definition_v1_part1` |
| 36 | `supabase/migrations/20261020161703_fitness_016_oap_definition_v1_part2.sql` | `fitness_016_oap_definition_v1_part2` |
| 37 | `supabase/migrations/20261020161857_fitness_016_oap_definition_v1_part3.sql` | `fitness_016_oap_definition_v1_part3` |
| 38 | `supabase/migrations/20261020161952_fitness_016_oap_definition_v1_part4.sql` | `fitness_016_oap_definition_v1_part4` |
| 39 | `supabase/migrations/20261020162006_fitness_016_oap_definition_v1_part5.sql` | `fitness_016_oap_definition_v1_part5` |
| 40 | `supabase/migrations/20261020212943_fitness_021_reason_codes_pause_correction.sql` | `fitness_021_reason_codes_pause_correction` |
| 41 | `supabase/migrations/20261021172555_fitness_022_oap_definition_v1_0_1_part1.sql` | `fitness_022_oap_definition_v1_0_1_part1` |
| 42 | `supabase/migrations/20261021172753_fitness_022_oap_definition_v1_0_1_part2.sql` | `fitness_022_oap_definition_v1_0_1_part2` |
| 43 | `supabase/migrations/20261021173315_fitness_022_oap_definition_v1_0_1_part2_fix.sql` | `fitness_022_oap_definition_v1_0_1_part2_fix` |
| 44 | `supabase/migrations/20261021173504_fitness_022_oap_definition_v1_0_1_part3.sql` | `fitness_022_oap_definition_v1_0_1_part3` |
| 45 | `supabase/migrations/20261021173546_fitness_022_oap_definition_v1_0_1_part4.sql` | `fitness_022_oap_definition_v1_0_1_part4` |
| 46 | `supabase/migrations/20261021173602_fitness_022_oap_definition_v1_0_1_part5.sql` | `fitness_022_oap_definition_v1_0_1_part5` |
| 47 | `supabase/migrations/20261021194917_fitness_023_oap_definition_v1_1_0.sql` | `fitness_023_oap_definition_v1_1_0` |
| 48 | `supabase/migrations/20261021194928_fitness_024_algorithm_versions_engine_1_1_0.sql` | `fitness_024_algorithm_versions_engine_1_1_0` |
| 49 | `supabase/migrations/20261021202305_fitness_025_rule_tag_d.sql` | `fitness_025_rule_tag_d` |
| 50 | `supabase/migrations/20261021210120_fitness_026_oap_definition_v1_2_0.sql` | `fitness_026_oap_definition_v1_2_0` |
| 51 | `supabase/migrations/20261021221251_fitness_027_oap_v1_3_0_engine_1_2_0.sql` | `fitness_027_oap_v1_3_0_engine_1_2_0` |
| 52 | `supabase/migrations/20261022170000_fitness_028_oap_v1_4_0_engine_1_3_0.sql` | `fitness_028_oap_v1_4_0_engine_1_3_0` |
| 53 | `supabase/migrations/20261023090000_fitness_029_engine_1_4_0.sql` | `fitness_029_engine_1_4_0` |
| 54 | `supabase/migrations/20261025195106_fitness_030_engine_1_5_0.sql` | `fitness_030_engine_1_5_0` |
| 55 | `supabase/migrations/20261025201207_fitness_031_oap_v1_5_0_engine_1_6_0.sql` | `fitness_031_oap_v1_5_0_engine_1_6_0` |
| 56 | `supabase/migrations/20261025202623_fitness_032_body_regions_elbow_back_forearm.sql` | `fitness_032_body_regions_elbow_back_forearm` |
| 57 | `supabase/migrations/20261025202641_fitness_033_oap_v1_6_0.sql` | `fitness_033_oap_v1_6_0` |
| 58 | `supabase/migrations/20261025204534_fitness_034_oap_v1_7_0.sql` | `fitness_034_oap_v1_7_0` |
| 59 | `supabase/migrations/20261025220432_fitness_035_engine_1_7_0.sql` | `fitness_035_engine_1_7_0` |
| 60 | `supabase/migrations/20261027152030_fitness_036_params_1_0_2_engine_1_8_0.sql` | `fitness_036_params_1_0_2_engine_1_8_0` |
| 61 | `supabase/migrations/20261027205903_fitness_037_rest_multiplier_engine_1_9_0.sql` | `fitness_037_rest_multiplier_engine_1_9_0` |
| 62 | `supabase/migrations/20261027232211_fitness_038_oap_v1_8_0.sql` | `fitness_038_oap_v1_8_0` |
| 63 | `supabase/migrations/20261027233603_fitness_039_oap_v1_9_0.sql` | `fitness_039_oap_v1_9_0` |
| 64 | `supabase/migrations/20261028173049_fitness_040_catalog_1_0_2_core_rotation.sql` | `fitness_040_catalog_1_0_2_core_rotation` |
| 65 | `supabase/migrations/20261029235913_fitness_041_catalog_1_0_3.sql` | `fitness_041_catalog_1_0_3` |
| 66 | `supabase/migrations/20261030134614_fitness_042_warnings_1_1_0_engine_1_10_0.sql` | `fitness_042_warnings_1_1_0_engine_1_10_0` |
| 67 | `supabase/migrations/20261030160837_fitness_043_params_1_0_3_engine_1_11_0.sql` | `fitness_043_params_1_0_3_engine_1_11_0` |
| 68 | `supabase/migrations/20261101143538_fitness_044_oap_v1_10_0.sql` | `fitness_044_oap_v1_10_0` |
| 69 | `supabase/bootstrap/20261101222645_fitness_045_leg_press_plates_reference.sql` | `fitness_045_leg_press_plates_reference` |
| 70 | `supabase/bootstrap/20261101225648_fitness_047_load_1_1_0_reference.sql` | `fitness_047_load_1_1_0_reference` |
| 71 | `supabase/migrations/20261101231715_fitness_048_autoreg_1_1_0.sql` | `fitness_048_autoreg_1_1_0` |
| 72 | `supabase/migrations/20261102094501_fitness_049_today_reentry_group.sql` | `fitness_049_today_reentry_group` |
| 73 | `supabase/migrations/20261102120029_fitness_050_heavy_legs_week_boundary.sql` | `fitness_050_heavy_legs_week_boundary` |
| 74 | `supabase/migrations/20261102125350_fitness_051_today_no_slot_soft.sql` | `fitness_051_today_no_slot_soft` |
| 75 | `supabase/migrations/20261102141125_fitness_052_params_1_0_4_start_steps.sql` | `fitness_052_params_1_0_4_start_steps` |
| 76 | `supabase/migrations/20261102151800_fitness_053_today_option_week.sql` | `fitness_053_today_option_week` |
| 77 | `supabase/migrations/20261102155001_fitness_054_allocator_fit_done.sql` | `fitness_054_allocator_fit_done` |
| 78 | `supabase/migrations/20261103135552_fitness_055_session_review_fixes.sql` | `fitness_055_session_review_fixes` |
| 79 | `supabase/migrations/20261103161341_fitness_056_warmup_switched_event.sql` | `fitness_056_warmup_switched_event` |
| 80 | `supabase/migrations/20261103191153_fitness_057_params_1_0_5_improve_targets.sql` | `fitness_057_params_1_0_5_improve_targets` |
| 81 | `supabase/migrations/20261104204441_fitness_058_oap_v1_11_0.sql` | `fitness_058_oap_v1_11_0` |
| 82 | `supabase/migrations/20261105161903_fitness_059_time_calibration.sql` | `fitness_059_time_calibration` |
| 83 | `supabase/migrations/20261107123622_fitness_060_warnings_1_3_0_no_logged_rir0_notice.sql` | `fitness_060_warnings_1_3_0_no_logged_rir0_notice` |
| 84 | `supabase/migrations/20261107150000_fitness_061_autoreg_1_2_0_follow_evidence.sql` | `fitness_061_autoreg_1_2_0_follow_evidence` |
| 85 | `supabase/migrations/20261107155633_fitness_064_skip_not_a_priority.sql` | `fitness_064_skip_not_a_priority` |
| 86 | `supabase/bootstrap/20261107163247_fitness_065_calf_machines_reference.sql` | `fitness_065_calf_machines_reference` |
| 87 | `supabase/migrations/20261107193739_fitness_066_warmup_grid_count.sql` | `fitness_066_warmup_grid_count` |
| 88 | `supabase/migrations/20261108233923_fitness_068_clock_jump_event.sql` | `fitness_068_clock_jump_event` |
| 89 | `supabase/migrations/20261111184911_fitness_069_oap_v1_12_0.sql` | `fitness_069_oap_v1_12_0` |
| 90 | `supabase/migrations/20261111185633_fitness_070_oap_v1_13_0.sql` | `fitness_070_oap_v1_13_0` |
| 91 | `supabase/migrations/20261111203243_fitness_071_oap_v1_14_0.sql` | `fitness_071_oap_v1_14_0` |
| 92 | `supabase/migrations/20261122105621_fitness_072_dead_letter_resolved_event.sql` | `fitness_072_dead_letter_resolved_event` |
| 93 | `supabase/migrations/20261122110614_fitness_073_autoreg_1_3_0_stop_on_evidence.sql` | `fitness_073_autoreg_1_3_0_stop_on_evidence` |
| 94 | `supabase/migrations/20261122112452_fitness_074_challenge_where_engine_1_28_0.sql` | `fitness_074_challenge_where_engine_1_28_0` |
| 95 | `supabase/migrations/20261122112518_fitness_075_oap_v1_15_0.sql` | `fitness_075_oap_v1_15_0` |
| 96 | `supabase/migrations/20261122113425_fitness_076_sse_1_1_0_drift.sql` | `fitness_076_sse_1_1_0_drift` |
| 97 | `supabase/migrations/20261124205725_fitness_077_rx_1_2_0_autoreg_1_4_0_lighter_refit.sql` | `fitness_077_rx_1_2_0_autoreg_1_4_0_lighter_refit` |
| 98 | `supabase/migrations/20261124214835_fitness_078_d129_descriptions.sql` | `fitness_078_d129_descriptions` |
| 99 | `supabase/migrations/20261129160233_fitness_079_warnings_1_4_0_no_p4_on_prehab.sql` | `fitness_079_warnings_1_4_0_no_p4_on_prehab` |
| 100 | `supabase/migrations/20261129161908_fitness_080_oap_v1_16_0.sql` | `fitness_080_oap_v1_16_0` |
| 101 | `supabase/migrations/20261202185301_fitness_081_ui_prefill_1_2_0_manual_load.sql` | `fitness_081_ui_prefill_1_2_0_manual_load` |
| 102 | `supabase/migrations/20261202185622_fitness_082_rx_1_3_0_check_set_counts.sql` | `fitness_082_rx_1_3_0_check_set_counts` |
| 103 | `supabase/migrations/20261204184527_fitness_083_catalog_1_0_6_back_ext_machine_vbar.sql` | `fitness_083_catalog_1_0_6_back_ext_machine_vbar` |
| 104 | `supabase/migrations/20261204203219_fitness_084_catalog_1_0_7_aliases.sql` | `fitness_084_catalog_1_0_7_aliases` |
| 105 | `supabase/migrations/20261209151222_fitness_086_catalog_1_0_8_dumbbell_count.sql` | `fitness_086_catalog_1_0_8_dumbbell_count` |
| 106 | `supabase/migrations/20261209151915_fitness_087_sse_1_2_0_rx_1_4_0_median_start_restart_backoff.sql` | `fitness_087_sse_1_2_0_rx_1_4_0_median_start_restart_backoff` |
| 107 | `supabase/migrations/20261209180605_fitness_089_load_1_2_0_engine_1_36_0.sql` | `fitness_089_load_1_2_0_engine_1_36_0` |
| 108 | `supabase/migrations/20261209182437_fitness_090_definition_auto_update_event.sql` | `fitness_090_definition_auto_update_event` |
| 109 | `supabase/migrations/20261209182629_fitness_091_oap_v1_17_0.sql` | `fitness_091_oap_v1_17_0` |
| 110 | `supabase/migrations/20261209190459_fitness_092_params_1_0_10_autoreg_1_5_0.sql` | `fitness_092_params_1_0_10_autoreg_1_5_0` |
| 111 | `supabase/migrations/20261216170407_fitness_093_open_registration.sql` | `fitness_093_open_registration` |
| 112 | `supabase/migrations/20261216172342_fitness_094_autoreg_1_6_0_stop_floor_next_load.sql` | `fitness_094_autoreg_1_6_0_stop_floor_next_load` |
| 113 | `supabase/migrations/20261216175639_fitness_095_oap_v1_18_0_top_hold_machine.sql` | `fitness_095_oap_v1_18_0_top_hold_machine` |
| 114 | `supabase/migrations/20261222112300_fitness_096_catalog_1_0_10_stiff_leg_deadlift.sql` | `fitness_096_catalog_1_0_10_stiff_leg_deadlift` |
| 115 | `supabase/migrations/20261228115147_fitness_097_today_1_6_0_passed_challenge_session.sql` | `fitness_097_today_1_6_0_passed_challenge_session` |
| 116 | `supabase/migrations/20261228115844_fitness_098_oap_v1_19_0.sql` | `fitness_098_oap_v1_19_0` |
| 117 | `supabase/migrations/20261228120956_fitness_099_rest_before_s_limit.sql` | `fitness_099_rest_before_s_limit` |
| 118 | `supabase/migrations/20261228132151_fitness_100_allocator_1_2_0_own_mix.sql` | `fitness_100_allocator_1_2_0_own_mix` |
| 119 | `supabase/migrations/20261228160136_fitness_101_weekplan_1_3_0_untrainable_event.sql` | `fitness_101_weekplan_1_3_0_untrainable_event` |
| 120 | `supabase/migrations/20261228160156_fitness_102_week_plan_own_sessions.sql` | `fitness_102_week_plan_own_sessions` |
| 121 | `supabase/migrations/20261230225321_fitness_106_oap_v1_20_0.sql` | `fitness_106_oap_v1_20_0` |
| 122 | `supabase/migrations/20261231193155_fitness_103_params_1_0_11_together_1_0_0.sql` | `fitness_103_params_1_0_11_together_1_0_0` |
| 123 | `supabase/migrations/20261231193539_fitness_104_friends_and_visits.sql` | `fitness_104_friends_and_visits` |
| 124 | `supabase/migrations/20261231193604_fitness_105_friend_events.sql` | `fitness_105_friend_events` |
| 125 | `supabase/migrations/20261231193656_fitness_107_visit_pushes.sql` | `fitness_107_visit_pushes` |

### How the bootstrap of 2026-12-16 was applied

On 2026-12-16 migrations 1 to 110 of the list above were applied through the dashboard SQL editor of the new project,
one migration per run, and not through `apply_migration`: the MCP connector to the new project was not available yet,
and sending 1.15 MB of SQL through tool calls was impractical. Two rules came out of that run, and anyone who uses the
editor route again must follow them:

- Every run holds exactly one migration. `now()` is the time at which the server received the client's message, so
  several migrations pasted into one run share the same `now()`. `fitness_private.tg_sync_row` then treats a later
  migration's update of a global exercise row as a stale write (its `client_updated_at` equals the stored one) and keeps
  the stored row without an error; the 045 reference file then fails its own assertion.
- The editor turns pasted LF line endings into CRLF, which changes function bodies and multi-line literals. Set the
  editor's model to LF before running a migration.

Afterwards the schema signature (`schema_signature.sql`) and a content fingerprint of every global row matched the
shared project exactly, apart from timestamps. Because the dashboard route does not write
`supabase_migrations.schema_migrations`, `list_migrations` on the new project starts with the first migration applied
through the MCP; the authoritative registry of applied migrations stays DATA_MODEL 13.2. Migration 093
(place 111) and every later one were applied through the MCP, to both projects.

## 3. Migrations that the new project skips, and why

Eleven applied migrations do work that belongs to the two accounts of the shared project: they allowlist their user
ids, copy or repair their gym rows and sets, or restamp rows that an earlier migration changed. On a new project those
users do not exist (their accounts are created again on the new project and their phones upload their rows, D153), so
these files either fail (a foreign key to `auth.users`, or a guard that refuses to run without the rows it repairs) or
would change nothing. Three of them also carried reference data that the new project needs; for those, a replacement
file under `supabase/bootstrap/` holds exactly that part, copied statement for statement from the original together
with the original's own assertions on it. `fresh_skip.txt` is the machine-readable form of this table; `run_local.sh`
reads it for the local test stack and for `--fresh`.

| Skipped migration | Replacement | Why it is skipped |
|-------------------|-------------|-------------------|
| `20261008102929_fitness_003_allowlist_owner.sql` | none | Inserts the owner's user id of the shared project into `allowed_users`; that id does not exist in the new project's `auth.users`, so the foreign key fails. On the new project the registration switch gives access; see step 4.5 for allowlisting the owner's new account. |
| `20261101222645_fitness_045_leg_press_plates.sql` | `20261101222645_fitness_045_leg_press_plates_reference.sql` | Refuses to run without the owner's session of 1 Nov. Its reference part (the 45° sled and the `leg_press_seated` and `landmine` stations, catalog release 1.0.4 with its six global exercise changes and two stimulus rows) is in the replacement; the owner's sled row and sets are left out. |
| `20261101223501_fitness_046_restamp_migrated_rows.sql` | none | Restamps the owner's rows that 045 changed and asserts that the 11 sets exist. |
| `20261101225648_fitness_047_load_1_1_0_sled_base.sql` | `20261101225648_fitness_047_load_1_1_0_reference.sql` | Refuses to run without the owner's sled row. Its reference part (`load@1.1.0` in `algorithm_versions`) is in the replacement. |
| `20261107160000_fitness_062_allowlist_member_r.sql` | none | Allowlists the second user's id of the shared project (foreign key to `auth.users`). |
| `20261107161000_fitness_063_member_r_gym_copy.sql` | none | Copies the owner's gym to the second user and refuses to run without both. |
| `20261107163247_fitness_065_calf_machines_plates.sql` | `20261107163247_fitness_065_calf_machines_reference.sql` | Asserts that the two users' standing calf rows exist. Its reference part (the seated `calf_machine` as plates, the new `calf_machine_standing` station, catalog release 1.0.5 with its two global exercise changes) is in the replacement; both users' calf rows and the owner's sets are left out. |
| `20261108232521_fitness_067_repair_clock_jump_session.sql` | none | Repairs one session of the second user after a clock jump. |
| `20261110201512_fitness_068_restamp_065_rows.sql` | none | Restamps the rows that 065 changed. (The reference migration `20261108233923_fitness_068_clock_jump_event.sql`, which shares the number 068, is applied.) |
| `20261209150702_fitness_085_repair_bss_left_8kg.sql` | none | Repairs one set of the second user. |
| `20261209151658_fitness_088_bss_pair_history.sql` | none | Rewrites the second user's split squat sets as pairs. |

Two applied migrations also touch user rows but stay in the list, because the rest of their content is reference data
and their user statements match nothing on an empty database: `fitness_041_catalog_1_0_3` soft-deletes every
preference on the retired `two_arm_dead_hang_bar`, and `fitness_055_session_review_fixes` fills `families` of built
sessions, links pre-session elbow checks and switches off one dip machine row by id. Neither has a guard that needs a row
to exist, and both apply cleanly in the rehearsal.

## 4. After the migrations

1. **Open the registration switch.** Through `execute_sql` on the new project (this and the allowlist rows of step 4.5 are
   the only writes the bootstrap makes outside a migration, and they touch only `fitness_private`):

   ```sql
   update fitness_private.registration
      set open = true, changed_at = now(), note = 'open: dedicated fitness project (D151)'
    where id = 1;
   ```

   Closing it again is the same statement with `open = false`; that is the kill switch. While it is closed only
   allowlisted accounts reach any fitness row (DATA_MODEL 5.4), and the app shows its no-access screen (UX 8.3) to
   everyone else.

2. **Expose the `fitness` schema.** In the dashboard, Project Settings, Data API: the Data API stays enabled and
   `fitness` is added to the exposed schemas next to `public` and `graphql_public` (F2, C25). `fitness_private` and
   `fitness_review` are never exposed. Until this is done every app request answers `PGRST106`.

3. **Auth settings.** In Authentication, Sign In / Providers: the Email provider is on, "Allow new users to sign up" is
   on, "Confirm email" is off (a new account works at once, D151), and anonymous sign-ins are off (the app never uses
   them, D152; `is_allowed()` refuses an anonymous JWT anyway). In Attack Protection: no CAPTCHA provider (the app builds
   for the new project carry no Turnstile site key, D95 as amended by D151). Password reset (D159) sends a code, so no
   redirect URL is needed, but it needs custom SMTP, because Supabase locks the email templates while its built-in
   mailer is used (that mailer also reaches only members of the project's organisation):
   - **SMTP (the user, who holds the key).** In Resend: a verified sending domain and an API key with sending access.
     In Authentication, Emails, SMTP Settings: custom SMTP on, sender email `noreply@<verified domain>`, sender name
     `Fitness`, host `smtp.resend.com`, port `465`, username `resend`, password the Resend API key.
   - **Reset template (Claude may do this in the browser).** Authentication, Emails, Reset password: subject
     `Your Fitness password reset code` and this body, which shows the code instead of the link:

     ```html
     <h2>Reset your password</h2>
     <p>Enter this code in the Fitness app to choose a new password:</p>
     <p style="font-size:28px;font-weight:bold;letter-spacing:4px">{{ .Token }}</p>
     <p>The code works once and expires after an hour. If you didn't ask for it, ignore this email: your password stays the same.</p>
     ```

     "Expires after an hour" matches "Email OTP Expiration" (3600 s) in Sign In / Providers, Email, where "Email OTP
     Length" is 8 digits; the app takes 6 to 10.
   Leave every other auth setting at its default.

4. **Keys for the app builds.** Claude reads the project URL and the publishable key (`sb_publishable_...`) with the
   MCP `get_project_url` and `get_publishable_keys` and writes them to `local.properties` (`supabase.url`,
   `supabase.publishableKey`) together with `signup.enabled=true`, without printing the key in chat. It also removes
   `turnstile.siteKey` and `turnstile.baseUrl` from `local.properties` for builds against the new project, because that
   project has no CAPTCHA (D151) and the Turnstile sheet runs whenever a build has a site key (ANDROID 10.1). No secret or
   service-role key is ever used by the app.

5. **Allowlist the owner's new account (and the second user's).** With the switch open nobody needs an allowlist row
   to use the app, but three things still rely on one: closing the switch must not lock the owner out; the review
   query pattern resolves the reviewed user through `fitness_private.allowed_users` (DATA_MODEL 14.2); and the SQL
   test suite in live mode takes its actor A from the `owner` row (DATA_MODEL 17.6). So once the owner has created the
   account in the app, resolve its id with a read-only lookup of the exact email in `auth.users` (the email is never
   written to the repository) and insert only the UUID through `execute_sql`:
   `insert into fitness_private.allowed_users (user_id, role, note) values ('<uuid>', 'owner', 'owner, dedicated
   project') on conflict (user_id) do nothing;`. The second user gets the same with role `member` once her account
   exists. Unlike 003 and 062 on the shared project these rows are not migrations, because the ids exist only on the
   new project.

6. **Advisors.** Run `get_advisors` for `security` and `performance`. Expected: no finding in the three fitness
   schemas except the exceptions that DATA_MODEL 17.3 allows: a security-definer lint on `fitness_private.is_allowed()`,
   and `unused_index` INFO notices on new indexes, which are normal on the new, empty tables (RLS is on for every
   `fitness` table, every function has `search_path = ''`, nothing is granted to `anon`). Auth-level notices such as
   leaked password protection concern the project's auth settings, not the schema.

7. **Push messages (D173).** Two things that no migration brings, both on this project only. Until they are there the app
   works, and shows a friend's news when it opens or with the periodic sync (ANDROID 9.10).
   - **The key (the user).** The JSON key of the Google service account that may only send messages (TOGETHER 7.3) is
     stored as the Edge Function secret `FCM_SERVICE_ACCOUNT` (Edge Functions, Secrets). Claude never reads or types it.
     Done on 2026-12-31.
   - **The function (Claude).** After migration 107, `deploy_edge_function` with the name `visit-push`, the files
     `index.ts` (entry point) and `handler.ts` of `supabase/functions/visit-push`, and `verify_jwt` on; then the checks of
     DATA_MODEL 17.10. A later change of the function goes the same way. Deployed on 2026-12-31; the message between two
     phones (check 3) is still to be tried.

## 5. Verify

Run `supabase/bootstrap/verify.sql` through `execute_sql` on the new project. It reads only catalog tables, the global
reference rows and the switch, and returns one row per check. After the post-steps of section 4 every row must equal
the value below; the local replay and the shared project gave the same values on 2026-12-31, after 107, except where the
table says otherwise.

| Check | Expected |
|-------|----------|
| rows fitness.muscle_groups / muscle_regions / equipment_types / reason_codes | 19 / 35 / 40 / 18 |
| rows fitness.metric_defs / body_regions / symptom_codes | 16 / 15 / 9 |
| rows fitness.session_event_types | 176 |
| rows fitness.algo_params / algorithm_versions / catalog_releases | 12 / 110 / 11 |
| rows fitness.exercises (global) / exercise_stimulus (global) / exercise_transfer_ratios | 164 / 557 / 36 |
| rows fitness.challenge_definitions (global), published oap versions | 22, 22 |
| active algo_params version, latest catalog release | 1.0.11, 1.0.10 |
| tables in fitness, fitness_private | 50 |
| views in fitness_review, functions in fitness_private, rls policies | 26, 23, 102 |
| fitness tables without rls, with an anon privilege, with an authenticated DELETE or TRUNCATE | 0, 0, 2 (`friends` and `push_registrations`, D170 and D173) |
| fitness_private tables visible to authenticated, functions executable by PUBLIC or anon, anon USAGE on a fitness schema, fitness triggers on auth.users | 0, 0, 0, 0 |
| is_allowed() md5 | `d93b8c133a370acb7af396e9b48fbd66` (the 093 body) |
| is_allowed() security definer, search_path; acl | `true, search_path=""`; `{postgres=X/postgres,authenticated=X/postgres,service_role=X/postgres}` |
| registration rows, registration open | 1, `true` (after step 4.1; `false` before it and on the shared project) |
| allowlisted accounts | 0 right after the migrations; 1 or 2 after step 4.5 |
| role settings anon / authenticated / authenticator | `statement_timeout=3s` / `statement_timeout=8s` / `session_preload_libraries=supautils, safeupdate,statement_timeout=8s,lock_timeout=8s` (Supabase defaults, equal on the shared project; nothing to change) |

To read the function itself: `select pg_get_functiondef('fitness_private.is_allowed()'::regprocedure);`. It must show
the allowlist test, the `auth.uid() is not null` test, the `is_anonymous` test and the `registration.open` test of
migration 093.

Then run `supabase/bootstrap/schema_signature.sql` on the new project and on the shared project and compare the rows:
one md5 per schema, table (columns, constraints, indexes, policies, triggers, grants and RLS flags), view and function.
On 2026-12-16 the local fresh replay and the shared project differed in exactly two rows, both from 093:
`fitness_private.is_allowed()` (new body) and `fitness_private.registration` (new table). Once 093 is applied to the
shared project the two signatures must be identical; on 2026-12-16, after 093 on both projects, they were (76 rows,
the same hash), and on 2026-12-31, after 107 on both, they were again and equal to the local replay (102 rows). Any other
differing row names the object to inspect.

Finally, the end-to-end check with the app: a build with the new URL, key and `signup.enabled=true` creates an account,
passes the access probe (ANDROID 10.4: one row of `muscle_groups`), upserts its profile and syncs.

## 6. After the bootstrap

The existing accounts move with D153: each user creates or signs into an account on the new project from the app, and
the phone uploads all its rows under the new user id. Nothing is copied between the projects on the server side; the
shared project keeps its rows as an archive and its switch stays closed.

From then on new fitness migrations are written to `supabase/migrations/pending/` as before and applied to the new
project; the version prefix of a renamed file then comes from the new project. When a migration is added to
`supabase/migrations/`, `run_local.sh --fresh` picks it up automatically; only a migration that again repairs specific
users' rows needs a line in `fresh_skip.txt` (and, if it also carries reference data, a replacement file here), and the
list of section 2 is extended accordingly.
