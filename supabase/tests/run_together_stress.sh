#!/usr/bin/env bash
# Many overlapping requests about friends and visits on the local Supabase Docker stack (DATA_MODEL 19.11): no two may wait for
# each other, and what is left must fit together. It needs a running stack with the migrations (run_local.sh). Run it after
# every change to a trigger of these tables; run_sync_e2e.sh runs it too. Synthetic accounts only, gone afterwards.
# Ends with TOGETHER_STRESS_PASSED <requests>, otherwise with an error and a non-zero exit.
# Usage: supabase/tests/run_together_stress.sh [requests per connection, 250 unless given]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
DB=supabase_db_fitnessapp_test
SQL=(psql -d postgres -qAt -v ON_ERROR_STOP=1)

docker exec -i -e PGOPTIONS="-c client_min_messages=warning" "$DB" "${SQL[@]}" -U postgres < "$ROOT/supabase/tests/local/together_stress.sql"

# Two that wait for each other are found after 0.1 s instead of 1 s. That takes the stack's administrator.
docker exec -i -e PGOPTIONS="-c deadlock_timeout=100ms" "$DB" pgbench -n -U supabase_admin -d postgres \
  -c 20 -j 4 -t "${1:-250}" -f - > /dev/null <<'SQL'
\set person random(1, 4)
\set chance random(1, 100)
select stress.act(:person, :chance);
SQL

docker exec -i -e PGOPTIONS="-c client_min_messages=warning" "$DB" "${SQL[@]}" -U postgres <<'SQL'
create temp table result as
select (select string_agg(act || ': ' || error || ' x' || n, e'\n') from stress.odd) as odd,
       (select string_agg(act, ', ') from (select act from stress.done group by act having not bool_or(ok)) x) as never,
       (select count(*) from fitness.friends f
         where not exists (select 1 from fitness.friends g where g.user_id = f.friend_id and g.friend_id = f.user_id)) as one_sided,
       (select count(*) from fitness.visits v
         where not exists (select 1 from fitness.friends f where f.user_id = v.inviter_id and f.friend_id = v.invitee_id)) as strangers,
       (select count(*) from fitness.visits v
         where not exists (select 1 from fitness.visit_actions a where a.visit_id = v.id and a.terms = v.terms and a.kind in ('invite', 'propose'))) as no_step,
       (select count(*) from fitness.friend_code_uses u where u.code is not null) as codes,
       (select sum(n) from stress.done) as requests;
drop schema stress cascade;
delete from auth.users where email like 'stress%@fixture.invalid';
do $$
declare
  r record;
begin
  select * into r from result;
  if r.odd is not null or r.never is not null or r.one_sided + r.strangers + r.no_step + r.codes > 0 then
    raise exception e'TOGETHER_STRESS_FAILED\nerrors: %\nnever worked: %\none-sided friendships: %, visits without a friendship: %, without their step: %, codes left: %',
      r.odd, r.never, r.one_sided, r.strangers, r.no_step, r.codes;
  end if;
end;
$$;
select 'TOGETHER_STRESS_PASSED ' || requests from result;
SQL
