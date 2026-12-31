-- fitness_103_params_1_0_11_together_1_0_0 (data): algo_params 1.0.11, together@1.0.0, ENGINE_VERSION 1.44.0
--   DECISIONS D171, D172 (ALGORITHMS_PLANNING 27 and 23.21)
--
-- D171: the new module `together` plans one gym visit for two people. Its 31 constants are the only change:
-- algo_params 1.0.11 = 1.0.10 with the `together.*` keys (666 keys); params_hash from ParamsHashes (`sim params-hash`).
-- 1.0.10 becomes `superseded`. Registers together@1.0.0 (constants_hash = the new `together` slice) and weekplan@1.5.0 (the
-- planner knows a visit with a joint plan; constants_hash unchanged since weekplan@1.2.0). Every other module keeps its
-- version and constants_hash.
-- No DDL, grant, policy, function, trigger, role or extension. No user rows. Idempotent.
-- Manual rollback (only with explicit user approval): re-activate 1.0.10, delete 1.0.11, together@1.0.0 and weekplan@1.5.0
-- before any recommendation references them.

insert into fitness.algo_params (params_version, status, engine_version_range, params, params_hash, notes)
select '1.0.11', 'draft', engine_version_range,
       params
       || jsonb_build_object(
            'together.along_beam', '{"evidence":"expert-opinion","max":30,"min":1,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"plans per minute","value":10}'::jsonb,
            'together.along_k', '{"evidence":"expert-opinion","max":60,"min":5,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"exercises","value":30}'::jsonb,
            'together.along_station_k', '{"evidence":"expert-opinion","max":20,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"exercises per block item","value":6}'::jsonb,
            'together.area', '{"evidence":"assumption","max":20,"min":1,"source":"D171 (user, 2026-12-30: \"Roughly, start with it\"; 1 free weights, 2 cables and pull-up bars, 3 leg machines, 4 upper-body machines)","tunable":true,"tuned_by":"user","unit":"area number (by equipment)","value":{"ab_crunch_machine":4,"adjustable_bench":1,"assisted_pullup_machine":2,"back_extension":4,"back_extension_machine":4,"barbell":1,"cable_station":2,"calf_machine":3,"calf_machine_standing":3,"chest_press_machine":4,"chest_supported_row":4,"dip_belt":2,"dip_machine":4,"dip_station":2,"dumbbells":1,"fixed_neutral_handle":2,"hack_squat":3,"hip_abduction":3,"hip_adduction":3,"hip_thrust_machine":3,"landmine":1,"lat_pulldown":2,"lateral_raise_machine":4,"leg_curl_lying":3,"leg_curl_seated":3,"leg_extension":3,"leg_press":3,"leg_press_seated":3,"pec_deck":4,"preacher_curl_machine":4,"pullup_bar":2,"rings":2,"seated_cable_row":2,"shoulder_press_machine":4,"smith_machine":1,"triceps_extension_machine":4,"wide_bar":1}}'::jsonb,
            'together.beam_width', '{"evidence":"expert-opinion","max":50,"min":4,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"plans","value":20}'::jsonb,
            'together.bucket_s', '{"evidence":"expert-opinion","max":120,"min":15,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"s","value":60}'::jsonb,
            'together.closeness', '{"evidence":"expert-opinion","max":1,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"share of W (by closeness)","value":{"apart":0,"near":0.2,"same":1,"station":0.5}}'::jsonb,
            'together.fill', '{"evidence":"expert-opinion","max":1,"min":0,"source":"D171 (someone with little left this week still gets a whole visit)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"ratio of the visit","value":0.6}'::jsonb,
            'together.floor', '{"evidence":"expert-opinion","max":1,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"ratio of the best own session","value":0.5}'::jsonb,
            'together.group_k', '{"evidence":"expert-opinion","max":5,"min":0,"source":"as select.per_group_k (D56)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"exercises per group","value":2}'::jsonb,
            'together.k', '{"evidence":"expert-opinion","max":60,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"pairs (by closeness)","value":{"apart":4,"near":4,"same":24,"station":4}}'::jsonb,
            'together.lead_k', '{"evidence":"expert-opinion","max":8,"min":1,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"plans per type, and types","value":3}'::jsonb,
            'together.max_wait_s', '{"evidence":"expert-opinion","max":600,"min":0,"source":"D172 (waiting to share a station)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"s","value":240}'::jsonb,
            'together.min_gain', '{"evidence":"expert-opinion","max":1,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"ratio of the best single (by search)","value":{"pair":0.35,"station":0.15}}'::jsonb,
            'together.min_suit', '{"evidence":"expert-opinion","max":1,"min":0,"source":"guard: a joint with mild pain lowers an exercise, it does not turn it negative","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"multiplier","value":0.1}'::jsonb,
            'together.min_tail_s', '{"evidence":"expert-opinion","max":600,"min":60,"source":"no exercise takes less time","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"s","value":180}'::jsonb,
            'together.norm_min', '{"evidence":"expert-opinion","max":20,"min":1,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"J","value":4}'::jsonb,
            'together.plate_equipment', '{"evidence":"engineering-fact","source":"loaded with plates, so a change-over takes longer","tunable":true,"tuned_by":"review","unit":"equipment keys","value":["barbell","hack_squat","landmine","leg_press","smith_machine"]}'::jsonb,
            'together.setup_ref_s', '{"evidence":"expert-opinion","max":300,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"s","value":45}'::jsonb,
            'together.side_by_side', '{"evidence":"engineering-fact","source":"a gym has several, so two people do not take turns","tunable":true,"tuned_by":"review","unit":"equipment keys","value":["adjustable_bench"]}'::jsonb,
            'together.swap_s', '{"evidence":"expert-opinion","max":120,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"s (by change-over)","value":{"pin":8,"plates":30,"setup":20}}'::jsonb,
            'together.tune_eps', '{"evidence":"expert-opinion","max":0.1,"min":0,"source":"as select.tune_eps on the shared scale","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"score","value":0.002}'::jsonb,
            'together.unasked', '{"evidence":"expert-opinion","max":1,"min":0,"source":"D171 (user: \"Parts as a vote\"; the wisher gets about half the sets in five replayed visits)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"share of the need","value":0.25}'::jsonb,
            'together.vote_share', '{"evidence":"expert-opinion","max":1,"min":0.1,"source":"D171 (user: \"Parts as a vote\")","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"share of the sets","value":0.5}'::jsonb,
            'together.w', '{"evidence":"assumption","max":10,"min":0,"source":"D171 (user, 2026-12-30: \"90 % the same\")","tunable":true,"tuned_by":"user","unit":"score at full closeness","value":3}'::jsonb,
            'together.w_chain', '{"evidence":"expert-opinion","max":0.5,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"score per chained exercise","value":0.02}'::jsonb,
            'together.w_floor', '{"evidence":"expert-opinion","max":20,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"score per share below the floor","value":4}'::jsonb,
            'together.w_idle', '{"evidence":"expert-opinion","max":2,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"score per share of the visit","value":0.15}'::jsonb,
            'together.w_order', '{"evidence":"expert-opinion","max":0.5,"min":0,"source":"ORD-1 (14.1) as a price, since two people share one order","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"score (by rule)","value":{"axial":0.005,"class":0.03,"goal":0.01,"pre_fatigue":0.12}}'::jsonb,
            'together.w_planned', '{"evidence":"expert-opinion","max":1,"min":0,"source":"D171 (prototype on five visits of two users)","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"score per part","value":0.06}'::jsonb,
            'together.w_vote', '{"evidence":"expert-opinion","max":2,"min":0,"source":"D171 (user: \"Parts as a vote\")","tunable":true,"tuned_by":"visit replay (`sim together`) and review","unit":"score of a wish","value":1.0}'::jsonb
          ),
       'f879467e60077152a1e79dda96ee0d23cae1e4769084625c29864627448d06e1',
       'D171 2026-12-30: 31 together.* keys (one plan for two people); no other value changed'
  from fitness.algo_params
 where params_version = '1.0.10'
