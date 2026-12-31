-- Four made-up friends who do everything at once, as often as the database lets them (run_together_stress.sh, DATA_MODEL
-- 19.11). Local stack only. stress.act() is one request of one of them, chosen by chance; what goes wrong is counted.
begin;
drop schema if exists stress cascade;
delete from auth.users where email like 'stress%@fixture.invalid';
create schema stress;
create table stress.people (n int primary key, id uuid not null default gen_random_uuid());
create table stress.done (act text, ok boolean, n int not null, primary key (act, ok));
create table stress.odd (act text, error text, n int not null, primary key (act, error));

insert into stress.people (n) select generate_series(1, 4);
insert into auth.users (id, aud, role, email) select id, 'authenticated', 'authenticated', 'stress' || n || '@fixture.invalid' from stress.people;
insert into fitness_private.allowed_users (user_id, role) select id, 'member' from stress.people;
insert into fitness.friends (user_id, friend_id, name) select a.id, b.id, 'Friend' from stress.people a join stress.people b on a.n <> b.n;

-- A little time inside every write, so that the requests really overlap.
create function stress.slow() returns trigger language plpgsql as $$
begin
  perform pg_sleep(random() * 0.004);
  return case when tg_op = 'DELETE' then old else new end;
end;
$$;
do $$
declare
  t text;
begin
  foreach t in array array['friend_codes', 'friend_code_uses', 'friends', 'visits', 'visit_actions', 'visit_inputs', 'visit_plans',
                           'visit_progress', 'visit_changes', 'visit_pushes'] loop
    execute format('create trigger aa_slow before insert or update or delete on fitness.%I for each row execute function stress.slow()', t);
  end loop;
end;
$$;

-- An hour passes for the person's wrong codes, and more for a visit. It waits like a step of the two does.
create function stress.time_passes(me uuid, v fitness.visits) returns void language plpgsql as $$
declare
  ago timestamptz := now() - case when random() < 0.6 then interval '40 minutes' else interval '3 days' end;
begin
  update fitness.friend_code_uses u set created_at = u.created_at - interval '1 hour'
   where u.id in (select o.id from fitness.friend_code_uses o where o.user_id = me and o.result = 'wrong' for update skip locked);
  begin
    perform pg_advisory_xact_lock(hashtextextended('fitness.visits:' || least(v.inviter_id, v.invitee_id)::text || greatest(v.inviter_id, v.invitee_id)::text, 0));
    update fitness.visits x set starts_at = ago, last_start = ago, day = (ago at time zone 'UTC')::date where x.id = v.id;
  exception when unique_violation then null;   -- the two have one that day
  end;
end;
$$;

create function stress.act(p_n int, p_chance int) returns void language plpgsql as $$
declare
  me     uuid := (select id from stress.people where n = p_n);
  other  uuid := (select id from stress.people where n <> p_n order by random() limit 1);
  ahead  timestamptz := now() + interval '2 hours' + floor(random() * 6) * interval '1 day';
  v      fitness.visits%rowtype;
  fit    fitness.visits%rowtype;
  act    text;
  q      text;
  at     text;
