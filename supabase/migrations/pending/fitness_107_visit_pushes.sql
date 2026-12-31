-- fitness_107_visit_pushes (schema): telling the other person's phone about a visit - DECISIONS D173;
-- DATA_MODEL 6.1 (class PAIR), 9.10.5; TOGETHER 7
--
-- Two new tables in `fitness`, for the Edge Function `visit-push` of the dedicated project (D151). On the shared project
-- they stay empty: it has no such function.
--
--   push_registrations  the phones of a person that can get messages, by the installation id that Google gives each phone
--                       (a phone with older Google services has a longer token in its place)
--   visit_pushes        a request to tell the other person of a visit; who that is and whether it may go out is decided here
--
-- Neither holds what a message says. The function makes the insert into `visit_pushes` with the sign-in of the person who
-- took the step, so every rule is in the triggers below. It uses the server's own key only to read where the other person's
-- phones are and to delete a registration that Google reports as gone.
-- Nobody reads another person's registrations, and nothing is granted to `anon`. No change to an existing table, function,
-- policy or grant; no trigger on auth.users; no scheduled job; nothing outside the fitness schemas.
-- Needs migration 104 (fitness.visits, fitness_private.together_caller).
-- Manual rollback (only with explicit user approval), at the end of this file.

-- ---------------------------------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------------------------------
create table fitness.push_registrations (
  installation_id  text primary key,
  user_id          uuid not null default auth.uid() references auth.users (id) on delete cascade,
  created_at       timestamptz not null default now(),

  constraint push_registrations_id_ck check (installation_id ~ '^[A-Za-z0-9_:-]+$' and length(installation_id) between 16 and 1000)
);
create index push_registrations_user_idx on fitness.push_registrations (user_id, created_at);
create index push_registrations_created_idx on fitness.push_registrations (created_at);
comment on table fitness.push_registrations is
  'FitnessApp: phones that can get messages about visits (D173). One account per phone, five phones per person, at most 270 days.';

create table fitness.visit_pushes (
  id          uuid primary key default gen_random_uuid(),
  visit_id    uuid not null references fitness.visits (id) on delete cascade,
  user_id     uuid not null default auth.uid() references auth.users (id) on delete cascade,
  friend_id   uuid not null references auth.users (id) on delete cascade,
  kind        text not null check (kind in ('visit', 'gym')),
  created_at  timestamptz not null default now()
);
create index visit_pushes_visit_idx on fitness.visit_pushes (visit_id, user_id, created_at);
create index visit_pushes_user_idx on fitness.visit_pushes (user_id);
create index visit_pushes_friend_idx on fitness.visit_pushes (friend_id);
create index visit_pushes_created_idx on fitness.visit_pushes (created_at);
comment on table fitness.visit_pushes is
  'FitnessApp: requests to tell the other person of a visit (D173). The trigger finds that person and counts; kept two days.';

-- ---------------------------------------------------------------------------------------------------
-- Rules
-- ---------------------------------------------------------------------------------------------------
create function fitness_private.tg_push_registration()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := fitness_private.together_caller();
begin
  if new.user_id is distinct from me then
    raise exception 'not allowed' using errcode = '42501';
  end if;
  new.created_at := now();
  -- One account per phone, the last one that signed in there. The same account again renews its registration.
  delete from fitness.push_registrations r where r.installation_id = new.installation_id;
  -- Five phones per person: the oldest makes room.
  delete from fitness.push_registrations r
   where r.user_id = me and r.installation_id not in (
     select k.installation_id from fitness.push_registrations k
      where k.user_id = me order by k.created_at desc, k.installation_id limit 4);
  -- Google gives up on a phone that has not been in touch for 270 days.
  delete from fitness.push_registrations r
   where r.installation_id in (
     select o.installation_id from fitness.push_registrations o
      where o.created_at < now() - interval '270 days' limit 200 for update skip locked);
  return new;
end;
$$;
revoke all on function fitness_private.tg_push_registration() from public;
create trigger a_guard before insert on fitness.push_registrations
  for each row execute function fitness_private.tg_push_registration();

create function fitness_private.tg_visit_push()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := fitness_private.together_caller();
  v  fitness.visits%rowtype;
