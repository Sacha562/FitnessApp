-- fitness 085: repair the second user's first left Bulgarian split squat set of 2026-11-20, logged at 8 kg instead
-- of the 16 kg she lifted (user, 2026-12-09: "Fix her misinput from 20 november"). Data only, no schema change.
--
-- Set 01a1f84f-13fa-75f9-af00-3d16486424dc (session 01a1f83f-f2b3-73ae-a0eb-ab8278c56256, bulgarian_split_squat_db,
-- one dumbbell): 8 kg x 10 @ RIR 3; her other five sets that day were 16 kg x 10. The 8 kg set seeded the left side's
-- SSE trend (sse.cold_start.first_set, M 13.2 kg vs right 22.2 kg), the 16 kg sets were Huber-gated (zn 7.15), and on
-- 2026-12-09 RX-1 prescribed left set 1 at 16 kg x 1 (rx.double.mixed_loads, rir_pred -7.47).
--
-- Fix: the load columns become 16 kg (input, per implement, added, effective). Planned columns and the
-- recommendation snapshots keep what was planned at the time. Guarded on the old value: a re-run changes nothing.
-- device_id = migration device and client_updated_at = now() so her phone pulls the corrected row.

do $$
declare
  v_set uuid := '01a1f84f-13fa-75f9-af00-3d16486424dc';
  v_mig uuid := 'ffffffff-ffff-ffff-ffff-ffffffffffff';
  v_n   int;
begin
  update fitness.set_logs s
     set input_value           = 16.00,
         load_per_implement_kg = 16.00,
         added_kg              = 16.00,
         effective_load_kg     = 16.00,
         device_id             = v_mig,
         client_updated_at     = now()
   where s.id = v_set
     and s.user_id = '222ce484-2b7a-465a-b3fd-af26032f4cd7'
     and s.exercise_id = '2b01eead-b2f5-5872-8abd-b81c788d25ad'
     and s.side = 'L' and s.set_index = 1
     and s.input_value = 8.00 and s.effective_load_kg = 8.00 and s.implement_count = 1;
  get diagnostics v_n = row_count;
  raise notice 'set_logs corrected: %', v_n;
end $$;
