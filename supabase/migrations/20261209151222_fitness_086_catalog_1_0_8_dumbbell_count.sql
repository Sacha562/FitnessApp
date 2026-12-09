-- fitness_086_catalog_1_0_8_dumbbell_count (data): DECISIONS D142; ALGORITHMS B2.4, B2.6; catalog 1.0.8
--
-- Applied 2026-12-09 as version 20261209151222 under the name `fitness_085_catalog_1_0_8_dumbbell_count`, after the
-- data repair `fitness_085_repair_bss_left_8kg` had taken 085 (sessions in parallel); numbered 086 here.
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.
-- Delta release on 1.0.7 (user, 2026-12-09: "most people split the weight in two dumbbells while doing split
-- squats", then "Yes, as proposed"): two new reserved tags set the dumbbells held per logged row where the laterality
-- default is wrong. `two_dumbbells` (a dumbbell in each hand, implement_count 2 per side row) on
-- bulgarian_split_squat_db, reverse_lunge_db, walking_lunge_db, step_up_db and single_leg_rdl_db; `one_dumbbell` (one
-- dumbbell in both hands, implement_count 1) on goblet_squat_db. Only these 6 rows change; their catalog_version
-- moves to 1.0.8. Rows are stamped with the migration device and client_updated_at = now().
-- Registers `load@1.2.0` (ENGINE_VERSION 1.34.0): LOAD-1 reads the tags. constants_hash = the `load` slice, unchanged
-- (no params change; default params stay 1.0.9).
-- jcs_sha256 = Jcs.sha256Hex of algo/src/main/resources/fitness/catalog/catalog-1.0.8.json (161 exercises,
-- 545 stimulus rows, 34 transfer ratios).
-- Set logs are not touched here (the Bulgarian split squat's logged sets keep implement_count 1).
-- Manual rollback (only with explicit user approval): set the 6 rows' tags back to '{}' and catalog_version to
-- '1.0.7', delete the 1.0.8 release row, and delete load@1.2.0 before any recommendation references it.

insert into fitness.catalog_releases (version, exercise_count, stimulus_count, jcs_sha256, notes)
values ('1.0.8', 161, 545, '5c1bb8303060d4e31f2fe1c10b235560a37939396e8f3a5c4f6a160e906a4849',
        'Delta on 1.0.7: tags two_dumbbells (5 one-sided leg lifts) and one_dumbbell (goblet squat) (D142, user decision 2026-12-09).')
on conflict (version) do nothing;

update fitness.exercises e
set tags = v.tags, catalog_version = '1.0.8', client_updated_at = now(),
    device_id = 'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, app_version = 'migration'
from (values
  ('bulgarian_split_squat_db', array['two_dumbbells']::text[]),
  ('goblet_squat_db', array['one_dumbbell']::text[]),
  ('reverse_lunge_db', array['two_dumbbells']::text[]),
  ('single_leg_rdl_db', array['two_dumbbells']::text[]),
  ('step_up_db', array['two_dumbbells']::text[]),
  ('walking_lunge_db', array['two_dumbbells']::text[])
) as v(slug, tags)
where e.user_id is null and e.slug = v.slug and e.tags is distinct from v.tags;

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'load', '1.2.0', layer, '1.34.0', 'active', '1.0.9', constants_hash,
       'docs/ALGORITHMS.md section B2.6', 'D142: catalog tags two_dumbbells / one_dumbbell set the dumbbells held per row.'
  from fitness.algorithm_versions
 where module_id = 'load' and version = '1.1.0'
on conflict (module_id, version) do nothing;

do $$
begin
  if (select count(*) from fitness.exercises where user_id is null and catalog_version = '1.0.8') <> 6 then
    raise exception '085: expected 6 global exercises at 1.0.8';
  end if;
  if (select count(*) from fitness.exercises where user_id is null and 'two_dumbbells' = any(tags)) <> 5
     or (select count(*) from fitness.exercises where user_id is null and 'one_dumbbell' = any(tags)) <> 1 then
    raise exception '085: dumbbell-count tags not on the expected rows';
  end if;
  if (select count(*) from fitness.exercises where user_id is null and retired_at is null) <> 161 then
    raise exception '085: expected 161 global exercises';
  end if;
  if (select constants_hash from fitness.algorithm_versions where module_id = 'load' and version = '1.2.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'load' and version = '1.1.0') then
    raise exception '085: load@1.2.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.34.0') <> 1 then
    raise exception '085: expected 1 module version for engine 1.34.0';
  end if;
end;
$$;
