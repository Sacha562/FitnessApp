-- fitness_088_bss_pair_history (data): DECISIONS D142; ALGORITHMS B2.6
--
-- No DDL, grant, policy, function, trigger, role or extension. Idempotent (a re-run finds no implement_count 1 row).
-- D142 makes the Bulgarian split squat a pair per side (implement_count 2, input_value per hand). Its logged sets were
-- entered as one dumbbell: 13 rows of the second user (2026-11-20 and 2026-12-09, one of them deleted), all 16 kg
-- (the 20 Nov left set 1 after repair 085). The user, 2026-12-09: "Yes, 2 × 8 kg": they were two 8 kg dumbbells.
-- Each row becomes input_value = load_per_implement_kg = old / 2 and implement_count = 2; added_kg and
-- effective_load_kg stay (2 x 8 = 16), so the load history and every estimator input are unchanged; only the
-- per-hand number shown ("Last 8 x ...") moves. Planned columns and recommendation snapshots keep what was planned.
-- device_id = migration device and client_updated_at = now() so the phone pulls the rows.
-- Refuses to run while that user has a session in progress (the phone would overwrite the rewritten sets).
-- Manual rollback (only with explicit user approval): for these rows set input_value = load_per_implement_kg =
-- added_kg and implement_count = 1.

do $$
declare
  v_mig  uuid := 'ffffffff-ffff-ffff-ffff-ffffffffffff';
  v_user uuid := '222ce484-2b7a-465a-b3fd-af26032f4cd7';
  v_ex   uuid := '2b01eead-b2f5-5872-8abd-b81c788d25ad'; -- exercise:bulgarian_split_squat_db
  v_n    int;
begin
  if exists (select 1 from fitness.workout_sessions where user_id = v_user and status = 'in_progress' and deleted_at is null) then
    raise exception '088: a session is still in progress';
  end if;
  if exists (select 1 from fitness.set_logs where exercise_id = v_ex and implement_count = 1
             and (user_id <> v_user or input_unit <> 'kg' or input_value <> added_kg or implement_base_kg <> 0
                  or round(input_value / 2, 2) * 2 <> added_kg)) then
    raise exception '088: an unexpected split squat row; check before rewriting';
  end if;

  update fitness.set_logs s
     set input_value           = round(s.input_value / 2, 2),
         load_per_implement_kg = round(s.input_value / 2, 2),
         implement_count       = 2,
         device_id             = v_mig,
         client_updated_at     = now()
   where s.exercise_id = v_ex and s.user_id = v_user and s.implement_count = 1;
  get diagnostics v_n = row_count;
  raise notice '088: split squat sets rewritten as a pair: %', v_n;

  if exists (select 1 from fitness.set_logs where exercise_id = v_ex and implement_count is distinct from 2) then
    raise exception '088: a split squat set is not a pair';
  end if;
  if exists (select 1 from fitness.set_logs where exercise_id = v_ex and added_kg <> 2 * load_per_implement_kg) then
    raise exception '088: added_kg <> 2 x per hand';
  end if;
end;
$$;
