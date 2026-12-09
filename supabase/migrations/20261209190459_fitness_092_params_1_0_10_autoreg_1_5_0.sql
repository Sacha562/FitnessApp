-- fitness_092_params_1_0_10_autoreg_1_5_0 (data): algo_params 1.0.10, autoreg@1.5.0, ENGINE_VERSION 1.37.0
--   DECISIONS D147 (ALGORITHMS B13.3) and D149 (ALGORITHMS B6 parameter table)
--
-- D147: after sets that went easier than the model, while the model's next set already leaves q* + the hysteresis,
-- AUTO-1 plans a load proposal from the last set's own capacity (a back-off set goes at most back to today's heaviest
-- load); a raise may reach autoreg.raise_max_rel (0.05 -> 0.10) or autoreg.raise_min_steps (new, 1) loadable steps.
-- D149: SSE-1's trend learns faster: sse.rho 0.85 -> 0.95, sse.sg0 0.005 -> 0.02, sse.q_g 0.001 -> 0.005.
-- algo_params 1.0.10 = 1.0.9 with those 5 entries (635 keys); params_hash from ParamsHashes (`sim params-hash`).
-- 1.0.9 becomes `superseded`. Registers autoreg@1.5.0 (constants_hash = the new `autoreg` slice). sse keeps 1.2.0
-- (params-only change, ALGORITHMS A7).
-- No DDL, grant, policy, function, trigger, role or extension. No user rows. Idempotent.
-- Manual rollback (only with explicit user approval): re-activate 1.0.9, delete 1.0.10 and autoreg@1.5.0 before any
-- recommendation references them.

insert into fitness.algo_params (params_version, status, engine_version_range, params, params_hash, notes)
select '1.0.10', 'draft', engine_version_range,
       params
       || jsonb_build_object(
            'autoreg.raise_max_rel', '{"evidence":"expert-opinion","max":0.1,"min":0.01,"source":"load_prescription; D147 (0.05 kept a back-off set after a much easier first set)","tunable":true,"tuned_by":"M8","unit":"ratio","value":0.1}'::jsonb,
            'autoreg.raise_min_steps', '{"evidence":"expert-opinion","max":2,"min":0,"source":"D147 (a raise may always reach this many loadable steps above the current load, for stacks coarser than raise_max_rel)","tunable":true,"tuned_by":"AUTO-1 raise acceptance on coarse stacks","unit":"steps","value":1}'::jsonb,
            'sse.q_g', '{"evidence":"expert-opinion","max":0.005,"min":0.0001,"source":"load_prescription; D149 (replay of 140 session updates: faster trend for steady progress)","tunable":true,"tuned_by":"trend residual autocorrelation","unit":"ln per week per sqrt(week)","value":0.005}'::jsonb,
            'sse.rho', '{"evidence":"expert-opinion","max":1.0,"min":0.5,"source":"load_prescription; D149 (replay of 140 session updates: faster trend for steady progress)","tunable":true,"tuned_by":"forecast error at 2-4 weeks","unit":"per week","value":0.95}'::jsonb,
            'sse.sg0', '{"evidence":"expert-opinion","max":0.02,"min":0.001,"source":"load_prescription; D149 (replay of 140 session updates: faster trend for steady progress)","tunable":true,"tuned_by":"cold-start trend error","unit":"ln per week","value":0.02}'::jsonb
          ),
       'ef12c23b9cdd6dee6a2196ff42ba4e4d58ef1339133301dba1a3fd8ff5d9c3a6',
       'D147 2026-12-09: autoreg.raise_max_rel 0.10, autoreg.raise_min_steps 1; D149: sse.rho 0.95, sse.sg0 0.02, sse.q_g 0.005'
  from fitness.algo_params
 where params_version = '1.0.9'
on conflict (params_version) do nothing;

do $$
declare
  old_p jsonb;
  new_p jsonb;
  touched text[] := array['autoreg.raise_max_rel', 'autoreg.raise_min_steps', 'sse.q_g', 'sse.rho', 'sse.sg0'];
begin
  select params into old_p from fitness.algo_params where params_version = '1.0.9';
  select params into new_p from fitness.algo_params where params_version = '1.0.10';
  if (select count(*) from jsonb_object_keys(new_p)) <> 635 then
    raise exception 'algo_params 1.0.10: expected 635 keys';
  end if;
  if (new_p - touched) <> (old_p - touched) then
    raise exception 'algo_params 1.0.10: keys other than the D147/D149 keys differ from 1.0.9';
  end if;
  if (new_p->'autoreg.raise_max_rel'->>'value')::numeric <> 0.1 then raise exception '092: autoreg.raise_max_rel value'; end if;
  if (new_p->'autoreg.raise_min_steps'->>'value')::numeric <> 1 then raise exception '092: autoreg.raise_min_steps value'; end if;
  if (new_p->'sse.q_g'->>'value')::numeric <> 0.005 then raise exception '092: sse.q_g value'; end if;
  if (new_p->'sse.rho'->>'value')::numeric <> 0.95 then raise exception '092: sse.rho value'; end if;
  if (new_p->'sse.sg0'->>'value')::numeric <> 0.02 then raise exception '092: sse.sg0 value'; end if;
end;
$$;

update fitness.algo_params set status = 'superseded'
 where params_version = '1.0.9' and status = 'active'
   and exists (select 1 from fitness.algo_params where params_version = '1.0.10' and status = 'draft');
update fitness.algo_params set status = 'active', released_at = now()
 where params_version = '1.0.10' and status = 'draft';

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
values
  ('autoreg', '1.5.0', 'prescription', '1.37.0', 'active', '1.0.10',
   '0b9220605eb34f5a3f2828edfc6baa976c7a1799db927f00b3350185dec0abf3',
   'docs/ALGORITHMS.md section B13.3',
   'D147: after easier sets, with a raise on the table, a load proposal plans from the last set''s own capacity (a back-off set at most back to today''s heaviest load); a raise may reach 10 % or one loadable step.')
on conflict (module_id, version) do nothing;

do $$
begin
  if (select status from fitness.algo_params where params_version = '1.0.10') <> 'active' then
    raise exception '092: params 1.0.10 not active';
  end if;
  if (select params_hash from fitness.algo_params where params_version = '1.0.10')
     <> 'ef12c23b9cdd6dee6a2196ff42ba4e4d58ef1339133301dba1a3fd8ff5d9c3a6' then
    raise exception '092: params 1.0.10 hash';
  end if;
  if (select count(*) from fitness.algo_params where status = 'active') <> 1 then
    raise exception '092: expected exactly one active params version';
  end if;
  if not exists (select 1 from fitness.algorithm_versions where module_id = 'autoreg' and version = '1.5.0'
                 and engine_version = '1.37.0' and default_params_version = '1.0.10'
                 and constants_hash = '0b9220605eb34f5a3f2828edfc6baa976c7a1799db927f00b3350185dec0abf3') then
    raise exception '092: autoreg@1.5.0 row';
  end if;
end;
$$;
