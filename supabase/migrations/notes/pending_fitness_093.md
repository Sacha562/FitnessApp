# fitness_093_open_registration

Pending (`supabase/migrations/pending/fitness_093_open_registration.sql`); not applied to any project yet. Rename this
note to `<version>_fitness_093.md` when the migration is applied to the shared project and renamed (13.1 step 5), and
fill in sections 17.2 to 17.9 then.

Schema and reference data for D151-D154: the registration switch `fitness_private.registration` (one row, closed), the
new body of `fitness_private.is_allowed()` (allowlisted, or switch open and a signed-in, non-anonymous JWT), and four
event types (`signup_failed`, `local_mode_started`, `account_adopted`, `gym_preset_applied`). On the shared project the
switch stays closed, so access does not change there; the dedicated project opens it after its bootstrap
(`supabase/bootstrap/README.md`, step 4.1).

## 17.1 Pre-flight (done 2026-12-16 on the local Docker stack)

- Static checks: schema-qualified objects in `fitness_private` and `fitness` only; no trigger on `auth.users`, no grant to
  `anon` (the revoke names `anon` explicitly), no role or extension change; `search_path = ''` and fully qualified names
  in the function; grants on the new table as on `allowed_users`.
- Idempotence: applied a second time on top of itself without an error (the table and the event rows are skipped, the
  function is replaced by the same body, an open switch stays open).
- `supabase/tests/run_local.sh`: `FITNESS_DB_TESTS_PASSED 95 (local)` and, in live mode on the same stack,
  `FITNESS_DB_TESTS_PASSED 82 (live)`, both with the switch initially closed and initially open (RLS-24 to RLS-29 new).
- `supabase/tests/run_local.sh --fresh`: the fresh-project replay ends with 093 and differs from the shared project's
  schema signature only in `fitness_private.is_allowed()` and `fitness_private.registration`.
- The four event rows equal the bundled registry `algo/src/main/resources/fitness/reference/session_event_types.json`
  (all 170 rows of the replayed table equal the file).
- `MigrationDeviceStampTest` (`:sim`) passes: 093 writes no synced table.

## Expected on the shared project after applying

`verify.sql` (supabase/bootstrap): `rows fitness.session_event_types` 170 (from 166), `tables in fitness,
fitness_private` 39 (from 38), `is_allowed() md5` `d93b8c133a370acb7af396e9b48fbd66` (from `c4e20ad8...`),
`registration open` false, `rls policies` 77 (unchanged). Both allowlisted accounts keep working; every other chess
account is still refused. Advisors: no new fitness finding expected.

## Manual rollback (only with explicit user approval)

The 002 body and grants of the helper, then the table, then the event rows (rows stay for history, inactive):

```sql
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
  );
$$;
revoke all on function fitness_private.is_allowed() from public, anon;
grant execute on function fitness_private.is_allowed() to authenticated, service_role;
drop table fitness_private.registration;
update fitness.session_event_types set active = false
 where event_type in ('signup_failed', 'local_mode_started', 'account_adopted', 'gym_preset_applied');
```

On the dedicated project a rollback would lock out every account that is not allowlisted; close the switch instead.
