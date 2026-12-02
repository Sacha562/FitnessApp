-- fitness_082_rx_1_3_0_check_set_counts (data): DECISIONS D137; ALGORITHMS B9.6
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.
-- Registers `rx@1.3.0` (ENGINE_VERSION 1.33.0): RX-1 reads the RIR check set (set_kind `calibration`) as one of the
-- exposure's sets, at its chip reps with the measured extra reps to failure as its reserve; it never feeds the fail
-- counter. constants_hash = the `rx` slice, unchanged (no params change; default params stay 1.0.9).
-- Manual rollback (only with explicit user approval): delete rx@1.3.0 before any recommendation references it.

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'rx', '1.3.0', layer, '1.33.0', 'active', '1.0.9', constants_hash,
       'docs/ALGORITHMS.md section B9', 'D137: the RIR check set counts for the DOUBLE ladder at its chip reps with the measured reserve.'
  from fitness.algorithm_versions
 where module_id = 'rx' and version = '1.2.0'
on conflict (module_id, version) do nothing;

do $$
begin
  if (select constants_hash from fitness.algorithm_versions where module_id = 'rx' and version = '1.3.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'rx' and version = '1.2.0') then
    raise exception '082: rx@1.3.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.33.0') <> 1 then
    raise exception '082: expected 1 module version for engine 1.33.0';
  end if;
end;
$$;