on conflict (params_version) do nothing;

do $$
declare
  old_p jsonb;
  new_p jsonb;
begin
  select params into old_p from fitness.algo_params where params_version = '1.0.10';
  select params into new_p from fitness.algo_params where params_version = '1.0.11';
  if (select count(*) from jsonb_object_keys(new_p)) <> 666 then
    raise exception 'algo_params 1.0.11: expected 666 keys';
  end if;
  if (select count(*) from jsonb_object_keys(new_p) k where starts_with(k, 'together.')) <> 31 then
    raise exception 'algo_params 1.0.11: expected 31 together.* keys';
  end if;
  if (select jsonb_object_agg(e.key, e.value) from jsonb_each(new_p) e where not starts_with(e.key, 'together.')) <> old_p then
    raise exception 'algo_params 1.0.11: keys other than together.* differ from 1.0.10';
  end if;
  if (new_p->'together.w'->>'value')::numeric <> 3 then raise exception '103: together.w value'; end if;
  if (new_p->'together.floor'->>'value')::numeric <> 0.5 then raise exception '103: together.floor value'; end if;
end;
$$;

update fitness.algo_params set status = 'superseded'
 where params_version = '1.0.10' and status = 'active'
   and exists (select 1 from fitness.algo_params where params_version = '1.0.11' and status = 'draft');
