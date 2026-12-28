-- fitness_097_today_1_6_0_passed_challenge_session (data): DECISIONS D162; ALGORITHMS_PLANNING 9.4
--
-- No DDL, grant, policy, function, trigger, role or extension. No user rows. Idempotent.
-- Registers `today@1.6.0` (ENGINE_VERSION 1.40.0): a challenge session or test placed on today and not done yet stays
-- today's plan after its booked time, so Today no longer advises rest next to it. constants_hash = the `today` slice,
-- unchanged (no params change; default params 1.0.10).
-- Manual rollback (only with explicit user approval): delete today@1.6.0 before any recommendation references it.

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'today', '1.6.0', layer, '1.40.0', 'active', '1.0.10', constants_hash,
       'docs/ALGORITHMS_PLANNING.md section 9', 'D162: a challenge session or test not done yet stays today''s plan after its booked time.'
  from fitness.algorithm_versions
 where module_id = 'today' and version = '1.5.0'
on conflict (module_id, version) do nothing;

do $$
begin
  if (select constants_hash from fitness.algorithm_versions where module_id = 'today' and version = '1.6.0')
     is distinct from (select constants_hash from fitness.algorithm_versions where module_id = 'today' and version = '1.5.0') then
    raise exception '097: today@1.6.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.40.0') <> 1 then
    raise exception '097: expected 1 module version for engine 1.40.0';
  end if;
end;
$$;
