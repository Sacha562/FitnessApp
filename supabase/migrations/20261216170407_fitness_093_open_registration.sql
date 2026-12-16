-- fitness_093_open_registration (schema + reference data): the registration switch - DECISIONS D151, D152, D153, D154;
-- DATA_MODEL 5.2-5.4, 9.8.1; ANDROID 10.4
--
-- (1) fitness_private.registration: one row (id 1) whose `open` flag is the kill switch of open registration (D151).
--     Seeded closed. Grants exactly like fitness_private.allowed_users: nothing for public, anon or authenticated,
--     select for service_role; RLS off on purpose (no grants for the API roles, schema not exposed). Only `postgres`
--     changes the row: `update fitness_private.registration set open = <bool>, changed_at = now(), note = '...' where id = 1;`
-- (2) fitness_private.is_allowed() is replaced: it still passes an allowlisted caller, and while the switch is open it
--     also passes any signed-in caller (auth.uid() not null) whose JWT does not carry is_anonymous = true. Same
--     signature, stable, security definer, search_path '' and fully qualified names; null-safe (always true or false).
--     Every RLS policy calls it as (select fitness_private.is_allowed()), so no policy changes. The grants are restated
--     unchanged (execute for authenticated and service_role only).
--     On the shared chess project the switch stays closed, so is_allowed() returns what it returned before: only the
--     allowlisted accounts pass. On the dedicated fitness project the bootstrap opens it (supabase/bootstrap/README.md).
-- (3) Event registry (9.8.1): signup_failed (D151), local_mode_started (D152), account_adopted (D153),
--     gym_preset_applied (D154).
-- No trigger on auth.users, no grant to anon, nothing outside the fitness schemas. Idempotent.
-- Manual rollback (only with explicit user approval): restore is_allowed() from fitness_002_private_helpers (the
-- allowlist-only body, same grants), then `drop table fitness_private.registration;` and set `active = false` on the
-- four event rows.

create table if not exists fitness_private.registration (
  id          smallint primary key default 1 check (id = 1),
  open        boolean not null default false,
  changed_at  timestamptz not null default now(),
  note        text check (note is null or length(note) <= 200)
);
revoke all on table fitness_private.registration from public, anon, authenticated;
grant select on table fitness_private.registration to service_role;
comment on table fitness_private.registration is
  'FitnessApp open registration (D151). One row; open = true lets any signed-in, non-anonymous account pass is_allowed(). Invisible to the app.';

insert into fitness_private.registration (id, open, note)
values (1, false, 'closed: allowlist only (D151)')
on conflict (id) do nothing;

create or replace function fitness_private.is_allowed()
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
           select 1
           from fitness_private.allowed_users a
           where a.user_id = (select auth.uid())
         )
      or (
           (select auth.uid()) is not null
           and coalesce((select auth.jwt()) ->> 'is_anonymous', 'false') <> 'true'
           and exists (
                 select 1
                 from fitness_private.registration r
                 where r.id = 1 and r.open
               )
         );
$$;
revoke all on function fitness_private.is_allowed() from public, anon;
grant execute on function fitness_private.is_allowed() to authenticated, service_role;

insert into fitness.session_event_types (event_type, category, payload_keys, introduced_in, description, active, sort)
values
  ('signup_failed', 'system', array['error_class']::text[], '1.0.0',
   'Emitted by UX 8.2 (D151: creating an account in the app failed; the error class only)', true, 1650),
  ('local_mode_started', 'system', array[]::text[], '1.0.0',
   'Emitted by UX 8.2 (D152: "Use without an account" started a local-only user)', true, 1660),
  ('account_adopted', 'system', array['from_mode', 'rows', 'rederived']::text[], '1.0.0',
   'Emitted by AccountMover (D153: the phone''s rows moved into a new account on the build''s server)', true, 1670),
  ('gym_preset_applied', 'config', array['preset', 'preset_version', 'own_belt']::text[], '1.0.0',
   'Emitted by UX 8.7 (D154: a bundled gym preset applied through the checklist save)', true, 1680)
on conflict (event_type) do update set active = true where not fitness.session_event_types.active; -- re-applying after the manual rollback (header) re-activates them

do $$
begin
  if (select count(*) from fitness_private.registration) <> 1 then
    raise exception '093: expected exactly one registration row';
  end if;
  if has_table_privilege('authenticated', 'fitness_private.registration', 'SELECT')
     or has_table_privilege('anon', 'fitness_private.registration', 'SELECT') then
    raise exception '093: the registration row is visible to an API role';
  end if;
  if has_function_privilege('anon', 'fitness_private.is_allowed()', 'EXECUTE')
     or not has_function_privilege('authenticated', 'fitness_private.is_allowed()', 'EXECUTE') then
    raise exception '093: is_allowed() grants differ';
  end if;
  if (select count(*) from fitness.session_event_types
       where active and (event_type, category, payload_keys) in (
             ('signup_failed', 'system', array['error_class']::text[]),
             ('local_mode_started', 'system', array[]::text[]),
             ('account_adopted', 'system', array['from_mode', 'rows', 'rederived']::text[]),
             ('gym_preset_applied', 'config', array['preset', 'preset_version', 'own_belt']::text[]))) <> 4 then
    raise exception '093: event registry rows missing';
  end if;
end;
$$;
