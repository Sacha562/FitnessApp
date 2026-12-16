-- fitness_047_load_1_1_0_reference (fresh project only) - supabase/bootstrap/README.md; DECISIONS D68, D151
--
-- Replaces 20261101225648_fitness_047_load_1_1_0_sled_base.sql on a NEW fitness project (never on the shared project,
-- where 047 is applied). 047 registered `load@1.1.0` (ENGINE_VERSION 1.12.0) and moved the owner's sled row and four
-- leg press sets to `base_kg`; it refuses to run without the owner's sled row. This file carries exactly the
-- reference part, copied statement for statement: the `load@1.1.0` row of algorithm_versions (constants_hash =
-- the `load` slice of params 1.0.3) and 047's two module assertions. No user rows.
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select 'load', '1.1.0', layer, '1.12.0', 'active', '1.0.3', 'b9d1c152de1ad3dcd91ba9995bd98c610d5270bafc7f7210b9f3250347cf02f9',
       'docs/ALGORITHMS.md section B2.4', 'D68: a plates scheme''s base_kg (a plate-loaded machine''s own mass) is counted in the load but not shown.'
  from fitness.algorithm_versions
 where module_id = 'load' and version = '1.0.0'
on conflict (module_id, version) do nothing;

do $$
begin
  if (select constants_hash from fitness.algorithm_versions where module_id = 'load' and version = '1.1.0')
     <> 'b9d1c152de1ad3dcd91ba9995bd98c610d5270bafc7f7210b9f3250347cf02f9' then
    raise exception '047: load@1.1.0 missing or with another constants_hash';
  end if;
  if (select count(*) from fitness.algorithm_versions where engine_version = '1.12.0') <> 1 then
    raise exception '047: expected 1 module version for engine 1.12.0';
  end if;
end;
$$;
