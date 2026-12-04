-- fitness_083_catalog_1_0_6_back_ext_machine_vbar (data): DECISIONS D138; DATA_MODEL 9.1.7; catalog 1.0.6
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.
-- Delta release on 1.0.5 (user, 2026-12-04: "Add the back extension machine, with weight stack. Also add the tricep
-- pulldown with V-bar."):
-- - equipment_types: new station `back_extension_machine` (weight stack in kg by default, as the other selectorized
--   machines). No gym_equipment rows: the Equipment page lists it ticked and writes the row when saved.
-- - exercises: `back_extension_machine` (seated, stack; erectors 1.0, glute_max 0.25) and `triceps_pushdown_vbar`
--   (the bar pushdown with the V-bar), each with its stimulus rows; transfer ratios V-bar <-> bar 1.0 and
--   rope -> V-bar 1.1, V-bar -> rope 0.9. exercises.catalog_version is "the version in which the row last changed",
--   so only these rows are at 1.0.6. Rows as printed by `gradlew :sim:run --args="seedgen-catalog 1.0.6"`;
--   jcs_sha256 = Jcs.sha256Hex of algo/src/main/resources/fitness/catalog/catalog-1.0.6.json (161 exercises,
--   545 stimulus rows, 34 transfer ratios).
-- Manual rollback (only with explicit user approval): delete the 4 transfer ratios and 4 stimulus rows of the two
-- exercises, the two exercises, the 1.0.6 release row and the `back_extension_machine` type (after checking that no
-- set_logs or gym_equipment rows use them).

insert into fitness.equipment_types (key, category, default_scheme_type, default_load_scheme, portable, label_en, label_nl, active, sort, updated_at)
values ('back_extension_machine', 'station', 'stack',
        '{"type": "stack", "unit": "kg", "start": null, "step": null, "max": null, "add_on_steps": [], "ratio": 1.0}'::jsonb,
        false, 'Back extension machine', 'Rugstrekmachine', true, 272, now())
on conflict (key) do nothing;

insert into fitness.catalog_releases (version, exercise_count, stimulus_count, jcs_sha256, notes)
values ('1.0.6', 161, 545, '44050c0bfa8ff61824983dc2aea55dfb171905f2cd90ca2f3d0da6b87ed9dd5e',
        'Delta on 1.0.5: the seated back extension machine on its own stack station and the triceps pushdown with the V-bar (D138, user decision 2026-12-04).')
on conflict (version) do nothing;

insert into fitness.exercises (id, user_id, client_updated_at, device_id, app_version, slug, name_en, name_nl, aliases, pattern, family, equipment, requires_station, load_mode, allowed_load_modes, bw_fraction, implement_base_kg, laterality, measure, contraction, hold_class, ecc_emphasis, mechanics, curve_class, rest_class, safety_class, grip, stretch_emphasis, stability, skill, axial, systemic, sfr, setup_s, grip_demand, js_elbow_medial, js_elbow_lateral, js_shoulder_ant, js_shoulder_overhead, js_wrist, js_lumbar, js_knee, js_hip, tags, flags_offered, external_refs, evidence_note, catalog_version)
values
  ('55664f81-e14f-5319-88ab-b77f6a8d7cd1'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', 'back_extension_machine', 'Back extension machine', 'Rugstrekmachine', array['lower back machine', 'lumbar extension machine']::text[], 'hip_ext', 'hinge', array['machine']::text[], array['back_extension_machine']::text[], 'external', array['external']::text[], 0.0000, 0.00, 'bilateral', 'reps', 'dynamic', null, false, 'isolation', 'lower_isolation', 'isolation', 'machine', 'none', 0, 1, 1, 0, 1, 4, 40, 0, 0, 0, 0, 0, 0, 1, 0, 0, '{}'::text[], '{}'::text[], '{}'::jsonb, 'Seated back extension on a weight stack (D138): the pelvis is braced and the trunk extends against the pad, mostly spinal extension with little hip extension, so erectors prime mover and glute_max 0.25 (expert-opinion).', '1.0.6'),
  ('1be2c115-9077-5d68-b08a-554cd3a15f6b'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', 'triceps_pushdown_vbar', 'Triceps pushdown, V-bar', 'Triceps pushdown met V-stang', array['V-bar pushdown', 'tricep pulldown']::text[], 'elbow_ext', 'ext', array['cable']::text[], array['cable_station']::text[], 'external', array['external']::text[], 0.0000, 0.00, 'bilateral', 'reps', 'dynamic', null, false, 'isolation', 'upper_isolation', 'isolation', 'cable', 'none', 0, 1, 1, 0, 1, 5, 45, 0, 0, 0, 0, 0, 0, 0, 0, 0, '{}'::text[], '{}'::text[], '{"fedb_id":"Triceps_Pushdown_-_V-Bar_Attachment"}'::jsonb, 'Maeo 2023 (moderate): overhead extension favours the long head; pushdowns the lateral/medial heads.', '1.0.6')
on conflict (id) do nothing;

insert into fitness.exercise_stimulus (id, user_id, client_updated_at, device_id, app_version, exercise_id, region_id, coeff)
values
  ('6d07a2ed-e3d8-5591-b904-a1d09c447283'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '55664f81-e14f-5319-88ab-b77f6a8d7cd1'::uuid, 'erectors', 1.00),
  ('ab1f9823-0ad3-5fbf-a63b-d08367e218f7'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '55664f81-e14f-5319-88ab-b77f6a8d7cd1'::uuid, 'glute_max', 0.25),
  ('401f7c7f-c2b1-54ae-a5f8-835b3171a86f'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '1be2c115-9077-5d68-b08a-554cd3a15f6b'::uuid, 'triceps_lat_med', 1.00),
  ('a6e72aed-4432-55cf-b5cd-d70eb49eb6c5'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '1be2c115-9077-5d68-b08a-554cd3a15f6b'::uuid, 'triceps_long', 0.75)
on conflict (id) do nothing;

insert into fitness.exercise_transfer_ratios (from_exercise_id, to_exercise_id, ratio, evidence, catalog_version)
values
  ('fca061cc-9304-5c83-9e57-3456c292b78c'::uuid, '1be2c115-9077-5d68-b08a-554cd3a15f6b'::uuid, 1.0000, 'expert-opinion; same pushdown, V-bar handle (D138, expert-opinion)', '1.0.6'),
  ('f7c00555-f7a9-5391-8224-c16d3d070464'::uuid, '1be2c115-9077-5d68-b08a-554cd3a15f6b'::uuid, 1.1000, 'expert-opinion; as the bar: a fixed handle allows slightly more load (D138, expert-opinion)', '1.0.6'),
  ('1be2c115-9077-5d68-b08a-554cd3a15f6b'::uuid, 'fca061cc-9304-5c83-9e57-3456c292b78c'::uuid, 1.0000, 'expert-opinion; inverse of the above', '1.0.6'),
  ('1be2c115-9077-5d68-b08a-554cd3a15f6b'::uuid, 'f7c00555-f7a9-5391-8224-c16d3d070464'::uuid, 0.9000, 'expert-opinion; inverse of the above', '1.0.6')
on conflict (from_exercise_id, to_exercise_id) do nothing;

-- Assertions: 161 active global exercises, 545 global stimulus rows, 34 transfer ratios, the two new rows at 1.0.6.
do $$
begin
  if (select count(*) from fitness.exercises where user_id is null and retired_at is null) <> 161 then
    raise exception '083: expected 161 active global exercises';
  end if;
  if (select count(*) from fitness.exercise_stimulus where user_id is null and deleted_at is null) <> 545 then
    raise exception '083: expected 545 global stimulus rows';
  end if;
  if (select count(*) from fitness.exercise_transfer_ratios) <> 34 then
    raise exception '083: expected 34 transfer ratios';
  end if;
  if (select count(*) from fitness.exercises where user_id is null and catalog_version = '1.0.6'
      and slug in ('back_extension_machine', 'triceps_pushdown_vbar')) <> 2 then
    raise exception '083: the two new exercises are not at 1.0.6';
  end if;
  if exists (select 1 from fitness.exercises e where e.user_id is null and e.retired_at is null
             and exists (select 1 from unnest(e.requires_station) k where k not in (select key from fitness.equipment_types))) then
    raise exception '083: an exercise requires an unknown station';
  end if;
end;
$$;
