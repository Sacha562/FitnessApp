-- fitness_104_friends_and_visits (schema): friends, and gym visits planned by two people - DECISIONS D170, D171, D172;
-- DATA_MODEL 6.1 (class PAIR), 9.10; TOGETHER 2, 3 and 8
--
-- Nine new tables in `fitness`. Rows belong to one person or to the two people of a visit; a third account reads none of
-- them and gets the same answer for a visit that does not exist as for one of other people. Nothing for `anon`, and no
-- function that the API can call: every rule is in a trigger of `fitness_private`.
--
--   friend_codes       a person's open code (one per person, 24 hours, works once); the server makes the code
--   friend_code_uses   a code somebody entered and what came of it; ten wrong ones an hour at most
--   friends            one row per side: who the friend is and the name they gave; deleting one ends it for both
--   visits             the two people, the terms that stand and the state; written only by the triggers
--   visit_actions      the log of a visit: invite, propose, accept, keep, close; each insert is one step
--   visit_inputs       what the plan needs of each person (TogetherJson); gone as soon as one of them starts
--   visit_plans        the plan and its version; the first phone that makes a version wins
--   visit_progress     the exercise and set each of them is on; the first row fixes the plan
--   visit_changes      a swap or skip, and whether the other did the same
--
-- A refused step raises SQLSTATE PT4xx, which PostgREST sends as that HTTP status, with a code as its message.
-- There is no scheduled job. A code that has expired does not work, what a plan is made from cannot be read any more a day
-- after the start time, and the next step of anybody deletes what is over (fitness_private.sweep_together).
-- No change to an existing table, function, policy or grant; no trigger on auth.users; nothing outside the fitness schemas.
-- Manual rollback (only with explicit user approval), at the end of this file.

-- ---------------------------------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------------------------------
create table fitness.friend_codes (
  user_id     uuid primary key default auth.uid() references auth.users (id) on delete cascade,
  name        text not null,
  code        text not null,
  created_at  timestamptz not null default now(),
  expires_at  timestamptz not null,

  constraint friend_codes_name_ck check (length(name) between 1 and 30 and name = btrim(name) and name !~ '[[:cntrl:]]'),
  constraint friend_codes_code_ck check (code ~ '^[2-9A-HJKMNP-Z]{8}$')
);
create unique index friend_codes_code_uq on fitness.friend_codes (code);
comment on table fitness.friend_codes is
  'FitnessApp: the open friend code of a person (D170). The server makes it; it works once, for 24 hours.';

create table fitness.friend_code_uses (
  id          uuid primary key,
  user_id     uuid not null default auth.uid() references auth.users (id) on delete cascade,
  name        text not null,
  code        text,
  result      text not null default 'wrong',
  friend_id   uuid,
  created_at  timestamptz not null default now(),

  constraint friend_code_uses_name_ck check (length(name) between 1 and 30 and name = btrim(name) and name !~ '[[:cntrl:]]'),
  constraint friend_code_uses_result_ck check (result in ('friend', 'own', 'wrong') and (result = 'friend') = (friend_id is not null))
);
create index friend_code_uses_user_idx on fitness.friend_code_uses (user_id, created_at);
create index friend_code_uses_created_idx on fitness.friend_code_uses (created_at);
comment on table fitness.friend_code_uses is
  'FitnessApp: friend codes a person entered and the result (D170). Kept one day; the code itself goes with the look-up.';

create table fitness.friends (
  user_id     uuid not null references auth.users (id) on delete cascade,
  friend_id   uuid not null references auth.users (id) on delete cascade,
  name        text not null,
  created_at  timestamptz not null default now(),

  primary key (user_id, friend_id),
  constraint friends_other_ck check (user_id <> friend_id),
  constraint friends_name_ck check (length(name) between 1 and 30 and name = btrim(name) and name !~ '[[:cntrl:]]')
);
create index friends_friend_idx on fitness.friends (friend_id);
comment on table fitness.friends is
  'FitnessApp: friends (D170), one row per side with the name the friend gave. Deleting a row ends the friendship for both.';

