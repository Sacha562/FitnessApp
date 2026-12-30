-- fitness_106_oap_v1_20_0 (data): challenge definition oap@1.20.0 (DATA_MODEL.md 9.1.9, 9.4.1, DECISIONS D177)
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent. Apply to BOTH projects (the shared
-- nuvjdvpqibqeyafzgaye and the dedicated mgentnlkiyjgfntheipt, D151).
-- D177 (user, 2026-12-30): prog.pallof takes the load of the last set of each side (the lighter side) as the next
-- load instead of the lightest set of the session. No engine change (range stays >=1.39.0 <2.0.0), no state var change.
-- Like 098 it patches the published previous row (6 jsonb operations, replayed locally to
-- docs/challenges/oap.challenge.v1.json) and proves byte equality through the guard trigger's server_checksum.
-- Numbers 103 to 105 are taken by the pending migrations of D170-D174.
-- Manual rollback (only with explicit user approval): delete the definition row before any enrollment references it.

do $$
declare
  base fitness.challenge_definitions;
  d jsonb;
  r fitness.challenge_definitions;
begin
  select * into base from fitness.challenge_definitions where slug = 'oap' and version = '1.19.0' and user_id is null;
  if base.id is null then
    raise exception '106: oap@1.19.0 is missing';
  end if;
  if base.server_checksum <> '1e5bd6e02c06c0ac6dd3a271c5df362b1266b43d0717af48906c664d5a3ef22d' then
    raise exception '106: oap@1.19.0 differs from the frozen file (server_checksum %)', base.server_checksum;
  end if;
  if base.definition #>> '{rules,44,id}' <> 'prog.pallof' or base.definition #>> '{proposals,27,id}' <> 'P28' then
    raise exception '106: prog.pallof or P28 is not where 1.19.0 has it';
  end if;
  d := base.definition;
  d := jsonb_set(d, array['version']::text[], $j$"1.20.0"$j$::jsonb, false);
  d := jsonb_set(d, array['proposals', '27', 'ifDeclined']::text[], $j${"en": "The Pallof press keeps its load until your last set on both sides is heavier."}$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '44', 'let', '0']::text[], $j${"name": "lifted", "expr": "roundLoad(count(ex.pallof.L.added) > 0 && count(ex.pallof.R.added) > 0 ? min(last(ex.pallof.L.added), last(ex.pallof.R.added)) : min(ex.pallof.added), 'cable', 'down')"}$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '44', 'explain']::text[], $j${"en": "Every Pallof set done and your last set on both sides heavier than planned: that load next time. Every set with 4 or more reps left (reps past 10 count): one stack step on top."}$j$::jsonb, false);
  d := jsonb_set(d, array['rules', '44', 'source']::text[], $j$"user 2026-12-09 (D146: a heavier load lifted becomes the base); user 2026-12-30 (D177: the last set of each side decides); proposal P28 (Todoist: 'clearly easier: one step heavier')"$j$::jsonb, false);
  d := jsonb_set(d, array['migrations', '1.19.0']::text[], $j${"varMap": {}, "defaults": {}, "notes": "D177: the Pallof press takes the load of your last set on each side (the lighter of the two) as the next load when every planned set reached its target reps, so going heavier during the session counts. Before, the lightest set decided. No state var changes."}$j$::jsonb, true);

  insert into fitness.challenge_definitions
    (id, user_id, slug, version, status, schema_version, engine_range, title_en, title_nl, definition,
     jcs_sha256, server_checksum, client_updated_at, device_id, app_version)
  values ('62c0929e-3d1e-511e-9b54-e7d682bc34f3'::uuid, null, 'oap', '1.20.0', 'published', base.schema_version, base.engine_range,
          base.title_en, base.title_nl, d, '0b5a03208380cb305daf24a9fd7b6741d0fbd446d4fafb5b835c7e4c94d49696', repeat('0', 64), now(),
          'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration')
  on conflict (id) do nothing;

  select * into r from fitness.challenge_definitions where id = '62c0929e-3d1e-511e-9b54-e7d682bc34f3';
  if r.id is null then
    raise exception '106: oap@1.20.0 was not inserted';
  end if;
  if r.status <> 'published' or r.jcs_sha256 <> '0b5a03208380cb305daf24a9fd7b6741d0fbd446d4fafb5b835c7e4c94d49696' or r.engine_range <> '>=1.39.0 <2.0.0' then
    raise exception '106: unexpected status %, jcs_sha256 % or engine_range %', r.status, r.jcs_sha256, r.engine_range;
  end if;
  if r.server_checksum <> '99fa8ad88c6a1c8303ce42e36f54780724c60e45d2c8174137f67c0f5fe5d664' then
    raise exception '106: server_checksum % differs from the local file', r.server_checksum;
  end if;
end;
$$;
