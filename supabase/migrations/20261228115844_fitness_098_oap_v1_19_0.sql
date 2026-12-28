-- fitness_098_oap_v1_19_0 (data): challenge definition oap@1.19.0 (DATA_MODEL.md 9.1.9, 9.4.1, DECISIONS D164)
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent. Apply to BOTH projects (the shared
-- nuvjdvpqibqeyafzgaye and the dedicated mgentnlkiyjgfntheipt, D151).
-- D164 (user, 2026-12-28): a gym session the day before session B is allowed. The rest day (restBefore) and the 24 h
-- all-gym window (pw.beforeBT) name only TEST. No engine change (range stays >=1.39.0 <2.0.0), no state var change.
-- Like 091 it patches the published previous row (5 jsonb operations, replayed locally to
-- docs/challenges/oap.challenge.v1.json) and proves byte equality through the guard trigger's server_checksum.
-- Manual rollback (only with explicit user approval): delete the definition row before any enrollment references it.

do $$
declare
  base fitness.challenge_definitions;
  d jsonb;
  r fitness.challenge_definitions;
begin
  select * into base from fitness.challenge_definitions where slug = 'oap' and version = '1.18.0' and user_id is null;
  if base.id is null then
    raise exception '098: oap@1.18.0 is missing';
  end if;
  if base.server_checksum <> 'b0a026cb713ca4a5dfd671b25236eacf93e25b217d2f4755d4a057a5d8716391' then
    raise exception '098: oap@1.18.0 differs from the frozen file (server_checksum %)', base.server_checksum;
  end if;
  if base.definition #>> '{schedule,hard,1,id}' <> 'restBefore' or base.definition #>> '{integration,protectedWindows,1,id}' <> 'pw.beforeBT' then
    raise exception '098: restBefore or pw.beforeBT is not where 1.18.0 has it';
  end if;
  d := base.definition;
  d := jsonb_set(d, array['version']::text[], $j$"1.19.0"$j$::jsonb, false);
  d := jsonb_set(d, array['schedule', 'hard', '1']::text[], $j${"id": "restBefore", "type": "restDayBefore", "slots": ["TEST"], "scope": "all_gym", "runs": "warn", "tag": "D", "source": "artifact section 04 + D5 + C11; D164 (user 2026-12-28: only before a test day)"}$j$::jsonb, false);
  d := jsonb_set(d, array['integration', 'protectedWindows', '1']::text[], $j${"id": "pw.beforeBT", "relation": "before", "slots": ["TEST"], "hours": 24, "mode": "hard", "scope": "all_gym", "tag": "D", "source": "C12, D5; D164 (user 2026-12-28: only before a test day)"}$j$::jsonb, false);
  d := jsonb_set(d, array['integration', 'generalSessions', 'neverOn']::text[], $j$["restDayBefore(TEST)"]$j$::jsonb, false);
  d := jsonb_set(d, array['migrations', '1.18.0']::text[], $j${"varMap": {}, "defaults": {}, "notes": "D164: the rest day and the 24 h without gym training apply only before a test day, no longer before session B. The day before B is an ordinary gap day: pull-, grip- and elbow-flexor-heavy sessions stay off it. No state var changes."}$j$::jsonb, true);

  insert into fitness.challenge_definitions
    (id, user_id, slug, version, status, schema_version, engine_range, title_en, title_nl, definition,
     jcs_sha256, server_checksum, client_updated_at, device_id, app_version)
  values ('0aaebc13-4b40-52ac-b200-19aec72f0a89'::uuid, null, 'oap', '1.19.0', 'published', base.schema_version, base.engine_range,
          base.title_en, base.title_nl, d, '665d1e294728d4393b1209d116b64fa9709a72d6d6264fc09d479414c8fff5e8', repeat('0', 64), now(),
          'ffffffff-ffff-ffff-ffff-ffffffffffff'::uuid, 'migration')
  on conflict (id) do nothing;

  select * into r from fitness.challenge_definitions where id = '0aaebc13-4b40-52ac-b200-19aec72f0a89';
  if r.id is null then
    raise exception '098: oap@1.19.0 was not inserted';
  end if;
  if r.status <> 'published' or r.jcs_sha256 <> '665d1e294728d4393b1209d116b64fa9709a72d6d6264fc09d479414c8fff5e8' or r.engine_range <> '>=1.39.0 <2.0.0' then
    raise exception '098: unexpected status %, jcs_sha256 % or engine_range %', r.status, r.jcs_sha256, r.engine_range;
  end if;
  if r.server_checksum <> '1e5bd6e02c06c0ac6dd3a271c5df362b1266b43d0717af48906c664d5a3ef22d' then
    raise exception '098: server_checksum % differs from the local file', r.server_checksum;
  end if;
end;
$$;
