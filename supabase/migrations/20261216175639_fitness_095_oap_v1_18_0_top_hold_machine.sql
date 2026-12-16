-- fitness_095_oap_v1_18_0_top_hold_machine (data): DECISIONS D158; catalog 1.0.9; ENGINE_VERSION 1.39.0; oap@1.18.0
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent. Apply to BOTH projects (the shared
-- nuvjdvpqibqeyafzgaye and the dedicated mgentnlkiyjgfntheipt, D151) before the APK that uses it is installed.
-- D158 (user, 2026-12-16): session A's top hold goes on the assisted machine with its own pin and a rest between the arms.
-- 1. Catalog 1.0.9, a delta on 1.0.8: the challenge-local exercise `oa_top_hold_machine` (assisted isometric hold on
--    the assisted pull-up machine; the stimulus of `oa_top_hold`) and its 6 stimulus rows, as printed by
--    `gradlew :sim:run --args="seedgen-catalog 1.0.9"`; jcs_sha256 = Jcs.sha256Hex of catalog-1.0.9.json (162 exercises,
--    551 stimulus rows, 34 transfer ratios).
-- 2. Registers `challenge.cds@1.4.0` and `challenge.materialize@1.3.0` (ENGINE_VERSION 1.39.0; D157 took 1.38.0): an item
--    field `rest_s_between_sides`, planned on each left row. constants_hash = the previous versions' (no params change;
--    default params 1.0.10).
-- 3. oap@1.18.0: 14 jsonb operations on the published 1.17.0 row (version, engine >=1.39.0, 4 params, the exercise,
--    vars pinTop and topBar, snapshotVars, A1's and T1's top item, rule prog.A.top, the migration note from 1.17.0),
--    replayed locally to docs/challenges/oap.challenge.v1.json; the guard trigger's server_checksum proves byte equality.
-- Manual rollback (only with explicit user approval): delete the oap@1.18.0 row before any enrollment references it,
-- the two module rows before any recommendation references them, and the exercise, its 6 stimulus rows and the 1.0.9
-- release row after checking that no set_logs or session_exercises use the exercise.

insert into fitness.catalog_releases (version, exercise_count, stimulus_count, jcs_sha256, notes)
values ('1.0.9', 162, 551, '361514ae5d9415a1fcd6aa69f7926298c2b24b27f067b4f9b90601ade9565b4f',
        'Delta on 1.0.8: oa_top_hold_machine, the one-arm top hold on the assisted machine (D158, user decision 2026-12-16).')
on conflict (version) do nothing;