update fitness.algo_params set status = 'active', released_at = now()
 where params_version = '1.0.11' and status = 'draft';

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
values
  ('together', '1.0.0', 'planning', '1.44.0', 'active', '1.0.11',
   '3c29d530ddb596a74c9db6a64a2c564e837ab17831726ef31b407daff637e4b8',
   'docs/ALGORITHMS_PLANNING.md section 27',
   'D171: plans one gym visit for two people: the same exercises where both can do them, else the same equipment, else nearby.')
on conflict (module_id, version) do nothing;

insert into fitness.algorithm_versions (module_id, version, layer, engine_version, status, default_params_version, constants_hash, spec_ref, description)
select a.module_id, '1.5.0', a.layer, '1.44.0', 'active', '1.0.11', a.constants_hash, 'docs/ALGORITHMS_PLANNING.md section 8',
       'D171: a visit with a joint plan is a fixed gym visit; its sets count as committed volume and load.'
  from fitness.algorithm_versions a
 where a.module_id = 'weekplan' and a.version = '1.4.0'
on conflict (module_id, version) do nothing;

do $$
begin
  if (select status from fitness.algo_params where params_version = '1.0.11') <> 'active' then
    raise exception '103: params 1.0.11 not active';
  end if;
  if (select params_hash from fitness.algo_params where params_version = '1.0.11')
     <> 'f879467e60077152a1e79dda96ee0d23cae1e4769084625c29864627448d06e1' then
    raise exception '103: params 1.0.11 hash';
  end if;
  if (select count(*) from fitness.algo_params where status = 'active') <> 1 then
    raise exception '103: expected exactly one active params version';
  end if;
  if not exists (select 1 from fitness.algorithm_versions where module_id = 'together' and version = '1.0.0'
                 and engine_version = '1.44.0' and default_params_version = '1.0.11'
                 and constants_hash = '3c29d530ddb596a74c9db6a64a2c564e837ab17831726ef31b407daff637e4b8') then
    raise exception '103: together@1.0.0 row';
  end if;
  if (select constants_hash from fitness.algorithm_versions where module_id = 'weekplan' and version = '1.5.0'
         and engine_version = '1.44.0' and default_params_version = '1.0.11')
     is distinct from 'dfb5c143d1c34403ca3d5ad20933ee8f1a669eb49bdae7178658dcdaf10aadb6' then
    raise exception '103: weekplan@1.5.0 missing or with another constants_hash';
  end if;
end;
$$;
