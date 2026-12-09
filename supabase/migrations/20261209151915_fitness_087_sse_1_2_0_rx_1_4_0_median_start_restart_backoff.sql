-- fitness_087_sse_1_2_0_rx_1_4_0_median_start_restart_backoff (data): DECISIONS D143, D144; ALGORITHMS B6.4, B9.6
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.
-- Registers `sse@1.2.0` and `rx@1.4.0` (ENGINE_VERSION 1.35.0):
--   D143: without a state or a transfer prior, SSE-1 starts an exercise side at the session's normal set with the
--         median z (lower middle, ties by set id) instead of the first one; the other sets update it.
--   D144: when DOUBLE starts its ladder again (rx.double.start, rx.double.mixed_loads), the D129 back-off also moves
--         set 1 to a lighter load when its target is under the range at L_last (trace rx.double.restart_backoff).
-- constants_hash = each module's own slice, unchanged (no params change; default params stay 1.0.9).
-- Manual rollback (only with explicit user approval): delete both rows before any recommendation references them.

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'sse', '1.2.0', layer, '1.35.0', 'active', '1.0.9', constants_hash,
       'docs/ALGORITHMS.md section B6', 'D143: a cold start begins at the session''s median normal set, not the first.'
  from fitness.algorithm_versions
 where module_id = 'sse' and version = '1.1.0'
on conflict (module_id, version) do nothing;

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'rx', '1.4.0', layer, '1.35.0', 'active', '1.0.9', constants_hash,
       'docs/ALGORITHMS.md section B9', 'D144: a DOUBLE ladder that starts again backs off set 1 too when its target is under the range.'
  from fitness.algorithm_versions
 where module_id = 'rx' and version = '1.3.0'
on conflict (module_id, version) do nothing;

do $$
begin
  if (select constants_hash from fitness.algorithm_versions where module_id = 'sse' and version = '1.2.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'sse' and version = '1.1.0') then
    raise exception '087: sse@1.2.0 missing or with another constants_hash';
  end if;
  if (select constants_hash from fitness.algorithm_versions where module_id = 'rx' and version = '1.4.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'rx' and version = '1.3.0') then
    raise exception '087: rx@1.4.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.35.0') <> 2 then
    raise exception '087: expected 2 module versions for engine 1.35.0';
  end if;
end;
$$;
