-- fitness_065_calf_machines_reference (fresh project only) - supabase/bootstrap/README.md; DECISIONS D101, D102, D151
--
-- Replaces 20261107163247_fitness_065_calf_machines_plates.sql on a NEW fitness project (never on the shared project,
-- where 065 is applied). 065 mixed reference data with the two users' calf machine rows and the owner's calf sets,
-- and asserts that two standing calf rows exist, so a fresh database cannot apply it. This file carries exactly the
-- reference part, copied statement for statement: equipment_types `calf_machine` as the seated calf machine (plates)
-- and the new `calf_machine_standing` station; catalog release 1.0.5; the global exercise rows
-- `standing_calf_raise_machine` and `back_extension_45`; and 065's catalog assertions. The users' gym_equipment and
-- set_logs changes and their assertions are left out (no user rows exist on a new project).
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.

update fitness.equipment_types
set default_scheme_type = 'plates',
    default_load_scheme = (select default_load_scheme from fitness.equipment_types where key = 'leg_press'),
    label_en = 'Seated calf machine', label_nl = 'Zittende kuitmachine', updated_at = now()
where key = 'calf_machine' and default_scheme_type = 'stack';

insert into fitness.equipment_types (key, category, default_scheme_type, default_load_scheme, portable, label_en, label_nl, active, sort, updated_at)
select 'calf_machine_standing', 'station', 'plates', default_load_scheme, false, 'Standing calf machine', 'Staande kuitmachine', true, 262, now()
  from fitness.equipment_types where key = 'leg_press'
on conflict (key) do nothing;

insert into fitness.catalog_releases (version, exercise_count, stimulus_count, jcs_sha256, notes)
values ('1.0.5', 159, 541, '5cf53c502fb7507b7c72bb4392c42c34857cdcf541158dae05d031191e5dea49',
        'Delta on 1.0.4: standing_calf_raise_machine moves to its own plate-loaded station calf_machine_standing; calf_machine is the seated calf machine (D101); back_extension_45 is tagged held_load (D102).')
on conflict (version) do nothing;

update fitness.exercises
set requires_station = array['calf_machine_standing']::text[], catalog_version = '1.0.5', client_updated_at = now(), app_version = 'migration'
where user_id is null and slug = 'standing_calf_raise_machine' and requires_station = array['calf_machine']::text[];

update fitness.exercises
set tags = array['held_load']::text[], catalog_version = '1.0.5', client_updated_at = now(), app_version = 'migration'
where user_id is null and slug = 'back_extension_45' and tags = array[]::text[];

-- Assertions.
do $$
begin
  if (select count(*) from fitness.exercises where user_id is null and slug = 'standing_calf_raise_machine'
      and requires_station = array['calf_machine_standing']::text[] and catalog_version = '1.0.5') <> 1 then
    raise exception '065: standing_calf_raise_machine not on calf_machine_standing at 1.0.5';
  end if;
  if (select count(*) from fitness.exercises where user_id is null and slug = 'back_extension_45'
      and tags = array['held_load']::text[] and catalog_version = '1.0.5') <> 1 then
    raise exception '065: back_extension_45 not tagged held_load at 1.0.5';
  end if;
  if (select count(*) from fitness.exercises where user_id is null and retired_at is null) <> 159 then
    raise exception '065: expected 159 active global exercises';
  end if;
  if exists (select 1 from fitness.exercises e where e.user_id is null and e.retired_at is null
             and exists (select 1 from unnest(e.requires_station) k where k not in (select key from fitness.equipment_types))) then
    raise exception '065: an exercise requires an unknown station';
  end if;
end;
$$;
