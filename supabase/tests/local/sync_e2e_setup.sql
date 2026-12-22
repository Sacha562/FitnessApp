-- LOCAL DOCKER STACK ONLY: the server side of SyncEndToEndTest (ANDROID.md 21.6). Applied by
-- supabase/tests/run_sync_e2e.sh after a database reset; the next run_local.sh removes it. Never a migration.
do $$
begin
  if not exists (select 1 from auth.users where email = 'owner@fixture.invalid') then
    raise exception 'sync_e2e_setup.sql runs only on the local test stack (no fixture users here)';
  end if;
end;
$$;

-- Every test signs in as a new account, so registration is open as on the app's own server (D151).
update fitness_private.registration set open = true, changed_at = now(), note = 'local stack: sync end-to-end test' where id = 1;

-- A confirmed account with a password. The empty strings are required: the auth server cannot read null tokens.
create function fitness_private.e2e_create_user(p_id uuid, p_email text, p_password text)
returns void
language sql
set search_path = ''
as $$
  insert into auth.users (id, instance_id, aud, role, email, encrypted_password, email_confirmed_at, created_at, updated_at,
                          raw_app_meta_data, raw_user_meta_data, confirmation_token, recovery_token, email_change,
                          email_change_token_new, email_change_token_current, phone_change, phone_change_token, reauthentication_token)
  values (p_id, '00000000-0000-0000-0000-000000000000', 'authenticated', 'authenticated', p_email,
          extensions.crypt(p_password, extensions.gen_salt('bf', 4)), now(), now(), now(),
          '{"provider":"email","providers":["email"]}', '{}', '', '', '', '', '', '', '', '');
  insert into auth.identities (id, provider_id, user_id, identity_data, provider, last_sign_in_at, created_at, updated_at)
  values (gen_random_uuid(), p_id::text, p_id, jsonb_build_object('sub', p_id::text, 'email', p_email, 'email_verified', true),
          'email', now(), now(), now());
$$;
revoke all on function fitness_private.e2e_create_user(uuid, text, text) from public;

-- A trigger that refuses single rows the way a plpgsql `select into strict` does: SQLSTATE P0002, which PostgREST
-- sends as HTTP 500. The test lists the ids; deleting an id is "the server was fixed".
create table fitness_private.e2e_refused (row_id uuid primary key);
revoke all on table fitness_private.e2e_refused from public, anon, authenticated;

create function fitness_private.tg_e2e_refuse()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
begin
  if exists (select 1 from fitness_private.e2e_refused r where r.row_id = new.id) then
    raise no_data_found using message = 'refused by the end-to-end test';
  end if;
  return new;
end;
$$;
revoke all on function fitness_private.tg_e2e_refuse() from public;
create trigger z_e2e_refuse before insert or update on fitness.set_logs
  for each row execute function fitness_private.tg_e2e_refuse();