create table fitness.visits (
  id            uuid primary key,
  inviter_id    uuid not null references auth.users (id) on delete cascade,
  invitee_id    uuid not null references auth.users (id) on delete cascade,
  state         text not null default 'open' check (state in ('open', 'agreed', 'closed', 'done')),
  terms         smallint not null default 1 check (terms between 1 and 50),
  asked_by      uuid not null,
  ask_open      boolean not null default true,
  agreed_terms  smallint,
  day           date not null,
  starts_at     timestamptz not null,
  minutes       smallint not null check (minutes between 20 and 240),
  last_start    timestamptz not null,
  started_at    timestamptz,
  closed_by     uuid,
  created_at    timestamptz not null default now(),
  updated_at    timestamptz not null default now(),

  constraint visits_two_people_ck check (inviter_id <> invitee_id),
  constraint visits_asked_by_ck check (asked_by in (inviter_id, invitee_id)),
  constraint visits_closed_by_ck check (closed_by is null or closed_by in (inviter_id, invitee_id)),
  constraint visits_day_ck check (abs(day - (starts_at at time zone 'UTC')::date) <= 1),
  constraint visits_last_start_ck check (last_start >= starts_at),
  constraint visits_agreed_ck check (
    (agreed_terms is null or agreed_terms <= terms)
    and (state <> 'open' or (agreed_terms is null and ask_open))
    and (state not in ('agreed', 'done') or agreed_terms is not null)
    and (started_at is null or agreed_terms is not null))
);
create index visits_inviter_idx on fitness.visits (inviter_id, last_start);
create index visits_invitee_idx on fitness.visits (invitee_id, last_start);
-- Two people have one visit a day at most, so two invites that cross cannot both stand.
create unique index visits_pair_day_uq on fitness.visits (least(inviter_id, invitee_id), greatest(inviter_id, invitee_id), day)
  where state in ('open', 'agreed');
comment on table fitness.visits is
  'FitnessApp: gym visits of two people (D171). day, starts_at and minutes are the agreed terms, or the latest ones while nothing is agreed; last_start is that start, or the later one of a change that waits. Written only by triggers.';

create table fitness.visit_actions (
  id          uuid primary key,
  visit_id    uuid not null references fitness.visits (id) on delete cascade,
  user_id     uuid not null default auth.uid() references auth.users (id) on delete cascade,
  kind        text not null check (kind in ('invite', 'propose', 'accept', 'keep', 'close')),
  friend_id   uuid,
  terms       smallint,
  day         date,
  starts_at   timestamptz,
  minutes     smallint,
  created_at  timestamptz not null default now(),

  constraint visit_actions_friend_ck check ((kind = 'invite') = (friend_id is not null)),
  constraint visit_actions_terms_ck check ((kind = 'close') = (terms is null)),
  constraint visit_actions_values_ck check (
    case when kind in ('invite', 'propose') then num_nulls(day, starts_at, minutes) = 0 else num_nonnulls(day, starts_at, minutes) = 0 end),
  -- As in fitness.visits: a change of an agreed visit gets there only with the yes.
  constraint visit_actions_minutes_ck check (minutes between 20 and 240),
  constraint visit_actions_day_ck check (abs(day - (starts_at at time zone 'UTC')::date) <= 1)
);
create index visit_actions_visit_idx on fitness.visit_actions (visit_id, created_at);
create index visit_actions_user_idx on fitness.visit_actions (user_id);
create unique index visit_actions_terms_uq on fitness.visit_actions (visit_id, terms) where kind in ('invite', 'propose');
comment on table fitness.visit_actions is
  'FitnessApp: the steps by which two people agree on a visit (D171). Insert-only; the trigger applies each step to fitness.visits or refuses it.';

create table fitness.visit_inputs (
  visit_id        uuid not null references fitness.visits (id) on delete cascade,
  terms           smallint not null,
  user_id         uuid not null default auth.uid() references auth.users (id) on delete cascade,
  rev             int not null default 1,
  engine_version  text not null check (length(engine_version) between 5 and 20),
  data            jsonb not null check (jsonb_typeof(data) = 'object' and octet_length(data::text) <= 65536),
  updated_at      timestamptz not null default now(),

  primary key (visit_id, terms, user_id)
);
create index visit_inputs_user_idx on fitness.visit_inputs (user_id);
comment on table fitness.visit_inputs is
  'FitnessApp: what the joint plan needs of each person, per visit and terms (D171, TOGETHER 8.2). Never shown in the app; deleted when one of them starts, readable for one day after the start time at most.';

create table fitness.visit_plans (
  visit_id        uuid not null references fitness.visits (id) on delete cascade,
  version         int not null check (version >= 1),
  user_id         uuid not null default auth.uid() references auth.users (id) on delete cascade,
  terms           smallint not null,
  inviter_rev     int not null,
  invitee_rev     int not null,
  engine_version  text not null check (length(engine_version) between 5 and 20),
  plan            jsonb not null check (jsonb_typeof(plan) = 'object' and octet_length(plan::text) <= 65536),
  created_at      timestamptz not null default now(),

  primary key (visit_id, version)
);
create index visit_plans_user_idx on fitness.visit_plans (user_id);
comment on table fitness.visit_plans is
  'FitnessApp: the joint plan of a visit (D171). Only the latest version is kept; user_id is whose phone made it.';

create table fitness.visit_progress (
  visit_id    uuid not null references fitness.visits (id) on delete cascade,
  user_id     uuid not null default auth.uid() references auth.users (id) on delete cascade,
  state       text not null check (state in ('warmup', 'set', 'rest', 'done')),
  exercise    text check (exercise ~ '^[a-z0-9_]{1,80}$'),
  set_no      smallint check (set_no between 1 and 60),
  set_count   smallint check (set_count between 1 and 60),
  updated_at  timestamptz not null default now(),

  primary key (visit_id, user_id)
);
create index visit_progress_user_idx on fitness.visit_progress (user_id);
comment on table fitness.visit_progress is
  'FitnessApp: the exercise and set each person of a visit is on (D174). No loads, repetitions or effort.';

