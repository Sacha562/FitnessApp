-- fitness_together_tests.sql - DATA_MODEL.md 19.11: friends and visits (migrations 104 and 107, D170-D173).
--
-- Local Docker stack only (supabase/tests/run_local.sh): it needs three real accounts. A and B become friends and plan a
-- visit; C is a third signed-in account, allowed like the others because the registration switch is open here. Every
-- table is tried from all three sides. Runs in one transaction that is rolled back.
-- Success is the line FITNESS_TOGETHER_TESTS_PASSED <n>; anything else names the failing test.
\set ON_ERROR_STOP 1
begin;

create temp table t_pass (id text primary key);
create temp table t_ids (k text primary key, id uuid not null);
insert into t_ids values
  ('a', '63750a4b-f9b8-5269-a927-91957167fe62'), ('b', '2c87d2df-3ae7-5148-b047-860b3515151d'), ('c', '22499716-1c0e-538f-b5db-120450ae2d61');

-- Runs one statement as a signed-in account and returns its value, its row count, or "<sqlstate> <message>".
create function pg_temp.act(p_who text, p_sql text, p_anonymous boolean default false) returns text language plpgsql as $$
declare
  r text;
  n int;
begin
  perform set_config('request.jwt.claims', json_build_object(
    'sub', (select id from t_ids where k = p_who), 'role', 'authenticated', 'is_anonymous', p_anonymous)::text, true);
  set local role authenticated;
  begin
    if p_sql ~* '^\s*(select|with)' then
      execute p_sql into r;
    else
      execute p_sql;
      get diagnostics n = row_count;
      r := n || ' rows';
    end if;
  exception when others then
    r := sqlstate || ' ' || sqlerrm;
  end;
  set local role postgres;
  return r;
end;
$$;

create function pg_temp.id(p_key text) returns uuid language plpgsql as $$
begin
  insert into t_ids values (p_key, gen_random_uuid()) on conflict do nothing;
  return (select id from t_ids where k = p_key);
end;
$$;

-- p_want is a like pattern, or the exact value.
create function pg_temp.expect(p_id text, p_got text, p_want text) returns void language plpgsql as $$
begin
  if p_got is null or not (p_got = p_want or p_got like p_want) then
    raise exception '% FAILED: wanted "%", got "%"', p_id, p_want, coalesce(p_got, 'null');
  end if;
  insert into t_pass values (p_id) on conflict do nothing;
end;
$$;

create function pg_temp.code_use(p_who text, p_key text, p_code text, p_name text) returns text language sql as $$
  select pg_temp.act(p_who, format('insert into fitness.friend_code_uses (id, name, code) values (%L, %L, %L)', pg_temp.id(p_key), p_name, p_code));
$$;
create function pg_temp.result(p_who text, p_key text) returns text language sql as $$
  select pg_temp.act(p_who, format('select result from fitness.friend_code_uses where id = %L', pg_temp.id(p_key)));
$$;
create function pg_temp.step(p_who text, p_visit text, p_kind text, p_terms int, p_in interval default null, p_min int default null, p_friend text default null)
returns text language sql as $$
  select pg_temp.act(p_who, format(
    'insert into fitness.visit_actions (id, visit_id, kind, friend_id, terms, day, starts_at, minutes) values (%L, %L, %L, %L, %L, %L, %L, %L)',
    gen_random_uuid(), pg_temp.id(p_visit), p_kind, (select id from t_ids where k = p_friend), p_terms,
    ((now() + p_in) at time zone 'UTC')::date, now() + p_in, p_min));
$$;
create function pg_temp.visit(p_key text) returns text language sql as $$
  select concat_ws(' ', state, terms, (select k from t_ids where id = asked_by), ask_open::text, coalesce(agreed_terms::text, '-'), minutes,
                   case when started_at is null then '-' else 'started' end, coalesce((select k from t_ids where id = closed_by), '-'))
    from fitness.visits where id = pg_temp.id(p_key);
$$;
-- Its start and the last one the two talk about, in days from now.
create function pg_temp.starts(p_key text) returns text language sql as $$
  select round(extract(epoch from starts_at - now()) / 86400) || ' ' || round(extract(epoch from last_start - now()) / 86400)
    from fitness.visits where id = pg_temp.id(p_key);
$$;
-- Moves the start of a visit, and of the terms it stands for, to p_in from now, as if that time had passed.
create function pg_temp.shift(p_key text, p_in interval) returns void language sql as $$
  update fitness.visits set starts_at = now() + p_in, day = ((now() + p_in) at time zone 'UTC')::date,
         last_start = case when last_start = starts_at then now() + p_in else last_start end
   where id = pg_temp.id(p_key);
  update fitness.visit_actions a set starts_at = now() + p_in, day = ((now() + p_in) at time zone 'UTC')::date
    from fitness.visits v
   where v.id = pg_temp.id(p_key) and a.visit_id = v.id and a.kind in ('invite', 'propose') and a.terms = coalesce(v.agreed_terms, v.terms);
$$;
create function pg_temp.input(p_who text, p_visit text, p_terms int, p_data text) returns text language sql as $$
  select pg_temp.act(p_who, format(
    'insert into fitness.visit_inputs (visit_id, terms, engine_version, data) values (%L, %s, ''1.44.0'', %L) '
    'on conflict (visit_id, terms, user_id) do update set visit_id = excluded.visit_id, terms = excluded.terms, '
    'engine_version = excluded.engine_version, data = excluded.data', pg_temp.id(p_visit), p_terms, p_data));
$$;
create function pg_temp.plan(p_who text, p_visit text, p_version int, p_terms int, p_a int, p_b int) returns text language sql as $$
  select pg_temp.act(p_who, format(
    'insert into fitness.visit_plans (visit_id, version, terms, inviter_rev, invitee_rev, engine_version, plan) values (%L, %s, %s, %s, %s, ''1.44.0'', ''{"v":1}'')',
    pg_temp.id(p_visit), p_version, p_terms, p_a, p_b));
$$;
create function pg_temp.progress(p_who text, p_visit text, p_state text, p_exercise text default null, p_set int default null) returns text language sql as $$
  select pg_temp.act(p_who, format(
    'insert into fitness.visit_progress (visit_id, state, exercise, set_no, set_count) values (%L, %L, %L, %L, %L) '
    'on conflict (visit_id, user_id) do update set visit_id = excluded.visit_id, state = excluded.state, exercise = excluded.exercise, '
    'set_no = excluded.set_no, set_count = excluded.set_count', pg_temp.id(p_visit), p_state, p_exercise, p_set, 3));
$$;
-- The server's own key, as the Edge Function visit-push uses it: its value or its row count.
create function pg_temp.server(p_sql text) returns text language plpgsql as $$
declare
  r text;
  n int;
