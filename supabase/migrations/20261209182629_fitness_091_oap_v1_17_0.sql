-- fitness_091_oap_v1_17_0 (M4, data): challenge definition oap@1.17.0 — DATA_MODEL.md 9.1.9, 9.4.1, D146
--
-- D146: prog.pallof (now tag A, uses P28) takes the load lifted on every Pallof set with its target reps (the lightest
-- set, rounded down to the cable stack) as the base, adds the P28 step when every set had 4 or more reps left, and
-- writes it only when it is heavier than the stored pallofKg; a lighter load never lowers it. P28's ifDeclined text
-- follows. Pallof only: weighted pull-ups, negatives and pins are unchanged. No engine change (range stays
-- >=1.28.0 <2.0.0). Like 075 and 080 it patches the published previous row (4 jsonb operations, replayed locally to
-- docs/challenges/oap.challenge.v1.json) and proves byte-equality through the guard trigger's server_checksum.
-- Manual rollback (only with explicit user approval): delete the definition row before any enrollment references it.

do $$
declare
  base fitness.challenge_definitions;
  d jsonb;
  r fitness.challenge_definitions;
begin
  select * into base from fitness.challenge_definitions where slug = 'oap' and version = '1.16.0' and user_id is null;
  if base.id is null then
    raise exception '091: oap@1.16.0 is missing';
  end if;
  if base.server_checksum <> '3d73d3d4a1ff77a520595dcb48dceb0061f11b7a689af9dda061e0247ba60dcb' then
    raise exception '091: oap@1.16.0 differs from the frozen file (server_checksum %)', base.server_checksum;
  end if;
  if base.definition #>> '{proposals,27,id}' <> 'P28' or base.definition #>> '{rules,43,id}' <> 'prog.pallof' then
    raise exception '091: P28 or prog.pallof is not where 1.16.0 has it';
  end if;
  d := base.definition;
  d := jsonb_set(d, array['version']::text[], $j$"1.17.0"$j$::jsonb, true);
  d := jsonb_set(d, array['proposals', '27', 'ifDeclined']::text[], $j${"en": "The Pallof press keeps its load until you lift a heavier one on every set."}$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '43']::text[], $j${"id": "prog.pallof", "tag": "A", "uses": ["P28"], "stage": "progression", "prio": 50, "on": ["session.completed"], "if": "mode == 'normal' && valid('pallof') && count(ex.pallof.reps) >= ex.pallof.plannedRows && all(ex.pallof.reps >= ex.pallof.targetReps)", "let": [{"name": "lifted", "expr": "roundLoad(min(ex.pallof.added), 'cable', 'down')"}, {"name": "easy", "expr": "p.approved_P28 && count(ex.pallof.rir) == len(ex.pallof.rir) && min(ex.pallof.rir + (ex.pallof.reps - ex.pallof.targetReps)) >= p.pallofMinRirUp"}, {"name": "next", "expr": "easy ? roundLoad(lifted + p.pallofStepKg, 'cable', 'up') : lifted"}], "then": [{"if": "next > s.pallofKg", "do": [{"set": "s.pallofKg", "to": "next"}]}], "explain": {"en": "Every Pallof set done at a heavier load than planned: that load next time. Every set with 4 or more reps left (reps past 10 count): one stack step on top."}, "source": "user 2026-12-09 (D146: a heavier load lifted on every set becomes the base); proposal P28 (Todoist: 'clearly easier: one step heavier')"}$j$::jsonb, false);
  d := jsonb_set(d, array['migrations', '1.16.0']::text[], $j${"varMap": {}, "defaults": {}, "notes": "D146: prog.pallof (now tag A, uses P28) takes the load lifted on every Pallof set with its target reps (the lightest set, rounded down to the cable stack) as the base, adds the P28 step when every set had 4 or more reps left, and writes it when it is heavier than the stored load; a lighter load never lowers it. No state var changes."}$j$::jsonb, true);

  insert into fitness.challenge_definitions
    (id, user_id, slug, version, status, schema_version, engine_range, title_en, title_nl, definition,
     jcs_sha256, server_checksum, client_updated_at, device_id, app_version)
  values ('de64a739-8400-5fbd-95f8-38a6fd078c83'::uuid, null, 'oap', '1.17.0', 'published', base.schema_version, base.engine_range,
          base.title_en, base.title_nl, d, 'eee44a27474c5fd8e68f9b6f13fc1ed445dddd352d2b7bfaf9cf8e9cd22f5a57', repeat('0', 64), now(),
          'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration')
  on conflict (id) do nothing;

  select * into r from fitness.challenge_definitions where id = 'de64a739-8400-5fbd-95f8-38a6fd078c83';
  if r.id is null then
    raise exception '091: oap@1.17.0 was not inserted';
  end if;
  if r.status <> 'published' or r.jcs_sha256 <> 'eee44a27474c5fd8e68f9b6f13fc1ed445dddd352d2b7bfaf9cf8e9cd22f5a57' or r.engine_range <> '>=1.28.0 <2.0.0' then
    raise exception '091: unexpected status %, jcs_sha256 % or engine_range %', r.status, r.jcs_sha256, r.engine_range;
  end if;
  if r.server_checksum <> 'a2ac2a4d253a6eeaa5adc789dc90f3ecb8abb4d153846b5f4825dd05d1db0713' then
    raise exception '091: server_checksum % differs from the local file', r.server_checksum;
  end if;
end;
$$;