begin
  select x.* into v from fitness.visits x where me in (x.inviter_id, x.invitee_id) and x.state in ('open', 'agreed') order by random() limit 1;
  v.id := coalesce(v.id, gen_random_uuid());
  v.terms := coalesce(v.terms, 1);
  act := case when p_chance <= 14 then 'code'   when p_chance <= 27 then 'use'      when p_chance <= 29 then 'remove'
              when p_chance <= 48 then 'invite' when p_chance <= 58 then 'propose'  when p_chance <= 70 then 'accept'
              when p_chance <= 73 then 'keep'   when p_chance <= 76 then 'close'    when p_chance <= 86 then 'input'
              when p_chance <= 89 then 'plan'   when p_chance <= 92 then 'progress' when p_chance <= 94 then 'change'
              when p_chance <= 96 then 'push'   else 'time' end;
  if act = 'time' then
    perform stress.time_passes(me, v);
    return;
  end if;
  -- Few visits are ready for these two. By chance alone a whole run could go by without one that works.
  if act in ('keep', 'plan') then
    select x.* into fit from fitness.visits x
     where me in (x.inviter_id, x.invitee_id) and x.state = 'agreed' and x.started_at is null
       and case act when 'keep' then x.ask_open
             else 2 = (select count(*) from fitness.visit_inputs i where i.visit_id = x.id and i.terms = x.agreed_terms) end
     order by random() limit 1;
    if found then
      v := fit;
    end if;
  end if;
  q := case act
    when 'code' then 'insert into fitness.friend_codes (name) values (''Friend'')'
    when 'use' then format('insert into fitness.friend_code_uses (id, name, code) values (gen_random_uuid(), ''Friend'', %L)',
      coalesce((select c.code from fitness.friend_codes c where c.user_id <> me order by random() limit 1), 'AAAAAAAA'))
    when 'remove' then format('delete from fitness.friends where friend_id = %L', other)
    when 'invite' then format('insert into fitness.visit_actions (id, visit_id, kind, friend_id, day, starts_at, minutes) '
      'values (gen_random_uuid(), gen_random_uuid(), ''invite'', %L, %L, %L, 60)', other, (ahead at time zone 'UTC')::date, ahead)
    when 'propose' then format('insert into fitness.visit_actions (id, visit_id, kind, terms, day, starts_at, minutes) '
      'values (gen_random_uuid(), %L, ''propose'', %s, %L, %L, 60)', v.id, v.terms + 1, (ahead at time zone 'UTC')::date, ahead)
    when 'close' then format('insert into fitness.visit_actions (id, visit_id, kind) values (gen_random_uuid(), %L, ''close'')', v.id)
    when 'input' then format('insert into fitness.visit_inputs (visit_id, terms, engine_version, data) values (%L, %s, ''1.0.0'', ''{"n":%s}'') '
      'on conflict (visit_id, terms, user_id) do update set data = excluded.data', v.id, v.terms, floor(random() * 100))
    when 'plan' then format('insert into fitness.visit_plans (visit_id, version, terms, inviter_rev, invitee_rev, engine_version, plan) '
      'values (%L, %s, %s, %s, %s, ''1.0.0'', ''{}'')', v.id,
      1 + coalesce((select max(p.version) from fitness.visit_plans p where p.visit_id = v.id), 0), coalesce(v.agreed_terms, 1),
      coalesce((select i.rev from fitness.visit_inputs i where i.visit_id = v.id and i.terms = v.agreed_terms and i.user_id = v.inviter_id), 1),
      coalesce((select i.rev from fitness.visit_inputs i where i.visit_id = v.id and i.terms = v.agreed_terms and i.user_id = v.invitee_id), 1))
    when 'progress' then format('insert into fitness.visit_progress (visit_id, state) values (%L, %L) '
      'on conflict (visit_id, user_id) do update set state = excluded.state', v.id, case when random() < 0.3 then 'done' else 'set' end)
    when 'change' then format('insert into fitness.visit_changes (id, visit_id, kind, from_exercise) values (gen_random_uuid(), %L, ''skip'', ''leg_press'')', v.id)
    when 'push' then format('insert into fitness.visit_pushes (visit_id) values (%L)', v.id)
    else format('insert into fitness.visit_actions (id, visit_id, kind, terms) values (gen_random_uuid(), %L, %L, %s)', v.id, act, v.terms)
  end;
  begin
    perform set_config('request.jwt.claims', json_build_object('sub', me, 'role', 'authenticated')::text, true);
    set local role authenticated;
    execute q;
    reset role;
  exception when others then
    reset role;
    insert into stress.done values (act, false, 1) on conflict on constraint done_pkey do update set n = stress.done.n + 1;
    -- A rule may refuse, and two people may take the same day or version. Nothing else may go wrong.
    if sqlstate not like 'PT4%' and sqlstate <> '23505' then
      get stacked diagnostics at = pg_exception_context;
      insert into stress.odd values (act, sqlstate || ' ' || sqlerrm || ' ' || at, 1) on conflict on constraint odd_pkey do update set n = stress.odd.n + 1;
    end if;
    return;
  end;
  insert into stress.done values (act, true, 1) on conflict on constraint done_pkey do update set n = stress.done.n + 1;
end;
$$;
commit;
