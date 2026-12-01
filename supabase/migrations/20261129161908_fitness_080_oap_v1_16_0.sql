-- fitness_080_oap_v1_16_0 (M4, data): challenge definition oap@1.16.0 — DATA_MODEL.md 9.1.9, 9.4.1, D134
--
-- D134: the OAP rules that need "every set with N reps left" count the reps done beyond the item's target as reps
-- left (12 reps at RIR 2 on a 10-rep target counts as 4) and need an RIR on every working set: prog.pallof (P28),
-- prog.wpu.A and prog.wpu.C (P05), prog.B.wpu and the derived cEasy (P03). Thresholds, steps and caps unchanged; the
-- three rationales and five explain texts say that reps past the target count. No engine change (range stays
-- >=1.28.0 <2.0.0). Like 071 and 075 it patches the published previous row (15 jsonb operations, replayed locally to
-- docs/challenges/oap.challenge.v1.json) and proves byte-equality through the guard trigger's server_checksum.
-- Manual rollback (only with explicit user approval): delete the definition row before any enrollment references it.

do $$
declare
  base fitness.challenge_definitions;
  d jsonb;
  r fitness.challenge_definitions;
begin
  select * into base from fitness.challenge_definitions where slug = 'oap' and version = '1.15.0' and user_id is null;
  if base.id is null then
    raise exception '080: oap@1.15.0 is missing';
  end if;
  if base.server_checksum <> '18d74f5cb8ee72444c5096e7f64d34b4fe12795ef05c85e7a6358cebcee34e0f' then
    raise exception '080: oap@1.15.0 differs from the frozen file (server_checksum %)', base.server_checksum;
  end if;
  if base.definition #>> '{proposals,2,id}' <> 'P03' or
     base.definition #>> '{proposals,4,id}' <> 'P05' or
     base.definition #>> '{proposals,27,id}' <> 'P28' or
     base.definition #>> '{derived,1,name}' <> 'cEasy' or
     base.definition #>> '{rules,32,id}' <> 'prog.B.wpu' or
     base.definition #>> '{rules,40,id}' <> 'prog.C.pin.easy' or
     base.definition #>> '{rules,43,id}' <> 'prog.pallof' or
     base.definition #>> '{rules,44,id}' <> 'prog.wpu.A' or
     base.definition #>> '{rules,45,id}' <> 'prog.wpu.C' then
    raise exception '080: a proposal, derived fact or rule is not where 1.15.0 has it';
  end if;
  d := base.definition;
  d := jsonb_set(d, array['version']::text[], $j$"1.16.0"$j$::jsonb, true);
  d := jsonb_set(d, array['proposals', '2', 'rationale']::text[], $j${"en": "Easy means every set had 2 or more reps left (the target; reps past the target count as reps left), or you tapped 'too easy'."}$j$::jsonb, false);
  d := jsonb_set(d, array['proposals', '4', 'rationale']::text[], $j${"en": "+2.5 kg next week when every set hit its reps with 2 or more left (reps past the target count) and no grip slip, as in session B."}$j$::jsonb, false);
  d := jsonb_set(d, array['proposals', '27', 'rationale']::text[], $j${"en": "\"Clearly easier\" read as 4 or more reps left on every set, reps past the target counting as reps left; then one stack step more next time."}$j$::jsonb, false);
  d := jsonb_set(d, array['derived', '1', 'expr']::text[], $j$"reasonOn('oaa') == 'too_easy' || (p.approved_P03 && count(ex.oaa.reps) >= ex.oaa.plannedRows && all(ex.oaa.reps >= ex.oaa.targetReps) && count(ex.oaa.rir) == len(ex.oaa.rir) && min(ex.oaa.rir + (ex.oaa.reps - ex.oaa.targetReps)) >= p.cEasyMinRir)"$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '32', 'if']::text[], $j$"sess.slot == 'B' && mode == 'normal' && s.bVariant == '6x2' && valid('wpu') && count(ex.wpu.reps) >= ex.wpu.plannedRows && all(ex.wpu.reps >= ex.wpu.targetReps) && count(ex.wpu.rir) == len(ex.wpu.rir) && min(ex.wpu.rir + (ex.wpu.reps - ex.wpu.targetReps)) >= p.bMinRir"$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '32', 'explain']::text[], $j${"en": "All 5 x 2 with at least 2 reps in reserve (reps past 2 count): +2.5 kg next week."}$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '40', 'explain']::text[], $j${"en": "Every C set done with 2 or more reps left, reps past 5 counting (or a 'too easy' tap): -5 lb."}$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '43', 'if']::text[], $j$"p.approved_P28 && mode == 'normal' && valid('pallof') && count(ex.pallof.reps) >= ex.pallof.plannedRows && all(ex.pallof.reps >= ex.pallof.targetReps) && count(ex.pallof.rir) == len(ex.pallof.rir) && min(ex.pallof.rir + (ex.pallof.reps - ex.pallof.targetReps)) >= p.pallofMinRirUp"$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '43', 'explain']::text[], $j${"en": "Every Pallof set with 4 or more reps left (reps past 10 count): one stack step heavier next time."}$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '44', 'if']::text[], $j$"p.approved_P05 && sess.slot == 'A' && mode == 'normal' && valid('wpu') && count(ex.wpu.reps) >= ex.wpu.plannedRows && all(ex.wpu.reps >= ex.wpu.targetReps) && count(ex.wpu.rir) == len(ex.wpu.rir) && min(ex.wpu.rir + (ex.wpu.reps - ex.wpu.targetReps)) >= p.inBlockMinRir"$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '44', 'explain']::text[], $j${"en": "All 4 x 4 with at least 2 reps in reserve (reps past 4 count): +2.5 kg next week."}$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '45', 'if']::text[], $j$"p.approved_P05 && sess.slot == 'C' && mode == 'normal' && valid('wpu') && count(ex.wpu.reps) >= ex.wpu.plannedRows && all(ex.wpu.reps >= ex.wpu.targetReps) && count(ex.wpu.rir) == len(ex.wpu.rir) && min(ex.wpu.rir + (ex.wpu.reps - ex.wpu.targetReps)) >= p.inBlockMinRir"$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '45', 'explain']::text[], $j${"en": "All 4 x 5 with at least 2 reps in reserve (reps past 5 count): +2.5 kg next week."}$j$::jsonb, false);
  d := jsonb_set(d, array['migrations', '1.15.0']::text[], $j${"varMap": {}, "defaults": {}, "notes": "D134: the rules that need every set with N reps left (prog.pallof, prog.wpu.A, prog.wpu.C, prog.B.wpu and the derived cEasy) count reps done beyond the target as reps left and need an RIR on every working set; thresholds, steps and texts otherwise unchanged. No state var changes."}$j$::jsonb, true);

  insert into fitness.challenge_definitions
    (id, user_id, slug, version, status, schema_version, engine_range, title_en, title_nl, definition,
     jcs_sha256, server_checksum, client_updated_at, device_id, app_version)
  values ('a69daecf-fb1b-5b98-8b4b-24a10af01a78'::uuid, null, 'oap', '1.16.0', 'published', base.schema_version, base.engine_range,
          base.title_en, base.title_nl, d, 'ff80cd2a54194c7a589827e747ddbace03b8aef2bfce46d8dc0a7d16a595df65', repeat('0', 64), now(),
          'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration')
  on conflict (id) do nothing;

  select * into r from fitness.challenge_definitions where id = 'a69daecf-fb1b-5b98-8b4b-24a10af01a78';
  if r.id is null then
    raise exception '080: oap@1.16.0 was not inserted';
  end if;
  if r.status <> 'published' or r.jcs_sha256 <> 'ff80cd2a54194c7a589827e747ddbace03b8aef2bfce46d8dc0a7d16a595df65' or r.engine_range <> '>=1.28.0 <2.0.0' then
    raise exception '080: unexpected status %, jcs_sha256 % or engine_range %', r.status, r.jcs_sha256, r.engine_range;
  end if;
  if r.server_checksum <> '3d73d3d4a1ff77a520595dcb48dceb0061f11b7a689af9dda061e0247ba60dcb' then
    raise exception '080: server_checksum % differs from the local file', r.server_checksum;
  end if;
end;
$$;
