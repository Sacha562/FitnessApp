-- fitness_096_catalog_1_0_10_stiff_leg_deadlift (data): DECISIONS D161; catalog 1.0.10
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent. Apply to BOTH projects (the shared
-- nuvjdvpqibqeyafzgaye and the dedicated mgentnlkiyjgfntheipt, D151).
-- Delta release on 1.0.9 (user, 2026-12-22: "Add stiff leg deadlift (SLD) to the exercises catalog"):
-- - exercises: `stiff_leg_deadlift_barbell` with its 5 stimulus rows (the Romanian deadlift's with erectors 0.75) and
--   the transfer ratios Romanian deadlift -> stiff-leg 0.9 and back 1.11.
-- - `rdl_barbell` loses the aliases "stiff-leg deadlift" and "SLDL", which now name the new exercise; the row moves to
--   1.0.10, stamped with the migration device and client_updated_at = now() so a pull brings it to every phone.
-- Rows as printed by `gradlew :sim:run --args="seedgen-catalog 1.0.10"`; jcs_sha256 = Jcs.sha256Hex of
-- algo/src/main/resources/fitness/catalog/catalog-1.0.10.json (163 exercises, 556 stimulus rows, 36 transfer ratios).
-- Manual rollback (only with explicit user approval): after checking that no set_logs or session_exercises use the
-- exercise, delete its 2 transfer ratios, 5 stimulus rows and the exercise, restore the two aliases of `rdl_barbell`
-- (catalog_version 1.0.7) and delete the 1.0.10 release row.

insert into fitness.catalog_releases (version, exercise_count, stimulus_count, jcs_sha256, notes)
values ('1.0.10', 163, 556, 'efb5569ed153b65a46fb6a812b5d6280caa6d73fbedede99ec0cf425b8b804e2',
        'Delta on 1.0.9: the barbell stiff-leg deadlift as an exercise of its own (D161, user decision 2026-12-22).')
on conflict (version) do nothing;

insert into fitness.exercises (id, user_id, client_updated_at, device_id, app_version, slug, name_en, name_nl, aliases, pattern, family, equipment, requires_station, load_mode, allowed_load_modes, bw_fraction, implement_base_kg, laterality, measure, contraction, hold_class, ecc_emphasis, mechanics, curve_class, rest_class, safety_class, grip, stretch_emphasis, stability, skill, axial, systemic, sfr, setup_s, grip_demand, js_elbow_medial, js_elbow_lateral, js_shoulder_ant, js_shoulder_overhead, js_wrist, js_lumbar, js_knee, js_hip, tags, flags_offered, external_refs, evidence_note, catalog_version)
values
  ('777f1ff3-4b5c-5faa-b16e-d8e2febf9cb1'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', 'stiff_leg_deadlift_barbell', 'Stiff-leg deadlift', 'Deadlift met gestrekte benen', array['SLD', 'SLDL', 'stiff-legged deadlift', 'straight-leg deadlift', 'barbell stiff-leg deadlift', 'BB SLDL']::text[], 'hinge', 'hinge', array['barbell']::text[], array['barbell']::text[], 'external', array['external']::text[], 0.0000, 0.00, 'bilateral', 'reps', 'dynamic', null, false, 'compound', 'lower_free_compound', 'compound_lower', 'free_compound', 'none', 2, 2, 2, 2, 3, 2, 150, 2, 0, 0, 0, 0, 0, 3, 0, 1, '{}'::text[], '{}'::text[], '{"fedb_id":"Stiff-Legged_Barbell_Deadlift"}'::jsonb, 'Stiff-leg deadlift (D161): nearly straight, fixed knees and the bar lowered in front of the feet towards the floor. The longer lever to the lower back makes the erectors a strong synergist and the lumbar stress that of the deadlift; the rest is as the Romanian deadlift (expert-opinion).', '1.0.10')
on conflict (id) do nothing;

insert into fitness.exercise_stimulus (id, user_id, client_updated_at, device_id, app_version, exercise_id, region_id, coeff)
values
  ('6066cafd-0ca5-586a-acc3-09880f224fc2'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '777f1ff3-4b5c-5faa-b16e-d8e2febf9cb1'::uuid, 'adductors', 0.50),
  ('fae325bb-87ae-5990-974d-218332eaf8d6'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '777f1ff3-4b5c-5faa-b16e-d8e2febf9cb1'::uuid, 'erectors', 0.75),
  ('ce2c98ea-9815-5eb8-a34b-78247ca92477'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '777f1ff3-4b5c-5faa-b16e-d8e2febf9cb1'::uuid, 'glute_max', 0.50),
  ('18334dc7-1e2a-50fc-8ae7-d341d9649e31'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '777f1ff3-4b5c-5faa-b16e-d8e2febf9cb1'::uuid, 'hams_biarticular', 1.00),
  ('11545f38-3fd9-58db-84c5-2e0ad35226d7'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '777f1ff3-4b5c-5faa-b16e-d8e2febf9cb1'::uuid, 'wrist_flexors_grip', 0.50)
on conflict (id) do nothing;

insert into fitness.exercise_transfer_ratios (from_exercise_id, to_exercise_id, ratio, evidence, catalog_version)
values
  ('fbad4a7c-bd35-5c97-bd21-5d5533639c4e'::uuid, '777f1ff3-4b5c-5faa-b16e-d8e2febf9cb1'::uuid, 0.9000, 'expert-opinion; straighter knees and a longer lever allow slightly less load (D161, expert-opinion)', '1.0.10'),
  ('777f1ff3-4b5c-5faa-b16e-d8e2febf9cb1'::uuid, 'fbad4a7c-bd35-5c97-bd21-5d5533639c4e'::uuid, 1.1100, 'expert-opinion; inverse of the above', '1.0.10')
on conflict (from_exercise_id, to_exercise_id) do nothing;

update fitness.exercises
set aliases = array['rdl', 'barbell RDL', 'BB RDL']::text[], catalog_version = '1.0.10', client_updated_at = now(),
    device_id = 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, app_version = 'migration'
where user_id is null and slug = 'rdl_barbell'
  and aliases is distinct from array['rdl', 'barbell RDL', 'BB RDL']::text[];

-- Assertions: 163 active global exercises, 556 global stimulus rows, 36 transfer ratios, 720 aliases, both rows at 1.0.10.
do $$
begin
  if (select count(*) from fitness.exercises where user_id is null and retired_at is null) <> 163 then
    raise exception '096: expected 163 active global exercises';
  end if;
  if (select count(*) from fitness.exercise_stimulus where user_id is null and deleted_at is null) <> 556 then
    raise exception '096: expected 556 global stimulus rows';
  end if;
  if (select count(*) from fitness.exercise_transfer_ratios) <> 36 then
    raise exception '096: expected 36 transfer ratios';
  end if;
  if (select sum(cardinality(aliases)) from fitness.exercises where user_id is null and retired_at is null) <> 720 then
    raise exception '096: expected 720 aliases';
  end if;
  if (select count(*) from fitness.exercises where user_id is null and catalog_version = '1.0.10'
      and slug in ('stiff_leg_deadlift_barbell', 'rdl_barbell')) <> 2 then
    raise exception '096: the two changed exercises are not at 1.0.10';
  end if;
end;
$$;
