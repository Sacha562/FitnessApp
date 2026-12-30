#!/usr/bin/env bash
# Runs the phone's sync code against the local Supabase Docker stack (ANDROID.md 21.6): starts and resets the stack
# (run_local.sh), prepares it for the test (supabase/tests/local/sync_e2e_setup.sql) and runs SyncEndToEndTest and
# TogetherEndToEndTest (friends and visits, D170-D173) with the stack's own publishable key. Synthetic data only; no live
# project is contacted. Needs Docker and the Supabase CLI.
# Ends with SYNC_E2E_PASSED <n> when every case ran and passed, otherwise with SYNC_E2E_FAILED and a non-zero exit.
# The stack keeps running afterwards, open for registration until the next run_local.sh; stop it with `supabase stop`
# in .localstack/.
# Usage: supabase/tests/run_sync_e2e.sh
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
DB=supabase_db_fitnessapp_test
REST=supabase_rest_fitnessapp_test
API=http://127.0.0.1:55321
TESTS=(dev.fitnessapp.data.sync.SyncEndToEndTest dev.fitnessapp.data.together.TogetherEndToEndTest)
RESULTS="$ROOT/data/build/test-results/testDebugUnitTest"

# The test pauses PostgREST to cut the connection; an interrupted run may have left it paused.
unpause() { docker unpause "$REST" >/dev/null 2>&1 || true; }
PASSED=""
finish() {
  unpause
  if [ -n "$PASSED" ]; then echo "SYNC_E2E_PASSED $PASSED"; else echo "SYNC_E2E_FAILED" >&2; fi
}
trap finish EXIT
fail() { echo "$1" >&2; exit 1; }

docker info >/dev/null 2>&1 || fail "Docker is not running."
unpause

# The code compiles while the stack starts and resets.
echo "Compiling, and starting and resetting the local stack ..."
cd "$ROOT"
bash ./gradlew -q :data:compileDebugUnitTestKotlin &
COMPILE=$!
bash supabase/tests/run_local.sh --reset-only || fail "The local stack did not start or a migration failed."
wait "$COMPILE" || fail "The code does not compile."

docker exec -i "$DB" psql -U postgres -d postgres -q -v ON_ERROR_STOP=1 < supabase/tests/local/sync_e2e_setup.sql
KEY="$(cd .localstack && supabase status -o env 2>/dev/null | tr -d '\r' | sed -n 's/^PUBLISHABLE_KEY="\(.*\)"$/\1/p')"
[ -n "$KEY" ] || fail "supabase status gave no publishable key."

# The reset restarts the API containers; wait until both answer.
ready() { curl -sf -o /dev/null --max-time 5 -H "apikey: $KEY" "$API$1"; }
UP=""
for _ in $(seq 1 60); do
  if ready /auth/v1/health && ready /rest/v1/; then UP=1; break; fi
  sleep 1
done
[ -n "$UP" ] || fail "The API on $API does not answer."

FILTER=()
for t in "${TESTS[@]}"; do rm -f "$RESULTS/TEST-$t.xml"; FILTER+=(--tests "$t"); done
bash ./gradlew :data:testDebugUnitTest "${FILTER[@]}" "-PsyncE2eKey=$KEY" \
  || fail "Report: data/build/reports/tests/testDebugUnitTest/index.html"

# A skipped case is not a pass.
count() { sed -n "s/.* $1=\"\([0-9]*\)\".*/\1/p" <<< "$SUITE"; }
TOTAL=0
for t in "${TESTS[@]}"; do
  SUITE="$(grep -m1 '<testsuite ' "$RESULTS/TEST-$t.xml")"
  [ "$(count skipped)" = 0 ] || fail "Cases were skipped: $SUITE"
  TOTAL=$((TOTAL + $(count tests)))
done
PASSED="$TOTAL"