create table fitness.visit_changes (
  id             uuid primary key,
  visit_id       uuid not null references fitness.visits (id) on delete cascade,
  user_id        uuid not null default auth.uid() references auth.users (id) on delete cascade,
  kind           text not null check (kind in ('swap', 'skip')),
  from_exercise  text not null check (from_exercise ~ '^[a-z0-9_]{1,80}$'),
  to_exercise    text check (to_exercise ~ '^[a-z0-9_]{1,80}$'),
  answer         text check (answer in ('same', 'keep')),
  created_at     timestamptz not null default now(),
  answered_at    timestamptz,

  constraint visit_changes_to_ck check ((kind = 'swap') = (to_exercise is not null)),
  constraint visit_changes_answer_ck check ((answer is null) = (answered_at is null))
);
create index visit_changes_visit_idx on fitness.visit_changes (visit_id, created_at);
create index visit_changes_user_idx on fitness.visit_changes (user_id);
comment on table fitness.visit_changes is
  'FitnessApp: exercises a person swapped or skipped during a visit, and whether the other did the same (D174). Never a reason.';

-- ---------------------------------------------------------------------------------------------------
-- Helpers (never callable: fitness_private is not exposed, and nobody gets EXECUTE)
-- ---------------------------------------------------------------------------------------------------

-- The signed-in, allowed caller; anybody else is refused before a rule looks at anything.
create function fitness_private.together_caller()
returns uuid
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  me uuid := (select auth.uid());
begin
  if me is null or not (select fitness_private.is_allowed()) then
    raise exception 'not allowed' using errcode = '42501';
  end if;
  return me;
end;
$$;
revoke all on function fitness_private.together_caller() from public;

-- Eight characters of 31: no 0, O, 1, I or L. gen_random_uuid() is a strong random source; bytes 6 and 8 hold its fixed
-- bits, and bytes from 248 are skipped so that every character is equally likely.
create function fitness_private.new_friend_code()
returns text
language plpgsql
volatile
set search_path = ''
as $$
declare
  alphabet constant text := '23456789ABCDEFGHJKMNPQRSTUVWXYZ';
  bytes bytea;
  b     int;
  i     int;
  code  text := '';
begin
  loop
    bytes := uuid_send(gen_random_uuid());
    foreach i in array array[0, 1, 2, 3, 4, 5, 7, 9, 10, 11, 12, 13, 14, 15] loop
      b := get_byte(bytes, i);
      if b < 248 then
        code := code || substr(alphabet, b % 31 + 1, 1);
        if length(code) = 8 then
          return code;
        end if;
      end if;
    end loop;
  end loop;
end;
$$;
revoke all on function fitness_private.new_friend_code() from public;

-- Deletes what is over: codes, entered codes after a day, and what a visit exchanged a day after its start time, or after that
-- of a change that waits. Rows that somebody else is deleting are left to them. It runs after everything else a request
-- does, so nobody waits for anything while others wait for the rows deleted here.
create function fitness_private.sweep_together()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  delete from fitness.friend_codes c
   where c.user_id in (select o.user_id from fitness.friend_codes o where o.expires_at < now() limit 200 for update skip locked);
  delete from fitness.friend_code_uses u
   where u.id in (select o.id from fitness.friend_code_uses o where o.created_at < now() - interval '1 day' limit 200 for update skip locked);
  delete from fitness.visit_inputs x
   where (x.visit_id, x.terms, x.user_id) in (
     select o.visit_id, o.terms, o.user_id from fitness.visit_inputs o join fitness.visits v on v.id = o.visit_id
      where v.last_start < now() - interval '1 day' limit 200 for update of o skip locked);
  delete from fitness.visit_progress x
   where (x.visit_id, x.user_id) in (
     select o.visit_id, o.user_id from fitness.visit_progress o join fitness.visits v on v.id = o.visit_id
      where v.last_start < now() - interval '1 day' limit 200 for update of o skip locked);
  delete from fitness.visit_changes x
   where x.id in (
     select o.id from fitness.visit_changes o join fitness.visits v on v.id = o.visit_id
      where v.last_start < now() - interval '1 day' limit 200 for update of o skip locked);
  return null;
end;
$$;
revoke all on function fitness_private.sweep_together() from public;
create trigger z_sweep after insert on fitness.friend_codes for each statement execute function fitness_private.sweep_together();
create trigger z_sweep after insert on fitness.friend_code_uses for each statement execute function fitness_private.sweep_together();
create trigger z_sweep after insert on fitness.visit_actions for each statement execute function fitness_private.sweep_together();

