-- Read-only verification of a fitness database (supabase/bootstrap/README.md, "Verify"). One query, one row per
-- check: run it through the Supabase MCP execute_sql on the new project and compare every row with the "Expected"
-- column of the README (or with the same query on the shared project). It reads only catalog tables, the global
-- reference rows and the registration switch; never a user row.
select k as check_name, v as value
from (
  select 10 as o, 'rows fitness.muscle_groups' as k, count(*)::text as v from fitness.muscle_groups
  union all select 11, 'rows fitness.muscle_regions', count(*)::text from fitness.muscle_regions
  union all select 12, 'rows fitness.equipment_types', count(*)::text from fitness.equipment_types
  union all select 13, 'rows fitness.reason_codes', count(*)::text from fitness.reason_codes
  union all select 14, 'rows fitness.metric_defs', count(*)::text from fitness.metric_defs
  union all select 15, 'rows fitness.body_regions', count(*)::text from fitness.body_regions
  union all select 16, 'rows fitness.symptom_codes', count(*)::text from fitness.symptom_codes
  union all select 17, 'rows fitness.session_event_types', count(*)::text from fitness.session_event_types
  union all select 18, 'rows fitness.algo_params', count(*)::text from fitness.algo_params
  union all select 19, 'rows fitness.algorithm_versions', count(*)::text from fitness.algorithm_versions
  union all select 20, 'rows fitness.catalog_releases', count(*)::text from fitness.catalog_releases
  union all select 21, 'rows fitness.exercises (global)', count(*)::text from fitness.exercises where user_id is null
  union all select 22, 'rows fitness.exercise_stimulus (global)', count(*)::text from fitness.exercise_stimulus where user_id is null
  union all select 23, 'rows fitness.exercise_transfer_ratios', count(*)::text from fitness.exercise_transfer_ratios
  union all select 24, 'rows fitness.challenge_definitions (global)', count(*)::text from fitness.challenge_definitions where user_id is null
  union all select 30, 'active algo_params version', string_agg(params_version, ',') from fitness.algo_params where status = 'active'
  union all select 31, 'latest catalog release', (select version from fitness.catalog_releases order by string_to_array(version, '.')::int[] desc limit 1)
  union all select 32, 'published oap versions', count(*)::text from fitness.challenge_definitions where user_id is null and slug = 'oap' and status = 'published'
  union all select 40, 'tables in fitness, fitness_private', count(*)::text
    from pg_class c join pg_namespace n on n.oid = c.relnamespace
   where n.nspname in ('fitness', 'fitness_private') and c.relkind = 'r'
  union all select 41, 'views in fitness_review', count(*)::text
    from pg_class c join pg_namespace n on n.oid = c.relnamespace
   where n.nspname = 'fitness_review' and c.relkind = 'v'
  union all select 42, 'functions in fitness_private', count(*)::text
    from pg_proc p where p.pronamespace = 'fitness_private'::regnamespace
  union all select 43, 'rls policies', count(*)::text
    from pg_policies where schemaname in ('fitness', 'fitness_private', 'fitness_review')
  union all select 44, 'fitness tables without rls', count(*)::text
    from pg_class c join pg_namespace n on n.oid = c.relnamespace
   where n.nspname = 'fitness' and c.relkind = 'r' and not c.relrowsecurity
  union all select 45, 'fitness tables with an anon privilege', count(*)::text
    from pg_class c join pg_namespace n on n.oid = c.relnamespace
   where n.nspname in ('fitness', 'fitness_private', 'fitness_review') and c.relkind in ('r', 'v')
     and (has_table_privilege('anon', c.oid, 'SELECT') or has_table_privilege('anon', c.oid, 'INSERT')
          or has_table_privilege('anon', c.oid, 'UPDATE') or has_table_privilege('anon', c.oid, 'DELETE'))
  union all select 46, 'fitness tables with an authenticated DELETE or TRUNCATE', count(*)::text
    from pg_class c join pg_namespace n on n.oid = c.relnamespace
   where n.nspname in ('fitness', 'fitness_private', 'fitness_review') and c.relkind in ('r', 'v')
     and (has_table_privilege('authenticated', c.oid, 'DELETE') or has_table_privilege('authenticated', c.oid, 'TRUNCATE'))
  union all select 47, 'fitness_private tables visible to authenticated', count(*)::text
    from pg_class c join pg_namespace n on n.oid = c.relnamespace
   where n.nspname = 'fitness_private' and c.relkind = 'r' and has_table_privilege('authenticated', c.oid, 'SELECT')
  union all select 48, 'fitness functions executable by PUBLIC or anon', count(*)::text
    from pg_proc p join pg_namespace n on n.oid = p.pronamespace
   where n.nspname in ('fitness', 'fitness_private', 'fitness_review')
     and (has_function_privilege('anon', p.oid, 'EXECUTE')
          or exists (select 1 from aclexplode(coalesce(p.proacl, acldefault('f', p.proowner))) x where x.grantee = 0))
  union all select 49, 'anon USAGE on a fitness schema', count(*)::text
    from pg_namespace n where n.nspname in ('fitness', 'fitness_private', 'fitness_review')
     and has_schema_privilege('anon', n.oid, 'USAGE')
  union all select 50, 'triggers on auth.users (fitness)', count(*)::text
    from pg_trigger t join pg_proc p on p.oid = t.tgfoid
   where t.tgrelid = 'auth.users'::regclass and not t.tgisinternal
     and p.pronamespace in ('fitness'::regnamespace, 'fitness_private'::regnamespace)
  union all select 60, 'is_allowed() md5', md5(pg_get_functiondef('fitness_private.is_allowed()'::regprocedure))
  union all select 61, 'is_allowed() security definer, search_path',
         p.prosecdef::text || ', ' || coalesce(array_to_string(p.proconfig, ','), 'none')
    from pg_proc p where p.oid = 'fitness_private.is_allowed()'::regprocedure
  union all select 62, 'is_allowed() acl', coalesce(p.proacl::text, 'default')
    from pg_proc p where p.oid = 'fitness_private.is_allowed()'::regprocedure
  union all select 63, 'registration rows', count(*)::text from fitness_private.registration
  union all select 64, 'registration open', coalesce((select r.open::text from fitness_private.registration r where r.id = 1), 'missing')
  union all select 65, 'allowlisted accounts', count(*)::text from fitness_private.allowed_users
  union all select 70, 'role settings ' || r.rolname, coalesce(array_to_string(s.setconfig, ','), '')
    from pg_roles r left join pg_db_role_setting s on s.setrole = r.oid and s.setdatabase = 0
   where r.rolname in ('anon', 'authenticated', 'authenticator')
) checks
order by o;