begin
  if new.user_id is distinct from me then
    raise exception 'not allowed' using errcode = '42501';
  end if;
  new.created_at := now();
  -- Also a visit that was closed just now: the no is news. The lock is the one that the new row needs anyway.
  select * into v from fitness.visits x where x.id = new.visit_id and me in (x.inviter_id, x.invitee_id) for key share;
  if not found then
    raise exception 'no_visit' using errcode = 'PT404';
  end if;
  if (select count(*) from fitness.visit_pushes p
       where p.visit_id = v.id and p.user_id = me and p.created_at > now() - interval '1 day') >= 60 then
    raise exception 'too_many_pushes' using errcode = 'PT429';
  end if;
  new.friend_id := case when v.inviter_id = me then v.invitee_id else v.inviter_id end;
  new.kind := case when v.state = 'agreed' and v.started_at is not null then 'gym' else 'visit' end;
  -- Last, as in 104: nothing is left to wait for while others wait for these rows.
  delete from fitness.visit_pushes p
   where p.id in (select o.id from fitness.visit_pushes o where o.created_at < now() - interval '2 days' limit 200 for update skip locked);
  return new;
end;
$$;
revoke all on function fitness_private.tg_visit_push() from public;
create trigger a_guard before insert on fitness.visit_pushes
  for each row execute function fitness_private.tg_visit_push();

-- ---------------------------------------------------------------------------------------------------
-- RLS, grants and policies: rows of one person. The app sends the installation id or the visit, nothing else.
-- ---------------------------------------------------------------------------------------------------
do $$
declare
  t text;
begin
  foreach t in array array['push_registrations', 'visit_pushes'] loop
    execute format('alter table fitness.%I enable row level security', t);
    execute format('revoke all on table fitness.%I from public, anon, authenticated', t);
    execute format('grant select on table fitness.%I to authenticated', t);
    execute format('grant select, insert, update, delete on table fitness.%I to service_role', t);
    execute format('create policy %I on fitness.%I for select to authenticated '
      'using ((select fitness_private.is_allowed()) and user_id = (select auth.uid()))', t || '_select', t);
    execute format('create policy %I on fitness.%I for insert to authenticated '
      'with check ((select fitness_private.is_allowed()) and user_id = (select auth.uid()))', t || '_insert', t);
  end loop;
end;
$$;
create policy push_registrations_delete on fitness.push_registrations for delete to authenticated
  using ((select fitness_private.is_allowed()) and user_id = (select auth.uid()));

grant insert (installation_id) on table fitness.push_registrations to authenticated;
grant delete on table fitness.push_registrations to authenticated;
grant insert (visit_id) on table fitness.visit_pushes to authenticated;

-- ---------------------------------------------------------------------------------------------------
-- Checks
-- ---------------------------------------------------------------------------------------------------
do $$
declare
  t text;
  n int;
begin
  foreach t in array array['push_registrations', 'visit_pushes'] loop
    if not (select c.relrowsecurity from pg_class c where c.oid = format('fitness.%I', t)::regclass) then
      raise exception '107: no row level security on %', t;
    end if;
    if has_table_privilege('anon', format('fitness.%I', t), 'SELECT')
       or has_any_column_privilege('anon', format('fitness.%I', t), 'SELECT, INSERT, UPDATE') then
      raise exception '107: anon has a privilege on %', t;
    end if;
    if has_table_privilege('authenticated', format('fitness.%I', t), 'INSERT, UPDATE, TRUNCATE')
       or has_any_column_privilege('authenticated', format('fitness.%I', t), 'UPDATE') then
      raise exception '107: too wide a write on %', t;
    end if;
    if has_table_privilege('authenticated', format('fitness.%I', t), 'DELETE') <> (t = 'push_registrations') then
      raise exception '107: delete on %', t;
    end if;
  end loop;
  select count(*) into n from pg_policies where schemaname = 'fitness' and tablename in ('push_registrations', 'visit_pushes');
  if n <> 5 then
    raise exception '107: expected 5 policies, found %', n;
  end if;
  select count(*) into n from pg_proc p
   where p.pronamespace = 'fitness_private'::regnamespace and p.proname in ('tg_push_registration', 'tg_visit_push')
     and p.proconfig @> array['search_path=""']
     and not has_function_privilege('anon', p.oid, 'EXECUTE')
     and not has_function_privilege('authenticated', p.oid, 'EXECUTE');
  if n <> 2 then
    raise exception '107: expected 2 closed functions, found %', n;
  end if;
end;
$$;

-- Manual rollback (only with explicit user approval), in this order:
--   drop table fitness.visit_pushes, fitness.push_registrations;
--   drop function fitness_private.tg_visit_push(); drop function fitness_private.tg_push_registration();
