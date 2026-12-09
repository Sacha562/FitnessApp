-- fitness_089_load_1_2_0_engine_1_36_0 (data): DECISIONS D142
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.
-- Migration 086 registered `load@1.2.0` under ENGINE_VERSION 1.34.0 on the D142 branch. D143/D144 merged first and
-- took 1.35.0, so D142 ships in ENGINE_VERSION 1.36.0: this moves the `load@1.2.0` row there. Nothing else changes.
-- Manual rollback (only with explicit user approval): set engine_version back to '1.34.0'.

update fitness.algorithm_versions
   set engine_version = '1.36.0', updated_at = now()
 where module_id = 'load' and version = '1.2.0' and engine_version <> '1.36.0';

do $$
begin
  if (select engine_version from fitness.algorithm_versions where module_id = 'load' and version = '1.2.0')
     is distinct from '1.36.0' then
    raise exception '089: load@1.2.0 missing or not at engine 1.36.0';
  end if;
  if exists (select 1 from fitness.algorithm_versions where engine_version = '1.34.0') then
    raise exception '089: a module version still names engine 1.34.0';
  end if;
end;
$$;
