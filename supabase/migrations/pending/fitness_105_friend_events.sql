-- fitness_105_friend_events (reference data): telemetry of friends and visits - DECISIONS D170, D171, D174; UX 20.14, 28.2-28.7;
-- DATA_MODEL 9.8.1
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent.
-- Registers six system events. None of them holds a name, a code or the id of the other person or of a visit:
--   friend_added         `via`: shown (the friend used the code on this phone), scan or typed
--   friend_code_refused  `via` and `reason`: wrong, own, too_many_codes or too_many_friends
--   friend_removed       no payload
--   visit_step           a step to agree on a visit: `step` (invite, propose, accept, keep, close), `result` (ok or the
--                        server's word for a refusal), `days_ahead`, `minutes`, `challenge` (none, stays, other) and the
--                        user's own `wish`
--   visit_planned        a joint plan the week counts with: `version`, `made_here`, `minutes`, the user's own `value` and
--                        `left_out`, and the shares of the time (percent) `same`, `station`, `near` and `apart`
--   visit_change_answered  the friend swapped or skipped an exercise that both had: `kind` (swap, skip), what was `offered`
--                        (same, beside, none) and the user's `answer` (same, keep)
-- Manual rollback (only with explicit user approval): set `active = false` on the rows.

insert into fitness.session_event_types (event_type, category, payload_keys, introduced_in, description, active, sort)
values
  ('friend_added', 'system', array['via']::text[], '1.0.0',
   'Emitted by UX 28.2 (D170: a friend was added)', true, 1690),
  ('friend_code_refused', 'system', array['via', 'reason']::text[], '1.0.0',
   'Emitted by UX 28.2 (D170: an entered friend code did not add a friend)', true, 1700),
  ('friend_removed', 'system', array[]::text[], '1.0.0',
   'Emitted by UX 28.2 (D170: a friend was removed)', true, 1710),
  ('visit_step', 'system', array['step', 'result', 'days_ahead', 'minutes', 'challenge', 'wish']::text[], '1.0.0',
   'Emitted by UX 28.3, 28.4 (D171: a step to agree on a visit with a friend, or its refusal)', true, 1720),
  ('visit_planned', 'system', array['version', 'made_here', 'minutes', 'value', 'same', 'station', 'near', 'apart', 'left_out']::text[], '1.0.0',
   'Emitted by UX 28.6 (D171: the week counts with a new joint plan)', true, 1730),
  ('visit_change_answered', 'system', array['kind', 'offered', 'answer']::text[], '1.0.0',
   'Emitted by UX 28.7 (D174: what the user did after a friend swapped or skipped an exercise)', true, 1740)
on conflict (event_type) do update set active = true where not fitness.session_event_types.active;

do $$
begin
  if (select count(*) from fitness.session_event_types
       where active and (event_type, category, payload_keys) in (
             ('friend_added', 'system', array['via']::text[]),
             ('friend_code_refused', 'system', array['via', 'reason']::text[]),
             ('friend_removed', 'system', array[]::text[]),
             ('visit_step', 'system', array['step', 'result', 'days_ahead', 'minutes', 'challenge', 'wish']::text[]),
             ('visit_planned', 'system', array['version', 'made_here', 'minutes', 'value', 'same', 'station', 'near', 'apart', 'left_out']::text[]),
             ('visit_change_answered', 'system', array['kind', 'offered', 'answer']::text[]))) <> 6 then
    raise exception '105: event registry rows missing';
  end if;
end;
$$;
