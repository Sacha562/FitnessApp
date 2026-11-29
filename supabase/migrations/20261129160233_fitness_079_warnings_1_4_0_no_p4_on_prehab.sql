-- fitness_079_warnings_1_4_0_no_p4_on_prehab (data): DECISIONS D133; ALGORITHMS B15.2
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.
-- Registers `warnings@1.4.0` (ENGINE_VERSION 1.31.0): WE-P4 is not raised for an exercise the catalog tags `prehab`,
-- and its numbers carry `bound` (warnings.p4_reps) next to `reps`. constants_hash = the `warnings` slice, unchanged
-- (no params change; default params stay 1.0.9).
-- Manual rollback (only with explicit user approval): delete warnings@1.4.0 before any recommendation references it.

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'warnings', '1.4.0', layer, '1.31.0', 'active', '1.0.9', constants_hash,
       'docs/ALGORITHMS.md section B15', 'D133: no WE-P4 note on prehab exercises; WE-P4 names its bound.'
  from fitness.algorithm_versions
 where module_id = 'warnings' and version = '1.3.0'
on conflict (module_id, version) do nothing;

do $$
begin
  if (select constants_hash from fitness.algorithm_versions where module_id = 'warnings' and version = '1.4.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'warnings' and version = '1.3.0') then
    raise exception '079: warnings@1.4.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.31.0') <> 1 then
    raise exception '079: expected 1 module version for engine 1.31.0';
  end if;
end;
$$;
