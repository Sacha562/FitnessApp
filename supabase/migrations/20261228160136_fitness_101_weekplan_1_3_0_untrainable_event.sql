-- fitness_101_weekplan_1_3_0_untrainable_event (data): DECISIONS D167; ALGORITHMS_PLANNING 8.6 and 9.4
--
-- No DDL, grant, policy, function, trigger, role or extension. No user rows. Idempotent.
-- Registers `weekplan@1.3.0` and `today@1.7.0` (ENGINE_VERSION 1.42.0): a planned gym event whose session is not possible
-- stays on its day without sets, with its reason, instead of failing the whole week plan. constants_hash = the `weekplan`
-- and `today` slices, unchanged (no params change; default params 1.0.10).
-- Manual rollback (only with explicit user approval): delete both rows before any recommendation references them.

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select a.module_id, v.version, a.layer, '1.42.0', 'active', '1.0.10', a.constants_hash, v.spec_ref, v.description
  from fitness.algorithm_versions a
  join (values
    ('weekplan', '1.2.0', '1.3.0', 'docs/ALGORITHMS_PLANNING.md section 8', 'D167: a planned gym event that cannot be trained stays on its day without sets.'),
    ('today', '1.6.0', '1.7.0', 'docs/ALGORITHMS_PLANNING.md section 9', 'D167: Today follows the week plan when a planned gym event cannot be trained.')
  ) as v (module_id, previous, version, spec_ref, description) on v.module_id = a.module_id and v.previous = a.version
on conflict (module_id, version) do nothing;

do $$
begin
  if (select constants_hash from fitness.algorithm_versions where module_id = 'weekplan' and version = '1.3.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'weekplan' and version = '1.2.0') then
    raise exception '101: weekplan@1.3.0 missing or with another constants_hash';
  end if;
  if (select constants_hash from fitness.algorithm_versions where module_id = 'today' and version = '1.7.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'today' and version = '1.6.0') then
    raise exception '101: today@1.7.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.42.0') <> 2 then
    raise exception '101: expected 2 module versions for engine 1.42.0';
  end if;
end;
$$;
