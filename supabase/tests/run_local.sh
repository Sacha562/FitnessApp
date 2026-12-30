#!/usr/bin/env bash
# Runs the fitness SQL test suite on a local Supabase Docker stack (DATA_MODEL 17.6, 19.1-19.2), or replays the
# migrations the way a new fitness project gets them (supabase/bootstrap/README.md, D151).
# The stack lives in .localstack/ (git-ignored) with its own project id and ports (5532x), so it never touches another
# local stack or the shared project.
# Migrations: every applied fitness migration in name order, minus the user-specific ones listed in
# supabase/bootstrap/fresh_skip.txt (with their reference-data replacements from supabase/bootstrap/), then the files
# in supabase/migrations/pending/ in name order. The test run adds the local fixture users (in place of 003, between
# 002 and 003); --fresh adds nothing, prints the applied files and runs supabase/bootstrap/verify.sql and
# supabase/bootstrap/schema_signature.sql (outputs in .localstack/fresh_*.txt).
# Usage: supabase/tests/run_local.sh [--reset-only | --fresh]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
STACK="$ROOT/.localstack"
MODE="${1:-test}"
case "$MODE" in test | --reset-only | --fresh) ;; *) echo "usage: $0 [--reset-only | --fresh]" >&2; exit 2 ;; esac
SKIP="$ROOT/supabase/bootstrap/fresh_skip.txt"
mkdir -p "$STACK/supabase/migrations"
cp "$ROOT/supabase/tests/local/config.toml" "$STACK/supabase/config.toml"
rm -f "$STACK/supabase/migrations/"*.sql
ORDER="$STACK/fresh_order.txt"
: > "$ORDER"

# Every skip line must name an existing migration, and every replacement must exist.
while read -r name repl _; do
  case "$name" in '' | '#'*) continue ;; esac
  [ -e "$ROOT/supabase/migrations/$name" ] || { echo "fresh_skip.txt: no migration $name" >&2; exit 1; }
  [ "$repl" = "-" ] || [ -e "$ROOT/supabase/bootstrap/$repl" ] || { echo "fresh_skip.txt: no file $repl" >&2; exit 1; }
done < "$SKIP"

for f in "$ROOT"/supabase/migrations/*_fitness_*.sql; do
  name="$(basename "$f")"
  repl="$(awk -v n="$name" '$1 == n { print $2 }' "$SKIP")"
  if [ -z "$repl" ]; then
    cp "$f" "$STACK/supabase/migrations/"
    echo "supabase/migrations/$name" >> "$ORDER"
  elif [ "$repl" != "-" ]; then
    cp "$ROOT/supabase/bootstrap/$repl" "$STACK/supabase/migrations/"
    echo "supabase/bootstrap/$repl" >> "$ORDER"
  fi
done
if [ "$MODE" != "--fresh" ]; then
  cp "$ROOT/supabase/tests/local/"*_local_fixture_users.sql "$STACK/supabase/migrations/"
fi
n=0
for f in "$ROOT"/supabase/migrations/pending/fitness_*.sql; do
  [ -e "$f" ] || continue
  n=$((n + 1))
  cp "$f" "$STACK/supabase/migrations/2099123100$(printf '%04d' "$n")_$(basename "$f")"
  echo "supabase/migrations/pending/$(basename "$f")" >> "$ORDER"
done

cd "$STACK"
if ! docker ps --format '{{.Names}}' | grep -q '^supabase_db_fitnessapp_test$'; then
  supabase start >/dev/null
fi
supabase db reset --local >/dev/null
psql_stack() { docker exec -i supabase_db_fitnessapp_test psql -U postgres -d postgres "$@"; }

if [ "$MODE" = "--fresh" ]; then
  echo "FRESH_REPLAY_APPLIED $(wc -l < "$ORDER") files (list: $ORDER)"
  psql_stack -At -F ' | ' -v ON_ERROR_STOP=1 < "$ROOT/supabase/bootstrap/verify.sql" | tee "$STACK/fresh_verify.txt"
  psql_stack -At -F ' | ' -v ON_ERROR_STOP=1 < "$ROOT/supabase/bootstrap/schema_signature.sql" > "$STACK/fresh_signature.txt"
  echo "FRESH_SIGNATURE $(wc -l < "$STACK/fresh_signature.txt") rows ($STACK/fresh_signature.txt)"
  exit 0
fi
[ "$MODE" = "--reset-only" ] && exit 0
all="$({
  echo "set fitness_tests.env = 'local';"
  cat "$ROOT/supabase/tests/fitness_db_tests.sql"
} | psql_stack -v ON_ERROR_STOP=0 -q 2>&1 \
  | grep -E 'FITNESS_DB_TESTS_PASSED|FAILED|ERROR' || true)"
echo "$all"
# Friends and visits (migration 104): three signed-in accounts, one rolled-back transaction.
together="$(psql_stack -At -q < "$ROOT/supabase/tests/fitness_together_tests.sql" 2>&1 \
  | grep -E 'FITNESS_TOGETHER_TESTS_PASSED|FAILED|ERROR' || true)"
echo "$together"
# A suite that passes ends with its own line; a run without both of them failed.
[[ "$all" == *FITNESS_DB_TESTS_PASSED* && "$together" == *FITNESS_TOGETHER_TESTS_PASSED* ]]
