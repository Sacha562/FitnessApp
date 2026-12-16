-- Read-only schema signature of the three fitness schemas (supabase/bootstrap/README.md, "Compare with the shared
-- project"). One row per schema, table, view and function: an md5 of its catalog definition, so two databases that
-- were built from the same migrations return the same rows, and a differing row names the object to inspect. It reads
-- pg_catalog only (no table contents). Run it on both projects (Supabase MCP execute_sql) and compare the rows.
with rels as (
  select c.oid, n.nspname, c.relname, c.relkind
  from pg_class c join pg_namespace n on n.oid = c.relnamespace
  where n.nspname in ('fitness', 'fitness_private', 'fitness_review') and c.relkind in ('r', 'p', 'v', 'm')
)
select kind, name, detail
from (
  select 'schema' as kind, n.nspname::text as name,
         md5(coalesce(n.nspacl::text, '') || '|' || coalesce(obj_description(n.oid, 'pg_namespace'), '')) as detail
  from pg_namespace n where n.nspname in ('fitness', 'fitness_private', 'fitness_review')
  union all
  select case when r.relkind in ('v', 'm') then 'view' else 'table' end,
         r.nspname || '.' || r.relname,
         md5(concat_ws(' || ',
           (select string_agg(a.attname || ' ' || format_type(a.atttypid, a.atttypmod)
                              || case when a.attnotnull then ' not null' else '' end
                              || coalesce(' default ' || pg_get_expr(d.adbin, d.adrelid), ''), ', ' order by a.attname)
              from pg_attribute a left join pg_attrdef d on d.adrelid = a.attrelid and d.adnum = a.attnum
             where a.attrelid = r.oid and a.attnum > 0 and not a.attisdropped),
           (select string_agg(co.conname || ' ' || pg_get_constraintdef(co.oid), ', ' order by co.conname)
              from pg_constraint co where co.conrelid = r.oid),
           (select string_agg(pg_get_indexdef(i.indexrelid), ', ' order by pg_get_indexdef(i.indexrelid))
              from pg_index i where i.indrelid = r.oid),
           (select string_agg(p.policyname || ' ' || p.permissive || ' ' || p.cmd || ' ' || p.roles::text || ' '
                              || coalesce(p.qual, '') || ' ' || coalesce(p.with_check, ''), ', ' order by p.policyname)
              from pg_policies p where p.schemaname = r.nspname and p.tablename = r.relname),
           (select string_agg(pg_get_triggerdef(t.oid), ', ' order by t.tgname)
              from pg_trigger t where t.tgrelid = r.oid and not t.tgisinternal),
           (select coalesce(c.relacl::text, 'default') || ' rls ' || c.relrowsecurity || ' force ' || c.relforcerowsecurity
                   || ' options ' || coalesce(c.reloptions::text, '')
              from pg_class c where c.oid = r.oid),
           case when r.relkind in ('v', 'm') then pg_get_viewdef(r.oid) end))
  from rels r
  union all
  select 'function', n.nspname || '.' || p.proname || '(' || pg_get_function_identity_arguments(p.oid) || ')',
         md5(pg_get_functiondef(p.oid) || ' acl ' || coalesce(p.proacl::text, 'default'))
  from pg_proc p join pg_namespace n on n.oid = p.pronamespace
  where n.nspname in ('fitness', 'fitness_private', 'fitness_review')
) s
order by kind, name;