-- What two requests that meet have to wait for, always in this order, so that they never wait for each other:
--   1. fitness.friends (one lock for all)   a friendship begins or ends
--   2. the rows of the friendship           an invite holds its own one, whoever ends the friendship both
--   3. fitness.visits: + the two people     a step of the two, or the end of their visits
--   4. the visit, and then what belongs to it

-- ---------------------------------------------------------------------------------------------------
-- Friends
-- ---------------------------------------------------------------------------------------------------
create function fitness_private.tg_friend_code()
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
  if (select count(*) from fitness.friends f where f.user_id = me) >= 50 then
    raise exception 'too_many_friends' using errcode = 'PT409';
  end if;
  -- One new code at a time per person, so that two phones that ask at once both get an answer; the last one counts.
  perform pg_advisory_xact_lock(hashtextextended('fitness.friend_codes:' || me::text, 0));
  delete from fitness.friend_codes c where c.user_id = me;
  new.code := fitness_private.new_friend_code();
  new.created_at := now();
  new.expires_at := now() + interval '24 hours';
  return new;
end;
$$;
revoke all on function fitness_private.tg_friend_code() from public;
create trigger a_make before insert on fitness.friend_codes
  for each row execute function fitness_private.tg_friend_code();

-- Before the insert: may this person try a code now?
create function fitness_private.tg_friend_code_use()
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
  -- One code at a time per person, so that parallel requests cannot pass the limit below.
  perform pg_advisory_xact_lock(hashtextextended('fitness.friend_code_uses:' || me::text, 0));
  if exists (select 1 from fitness.friend_code_uses u where u.id = new.id and u.user_id = me) then
    return null;   -- the phone sent it again because the answer got lost
  end if;
  if (select count(*) from fitness.friend_code_uses u
       where u.user_id = me and u.result = 'wrong' and u.created_at > now() - interval '1 hour') >= 10 then
    raise exception 'too_many_codes' using errcode = 'PT429';
  end if;
  if (select count(*) from fitness.friends f where f.user_id = me) >= 50 then
    raise exception 'too_many_friends' using errcode = 'PT409';
  end if;
  new.code := regexp_replace(upper(coalesce(new.code, '')), '[^0-9A-Z]', '', 'g');
  new.friend_id := null;
  new.result := 'wrong';
  new.created_at := now();
  return new;
end;
$$;
revoke all on function fitness_private.tg_friend_code_use() from public;
create trigger a_use before insert on fitness.friend_code_uses
  for each row execute function fitness_private.tg_friend_code_use();

-- After the insert: the look-up. What a client asks back with its insert is worked out before this runs, so it learns the
-- result only from its next request, and by then the try has counted. Nothing below may refuse, or a refusal would tell
-- that the code is good.
create function fitness_private.tg_friend_code_used()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  owner       uuid;
  owner_name  text;
begin
  perform pg_advisory_xact_lock(hashtextextended('fitness.friends', 0));   -- as in tg_friend_removing
  delete from fitness.friend_codes c
   where c.code = new.code and c.expires_at > now() and c.user_id <> new.user_id
  returning c.user_id, c.name into owner, owner_name;
  if owner is not null then
    insert into fitness.friends (user_id, friend_id, name) values (new.user_id, owner, owner_name), (owner, new.user_id, new.name)
    on conflict (user_id, friend_id) do update set name = excluded.name;
  end if;
  update fitness.friend_code_uses u
     set code = null, friend_id = owner,
         result = case when owner is not null then 'friend'
                       when exists (select 1 from fitness.friend_codes c where c.user_id = new.user_id and c.code = new.code) then 'own'
                       else 'wrong' end
   where u.id = new.id;
  return null;
end;
$$;
revoke all on function fitness_private.tg_friend_code_used() from public;
create trigger b_used after insert on fitness.friend_code_uses
  for each row execute function fitness_private.tg_friend_code_used();

-- Friendships change one at a time in the whole app. Each change touches the rows of both people, and two people who
-- remove each other at the same moment would otherwise wait for each other. It happens seldom enough.
create function fitness_private.tg_friend_removing()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform pg_advisory_xact_lock(hashtextextended('fitness.friends', 0));
  return null;
end;
$$;
revoke all on function fitness_private.tg_friend_removing() from public;
create trigger a_removing before delete on fitness.friends
  for each statement execute function fitness_private.tg_friend_removing();

-- Runs for the person who removes a friend and when an account is deleted, so it does not ask who the caller is.
create function fitness_private.tg_friend_removed()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  delete from fitness.friends f where f.user_id = old.friend_id and f.friend_id = old.user_id;
  perform pg_advisory_xact_lock(hashtextextended(
    'fitness.visits:' || least(old.user_id, old.friend_id)::text || greatest(old.user_id, old.friend_id)::text, 0));   -- as in tg_visit_action
  delete from fitness.visits v
   where (v.inviter_id = old.user_id and v.invitee_id = old.friend_id)
      or (v.inviter_id = old.friend_id and v.invitee_id = old.user_id);
  return null;
