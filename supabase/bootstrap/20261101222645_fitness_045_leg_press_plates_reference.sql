-- fitness_045_leg_press_plates_reference (fresh project only) - supabase/bootstrap/README.md; DECISIONS D64-D67, D151
--
-- Replaces 20261101222645_fitness_045_leg_press_plates.sql on a NEW fitness project (never on the shared project,
-- where 045 is applied). 045 mixed reference data with repairs of the owner's rows and refuses to run when the
-- owner's session of 1 Nov is missing, so a fresh database cannot apply it. This file carries exactly the
-- reference part of 045, copied statement for statement: equipment_types `leg_press` as the 45 degree sled (plates)
-- and the new `leg_press_seated` and `landmine` stations; catalog release 1.0.4; the global exercise rows
-- `leg_press_seated`, `back_extension_45`, `tbar_row`, `landmine_press`, `lying_leg_curl` and `seated_leg_curl`; the
-- two gastrocnemius stimulus rows; and 045's catalog assertions. The owner's gym_equipment and set_logs repairs and
-- their assertions are left out (no user rows exist on a new project).
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.

update fitness.equipment_types
set default_scheme_type = 'plates',
    default_load_scheme = (select default_load_scheme from fitness.equipment_types where key = 'smith_machine'),
    label_en = '45° leg press', label_nl = 'Beenpers 45°', updated_at = now()
where key = 'leg_press' and default_scheme_type = 'stack';

insert into fitness.equipment_types (key, category, default_scheme_type, default_load_scheme, portable, label_en, label_nl, active, sort, updated_at)
values ('leg_press_seated', 'station', 'stack',
        '{"type": "stack", "unit": "kg", "start": null, "step": null, "max": null, "add_on_steps": [], "ratio": 1.0}'::jsonb,
        false, 'Seated leg press', 'Zittende beenpers', true, 185, now())
on conflict (key) do nothing;

insert into fitness.equipment_types (key, category, default_scheme_type, default_load_scheme, portable, label_en, label_nl, active, sort, updated_at)
values ('landmine', 'station', 'stack',
        '{"type": "stack", "unit": "kg", "start": 0, "step": 1.25, "max": 100, "add_on_steps": [], "ratio": 1.0}'::jsonb,
        false, 'Landmine (plates on one sleeve)', 'Landmine (schijven aan één kant)', true, 75, now())
on conflict (key) do nothing;

insert into fitness.catalog_releases (version, exercise_count, stimulus_count, jcs_sha256, notes)
values ('1.0.4', 159, 541, 'ec29a109c937f90f35a1aa0eac2ab4c1342083a0259659e05b96871d8136c0bc',
        'Delta on 1.0.3: leg_press_seated moves to its own station leg_press_seated, leg_press is the plate-loaded 45° sled (D64); back_extension_45 is bodyweight with an optional held plate, f_bw 0.6 (D65); tbar_row and landmine_press load one sleeve on the new landmine station, bar share 10 kg (D66); lying and seated leg curls gain gastrocnemius 0.25, fatigue only (D67). User decisions 2026-11-01.')
on conflict (version) do nothing;

update fitness.exercises
set requires_station = array['leg_press_seated']::text[], catalog_version = '1.0.4', client_updated_at = now(), app_version = 'migration'
where user_id is null and slug = 'leg_press_seated' and requires_station = array['leg_press']::text[];

update fitness.exercises
set load_mode = 'bodyweight', allowed_load_modes = array['bodyweight', 'bodyweight_plus_external']::text[], bw_fraction = 0.6,
    evidence_note = '45-degree back extension performed with spinal flexion/extension: erectors prime mover (expert-opinion). Bodyweight with an optional held plate (D65): f_bw 0.6, the upper body above the hips is about 0.68 of bodyweight (segment tables) and the 45-degree bench shortens its lever (expert-opinion, weak).',
    catalog_version = '1.0.4', client_updated_at = now(), app_version = 'migration'
where user_id is null and slug = 'back_extension_45' and load_mode = 'external';

update fitness.exercises
set requires_station = array['landmine', 'barbell']::text[], implement_base_kg = 10,
    aliases = case when slug = 'tbar_row' then array['landmine row']::text[] else aliases end,
    evidence_note = 'Landmine (D66): plates on one sleeve, entered as their total; about half of the 20 kg bar rests on the hinge, so the bar counts 10 kg (expert-opinion).',
    catalog_version = '1.0.4', client_updated_at = now(), app_version = 'migration'
where user_id is null and slug in ('tbar_row', 'landmine_press') and requires_station = array['barbell']::text[];

insert into fitness.exercise_stimulus (id, user_id, client_updated_at, device_id, app_version, exercise_id, region_id, coeff)
values
  ('afc21223-0c92-5215-9178-b7d69e76bf8b'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '436cd85b-5bd6-564c-ab26-f2ae9cf20240'::uuid, 'gastrocnemius', 0.25),
  ('a0392ad7-63c4-547b-ad0d-1e7af5cce195'::uuid, null, now(), 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration', '60fb95a8-7b49-58a8-b302-b33831c5c30d'::uuid, 'gastrocnemius', 0.25)
on conflict (id) do nothing;

update fitness.exercises
set evidence_note = case slug
      when 'lying_leg_curl' then 'The gastrocnemius crosses the knee and works in leg curls (EMG), but no trial shows calf growth from them: gastrocnemius 0.25, fatigue only (C44, D67).'
      else 'Maeo 2021 (moderate): seated curls train the hamstrings at long length. The gastrocnemius crosses the knee and works in leg curls (EMG), but no trial shows calf growth from them: gastrocnemius 0.25, fatigue only (C44, D67).'
    end,
    catalog_version = '1.0.4', client_updated_at = now(), app_version = 'migration'
where user_id is null and slug in ('lying_leg_curl', 'seated_leg_curl');

-- Assertions.
do $$
begin
  if (select count(*) from fitness.exercises where user_id is null and catalog_version = '1.0.4') <> 6 then
    raise exception 'catalog 1.0.4: expected 6 rows at 1.0.4';
  end if;
  if (select count(*) from fitness.exercise_stimulus where user_id is null and deleted_at is null) <> 541 then
    raise exception 'catalog 1.0.4: expected 541 global stimulus rows';
  end if;
  if (select count(*) from fitness.exercises where user_id is null and retired_at is null) <> 159 then
    raise exception 'catalog 1.0.4: expected 159 active global exercises';
  end if;
  if exists (select 1 from fitness.exercises e where e.user_id is null and e.retired_at is null
             and exists (select 1 from unnest(e.requires_station) k where k not in (select key from fitness.equipment_types))) then
    raise exception '045: an exercise requires an unknown station';
  end if;
end;
$$;
