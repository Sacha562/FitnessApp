-- fitness_102_week_plan_own_sessions (data): DECISIONS D168; ALGORITHMS_PLANNING 8.6
--
-- No DDL, grant, policy, function, trigger, role or extension. No user rows. Idempotent.
-- Registers `weekplan@1.4.0` and `today@1.8.0` (ENGINE_VERSION 1.43.0): the planner scores every plan on the readiness and
-- sets of its own earlier sessions, and Today's options come from the planner. constants_hash = the `weekplan` and `today`
-- slices, unchanged since `weekplan@1.2.0` and `today@1.6.0` (no params change; default params 1.0.10).
-- Follows 101 (D167, engine 1.42.0) and does not depend on its rows.
-- Manual rollback (only with explicit user approval): delete both rows before any recommendation references them.

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select a.module_id, v.version, a.layer, '1.43.0', 'active', '1.0.10', a.constants_hash, v.spec_ref, v.description
  from fitness.algorithm_versions a
  join (values
    ('weekplan', '1.2.0', '1.4.0', 'docs/ALGORITHMS_PLANNING.md section 8', 'D168: every plan is scored on the readiness and sets of its own earlier sessions.'),
    ('today', '1.6.0', '1.8.0', 'docs/ALGORITHMS_PLANNING.md section 9', 'D168: the options use week plans scored on their own sessions.')
  ) as v (module_id, base, version, spec_ref, description) on v.module_id = a.module_id and v.base = a.version
on conflict (module_id, version) do nothing;

do $$
begin
  if (select constants_hash from fitness.algorithm_versions where module_id = 'weekplan' and version = '1.4.0')
     is distinct from 'dfb5c143d1c34403ca3d5ad20933ee8f1a669eb49bdae7178658dcdaf10aadb6' then
    raise exception '102: weekplan@1.4.0 missing or with another constants_hash';
  end if;
  if (select constants_hash from fitness.algorithm_versions where module_id = 'today' and version = '1.8.0')
     is distinct from 'cf9d37fc4e94c01b6f0a5c3cf60acf7b4fe2c21ef7fbe2b6c74a5b610e8c9a2e' then
    raise exception '102: today@1.8.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.43.0') <> 2 then
    raise exception '102: expected 2 module versions for engine 1.43.0';
  end if;
end;
$$;
