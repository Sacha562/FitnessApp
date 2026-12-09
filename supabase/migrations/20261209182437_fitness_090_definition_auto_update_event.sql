-- fitness_090_definition_auto_update_event (reference data): definition updates apply themselves -
-- DECISIONS D145; CHALLENGE_ENGINE 4.12; DATA_MODEL 9.8.1
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.
-- Registers `challenge_definition_auto_update` (system, payload `enrollment_id`, `from_version`, `to_version`,
-- `outcome`, `reason`): the app applied a newer challenge definition version by itself (`applied`), waited for a
-- session or the absence prompt (`deferred`), left a version to a newer app (`needs_app`), or failed (`failed`).
-- Manual rollback (only with explicit user approval): set `active = false` on the row.

insert into fitness.session_event_types (event_type, category, payload_keys, introduced_in, description, active, sort)
values ('challenge_definition_auto_update', 'system',
        array['enrollment_id', 'from_version', 'to_version', 'outcome', 'reason']::text[], '1.0.0',
        'Emitted by CHALLENGE_ENGINE 4.12 (D145: an automatic definition update applied, deferred or left to a newer app)', true, 1640)
on conflict (event_type) do nothing;

do $$
begin
  if not exists (select 1 from fitness.session_event_types
                  where event_type = 'challenge_definition_auto_update'
                    and payload_keys = array['enrollment_id', 'from_version', 'to_version', 'outcome', 'reason']::text[] and active) then
    raise exception '090: challenge_definition_auto_update missing';
  end if;
end;
$$;
