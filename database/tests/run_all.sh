#!/usr/bin/env bash
# Usage : ./run_all.sh [nom_base]   (necessite psql et un role autorise a creer une base)
# Recree la base, applique V1..V12, puis execute les tests sequentiels, concurrents et de panne.
# Option : PG_CRASH_CMD="..." inclut le test d'arret brutal du serveur (voir 21_crash_recovery.sh).
set -euo pipefail
DB="${1:-fasogestion_test}"
HERE="$(cd "$(dirname "$0")" && pwd)"
MIG="$HERE/../migrations"
PSQL=(psql -X -v ON_ERROR_STOP=1 -q -d "$DB")
PSQL1=(psql -X -v ON_ERROR_STOP=1 -q -1 -d "$DB")   # -1 : une transaction par migration, comme Flyway

dropdb --if-exists "$DB" >/dev/null 2>&1 || true
createdb "$DB"
for f in "$MIG"/V1__*.sql "$MIG"/V2__*.sql "$MIG"/V3__*.sql "$MIG"/V4__*.sql "$MIG"/V5__*.sql "$MIG"/V6__*.sql "$MIG"/V7__*.sql "$MIG"/V8__*.sql "$MIG"/V9__*.sql "$MIG"/V10__*.sql "$MIG"/V11__*.sql "$MIG"/V12__*.sql; do
  "${PSQL1[@]}" -f "$f"; echo "migration $(basename "$f") : OK"
done
"${PSQL[@]}" -f "$HERE/00_test_helpers.sql"
"${PSQL[@]}" -f "$HERE/01_fixture.sql"
for t in "$HERE"/1*_*.sql; do
  echo "== $(basename "$t")"; "${PSQL[@]}" -f "$t" 2>&1 | sed -n -e "s/^.*NOTICE:  //p" -e "/ERROR/p"
done
echo "== 20_concurrency.sh"; bash "$HERE/20_concurrency.sh" "$DB"
echo "== 21_crash_recovery.sh"; bash "$HERE/21_crash_recovery.sh" "$DB"
"${PSQL[@]}" -At -c "SELECT test.check('invariants','Invariants globaux en fin de campagne', test.invariants() = '', test.invariants())" 2>&1 | sed -n 's/^.*NOTICE:  //p'

echo "== Bilan"
"${PSQL[@]}" -At -c "SELECT format('%s tests, %s PASS, %s FAIL', count(*), count(*) FILTER (WHERE ok), count(*) FILTER (WHERE NOT ok)) FROM test.results"
FAILS=$("${PSQL[@]}" -At -c "SELECT count(*) FROM test.results WHERE NOT ok")
[ "$FAILS" = "0" ] || { "${PSQL[@]}" -c "SELECT suite,label,detail FROM test.results WHERE NOT ok"; exit 1; }