end;
$$;
revoke all on function fitness_private.tg_friend_removed() from public;
create trigger z_removed after delete on fitness.friends
  for each row execute function fitness_private.tg_friend_removed();

-- ---------------------------------------------------------------------------------------------------
-- Agreeing on a visit
-- ---------------------------------------------------------------------------------------------------
create function fitness_private.tg_visit_action()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  me     uuid := fitness_private.together_caller();
  other  uuid := new.friend_id;
  taker  uuid;
  v      fitness.visits%rowtype;
  t      fitness.visit_actions%rowtype;
begin
  if new.user_id is distinct from me then
    raise exception 'not allowed' using errcode = '42501';
  end if;
  if new.kind = 'invite' then
    -- A friend who ends the friendship at this moment waits for the end of this step and then takes the visit along.
    perform 1 from fitness.friends f where f.user_id = me and f.friend_id = other for key share;
    if not found then
      raise exception 'not_friends' using errcode = 'PT409';
    end if;
  else
    select case when x.inviter_id = me then x.invitee_id else x.inviter_id end into other
      from fitness.visits x where x.id = new.visit_id and me in (x.inviter_id, x.invitee_id);
    if not found then
      raise exception 'no_visit' using errcode = 'PT404';
    end if;
  end if;
  -- One step of the two at a time. A step that is sent again while the first try still runs waits here and is then known.
  perform pg_advisory_xact_lock(hashtextextended('fitness.visits:' || least(me, other)::text || greatest(me, other)::text, 0));
  select a.user_id into taker from fitness.visit_actions a where a.id = new.id;
  if taker = me then
    return null;   -- the phone sent it again because the answer got lost
  elsif taker is not null then
    raise exception 'not allowed' using errcode = '42501';   -- or the step would count without a row of its own
  end if;
  new.created_at := now();
  if new.kind in ('invite', 'propose')
     and (new.starts_at < now() - interval '1 hour' or new.starts_at > now() + interval '15 days') then
    raise exception 'outside_two_weeks' using errcode = 'PT422';
  end if;

  if new.kind in ('invite', 'propose', 'accept') then
    -- An invite that nobody answered in time makes room for another visit of the two on its day.
    update fitness.visits x set state = 'closed', ask_open = false, updated_at = now()
     where x.state = 'open' and x.starts_at < now() - interval '30 minutes' and x.id <> new.visit_id
       and least(x.inviter_id, x.invitee_id) = least(me, other)
       and greatest(x.inviter_id, x.invitee_id) = greatest(me, other);
  end if;

  if new.kind = 'invite' then
    if (select count(*) from fitness.visits x
         where x.inviter_id = me and x.state in ('open', 'agreed') and x.last_start > now() - interval '1 day') >= 20 then
      raise exception 'too_many_visits' using errcode = 'PT409';
    end if;
    new.terms := 1;
    insert into fitness.visits (id, inviter_id, invitee_id, asked_by, day, starts_at, minutes, last_start)
    values (new.visit_id, me, other, me, new.day, new.starts_at, new.minutes, new.starts_at);
    return new;
  end if;

  select * into v from fitness.visits x
   where x.id = new.visit_id and me in (x.inviter_id, x.invitee_id)
     for update;
  if not found then
    raise exception 'no_visit' using errcode = 'PT404';
  end if;
  if v.state in ('closed', 'done') then
    raise exception 'visit_closed' using errcode = 'PT409';
  end if;

  if new.kind = 'propose' then
    if v.started_at is not null then
      raise exception 'visit_started' using errcode = 'PT409';
    end if;
    if new.terms is distinct from v.terms + 1 then
      raise exception 'terms_changed' using errcode = 'PT409';
    end if;
    -- While nothing is agreed the latest terms are the visit's own; afterwards the agreed ones stand until a yes.
    update fitness.visits x
       set terms = new.terms, asked_by = me, ask_open = true, updated_at = now(),
           day        = case when v.state = 'open' then new.day       else x.day end,
           starts_at  = case when v.state = 'open' then new.starts_at else x.starts_at end,
           minutes    = case when v.state = 'open' then new.minutes   else x.minutes end,
           last_start = case when v.state = 'open' then new.starts_at else greatest(x.starts_at, new.starts_at) end
     where x.id = v.id;
    delete from fitness.visit_inputs i where i.visit_id = v.id and i.terms not in (new.terms, coalesce(v.agreed_terms, new.terms));

  elsif new.kind = 'accept' then
    if v.started_at is not null then
      raise exception 'visit_started' using errcode = 'PT409';
    end if;
    if not v.ask_open or new.terms is distinct from v.terms or v.asked_by = me then
      raise exception 'terms_changed' using errcode = 'PT409';
    end if;
    select * into strict t from fitness.visit_actions a
     where a.visit_id = v.id and a.terms = v.terms and a.kind in ('invite', 'propose');
    if t.starts_at < now() - interval '30 minutes' then
      raise exception 'visit_passed' using errcode = 'PT409';
    end if;
    update fitness.visits x
       set state = 'agreed', agreed_terms = v.terms, ask_open = false, updated_at = now(),
           day = t.day, starts_at = t.starts_at, minutes = t.minutes, last_start = t.starts_at
     where x.id = v.id;
    delete from fitness.visit_inputs i where i.visit_id = v.id and i.terms <> v.terms;

  elsif new.kind = 'keep' then
    -- The agreed terms stay: the other says no to a change, or the one who asked for it takes it back.
    if v.state <> 'agreed' or not v.ask_open or new.terms is distinct from v.terms then
      raise exception 'terms_changed' using errcode = 'PT409';
    end if;
    update fitness.visits x set ask_open = false, last_start = x.starts_at, updated_at = now() where x.id = v.id;
    delete from fitness.visit_inputs i where i.visit_id = v.id and i.terms <> v.agreed_terms;

  elsif new.kind = 'close' then
    update fitness.visits x set state = 'closed', closed_by = me, ask_open = false, updated_at = now() where x.id = v.id;
    delete from fitness.visit_inputs i where i.visit_id = v.id;
    delete from fitness.visit_progress p where p.visit_id = v.id;
    delete from fitness.visit_changes c where c.visit_id = v.id;
  end if;
  return new;
