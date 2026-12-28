-- fitness_100_allocator_1_2_0_own_mix (data): DECISIONS D166; ALGORITHMS_PLANNING 7.10 and 12.3
--
-- No DDL, grant, policy, function, trigger, role or extension. No user rows. Idempotent.
-- Registers `allocator@1.2.0` and `elig@1.2.0` (ENGINE_VERSION 1.41.0): a user's own mix of legs, push, pull and core
-- trains every picked family, and a safety state that forbids one-arm pulls also removes the general catalog's one-arm
-- pulls. constants_hash = the `allocator` and `elig` slices, unchanged (no params change; default params 1.0.10).
-- Manual rollback (only with explicit user approval): delete both rows before any recommendation references them.

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select a.module_id, '1.2.0', a.layer, '1.41.0', 'active', '1.0.10', a.constants_hash, v.spec_ref, v.description
  from fitness.algorithm_versions a
  join (values
    ('allocator', 'docs/ALGORITHMS_PLANNING.md section 7', 'D166: a user''s own mix of families trains every picked family.'),
    ('elig', 'docs/ALGORITHMS_PLANNING.md section 12', 'D166: a ban on one-arm pulls also covers the general catalog.')
  ) as v (module_id, spec_ref, description) on v.module_id = a.module_id
 where a.version = '1.1.0'
on conflict (module_id, version) do nothing;

do $$
declare
  m text;
begin
  foreach m in array array['allocator', 'elig'] loop
    if (select constants_hash from fitness.algorithm_versions where module_id = m and version = '1.2.0')
       is distinct from (select constants_hash from fitness.algorithm_versions where module_id = m and version = '1.1.0') then
      raise exception '100: %@1.2.0 missing or with another constants_hash', m;
    end if;
  end loop;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.41.0') <> 2 then
    raise exception '100: expected 2 module versions for engine 1.41.0';
  end if;
end;
$$;