insert into fitness.exercises (id, user_id, client_updated_at, device_id, app_version, slug, name_en, name_nl, aliases, pattern, family, equipment, requires_station, load_mode, allowed_load_modes, bw_fraction, implement_base_kg, laterality, measure, contraction, hold_class, ecc_emphasis, mechanics, curve_class, rest_class, safety_class, grip, stretch_emphasis, stability, skill, axial, systemic, sfr, setup_s, grip_demand, js_elbow_medial, js_elbow_lateral, js_shoulder_ant, js_shoulder_overhead, js_wrist, js_lumbar, js_knee, js_hip, tags, flags_offered, external_refs, evidence_note, catalog_version)
values
  ('4845faea-5a95-5841-94cd-ea1f340de01f'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', 'oa_top_hold_machine', 'One-arm top hold (machine)', 'Top hold (machine)', array['OA top hold machine', 'assisted top hold', 'assisted one-arm lock-off top', 'OAP top hold machine']::text[], 'skill_static', 'skill', array['machine']::text[], array['assisted_pullup_machine']::text[], 'assisted_machine', array['assisted_machine']::text[], 1.0000, 0.00, 'unilateral', 'duration', 'isometric', 'elbow', false, 'skill', null, 'hold', 'high_risk', 'none', 0, 3, 3, 0, 1, 3, 40, 2, 2, 0, 0, 0, 0, 0, 0, 0, array['challenge', 'skill', 'unilateral_pull']::text[], '{}'::text[], '{}'::jsonb, 'Challenge-local row of oap.challenge.v1.json (C10); coefficients from the definition.', '1.0.9')
on conflict (id) do nothing;

insert into fitness.exercise_stimulus (id, user_id, client_updated_at, device_id, app_version, exercise_id, region_id, coeff)
values
  ('6805cc45-c39a-5fda-a765-ac4fd9451b99'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '4845faea-5a95-5841-94cd-ea1f340de01f'::uuid, 'anti_rotation', 0.50),
  ('e1640d89-9efe-52d4-9beb-901e5d89e8fb'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '4845faea-5a95-5841-94cd-ea1f340de01f'::uuid, 'biceps_brachii', 0.50),
  ('cc4b7153-9fe1-50ea-96fc-3cbff90af4b2'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '4845faea-5a95-5841-94cd-ea1f340de01f'::uuid, 'brachialis', 0.50),
  ('c6abc4bc-91bc-5568-9617-6b8cea90d7d8'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '4845faea-5a95-5841-94cd-ea1f340de01f'::uuid, 'brachioradialis', 0.50),
  ('94ffe1c8-8b7b-51bd-bb27-ef4414751726'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '4845faea-5a95-5841-94cd-ea1f340de01f'::uuid, 'lats', 0.50),
  ('6f2323e0-15e4-5ff8-bfe3-6570184895ad'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '4845faea-5a95-5841-94cd-ea1f340de01f'::uuid, 'wrist_flexors_grip', 0.50)
on conflict (id) do nothing;

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'challenge.cds', '1.4.0', layer, '1.39.0', 'active', '1.0.10', constants_hash,
       'docs/CHALLENGE_ENGINE.md section 2.4.7', 'D158: an item may set rest_s_between_sides, the rest after the left side before the right side.'
  from fitness.algorithm_versions
 where module_id = 'challenge.cds' and version = '1.3.0'
on conflict (module_id, version) do nothing;

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'challenge.materialize', '1.3.0', layer, '1.39.0', 'active', '1.0.10', constants_hash,
       'docs/CHALLENGE_ENGINE.md section 6.7', 'D158: each left row of a per-side item carries the item''s rest_s_between_sides.'
  from fitness.algorithm_versions
 where module_id = 'challenge.materialize' and version = '1.2.0'
on conflict (module_id, version) do nothing;

do $$
declare
  base fitness.challenge_definitions;
  d jsonb;
  r fitness.challenge_definitions;
begin
  select * into base from fitness.challenge_definitions where slug = 'oap' and version = '1.17.0' and user_id is null;
  if base.id is null then
    raise exception '095: oap@1.17.0 is missing';
  end if;
  if base.server_checksum <> 'a2ac2a4d253a6eeaa5adc789dc90f3ecb8abb4d153846b5f4825dd05d1db0713' then
    raise exception '095: oap@1.17.0 differs from the frozen file (server_checksum %)', base.server_checksum;
  end if;
  if base.definition #>> '{exercises,6,key}' <> 'oa_top_hold' or base.definition #>> '{state,vars,11,name}' <> 'pinHold90'
     or base.definition #>> '{templates,A1,items,4,key}' <> 'top' or base.definition #>> '{templates,T1,items,5,key}' <> 'top'
     or base.definition #>> '{rules,38,id}' <> 'prog.A.hold90' or base.definition #>> '{rules,39,id}' <> 'prog.A.sth' then
    raise exception '095: oap@1.17.0 does not have the expected items at the patched indexes';
  end if;
  d := base.definition;
  d := jsonb_set(d, array['version']::text[], $j$"1.18.0"$j$::jsonb, false);
  d := jsonb_set(d, array['engine']::text[], $j$">=1.39.0 <2.0.0"$j$::jsonb, false);
  d := jsonb_set(d, array['params', 'topStartPinLb']::text[], $j${"type": "pin", "default": 20, "tag": "D", "source": "D158 (user 2026-12-16: the top hold on the assisted machine, pin 10 or 20 lb; the higher one)", "grade": "engineering-fact", "note": "Init of s.pinTop only."}$j$::jsonb, true);
  d := jsonb_set(d, array['params', 'topHoldDownS']::text[], $j${"type": "duration", "default": 8, "tag": "D", "source": "D158 (the top of the 5-8 s aim: every hold there -> 5 lb less)", "grade": "expert-opinion", "tunable": true, "tunedBy": "top-hold seconds the session after a step"}$j$::jsonb, true);
  d := jsonb_set(d, array['params', 'topHoldUpS']::text[], $j${"type": "duration", "default": 3, "tag": "D", "source": "D158 (weaker arm's best hold under 3 s -> 5 lb more)", "grade": "expert-opinion", "tunable": true, "tunedBy": "top-hold seconds the session after a step"}$j$::jsonb, true);
  d := jsonb_set(d, array['params', 'topHoldsPerRound']::text[], $j${"type": "int", "default": 2, "tag": "D", "source": "D158 (2 holds per arm per round)", "grade": "engineering-fact", "note": "Equals attemptsPerRound of session A's top item; prog.A.top counts every planned hold with it."}$j$::jsonb, true);
  d := jsonb_insert(d, array['exercises', '7']::text[], $j${"key": "oa_top_hold_machine", "local": true, "name": {"en": "One-arm top hold (machine)", "nl": "Top hold (machine)"}, "type": "assisted_isometric_hold", "pattern": "skill_static", "laterality": "unilateral", "grip": "param:grip", "implement": "assisted_pullup_machine", "loadMode": "assisted_machine", "fBw": 1.0, "regions": {"lats": 0.5, "biceps_brachii": 0.5, "brachialis": 0.5, "brachioradialis": 0.5, "wrist_flexors_grip": 0.5, "anti_rotation": 0.5}, "tags": ["unilateral_pull", "skill", "challenge"], "logAs": "hold", "holdKind": "isometric", "holdClass": "elbow", "effortChips": true, "entersSse": false, "jointStress": {"elbow_medial": 2}, "gripDemand": 2, "requiresStation": ["assisted_pullup_machine"], "setupS": 40, "note": "D158: session A's top hold on the assisted machine until the pin is earned down to the bar."}$j$::jsonb, false);
  d := jsonb_insert(d, array['state', 'vars', '12']::text[], $j${"name": "pinTop", "type": "pin", "init": "onboard.pinTop ?? p.topStartPinLb", "tag": "D", "note": "D158: the pin of session A's assisted top hold."}$j$::jsonb, false);
  d := jsonb_insert(d, array['state', 'vars', '13']::text[], $j${"name": "topBar", "type": "bool", "init": "false", "tag": "D", "note": "D158: true once the top hold is earned past pin 0 and goes back to the bar without help."}$j$::jsonb, false);
  d := jsonb_set(d, array['state', 'snapshotVars']::text[], $j$["wpuA", "wpuB", "wpuC", "kgPerRep", "negB", "negReset", "pinA", "pinC", "pinHold90", "pinTop", "topBar", "fingerLevel", "sthS", "plankS", "plankLoadKg", "oaHangS"]$j$::jsonb, false);
  d := jsonb_set(d, array['templates', 'A1', 'items', '4']::text[], $j${"key": "top", "exercise": {"expr": "s.topBar ? 'oa_top_hold' : 'oa_top_hold_machine'"}, "role": "main", "rounds": 2, "attemptsPerRound": 2, "hold_s": [5, 8], "perSide": true, "sideOrder": ["L", "R"], "assistPin": "s.topBar ? null : (s.reentry ? s.pinTop + p.reentryPinOffsetLb : s.pinTop)", "creditRir": 2, "rest_s": 90, "rest_s_between_sides": 60, "progression": "rule", "note": {"en": "Pull up, then hold the top with one arm, chin over the bar; 2 holds per arm per round, a few breaths between them, aim 5-8 s. Every hold 8 s: 5 lb less next time."}}$j$::jsonb, false);
  d := jsonb_set(d, array['templates', 'T1', 'items', '5']::text[], $j${"key": "top", "metric": "oa_top_hold_s", "exercise": "oa_top_hold", "role": "test", "perSide": true, "sideOrder": ["L", "R"], "attempts": 3, "record": "max", "rest_s": 120, "rest_s_between_sides": 60, "protocol": {"en": "Chosen grip, best attempt."}}$j$::jsonb, false);
  d := jsonb_insert(d, array['rules', '39']::text[], $j${"id": "prog.A.top", "tag": "D", "stage": "progression", "prio": 50, "on": ["session.completed"], "allowInFrozen": true, "allowInFrozenNote": "D158: the easier branch is guarded by mode == 'normal'; only the protective branch (more help) acts in frozen modes.", "if": "sess.slot == 'A' && valid('top') && count(ex.top.L.hold_s) > 0 && count(ex.top.R.hold_s) > 0", "let": [{"name": "allHeld", "expr": "count(ex.top.hold_s) >= ex.top.plannedRows * p.topHoldsPerRound && min(ex.top.hold_s) >= p.topHoldDownS"}, {"name": "weak", "expr": "min(max(ex.top.L.hold_s), max(ex.top.R.hold_s)) < p.topHoldUpS"}, {"name": "base", "expr": "count(ex.top.pin) > 0 ? max(0lb, last(ex.top.pin) - (s.reentry ? p.reentryPinOffsetLb : 0lb)) : s.pinTop"}], "then": [{"if": "weak", "do": [{"if": "s.topBar", "do": [{"set": "s.topBar", "to": "false"}, {"set": "s.pinTop", "to": "0lb"}], "else": [{"set": "s.pinTop", "to": "roundPin(base + p.pinDropLb, 'up')"}]}], "else": [{"if": "allHeld && mode == 'normal' && !s.topBar", "do": [{"if": "base <= 0lb", "do": [{"set": "s.topBar", "to": "true"}], "else": [{"set": "s.pinTop", "to": "max(0lb, base - p.pinDropLb)"}]}]}]}], "explain": {"en": "Top hold: every hold 8 s or more: 5 lb less help next time (from pin 0: the bar, no help). Weaker arm's best hold under 3 s: 5 lb more help (from the bar: the machine at pin 0)."}, "source": "D158 (user 2026-12-16)"}$j$::jsonb, false);
  d := jsonb_set(d, array['migrations', '1.17.0']::text[], $j${"varMap": {}, "defaults": {}, "notes": "D158: session A's top hold goes on the assisted machine (oa_top_hold_machine) at s.pinTop, 2 rounds of 2 holds per arm aiming at 5-8 s, 60 s between the arms; prog.A.top drops the pin 5 lb when every hold reaches 8 s (past pin 0: the bar, s.topBar) and raises it 5 lb when the weaker arm's best is under 3 s. The test day's top hold stays without help, with 60 s between the arms. New vars pinTop (20 lb) and topBar (false) start from their init. Needs engine 1.39.0 (rest_s_between_sides)."}$j$::jsonb, true);

  insert into fitness.challenge_definitions
    (id, user_id, slug, version, status, schema_version, engine_range, title_en, title_nl, definition,
     jcs_sha256, server_checksum, client_updated_at, device_id, app_version)
  values ('036fb233-db89-56c9-a4f6-7f434bbd2266'::uuid, null, 'oap', '1.18.0', 'published', base.schema_version, '>=1.39.0 <2.0.0',
          base.title_en, base.title_nl, d, '3a93e27a3127f782702dd784a6b119d3b5d0c9b8a9bc3d1e073635aaa7d6134d', repeat('0', 64), now(),
          'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration')
  on conflict (id) do nothing;

  select * into r from fitness.challenge_definitions where id = '036fb233-db89-56c9-a4f6-7f434bbd2266';
  if r.id is null then
    raise exception '095: oap@1.18.0 was not inserted';
  end if;
  if r.status <> 'published' or r.jcs_sha256 <> '3a93e27a3127f782702dd784a6b119d3b5d0c9b8a9bc3d1e073635aaa7d6134d' or r.engine_range <> '>=1.39.0 <2.0.0' then
    raise exception '095: unexpected status %, jcs_sha256 % or engine_range %', r.status, r.jcs_sha256, r.engine_range;
  end if;
  if r.server_checksum <> 'b0a026cb713ca4a5dfd671b25236eacf93e25b217d2f4755d4a057a5d8716391' then
    raise exception '095: server_checksum % differs from the local file', r.server_checksum;
  end if;
end;
$$;

-- Assertions: 162 active global exercises, 551 global stimulus rows, 34 transfer ratios, the new row at 1.0.9, the two
-- module rows at engine 1.39.0 with their previous constants_hash.
do $$
begin
  if (select count(*) from fitness.exercises where user_id is null and retired_at is null) <> 162 then
    raise exception '095: expected 162 active global exercises';
  end if;
  if (select count(*) from fitness.exercise_stimulus where user_id is null and deleted_at is null) <> 551 then
    raise exception '095: expected 551 global stimulus rows';
  end if;
  if (select count(*) from fitness.exercise_transfer_ratios) <> 34 then
    raise exception '095: expected 34 transfer ratios';
  end if;
  if not exists (select 1 from fitness.exercises where id = '4845faea-5a95-5841-94cd-ea1f340de01f' and slug = 'oa_top_hold_machine' and catalog_version = '1.0.9'
                 and load_mode = 'assisted_machine') then
    raise exception '095: oa_top_hold_machine is not at 1.0.9';
  end if;
  if (select constants_hash from fitness.algorithm_versions where module_id = 'challenge.cds' and version = '1.4.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'challenge.cds' and version = '1.3.0') then
    raise exception '095: challenge.cds@1.4.0 missing or with another constants_hash';
  end if;
  if (select constants_hash from fitness.algorithm_versions where module_id = 'challenge.materialize' and version = '1.3.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'challenge.materialize' and version = '1.2.0') then
    raise exception '095: challenge.materialize@1.3.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.39.0') <> 2 then
    raise exception '095: expected 2 module versions for engine 1.39.0';
  end if;
end;
$$;