exception
  when unique_violation then   -- visits_pair_day_uq: the two already have a visit that day
    raise exception 'visit_exists' using errcode = 'PT409';
end;
$$;
revoke all on function fitness_private.tg_visit_action() from public;
create trigger a_apply before insert on fitness.visit_actions
  for each row execute function fitness_private.tg_visit_action();

-- ---------------------------------------------------------------------------------------------------
-- The plan and what it is made from
-- ---------------------------------------------------------------------------------------------------
create function fitness_private.tg_visit_input()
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
  if tg_op = 'UPDATE' then
    new.visit_id := old.visit_id;
    new.terms := old.terms;
    new.user_id := old.user_id;
    new.rev := old.rev + (new.data is distinct from old.data)::int;
  else
    new.rev := 1;
  end if;
  new.updated_at := now();
  -- The lock makes a start wait for this row, so that it deletes it too.
  perform 1 from fitness.visits v
   where v.id = new.visit_id and me in (v.inviter_id, v.invitee_id)
     and v.state in ('open', 'agreed') and v.started_at is null and v.last_start > now() - interval '1 day'
     and new.terms in (v.terms, v.agreed_terms)
     for share;
  if not found then
    raise exception 'visit_fixed' using errcode = 'PT409';
  end if;
  return new;
end;
$$;
revoke all on function fitness_private.tg_visit_input() from public;
create trigger a_guard before insert or update on fitness.visit_inputs
  for each row execute function fitness_private.tg_visit_input();

create function fitness_private.tg_visit_plan()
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
  select * into v from fitness.visits x
   where x.id = new.visit_id and me in (x.inviter_id, x.invitee_id)
     for update;
  if not found then
    raise exception 'no_visit' using errcode = 'PT404';
  end if;
  if v.state <> 'agreed' or v.started_at is not null then
    raise exception 'visit_fixed' using errcode = 'PT409';
  end if;
  if new.version is distinct from 1 + coalesce((select max(p.version) from fitness.visit_plans p where p.visit_id = v.id), 0) then
    raise exception 'plan_changed' using errcode = 'PT409';
  end if;
  -- Made from what both sent last for the agreed terms, or another phone would show a plan that is already old.
  if new.terms is distinct from v.agreed_terms
     or not exists (select 1 from fitness.visit_inputs i
                     where i.visit_id = v.id and i.terms = v.agreed_terms and i.user_id = v.inviter_id and i.rev = new.inviter_rev)
     or not exists (select 1 from fitness.visit_inputs i
                     where i.visit_id = v.id and i.terms = v.agreed_terms and i.user_id = v.invitee_id and i.rev = new.invitee_rev) then
    raise exception 'inputs_changed' using errcode = 'PT409';
  end if;
  delete from fitness.visit_plans p where p.visit_id = v.id;
  new.created_at := now();
  return new;
end;
$$;
revoke all on function fitness_private.tg_visit_plan() from public;
create trigger a_guard before insert on fitness.visit_plans
  for each row execute function fitness_private.tg_visit_plan();