begin
  perform set_config('request.jwt.claims', '{"role":"service_role"}', true);
  set local role service_role;
  begin
    if p_sql ~* '^\s*select' then
      execute p_sql into r;
    else
      execute p_sql;
      get diagnostics n = row_count;
      r := n || ' rows';
    end if;
  exception when others then
    r := sqlstate || ' ' || sqlerrm;
  end;
  set local role postgres;
  return r;
end;
$$;
create function pg_temp.phone(p_who text, p_phone text) returns text language sql as $$
  select pg_temp.act(p_who, format('insert into fitness.push_registrations (installation_id) values (%L)', p_phone));
$$;
create function pg_temp.tell(p_who text, p_visit text) returns text language sql as $$
  select pg_temp.act(p_who, format('insert into fitness.visit_pushes (visit_id) values (%L)', pg_temp.id(p_visit)));
$$;
-- What an account can read of the tables together.
create function pg_temp.sees(p_who text) returns text language sql as $$
  select pg_temp.act(p_who, $q$select (select count(*) from fitness.friend_codes) + (select count(*) from fitness.friend_code_uses)
    + (select count(*) from fitness.friends) + (select count(*) from fitness.visits) + (select count(*) from fitness.visit_actions)
    + (select count(*) from fitness.visit_inputs) + (select count(*) from fitness.visit_plans) + (select count(*) from fitness.visit_progress)
    + (select count(*) from fitness.visit_changes) + (select count(*) from fitness.push_registrations)
    + (select count(*) from fitness.visit_pushes)$q$);
$$;

do $tests$
declare
  v_code text;
  i int;
