-- fitness_081_ui_prefill_1_2_0_manual_load (data): DECISIONS D136; ALGORITHMS_PLANNING 19.7, UX 19.2
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.
-- Registers `ui.prefill@1.2.0` (ENGINE_VERSION 1.32.0): a working-set load the user chose over the plan carries to the
-- next working sets of the exercise and side (reps from the plan) until a set is logged at its target's load or a
-- suggestion is applied. constants_hash = the `ui.prefill` slice, unchanged (no params change; default params stay 1.0.9).
-- Manual rollback (only with explicit user approval): delete ui.prefill@1.2.0 before any recommendation references it.

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'ui.prefill', '1.2.0', layer, '1.32.0', 'active', '1.0.9', constants_hash,
       'docs/ALGORITHMS_PLANNING.md section 19.7', 'D136: a load chosen over the plan carries to the next working sets.'
  from fitness.algorithm_versions
 where module_id = 'ui.prefill' and version = '1.1.0'
on conflict (module_id, version) do nothing;

do $$
begin
  if (select constants_hash from fitness.algorithm_versions where module_id = 'ui.prefill' and version = '1.2.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'ui.prefill' and version = '1.1.0') then
    raise exception '081: ui.prefill@1.2.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.32.0') <> 1 then
    raise exception '081: expected 1 module version for engine 1.32.0';
  end if;
end;
$$;