-- ---------------------------------------------------------------------------------------------------
-- In the gym
-- ---------------------------------------------------------------------------------------------------
create function fitness_private.tg_visit_progress()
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
  if tg_op = 'UPDATE' then
    new.visit_id := old.visit_id;
    new.user_id := old.user_id;
  end if;
  new.updated_at := now();
  select * into v from fitness.visits x
   where x.id = new.visit_id and me in (x.inviter_id, x.invitee_id)
     for update;
  if not found then
    raise exception 'no_visit' using errcode = 'PT404';
  end if;
  if v.state <> 'agreed' or v.starts_at < now() - interval '1 day' then
    raise exception 'visit_closed' using errcode = 'PT409';
  end if;
  -- The first of the two starts: from now on the plan stays as it is, and what it was made from is not needed any more.
  if v.started_at is null then
    update fitness.visits x set started_at = now(), ask_open = false, last_start = x.starts_at, updated_at = now() where x.id = v.id;
    delete from fitness.visit_inputs i where i.visit_id = v.id;
  end if;
  -- Both are done: nobody has to follow anybody any more.
  if new.state = 'done' and exists (
       select 1 from fitness.visit_progress p where p.visit_id = v.id and p.user_id <> me and p.state = 'done') then
    update fitness.visits x set state = 'done', updated_at = now() where x.id = v.id;
    delete from fitness.visit_changes c where c.visit_id = v.id;
    delete from fitness.visit_progress p where p.visit_id = v.id;
    return null;
  end if;
  return new;
end;
$$;
revoke all on function fitness_private.tg_visit_progress() from public;
create trigger a_apply before insert or update on fitness.visit_progress
  for each row execute function fitness_private.tg_visit_progress();

create function fitness_private.tg_visit_change()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  me uuid := fitness_private.together_caller();
begin
  if tg_op = 'INSERT' then
    if new.user_id is distinct from me then
      raise exception 'not allowed' using errcode = '42501';
    end if;
    if exists (select 1 from fitness.visit_changes c where c.id = new.id and c.user_id = me) then
      return null;   -- the phone sent it again because the answer got lost
    end if;
    perform 1 from fitness.visits v
     where v.id = new.visit_id and me in (v.inviter_id, v.invitee_id)
       and v.state = 'agreed' and v.starts_at > now() - interval '1 day'
       for share;
    if not found then
      raise exception 'visit_closed' using errcode = 'PT409';
    end if;
    new.created_at := now();
    new.answer := null;
    new.answered_at := null;
    return new;
  end if;
  -- The other person answers, once; nothing else of the row changes.
  if old.user_id = me or old.answer is not null then
    raise exception 'already_answered' using errcode = 'PT409';
  end if;
  old.answer := new.answer;
  old.answered_at := now();
  return old;
end;
$$;
revoke all on function fitness_private.tg_visit_change() from public;
create trigger a_guard before insert or update on fitness.visit_changes
  for each row execute function fitness_private.tg_visit_change();

-- ---------------------------------------------------------------------------------------------------
-- RLS, grants and policies. Column grants: the app sends what a person decides, the server fills in the rest.
-- ---------------------------------------------------------------------------------------------------
do $$
declare
  t text;
begin
  foreach t in array array['friend_codes', 'friend_code_uses', 'friends', 'visits', 'visit_actions', 'visit_inputs',
                           'visit_plans', 'visit_progress', 'visit_changes'] loop
    execute format('alter table fitness.%I enable row level security', t);
    execute format('revoke all on table fitness.%I from public, anon, authenticated', t);
    execute format('grant select on table fitness.%I to authenticated', t);
    execute format('grant select, insert, update, delete on table fitness.%I to service_role', t);
  end loop;

  -- Rows of one person.
  foreach t in array array['friend_codes', 'friend_code_uses', 'friends'] loop
    execute format('create policy %I on fitness.%I for select to authenticated '
      'using ((select fitness_private.is_allowed()) and user_id = (select auth.uid()))', t || '_select', t);
  end loop;

  -- Rows that a person writes under their own name.
  foreach t in array array['friend_codes', 'friend_code_uses', 'visit_actions', 'visit_inputs', 'visit_plans', 'visit_progress',
                           'visit_changes'] loop
    execute format('create policy %I on fitness.%I for insert to authenticated '
      'with check ((select fitness_private.is_allowed()) and user_id = (select auth.uid()))', t || '_insert', t);
  end loop;
  foreach t in array array['visit_inputs', 'visit_progress'] loop
    execute format('create policy %I on fitness.%I for update to authenticated '
      'using ((select fitness_private.is_allowed()) and user_id = (select auth.uid())) '
      'with check ((select fitness_private.is_allowed()) and user_id = (select auth.uid()))', t || '_update', t);
  end loop;

  -- Rows that both people of a visit read. The inner select has the policy of fitness.visits on top.
  foreach t in array array['visit_actions', 'visit_plans', 'visit_progress', 'visit_changes'] loop
    execute format('create policy %I on fitness.%I for select to authenticated '
      'using ((select fitness_private.is_allowed()) and visit_id in ('
      'select v.id from fitness.visits v where v.inviter_id = (select auth.uid()) or v.invitee_id = (select auth.uid())))',
      t || '_select', t);
  end loop;
end;
$$;

create policy visits_select on fitness.visits for select to authenticated
  using ((select fitness_private.is_allowed())
         and (inviter_id = (select auth.uid()) or invitee_id = (select auth.uid())));

