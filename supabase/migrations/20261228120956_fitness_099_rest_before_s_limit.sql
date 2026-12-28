-- fitness_099_rest_before_s_limit (schema): DECISIONS D165; DATA_MODEL 9.6.4
--
-- No grant, policy, function, trigger, role or extension. No user rows are read or changed. Idempotent.
-- `set_logs.rest_before_s` (the actual rest before a set) allowed at most 7200 s. A workout left open for more than two
-- hours gives a longer rest on its next set, and the server refused that set for good (23514). The limit becomes the
-- largest value the column's type numeric(6,1) holds, 99999.9 s (27.8 h); the app caps longer rests at the same value.
-- The new range contains the old one, so every stored row satisfies it.
-- Manual rollback (only with explicit user approval, and only while no row is above 7200): the same statement with 7200.

alter table fitness.set_logs
  drop constraint if exists set_logs_rest_before_s_check,
  add constraint set_logs_rest_before_s_check check (rest_before_s is null or rest_before_s between 0 and 99999.9);

do $$
begin
  if (select count(*) from pg_constraint
       where conrelid = 'fitness.set_logs'::regclass and contype = 'c' and convalidated
         and conname = 'set_logs_rest_before_s_check' and pg_get_constraintdef(oid) like '%99999.9%') <> 1 then
    raise exception '099: set_logs_rest_before_s_check is missing or has another limit';
  end if;
  if exists (select 1 from pg_constraint
              where conrelid = 'fitness.set_logs'::regclass and contype = 'c' and pg_get_constraintdef(oid) like '%rest_before_s%7200%') then
    raise exception '099: a check with the old limit of 7200 s is still there';
  end if;
end;
$$;