begin
  if not exists (select 1 from auth.users where email = 'owner@fixture.invalid') then
    raise exception 'fitness_together_tests.sql runs only on the local test stack (no fixture users here)';
  end if;
  update fitness_private.registration set open = true where id = 1;

  -- ---- Codes ------------------------------------------------------------------------------------
  perform pg_temp.expect('TOG-01 a code is made by the server', pg_temp.act('a', $q$insert into fitness.friend_codes (name) values ('Anna')$q$), '1 rows');
  v_code := pg_temp.act('a', 'select code from fitness.friend_codes');
  perform pg_temp.expect('TOG-01 eight of 31 characters', (v_code ~ '^[2-9A-HJKMNP-Z]{8}$')::text, 'true');
  perform pg_temp.expect('TOG-01 for 24 hours', pg_temp.act('a', $q$select expires_at = now() + interval '24 hours' from fitness.friend_codes$q$), 'true');
  perform pg_temp.expect('TOG-02 b cannot see a''s code', pg_temp.sees('b'), '0');
  perform pg_temp.expect('TOG-02 c cannot see a''s code', pg_temp.sees('c'), '0');
  perform pg_temp.expect('TOG-03 nobody picks a code', pg_temp.act('b', $q$insert into fitness.friend_codes (name, code) values ('B', 'AAAAAAAA')$q$), '42501%');
  perform pg_temp.expect('TOG-03 nobody picks an end', pg_temp.act('b', $q$insert into fitness.friend_codes (name, expires_at) values ('B', now() + interval '1 year')$q$), '42501%');
  perform pg_temp.expect('TOG-03 nobody makes one for another', pg_temp.act('b', format('insert into fitness.friend_codes (name, user_id) values (''B'', %L)', pg_temp.id('c'))), '42501%');
  perform pg_temp.expect('TOG-03 nobody stretches a code', pg_temp.act('a', $q$update fitness.friend_codes set expires_at = now() + interval '1 year' where true$q$), '42501%');
  perform pg_temp.expect('TOG-04 a name is one short line', pg_temp.act('b', format('insert into fitness.friend_codes (name) values (%L)', E'B\nX')), '23514%');
  perform pg_temp.expect('TOG-04 a name is not blank', pg_temp.act('b', $q$insert into fitness.friend_codes (name) values (' ')$q$), '23514%');

  -- ---- Entering a code --------------------------------------------------------------------------
  perform pg_temp.expect('TOG-05 a wrong code', pg_temp.code_use('b', 'u1', 'AAAAAAAA', 'Bram'), '1 rows');
  perform pg_temp.expect('TOG-05 its result', pg_temp.result('b', 'u1'), 'wrong');
  perform pg_temp.expect('TOG-05 the code is not kept', pg_temp.act('b', 'select count(*) from fitness.friend_code_uses where code is not null'), '0');
  perform pg_temp.expect('TOG-06 the own code', pg_temp.code_use('a', 'u2', v_code, 'Anna') || pg_temp.result('a', 'u2'), '1 rowsown');
  perform pg_temp.expect('TOG-06 it is still open', pg_temp.act('a', 'select count(*) from fitness.friend_codes'), '1');
  perform pg_temp.expect('TOG-07 nobody writes a result', pg_temp.act('b', format(
    'insert into fitness.friend_code_uses (id, name, result, friend_id) values (%L, ''B'', ''friend'', %L)', gen_random_uuid(), pg_temp.id('a'))), '42501%');
  perform pg_temp.expect('TOG-07 nobody writes a friend', pg_temp.act('b', format(
    'insert into fitness.friends (user_id, friend_id, name) values (%L, %L, ''A'')', pg_temp.id('b'), pg_temp.id('a'))), '42501%');
  perform pg_temp.expect('TOG-07 the insert does not tell what the code is good for', pg_temp.act('c', format(
    'with x as (insert into fitness.friend_code_uses (id, name, code) values (%L, ''Cas'', %L) returning result, friend_id) select result || coalesce(friend_id::text, '''') from x',
    pg_temp.id('u0'), v_code)), 'wrong');
  perform pg_temp.expect('TOG-07 the next request does', pg_temp.result('c', 'u0'), 'friend');
  perform pg_temp.expect('TOG-07 and the code is gone from it', (select count(*) from fitness.friend_code_uses where code is not null)::text, '0');
  perform pg_temp.act('c', 'delete from fitness.friends where true');
  delete from fitness.friend_code_uses where user_id = pg_temp.id('c');
  perform pg_temp.act('a', $q$insert into fitness.friend_codes (name) values ('Anna')$q$);
  v_code := pg_temp.act('a', 'select code from fitness.friend_codes');
  perform pg_temp.expect('TOG-08 lower case, a space and a dash', pg_temp.code_use('b', 'u3', lower(left(v_code, 4)) || ' -' || right(v_code, 4), 'Bram')
    || pg_temp.result('b', 'u3'), '1 rowsfriend');
  perform pg_temp.expect('TOG-08 a sees the name b gave', pg_temp.act('a', 'select string_agg(name, '','') from fitness.friends'), 'Bram');
  perform pg_temp.expect('TOG-08 b sees the name a gave', pg_temp.act('b', 'select string_agg(name, '','') from fitness.friends'), 'Anna');
  perform pg_temp.expect('TOG-08 the code is used up', pg_temp.act('a', 'select count(*) from fitness.friend_codes'), '0');
  perform pg_temp.expect('TOG-08 c cannot use it again', pg_temp.code_use('c', 'u4', v_code, 'Cas') || pg_temp.result('c', 'u4'), '1 rowswrong');
  perform pg_temp.expect('TOG-09 the same entry twice', pg_temp.code_use('b', 'u3', 'AAAAAAAA', 'Bram') || pg_temp.result('b', 'u3'), '0 rowsfriend');
  perform pg_temp.expect('TOG-10 c sees only the own entry', pg_temp.sees('c'), '1');
  perform pg_temp.expect('TOG-10 c changes no name', pg_temp.act('c', $q$update fitness.friends set name = 'X' where true$q$), '42501%');
  perform pg_temp.expect('TOG-10 c ends no friendship', pg_temp.act('c', 'delete from fitness.friends where true'), '0 rows');

  perform pg_temp.act('a', $q$insert into fitness.friend_codes (name) values ('Anna')$q$);
  v_code := pg_temp.act('a', 'select code from fitness.friend_codes');
  update fitness.friend_codes set expires_at = now() - interval '1 second' where user_id = pg_temp.id('a');
  perform pg_temp.expect('TOG-11 a code after its end', pg_temp.code_use('c', 'u5', v_code, 'Cas') || pg_temp.result('c', 'u5'), '1 rowswrong');
  perform pg_temp.expect('TOG-11 it is deleted', (select count(*) from fitness.friend_codes)::text, '0');

  perform pg_temp.act('a', $q$insert into fitness.friend_codes (name) values ('Anna')$q$);
  v_code := pg_temp.act('a', 'select code from fitness.friend_codes');
  for i in 1..8 loop
    perform pg_temp.expect('TOG-12 wrong codes count', pg_temp.code_use('c', 'w' || i, 'AAAAAAA' || (i + 1), 'Cas'), '1 rows');
  end loop;
  perform pg_temp.expect('TOG-12 the right one after ten wrong ones', pg_temp.code_use('c', 'u6', v_code, 'Cas'), 'PT429 too_many_codes');
  perform pg_temp.expect('TOG-12 the count cannot be deleted', pg_temp.act('c', 'delete from fitness.friend_code_uses where true'), '42501%');
  perform pg_temp.expect('TOG-12 or changed', pg_temp.act('c', $q$update fitness.friend_code_uses set result = 'own' where true$q$), '42501%');
  update fitness.friend_code_uses set created_at = created_at - interval '61 minutes' where user_id = pg_temp.id('c');
  perform pg_temp.expect('TOG-12 twenty in one request', pg_temp.act('c',
    $q$insert into fitness.friend_code_uses (id, name, code) select gen_random_uuid(), 'Cas', 'BBBBBBBB' from generate_series(1, 20)$q$), 'PT429 too_many_codes');
  perform pg_temp.expect('TOG-12 after an hour it works', pg_temp.code_use('c', 'u6', v_code, 'Cas') || pg_temp.result('c', 'u6'), '1 rowsfriend');
  perform pg_temp.expect('TOG-13 c is a friend of a only', pg_temp.act('c', 'select string_agg(name, '','') from fitness.friends'), 'Anna');
  perform pg_temp.expect('TOG-13 b does not see c', pg_temp.act('b', 'select string_agg(name, '','') from fitness.friends'), 'Anna');
  perform pg_temp.expect('TOG-13 c leaves', pg_temp.act('c', 'delete from fitness.friends where true'), '1 rows');
  perform pg_temp.expect('TOG-13 for both sides', pg_temp.act('a', 'select string_agg(name, '','') from fitness.friends'), 'Bram');
  update fitness.friend_code_uses set created_at = now() - interval '25 hours' where user_id in (pg_temp.id('b'), pg_temp.id('c'));
  perform pg_temp.act('a', $q$insert into fitness.friend_codes (name) values ('Anna')$q$);
  perform pg_temp.expect('TOG-14 entries go after a day', (select count(*) from fitness.friend_code_uses where user_id <> pg_temp.id('a'))::text, '0');

  -- Fifty friends are the limit, for making a code and for entering one.
  v_code := pg_temp.act('a', 'select code from fitness.friend_codes');
  insert into auth.users (id, aud, role, email) select gen_random_uuid(), 'authenticated', 'authenticated', 'friend' || n || '@fixture.invalid' from generate_series(1, 50) n;
  insert into fitness.friends (user_id, friend_id, name) select pg_temp.id('c'), u.id, 'Friend' from auth.users u where u.email like 'friend%@fixture.invalid';
  perform pg_temp.expect('TOG-15 no code with fifty friends', pg_temp.act('c', $q$insert into fitness.friend_codes (name) values ('Cas')$q$), 'PT409 too_many_friends');
  perform pg_temp.expect('TOG-15 and none entered, good or not', pg_temp.code_use('c', 'f1', v_code, 'Cas') || pg_temp.code_use('c', 'f2', 'AAAAAAAA', 'Cas'),
    'PT409 too_many_friendsPT409 too_many_friends');
  delete from auth.users where email like 'friend%@fixture.invalid';
  perform pg_temp.expect('TOG-15 accounts that go take the friendship along', pg_temp.act('c', 'select count(*) from fitness.friends'), '0');

  -- ---- Agreeing ---------------------------------------------------------------------------------
  perform pg_temp.expect('TOG-20 a asks b', pg_temp.step('a', 'v1', 'invite', null, interval '2 days', 75, 'b'), '1 rows');
  perform pg_temp.expect('TOG-20 the visit', pg_temp.visit('v1'), 'open 1 a true - 75 - -');
  perform pg_temp.expect('TOG-20 b sees visit and step', pg_temp.act('b', 'select (select count(*) from fitness.visits) || ''/'' || (select count(*) from fitness.visit_actions)'), '1/1');
  perform pg_temp.expect('TOG-20 c sees nothing', pg_temp.sees('c'), '0');
  perform pg_temp.expect('TOG-21 only a friend', pg_temp.step('a', 'x1', 'invite', null, interval '2 days', 75, 'c'), 'PT409 not_friends');
  perform pg_temp.expect('TOG-21 from either side', pg_temp.step('c', 'x1', 'invite', null, interval '2 days', 75, 'a'), 'PT409 not_friends');
  perform pg_temp.expect('TOG-21 not oneself', pg_temp.step('a', 'x1', 'invite', null, interval '2 days', 75, 'a'), 'PT409 not_friends');
  perform pg_temp.expect('TOG-22 not in the past', pg_temp.step('a', 'x1', 'invite', null, interval '-2 hours', 75, 'b'), 'PT422 outside_two_weeks');
  perform pg_temp.expect('TOG-22 not next month', pg_temp.step('a', 'x1', 'invite', null, interval '30 days', 75, 'b'), 'PT422 outside_two_weeks');
  perform pg_temp.expect('TOG-22 not for five minutes', pg_temp.step('a', 'x1', 'invite', null, interval '3 days', 5, 'b'), '23514%');
  perform pg_temp.expect('TOG-22 not without a time', pg_temp.step('a', 'x1', 'invite', null, null, 75, 'b'), '23502%');
  perform pg_temp.expect('TOG-23 invites that cross', pg_temp.step('b', 'x1', 'invite', null, interval '2 days', 60, 'a'), 'PT409 visit_exists');
  perform pg_temp.expect('TOG-24 not one''s own yes', pg_temp.step('a', 'v1', 'accept', 1), 'PT409 terms_changed');
  for i in 1..3 loop
    perform pg_temp.expect('TOG-25 c cannot take part', pg_temp.step('c', 'v1', (array['accept', 'propose', 'close'])[i],
      (array[1, 2, null])[i], case when i = 2 then interval '2 days' end, case when i = 2 then 60 end), 'PT404 no_visit');
    perform pg_temp.expect('TOG-25 as for no visit at all', pg_temp.step('c', 'nothing', (array['accept', 'propose', 'close'])[i],
      (array[1, 2, null])[i], case when i = 2 then interval '2 days' end, case when i = 2 then 60 end), 'PT404 no_visit');
  end loop;
  perform pg_temp.expect('TOG-26 nobody writes the visit', pg_temp.act('b', $q$update fitness.visits set state = 'agreed', agreed_terms = 1 where true$q$), '42501%');
  perform pg_temp.expect('TOG-26 or deletes it', pg_temp.act('b', 'delete from fitness.visits where true'), '42501%');
  perform pg_temp.expect('TOG-26 or a step', pg_temp.act('b', 'delete from fitness.visit_actions where true'), '42501%');
  perform pg_temp.expect('TOG-27 nobody acts for another', pg_temp.act('a', format(
    'insert into fitness.visit_actions (id, visit_id, user_id, kind, terms) values (%L, %L, %L, ''accept'', 1)', gen_random_uuid(), pg_temp.id('v1'), pg_temp.id('b'))), '42501%');
  perform pg_temp.expect('TOG-28 b suggests an hour', pg_temp.step('b', 'v1', 'propose', 2, interval '2 days', 60), '1 rows');
  perform pg_temp.expect('TOG-28 the latest terms count', pg_temp.visit('v1'), 'open 2 b true - 60 - -');
  perform pg_temp.expect('TOG-29 not the old terms', pg_temp.step('a', 'v1', 'accept', 1), 'PT409 terms_changed');
  perform pg_temp.expect('TOG-29 two suggestions at once', pg_temp.step('a', 'v1', 'propose', 2, interval '2 days', 90), 'PT409 terms_changed');
  perform pg_temp.expect('TOG-29 no plan yet', pg_temp.plan('a', 'v1', 1, 2, 1, 1), 'PT409 visit_fixed');
  perform pg_temp.expect('TOG-30 a says yes', pg_temp.step('a', 'v1', 'accept', 2), '1 rows');
  perform pg_temp.expect('TOG-30 agreed', pg_temp.visit('v1'), 'agreed 2 b false 2 60 - -');
  perform pg_temp.expect('TOG-31 a wants a change', pg_temp.step('a', 'v1', 'propose', 3, interval '3 days', 90), '1 rows');
  perform pg_temp.expect('TOG-31 the agreed terms stand', pg_temp.visit('v1'), 'agreed 3 a true 2 60 - -');
  perform pg_temp.expect('TOG-31 the last start is that of the change', pg_temp.starts('v1'), '2 3');
  perform pg_temp.expect('TOG-32 b keeps them', pg_temp.step('b', 'v1', 'keep', 3), '1 rows');
  perform pg_temp.expect('TOG-32 nothing is open', pg_temp.visit('v1'), 'agreed 3 a false 2 60 - -');
  perform pg_temp.expect('TOG-32 and nobody talks about the change', pg_temp.starts('v1'), '2 2');
  perform pg_temp.expect('TOG-32 a late yes', pg_temp.step('b', 'v1', 'accept', 3), 'PT409 terms_changed');
  perform pg_temp.expect('TOG-33 again, and yes', pg_temp.step('a', 'v1', 'propose', 4, interval '3 days', 90) || pg_temp.step('b', 'v1', 'accept', 4), '1 rows1 rows');
  perform pg_temp.expect('TOG-33 moved', pg_temp.visit('v1') || ' ' || pg_temp.starts('v1'), 'agreed 4 a false 4 90 - - 3 3');
  perform pg_temp.expect('TOG-34 a change of five minutes', pg_temp.step('a', 'v1', 'propose', 5, interval '3 days', 5), '23514%');
  perform pg_temp.expect('TOG-34 or on a day that is not its own', pg_temp.act('a', format(
    'insert into fitness.visit_actions (id, visit_id, kind, terms, day, starts_at, minutes) values (%L, %L, ''propose'', 5, current_date + 9, now() + interval ''3 days'', 60)',
    gen_random_uuid(), pg_temp.id('v1'))), '23514%');
  perform pg_temp.expect('TOG-35 a step under the id of the other''s step', pg_temp.act('b', format(
    'insert into fitness.visit_actions (id, visit_id, kind) select id, visit_id, ''close'' from fitness.visit_actions where user_id = %L and terms = 4 on conflict do nothing',
    pg_temp.id('a'))), '42501 not allowed');
  perform pg_temp.expect('TOG-35 does not count', pg_temp.visit('v1'), 'agreed 4 a false 4 90 - -');

  -- ---- What the plan is made from ---------------------------------------------------------------
  perform pg_temp.expect('TOG-40 a sends', pg_temp.input('a', 'v1', 4, '{"v":1,"n":1}'), '1 rows');
  perform pg_temp.expect('TOG-40 b sends', pg_temp.input('b', 'v1', 4, '{"v":1,"n":1}'), '1 rows');
  perform pg_temp.expect('TOG-40 each reads both', pg_temp.act('a', 'select count(*) from fitness.visit_inputs') || pg_temp.act('b', 'select count(*) from fitness.visit_inputs'), '22');
  perform pg_temp.expect('TOG-40 c reads none', pg_temp.sees('c'), '0');
  perform pg_temp.expect('TOG-41 c cannot send', pg_temp.input('c', 'v1', 4, '{}'), 'PT409 visit_fixed');
  perform pg_temp.expect('TOG-41 as for no visit at all', pg_temp.input('c', 'nothing', 4, '{}'), 'PT409 visit_fixed');
  perform pg_temp.expect('TOG-42 b cannot change a''s', pg_temp.act('b', format('update fitness.visit_inputs set data = ''{}'' where user_id = %L', pg_temp.id('a'))), '0 rows');
  perform pg_temp.expect('TOG-43 the same again', pg_temp.input('a', 'v1', 4, '{"n":1,"v":1}'), '1 rows');
  perform pg_temp.expect('TOG-43 is no change', pg_temp.act('b', format('select rev from fitness.visit_inputs where user_id = %L', pg_temp.id('a'))), '1');
  perform pg_temp.expect('TOG-43 something else', pg_temp.input('a', 'v1', 4, '{"v":1,"n":2}'), '1 rows');
  perform pg_temp.expect('TOG-43 counts', pg_temp.act('b', format('select rev from fitness.visit_inputs where user_id = %L', pg_temp.id('a'))), '2');
  perform pg_temp.expect('TOG-44 not for terms nobody proposed', pg_temp.input('a', 'v1', 5, '{}'), 'PT409 visit_fixed');
  perform pg_temp.expect('TOG-45 not too much', pg_temp.input('a', 'v1', 4, json_build_object('x', repeat('x', 70000))::text), '23514%');
  perform pg_temp.expect('TOG-45 only an object', pg_temp.input('a', 'v1', 4, '[]'), '23514%');

  -- ---- The plan ---------------------------------------------------------------------------------
  perform pg_temp.expect('TOG-50 from old inputs', pg_temp.plan('b', 'v1', 1, 4, 1, 1), 'PT409 inputs_changed');
  perform pg_temp.expect('TOG-50 for old terms', pg_temp.plan('b', 'v1', 1, 2, 2, 1), 'PT409 inputs_changed');
  perform pg_temp.expect('TOG-51 the first plan', pg_temp.plan('b', 'v1', 1, 4, 2, 1), '1 rows');
  perform pg_temp.expect('TOG-51 the first phone wins', pg_temp.plan('a', 'v1', 1, 4, 2, 1), 'PT409 plan_changed');
  perform pg_temp.expect('TOG-51 no version is skipped', pg_temp.plan('a', 'v1', 3, 4, 2, 1), 'PT409 plan_changed');
  perform pg_temp.expect('TOG-52 c has no say', pg_temp.plan('c', 'v1', 2, 4, 2, 1), 'PT404 no_visit');
  perform pg_temp.expect('TOG-52 and sees none', pg_temp.sees('c'), '0');
  perform pg_temp.expect('TOG-53 a next version', pg_temp.input('b', 'v1', 4, '{"v":1,"n":9}') || pg_temp.plan('a', 'v1', 2, 4, 2, 2), '1 rows1 rows');
  perform pg_temp.expect('TOG-53 only the latest is kept', pg_temp.act('b', 'select string_agg(version::text, '','') from fitness.visit_plans'), '2');
  perform pg_temp.expect('TOG-54 nobody edits a plan', pg_temp.act('a', $q$update fitness.visit_plans set plan = '{}' where true$q$), '42501%');
  perform pg_temp.expect('TOG-55 a change of terms keeps both inputs', pg_temp.step('a', 'v1', 'propose', 5, interval '4 days', 60)
    || pg_temp.input('a', 'v1', 5, '{"v":1}') || pg_temp.act('b', 'select count(*) from fitness.visit_inputs'), '1 rows1 rows3');
  perform pg_temp.expect('TOG-55 the plan can still follow the agreed terms', pg_temp.plan('b', 'v1', 3, 4, 2, 2), '1 rows');
  perform pg_temp.expect('TOG-55 a takes it back', pg_temp.step('a', 'v1', 'keep', 5) || pg_temp.act('b', 'select count(*) from fitness.visit_inputs'), '1 rows2');

  -- ---- In the gym -------------------------------------------------------------------------------
  perform pg_temp.expect('TOG-60 c cannot start it', pg_temp.progress('c', 'v1', 'set', 'bench_press', 1), 'PT404 no_visit');
  perform pg_temp.expect('TOG-60 b starts', pg_temp.progress('b', 'v1', 'warmup'), '1 rows');
  perform pg_temp.expect('TOG-60 started', pg_temp.visit('v1'), 'agreed 5 a false 4 90 started -');
  perform pg_temp.expect('TOG-60 the inputs are gone', (select count(*) from fitness.visit_inputs)::text, '0');
  perform pg_temp.expect('TOG-60 the plan stays', pg_temp.act('a', 'select string_agg(version::text, '','') from fitness.visit_plans'), '3');
  perform pg_temp.expect('TOG-61 no new inputs', pg_temp.input('a', 'v1', 4, '{}'), 'PT409 visit_fixed');
  perform pg_temp.expect('TOG-61 no new plan', pg_temp.plan('a', 'v1', 4, 4, 2, 2), 'PT409 visit_fixed');
  perform pg_temp.expect('TOG-61 no new terms', pg_temp.step('a', 'v1', 'propose', 6, interval '4 days', 60), 'PT409 visit_started');
  perform pg_temp.expect('TOG-62 b goes on', pg_temp.progress('b', 'v1', 'rest', 'bench_press', 2), '1 rows');
  perform pg_temp.expect('TOG-62 a sees it', pg_temp.act('a', 'select state || '' '' || exercise || '' '' || set_no from fitness.visit_progress'), 'rest bench_press 2');
  perform pg_temp.expect('TOG-62 c does not', pg_temp.sees('c'), '0');
  perform pg_temp.expect('TOG-62 a cannot write b''s', pg_temp.act('a', $q$update fitness.visit_progress set state = 'done' where true$q$), '0 rows');
  perform pg_temp.expect('TOG-63 a swaps', pg_temp.act('a', format(
    'insert into fitness.visit_changes (id, visit_id, kind, from_exercise, to_exercise) values (%L, %L, ''swap'', ''bench_press'', ''chest_press_machine'')',
    pg_temp.id('ch1'), pg_temp.id('v1'))), '1 rows');
  perform pg_temp.expect('TOG-63 c cannot', pg_temp.act('c', format(
    'insert into fitness.visit_changes (id, visit_id, kind, from_exercise) values (%L, %L, ''skip'', ''bench_press'')', gen_random_uuid(), pg_temp.id('v1'))), 'PT409 visit_closed');
  perform pg_temp.expect('TOG-63 and sees none', pg_temp.sees('c'), '0');
  perform pg_temp.expect('TOG-63 a cannot answer', pg_temp.act('a', $q$update fitness.visit_changes set answer = 'same' where true$q$), '0 rows');
  perform pg_temp.expect('TOG-63 c cannot answer', pg_temp.act('c', $q$update fitness.visit_changes set answer = 'same' where true$q$), '0 rows');
  perform pg_temp.expect('TOG-63 b changes nothing else', pg_temp.act('b', $q$update fitness.visit_changes set to_exercise = 'x' where true$q$), '42501%');
  perform pg_temp.expect('TOG-63 b answers', pg_temp.act('b', $q$update fitness.visit_changes set answer = 'same' where true$q$), '1 rows');
  perform pg_temp.expect('TOG-63 a reads it', pg_temp.act('a', 'select answer || '' '' || to_exercise || '' '' || (answered_at is not null) from fitness.visit_changes'), 'same chest_press_machine true');
  perform pg_temp.expect('TOG-63 once', pg_temp.act('b', $q$update fitness.visit_changes set answer = 'keep' where true$q$), 'PT409 already_answered');
  perform pg_temp.expect('TOG-64 b is done', pg_temp.progress('b', 'v1', 'done') || pg_temp.visit('v1'), '1 rowsagreed 5 a false 4 90 started -');
  perform pg_temp.expect('TOG-64 a is done too', pg_temp.progress('a', 'v1', 'rest', 'bench_press', 3) || pg_temp.progress('a', 'v1', 'done'), '1 rows0 rows');
  perform pg_temp.expect('TOG-64 the visit is done', pg_temp.visit('v1'), 'done 5 a false 4 90 started -');
  perform pg_temp.expect('TOG-64 nothing is followed', (select count(*) from fitness.visit_progress)::text || (select count(*) from fitness.visit_changes)::text, '00');
  perform pg_temp.expect('TOG-64 the plan stays', (select count(*) from fitness.visit_plans)::text, '1');
  perform pg_temp.expect('TOG-65 over is over', pg_temp.progress('a', 'v1', 'set'), 'PT409 visit_closed');
  perform pg_temp.expect('TOG-65 for a step too', pg_temp.step('a', 'v1', 'close', null), 'PT409 visit_closed');

  -- ---- No, cancel, too late ---------------------------------------------------------------------
  perform pg_temp.expect('TOG-70 the same day once more', pg_temp.step('b', 'v2', 'invite', null, interval '3 days', 45, 'a'), '1 rows');
  perform pg_temp.expect('TOG-70 b sends', pg_temp.input('b', 'v2', 1, '{"v":1}'), '1 rows');
  perform pg_temp.expect('TOG-70 a says no', pg_temp.step('a', 'v2', 'close', null) || pg_temp.visit('v2'), '1 rowsclosed 1 b false - 45 - a');
  perform pg_temp.expect('TOG-70 nothing of b is left', (select count(*) from fitness.visit_inputs)::text, '0');
  perform pg_temp.expect('TOG-70 b cannot ask on', pg_temp.step('b', 'v2', 'propose', 2, interval '3 days', 45), 'PT409 visit_closed');
  perform pg_temp.expect('TOG-71 but can ask anew', pg_temp.step('b', 'v3', 'invite', null, interval '3 days', 45, 'a'), '1 rows');
  perform pg_temp.shift('v3', interval '-31 minutes');
  perform pg_temp.expect('TOG-72 half an hour late', pg_temp.step('a', 'v3', 'accept', 1), 'PT409 visit_passed');
  perform pg_temp.expect('TOG-72 room for a new one', pg_temp.step('a', 'v4', 'invite', null, interval '1 minute', 45, 'b') || pg_temp.visit('v3'), '1 rowsclosed 1 b false - 45 - -');

  -- ---- What is over cannot be read, and goes ----------------------------------------------------
  perform pg_temp.expect('TOG-73 agreed', pg_temp.step('b', 'v4', 'accept', 1) || pg_temp.input('a', 'v4', 1, '{"v":1}'), '1 rows1 rows');
  perform pg_temp.shift('v4', interval '-25 hours');
  perform pg_temp.expect('TOG-73 not readable', pg_temp.act('b', 'select count(*) from fitness.visit_inputs') || pg_temp.act('a', 'select count(*) from fitness.visit_inputs'), '00');
  perform pg_temp.expect('TOG-73 not followed', pg_temp.progress('a', 'v4', 'set'), 'PT409 visit_closed');
  perform pg_temp.expect('TOG-73 the next step', pg_temp.step('a', 'v5', 'invite', null, interval '1 day', 45, 'b'), '1 rows');
  perform pg_temp.expect('TOG-73 deletes it', (select count(*) from fitness.visit_inputs)::text, '0');

  -- ---- A change that waits longer than the agreed day --------------------------------------------
  perform pg_temp.expect('TOG-76 agreed, and a change', pg_temp.step('a', 'v8', 'invite', null, interval '5 days', 45, 'b') || pg_temp.step('b', 'v8', 'accept', 1)
    || pg_temp.input('b', 'v8', 1, '{"v":1}') || pg_temp.step('a', 'v8', 'propose', 2, interval '6 days', 60) || pg_temp.input('a', 'v8', 2, '{"v":1}'), repeat('1 rows', 5));
  perform pg_temp.shift('v8', interval '-3 days');
  perform pg_temp.expect('TOG-76 the agreed day is over', pg_temp.starts('v8'), '-3 6');
  perform pg_temp.expect('TOG-76 the app still reads the visit', pg_temp.act('b', format(
    'select count(*) from fitness.visits where id = %L and last_start > now() - interval ''2 days''', pg_temp.id('v8'))), '1');
  perform pg_temp.expect('TOG-76 a step of anybody leaves its inputs', pg_temp.step('b', 'v9', 'invite', null, interval '7 days', 45, 'a')
    || pg_temp.act('b', format('select count(*) from fitness.visit_inputs where visit_id = %L', pg_temp.id('v8'))), '1 rows2');
  perform pg_temp.expect('TOG-76 which can still change', pg_temp.input('a', 'v8', 2, '{"v":2}'), '1 rows');
  perform pg_temp.expect('TOG-76 nobody can train then', pg_temp.progress('b', 'v8', 'set'), 'PT409 visit_closed');
  perform pg_temp.expect('TOG-76 no to the change ends it', pg_temp.step('b', 'v8', 'keep', 2) || pg_temp.starts('v8')
    || pg_temp.act('a', format('select count(*) from fitness.visit_inputs where visit_id = %L', pg_temp.id('v8'))), '1 rows-3 -30');
  perform pg_temp.expect('TOG-76 another one, and yes', pg_temp.step('a', 'v8', 'propose', 3, interval '6 days', 60) || pg_temp.step('b', 'v8', 'accept', 3)
    || pg_temp.visit('v8') || ' ' || pg_temp.starts('v8'), '1 rows1 rowsagreed 3 a false 3 60 - - 6 6');

  -- ---- An invite nobody answered makes room for a visit that moves to its day ---------------------
  perform pg_temp.expect('TOG-77 a visit and an invite', pg_temp.step('a', 'v10', 'invite', null, interval '8 days', 45, 'b')
    || pg_temp.step('a', 'v11', 'invite', null, interval '9 days', 45, 'b'), '1 rows1 rows');
  perform pg_temp.expect('TOG-77 that day is taken', pg_temp.step('b', 'v10', 'propose', 2, interval '9 days', 45), 'PT409 visit_exists');
  -- The same day, and the invite's time is over.
  update fitness.visits set starts_at = now() - interval '31 minutes', last_start = now() - interval '31 minutes', day = (now() at time zone 'UTC')::date where id = pg_temp.id('v11');
  perform pg_temp.expect('TOG-77 now it is free for a change', pg_temp.act('b', format(
    'insert into fitness.visit_actions (id, visit_id, kind, terms, day, starts_at, minutes) values (%L, %L, ''propose'', 2, (now() at time zone ''UTC'')::date, now() + interval ''10 minutes'', 45)',
    gen_random_uuid(), pg_temp.id('v10'))) || pg_temp.visit('v11'), '1 rowsclosed 1 a false - 45 - -');
  perform pg_temp.expect('TOG-77 agreed for the day after', pg_temp.step('b', 'v10', 'propose', 3, interval '8 days', 45) || pg_temp.step('a', 'v10', 'accept', 3), '1 rows1 rows');
  perform pg_temp.expect('TOG-77 with a change to today, and an invite for today', pg_temp.act('b', format(
    'insert into fitness.visit_actions (id, visit_id, kind, terms, day, starts_at, minutes) values (%L, %L, ''propose'', 4, (now() at time zone ''UTC'')::date, now() + interval ''10 minutes'', 45)',
    gen_random_uuid(), pg_temp.id('v10'))) || pg_temp.act('b', format(
    'insert into fitness.visit_actions (id, visit_id, kind, friend_id, day, starts_at, minutes) values (%L, %L, ''invite'', %L, (now() at time zone ''UTC'')::date, now() + interval ''5 minutes'', 45)',
    gen_random_uuid(), pg_temp.id('v12'), pg_temp.id('a'))), '1 rows1 rows');
  perform pg_temp.expect('TOG-77 the yes comes too soon', pg_temp.step('a', 'v10', 'accept', 4), 'PT409 visit_exists');
  update fitness.visits set starts_at = now() - interval '31 minutes', last_start = now() - interval '31 minutes' where id = pg_temp.id('v12');
  perform pg_temp.expect('TOG-77 free for a yes', pg_temp.step('a', 'v10', 'accept', 4) || pg_temp.visit('v12'), '1 rowsclosed 1 b false - 45 - -');
  perform pg_temp.expect('TOG-77 over', pg_temp.step('a', 'v10', 'close', null) || pg_temp.step('a', 'v9', 'close', null) || pg_temp.step('a', 'v8', 'close', null), repeat('1 rows', 3));

  -- ---- The phones of a person (migration 107) ---------------------------------------------------
  perform pg_temp.expect('TOG-90 a phone of a', pg_temp.phone('a', 'phone-of-anna-0001'), '1 rows');
  perform pg_temp.expect('TOG-90 a reads it', pg_temp.act('a', 'select installation_id from fitness.push_registrations'), 'phone-of-anna-0001');
  perform pg_temp.expect('TOG-90 b does not', pg_temp.act('b', 'select count(*) from fitness.push_registrations'), '0');
  perform pg_temp.expect('TOG-90 nor can b take it away', pg_temp.act('b', $q$delete from fitness.push_registrations where installation_id = 'phone-of-anna-0001'$q$), '0 rows');
  perform pg_temp.expect('TOG-91 only the id is sent', pg_temp.act('b', format(
    'insert into fitness.push_registrations (installation_id, user_id) values (''phone-of-bram-0001'', %L)', pg_temp.id('a'))), '42501%');
  perform pg_temp.expect('TOG-91 not the time', pg_temp.act('b', $q$insert into fitness.push_registrations (installation_id, created_at) values ('phone-of-bram-0001', now() + interval '1 year')$q$), '42501%');
  perform pg_temp.expect('TOG-91 and it stays as it is', pg_temp.act('a', $q$update fitness.push_registrations set installation_id = 'phone-of-anna-0002' where true$q$), '42501%');
  perform pg_temp.expect('TOG-91 no other text', pg_temp.phone('b', 'not an installation id'), '23514%');
  perform pg_temp.expect('TOG-91 nor one without end', pg_temp.phone('b', repeat('x', 1001)), '23514%');
  perform pg_temp.expect('TOG-91 an older phone has a token', pg_temp.phone('b', 'phone-of-bram-0001:APA91b' || repeat('x_-9', 35)), '1 rows');
  perform pg_temp.expect('TOG-91 and signs out with it', pg_temp.act('b', $q$delete from fitness.push_registrations where installation_id like '%:APA91b%'$q$), '1 rows');
  perform pg_temp.expect('TOG-92 the same phone again', pg_temp.phone('a', 'phone-of-anna-0001') || pg_temp.act('a', 'select count(*) from fitness.push_registrations'), '1 rows1');
  perform pg_temp.expect('TOG-92 c signs in on it', pg_temp.phone('c', 'phone-of-anna-0001') || pg_temp.act('a', 'select count(*) from fitness.push_registrations')
    || pg_temp.act('c', 'select count(*) from fitness.push_registrations'), '1 rows01');
  perform pg_temp.expect('TOG-92 c signs out', pg_temp.act('c', $q$delete from fitness.push_registrations where installation_id = 'phone-of-anna-0001'$q$), '1 rows');
  for i in 1..6 loop
    perform pg_temp.expect('TOG-93 phone ' || i || ' of b', pg_temp.phone('b', 'phone-of-bram-000' || i), '1 rows');
    update fitness.push_registrations set created_at = now() - make_interval(hours => 10 - i) where installation_id = 'phone-of-bram-000' || i;
  end loop;
  perform pg_temp.expect('TOG-93 the five newest stay', pg_temp.act('b', 'select count(*) || '' '' || min(installation_id) from fitness.push_registrations'), '5 phone-of-bram-0002');
  update fitness.push_registrations set created_at = now() - interval '271 days' where installation_id < 'phone-of-bram-0006';
  perform pg_temp.expect('TOG-94 a registers', pg_temp.phone('a', 'phone-of-anna-0001'), '1 rows');
  perform pg_temp.expect('TOG-94 what is too old goes', pg_temp.server('select string_agg(installation_id, '' '' order by installation_id) from fitness.push_registrations'), 'phone-of-anna-0001 phone-of-bram-0006');

  -- ---- Telling the other person -----------------------------------------------------------------
  perform pg_temp.expect('TOG-95 a tells b of the invite', pg_temp.tell('a', 'v5'), '1 rows');
  perform pg_temp.expect('TOG-95 the server knows whom', pg_temp.act('a', 'select friend_id::text || '' '' || kind from fitness.visit_pushes'), pg_temp.id('b') || ' visit');
  perform pg_temp.expect('TOG-95 b does not read it', pg_temp.act('b', 'select count(*) from fitness.visit_pushes'), '0');
  perform pg_temp.expect('TOG-95 b tells a', pg_temp.tell('b', 'v5') || pg_temp.act('b', 'select friend_id from fitness.visit_pushes'), '1 rows' || pg_temp.id('a'));
  perform pg_temp.expect('TOG-96 a stranger to the visit', pg_temp.tell('c', 'v5'), 'PT404 no_visit');
  perform pg_temp.expect('TOG-96 a visit that is not there', pg_temp.tell('c', 'nowhere'), 'PT404 no_visit');
  perform pg_temp.expect('TOG-96 nobody picks who gets it', pg_temp.act('a', format('insert into fitness.visit_pushes (visit_id, friend_id) values (%L, %L)',
    pg_temp.id('v5'), pg_temp.id('c'))), '42501%');
  perform pg_temp.expect('TOG-96 nor what it is', pg_temp.act('a', format('insert into fitness.visit_pushes (visit_id, kind) values (%L, ''gym'')', pg_temp.id('v5'))), '42501%');
  perform pg_temp.expect('TOG-96 nor changes it', pg_temp.act('a', 'update fitness.visit_pushes set created_at = now() where true'), '42501%');
  perform pg_temp.expect('TOG-96 nor deletes it', pg_temp.act('a', 'delete from fitness.visit_pushes where true'), '42501%');
  perform pg_temp.expect('TOG-97 before the start', pg_temp.step('b', 'v5', 'accept', 1) || pg_temp.tell('b', 'v5')
    || pg_temp.act('b', 'select string_agg(kind, '' '') from fitness.visit_pushes'), '1 rows1 rowsvisit visit');
  perform pg_temp.expect('TOG-97 in the gym', pg_temp.progress('b', 'v5', 'set', 'bench_press', 1) || pg_temp.tell('b', 'v5')
    || pg_temp.act('b', 'select count(*) from fitness.visit_pushes where kind = ''gym'''), '1 rows1 rows1');
  perform pg_temp.expect('TOG-97 a no is told as well', pg_temp.step('a', 'v5', 'close', null) || pg_temp.tell('a', 'v5')
    || pg_temp.act('a', 'select string_agg(kind, '' '') from fitness.visit_pushes'), '1 rows1 rowsvisit visit');
  for i in 1..58 loop
    perform pg_temp.tell('a', 'v5');
  end loop;
  perform pg_temp.expect('TOG-98 sixty a day', pg_temp.act('a', 'select count(*) from fitness.visit_pushes') || ' ' || pg_temp.tell('a', 'v5'), '60 PT429 too_many_pushes');
  perform pg_temp.expect('TOG-98 for each of the two', pg_temp.tell('b', 'v5'), '1 rows');
  perform pg_temp.expect('TOG-98 and each visit', pg_temp.tell('a', 'v4'), '1 rows');
  update fitness.visit_pushes set created_at = now() - interval '49 hours' where true;
  perform pg_temp.expect('TOG-98 two days later', pg_temp.tell('a', 'v5') || ' ' || pg_temp.server('select count(*) from fitness.visit_pushes'), '1 rows 1');
  perform pg_temp.expect('TOG-99 the server deletes a phone', pg_temp.server($q$delete from fitness.push_registrations where installation_id = 'phone-of-bram-0006'$q$)
    || pg_temp.act('b', 'select count(*) from fitness.push_registrations'), '1 rows0');
  perform pg_temp.expect('TOG-99 it registers nobody', pg_temp.server(format(
    'insert into fitness.push_registrations (installation_id, user_id) values (''phone-of-chris-001'', %L)', pg_temp.id('c'))), '42501 not allowed');

  -- ---- The end of a friendship ------------------------------------------------------------------
  perform pg_temp.expect('TOG-74 a removes b', pg_temp.act('a', format('delete from fitness.friends where friend_id = %L', pg_temp.id('b'))), '1 rows');
  perform pg_temp.expect('TOG-74 b sees nothing any more', pg_temp.sees('b'), '0');
  perform pg_temp.expect('TOG-74 no visit is left', (select count(*) from fitness.visits)::text || (select count(*) from fitness.visit_actions)::text || (select count(*) from fitness.visit_plans)::text, '000');
  perform pg_temp.expect('TOG-74 nor a message', (select count(*) from fitness.visit_pushes)::text, '0');
  perform pg_temp.expect('TOG-74 b cannot ask', pg_temp.step('b', 'v6', 'invite', null, interval '1 day', 45, 'a'), 'PT409 not_friends');

  -- ---- An account that goes ---------------------------------------------------------------------
  perform pg_temp.act('a', $q$insert into fitness.friend_codes (name) values ('Anna')$q$);
  perform pg_temp.code_use('b', 'u9', pg_temp.act('a', 'select code from fitness.friend_codes'), 'Bram');
  perform pg_temp.expect('TOG-75 friends again', pg_temp.step('b', 'v7', 'invite', null, interval '1 day', 45, 'a') || pg_temp.step('a', 'v7', 'accept', 1), '1 rows1 rows');
  perform pg_temp.expect('TOG-75 with a phone', pg_temp.phone('b', 'phone-of-bram-0001') || pg_temp.tell('b', 'v7'), '1 rows1 rows');
  delete from auth.users where id = pg_temp.id('b');
  perform pg_temp.expect('TOG-75 nothing is left', (select count(*) from fitness.friends)::text || (select count(*) from fitness.visits)::text
    || (select count(*) from fitness.visit_pushes)::text || (select string_agg(installation_id, ' ') from fitness.push_registrations), '000phone-of-anna-0001');

  -- ---- Who may use it at all --------------------------------------------------------------------
  perform pg_temp.expect('TOG-80 an anonymous session', pg_temp.act('c', $q$insert into fitness.friend_codes (name) values ('C')$q$, true), '42501%');
  perform pg_temp.expect('TOG-80 has no phone either', pg_temp.act('c', $q$insert into fitness.push_registrations (installation_id) values ('phone-of-chris-001')$q$, true), '42501%');
  update fitness_private.registration set open = false where id = 1;
  perform pg_temp.expect('TOG-80 a closed door', pg_temp.act('c', $q$insert into fitness.friend_codes (name) values ('C')$q$), '42501%');
  perform pg_temp.expect('TOG-80 for a phone too', pg_temp.phone('c', 'phone-of-chris-001'), '42501%');
  perform pg_temp.expect('TOG-80 with nothing to see', pg_temp.sees('c'), '0');
  perform pg_temp.expect('TOG-80 the allowlist still works', pg_temp.act('a', $q$insert into fitness.friend_codes (name) values ('Anna')$q$), '1 rows');
end;
$tests$;

set local role anon;
do $$
declare
  t text;
begin
  foreach t in array array['friend_codes', 'friend_code_uses', 'friends', 'visits', 'visit_actions', 'visit_inputs', 'visit_plans',
                           'visit_progress', 'visit_changes', 'push_registrations', 'visit_pushes'] loop
    begin
      execute format('select 1 from fitness.%I', t);
      raise exception 'TOG-81 FAILED: anon read %', t;
    exception when insufficient_privilege then null;
    end;
  end loop;
end;
$$;
reset role;
select 'FITNESS_TOGETHER_TESTS_PASSED ' || (count(*) + 1) from t_pass;
rollback;
