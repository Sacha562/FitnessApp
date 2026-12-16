-- fitness_094_autoreg_1_6_0_stop_floor_next_load (data): DECISIONS D157; ALGORITHMS B13.4
--
-- No DDL, grant, policy, function, trigger, role or extension. No user rows. Idempotent.
-- Registers `autoreg@1.6.0` (ENGINE_VERSION 1.38.0): AUTO-1's fatigue stop sets its load floor from the lighter of the
-- next set's planned load and the last set's load (no longer the first set's planned load), so a planned back-off
-- load is always a candidate. constants_hash = the `autoreg` slice, unchanged (no params change; default params 1.0.10).
-- Manual rollback (only with explicit user approval): delete autoreg@1.6.0 before any recommendation references it.

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'autoreg', '1.6.0', layer, '1.38.0', 'active', '1.0.10', constants_hash,
       'docs/ALGORITHMS.md section B13.4', 'D157: the fatigue stop''s load floor follows the next set''s planned load, so a planned back-off load always counts.'
  from fitness.algorithm_versions
 where module_id = 'autoreg' and version = '1.5.0'
on conflict (module_id, version) do nothing;

do $$
begin
  if (select constants_hash from fitness.algorithm_versions where module_id = 'autoreg' and version = '1.6.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'autoreg' and version = '1.5.0') then
    raise exception '094: autoreg@1.6.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.38.0') <> 1 then
    raise exception '094: expected 1 module version for engine 1.38.0';
  end if;
end;
$$;
