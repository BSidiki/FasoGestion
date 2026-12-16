#!/usr/bin/env bash
# Retours arriere en cas de panne :
#   R1 (toujours)  : connexion coupee au milieu d'un encaissement (pg_terminate_backend)
#   R2 (optionnel) : ARRET BRUTAL du serveur (equivalent d'une coupure de courant) pendant un encaissement,
#                    puis redemarrage et recuperation automatique de PostgreSQL.
#                    Active seulement si PG_CRASH_CMD est defini, par exemple :
#                    PG_CRASH_CMD="pg_ctlcluster 16 main stop -m immediate && pg_ctlcluster 16 main start"
set -uo pipefail
DB="$1"
P=(psql -X -q -At -v ON_ERROR_STOP=1 -v VERBOSITY=verbose -d "$DB")
TMP="$(mktemp -d)"
check() { "${P[@]}" -c "SELECT test.check('panne', \$l\$$1\$l\$, ($2), \$d\$${3:-}\$d\$)" 2>&1 | sed -n 's/^.*NOTICE:  \(00000: \)*//p'; }

"${P[@]}" >/dev/null <<'SQL'
SELECT test.new_sale('PX','PV1','D1','C1'); SELECT test.add_sale_line('PX','PX_l','huile_u',3,1250);
SELECT test.new_sale('PY','PV1','D1','C1'); SELECT test.add_sale_line('PY','PY_l','riz_kg',2,1250);  -- autre produit : pas d'attente sur le verrou de PX
SELECT test.new_sale('PZ','PV1','D1','C1'); SELECT test.add_sale_line('PZ','PZ_l','huile_u',4,1250);
SQL
MOV0=$("${P[@]}" -c "SELECT count(*) FROM stock_movements")
CASH0=$("${P[@]}" -c "SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id=test.id('SESS1')")

# ---------- R1 : connexion coupee en pleine transaction ----------
( "${P[@]}" -c "SET application_name='poste_coupe'; BEGIN;
   SELECT fn_checkout_sale(test.id('PZ'),test.id('admin'),'[{\"method\":\"CASH\",\"amount\":5000}]',test.id('SESS1'));
   SELECT pg_sleep(30); COMMIT;" >"$TMP/r1" 2>&1 ) &
sleep 1
"${P[@]}" -c "SELECT pg_terminate_backend(pid) FROM pg_stat_activity WHERE application_name='poste_coupe'" >/dev/null
wait
check "R1 connexion coupee pendant l'encaissement : vente DRAFT, ni paiement, ni mouvement, caisse inchangee" \
  "(SELECT status FROM sales WHERE id=test.id('PZ'))='DRAFT' AND NOT EXISTS (SELECT 1 FROM payment_allocations WHERE sale_id=test.id('PZ'))
   AND (SELECT count(*) FROM stock_movements)=$MOV0
   AND (SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id=test.id('SESS1'))=$CASH0"

# ---------- R2 : arret brutal du serveur ----------
if [ -z "${PG_CRASH_CMD:-}" ]; then
  echo "(R2 arret brutal du serveur : ignore, definir PG_CRASH_CMD pour l'executer)"
  exit 0
fi
# (PX : validation seule, sans paiement, sinon PY attendrait le verrou de numerotation des paiements)
( "${P[@]}" -c "BEGIN;
   SELECT fn_validate_sale(test.id('PX'),test.id('admin'));
   SELECT pg_sleep(60); COMMIT;" >"$TMP/r2a" 2>&1 ) &
sleep 1
"${P[@]}" -c "SELECT fn_checkout_sale(test.id('PY'),test.id('admin'),'[{\"method\":\"CASH\",\"amount\":2500}]',test.id('SESS1'))" >"$TMP/r2b" 2>&1
sleep 0.5
bash -c "$PG_CRASH_CMD" >"$TMP/r2crash" 2>&1
wait
for i in $(seq 1 30); do pg_isready -q && break; sleep 1; done
check "R2 apres arret brutal : la vente non commitee (PX) a disparu sans trace" \
  "(SELECT status FROM sales WHERE id=test.id('PX'))='DRAFT' AND NOT EXISTS (SELECT 1 FROM payment_allocations WHERE sale_id=test.id('PX'))
   AND NOT EXISTS (SELECT 1 FROM stock_movements m JOIN sale_items si ON si.id=m.sale_item_id WHERE si.sale_id=test.id('PX'))"
check "R2 apres arret brutal : la vente commitee (PY) est complete (stock, paiement, caisse)" \
  "(SELECT status='VALIDATED' AND amount_paid=2500 FROM sales WHERE id=test.id('PY'))
   AND (SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id=test.id('SESS1'))=$CASH0+2500
   AND EXISTS (SELECT 1 FROM stock_movements WHERE sale_item_id=test.id('PY_l'))"
check "R2 apres arret brutal : tous les invariants de la base sont respectes" \
  "test.invariants() = ''" "$("${P[@]}" -c "SELECT test.invariants()")"