-- Not readable any more one day after the start time (or that of a change that waits), also when nothing has deleted it yet.
create policy visit_inputs_select on fitness.visit_inputs for select to authenticated
  using ((select fitness_private.is_allowed()) and visit_id in (
    select v.id from fitness.visits v
     where (v.inviter_id = (select auth.uid()) or v.invitee_id = (select auth.uid()))
       and v.state in ('open', 'agreed') and v.last_start > now() - interval '1 day'));

create policy friends_delete on fitness.friends for delete to authenticated
  using ((select fitness_private.is_allowed()) and user_id = (select auth.uid()));

-- The other person of the visit answers a change.
create policy visit_changes_update on fitness.visit_changes for update to authenticated
  using ((select fitness_private.is_allowed()) and user_id <> (select auth.uid()) and visit_id in (
    select v.id from fitness.visits v where v.inviter_id = (select auth.uid()) or v.invitee_id = (select auth.uid())))
  with check ((select fitness_private.is_allowed()) and user_id <> (select auth.uid()));

grant insert (name) on table fitness.friend_codes to authenticated;
grant insert (id, name, code) on table fitness.friend_code_uses to authenticated;
grant delete on table fitness.friends to authenticated;
grant insert (id, visit_id, kind, friend_id, terms, day, starts_at, minutes) on table fitness.visit_actions to authenticated;
grant insert (visit_id, terms, engine_version, data), update (visit_id, terms, engine_version, data)
  on table fitness.visit_inputs to authenticated;
grant insert (visit_id, version, terms, inviter_rev, invitee_rev, engine_version, plan) on table fitness.visit_plans to authenticated;
grant insert (visit_id, state, exercise, set_no, set_count), update (visit_id, state, exercise, set_no, set_count)
  on table fitness.visit_progress to authenticated;
grant insert (id, visit_id, kind, from_exercise, to_exercise), update (answer) on table fitness.visit_changes to authenticated;

-- ---------------------------------------------------------------------------------------------------
-- Checks
-- ---------------------------------------------------------------------------------------------------
do $$
declare
  t text;
  n int;
begin
  foreach t in array array['friend_codes', 'friend_code_uses', 'friends', 'visits', 'visit_actions', 'visit_inputs',
                           'visit_plans', 'visit_progress', 'visit_changes'] loop
    if not (select c.relrowsecurity from pg_class c where c.oid = format('fitness.%I', t)::regclass) then
      raise exception '104: no row level security on %', t;
    end if;
    if has_table_privilege('anon', format('fitness.%I', t), 'SELECT')
       or has_any_column_privilege('anon', format('fitness.%I', t), 'SELECT, INSERT, UPDATE') then
      raise exception '104: anon has a privilege on %', t;
    end if;
    if has_table_privilege('authenticated', format('fitness.%I', t), 'INSERT, UPDATE, TRUNCATE') then
      raise exception '104: a table-wide write on %', t;
    end if;
    if has_table_privilege('authenticated', format('fitness.%I', t), 'DELETE') <> (t = 'friends') then
      raise exception '104: delete on %', t;
    end if;
  end loop;
  if has_any_column_privilege('authenticated', 'fitness.visits', 'INSERT, UPDATE') then
    raise exception '104: the app can write fitness.visits';
  end if;
  select count(*) into n from pg_policies
   where schemaname = 'fitness' and (tablename like 'friend%' or tablename like 'visit%');
  if n <> 20 then
    raise exception '104: expected 20 policies, found %', n;
  end if;
  select count(*) into n from pg_proc p
   where p.pronamespace = 'fitness_private'::regnamespace
     and (p.proname like 'tg_friend%' or p.proname like 'tg_visit%' or p.proname in ('together_caller', 'new_friend_code', 'sweep_together'))
     and p.proconfig @> array['search_path=""']
     and not has_function_privilege('anon', p.oid, 'EXECUTE')
     and not has_function_privilege('authenticated', p.oid, 'EXECUTE');
  if n <> 13 then
    raise exception '104: expected 13 closed functions, found %', n;
  end if;
end;
$$;

-- Manual rollback (only with explicit user approval), in this order:
--   drop table fitness.visit_changes, fitness.visit_progress, fitness.visit_plans, fitness.visit_inputs, fitness.visit_actions,
--     fitness.visits, fitness.friends, fitness.friend_code_uses, fitness.friend_codes;
--   drop function fitness_private.tg_visit_change(); drop function fitness_private.tg_visit_progress();
--   drop function fitness_private.tg_visit_plan(); drop function fitness_private.tg_visit_input();
--   drop function fitness_private.tg_visit_action(); drop function fitness_private.tg_friend_removed();
--   drop function fitness_private.tg_friend_removing(); drop function fitness_private.tg_friend_code_used();
--   drop function fitness_private.tg_friend_code_use(); drop function fitness_private.tg_friend_code();
--   drop function fitness_private.sweep_together(); drop function fitness_private.new_friend_code();
--   drop function fitness_private.together_caller();
