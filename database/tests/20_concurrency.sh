#!/usr/bin/env bash
# Test 4b : ventes et operations concurrentes (sessions PostgreSQL reellement paralleles)
# Les journaux des sessions sont laisses dans un dossier temporaire (mktemp -d) affiche a la fin.
set -uo pipefail
DB="$1"
P=(psql -X -q -At -v ON_ERROR_STOP=1 -v VERBOSITY=verbose -d "$DB")
TMP="$(mktemp -d)"
check() { "${P[@]}" -c "SELECT test.check('concurrence', \$l\$$1\$l\$, ($2), \$d\$${3:-}\$d\$)" 2>&1 | sed -n 's/^.*NOTICE:  \(00000: \)*//p'; }

# ---------- Preparation : stock initial et documents en brouillon ----------
"${P[@]}" >/dev/null <<'SQL'
SELECT fn_stock_apply(test.id('S1'), test.id('D2'), test.id('huile'), 'INITIAL_STOCK', 10, 1000, test.id('admin'));
SELECT fn_stock_apply(test.id('S1'), test.id('D1'), test.id('huile'), 'INITIAL_STOCK', 1000, 1000, test.id('admin'));
SELECT fn_stock_apply(test.id('S1'), test.id('D1'), test.id('riz'),   'INITIAL_STOCK', 1000, 520, test.id('admin'));
-- C1 : deux caissiers de PV2 vendent 6 bouteilles chacun alors qu'il en reste 10
SELECT test.new_sale('CA','PV2','D2'); SELECT test.add_sale_line('CA','CA_l','huile_u',6,1250);
SELECT test.new_sale('CB','PV2','D2'); SELECT test.add_sale_line('CB','CB_l','huile_u',6,1250);
-- C2 : la meme vente validee deux fois en meme temps (double clic / deux postes)
SELECT test.new_sale('CC','PV1','D1'); SELECT test.add_sale_line('CC','CC_l','huile_u',1,1250);
-- C4 : deux retours simultanes de 3 bouteilles sur une vente de 5
SELECT test.new_sale('CR','PV1','D1'); SELECT test.add_sale_line('CR','CR_l','huile_u',5,1250);
SELECT fn_validate_sale(test.id('CR'), test.id('admin'));
INSERT INTO sales_returns(id,store_id,sale_id,return_number,created_by) VALUES
 (test.id('CRA'),test.id('S1'),test.id('CR'),'CRA',test.id('admin')),
 (test.id('CRB'),test.id('S1'),test.id('CR'),'CRB',test.id('admin'));
INSERT INTO sales_return_items(store_id,sales_return_id,sale_item_id,quantity,base_quantity,refund_amount) VALUES
 (test.id('S1'),test.id('CRA'),test.id('CR_l'),3,NULL,3750),
 (test.id('S1'),test.id('CRB'),test.id('CR_l'),3,NULL,3750);
-- C3 : 2 x 40 ventes a deux lignes, ordre des lignes inverse entre les deux postes
DO $$ BEGIN FOR i IN 1..40 LOOP
  PERFORM test.new_sale('DA'||i); PERFORM test.add_sale_line('DA'||i,'DA'||i||'a','riz_kg',1,650); PERFORM test.add_sale_line('DA'||i,'DA'||i||'b','huile_u',1,1250);
  PERFORM test.new_sale('DB'||i); PERFORM test.add_sale_line('DB'||i,'DB'||i||'a','huile_u',1,1250); PERFORM test.add_sale_line('DB'||i,'DB'||i||'b','riz_kg',1,650);
END LOOP; END $$;
CREATE TABLE test.numbers(n TEXT);
-- C7 : plafond de credit 30 000, deux ventes a credit de 20 000 en meme temps
INSERT INTO customers(id,store_id,code,name,credit_limit) VALUES (test.id('C4'),test.id('S1'),'C4','Client C4',30000);
SELECT test.new_sale('CLA','PV1','D1','C4'); SELECT test.add_sale_line('CLA','CLA_l','riz_kg',20,1000);
SELECT test.new_sale('CLB','PV1','D1','C4'); SELECT test.add_sale_line('CLB','CLB_l','riz_kg',20,1000);
-- C8 : entreprise S2 en formule PRO (5 utilisateurs max), deja 4 utilisateurs
-- (abonnement PRO cree par la fixture)
INSERT INTO users(store_id,username,password_hash) SELECT test.id('S2'),'s2u'||i,'x' FROM generate_series(2,4) i;
-- C9 : deux categories racines
INSERT INTO categories(id,store_id,code,name) VALUES (test.id('catX'),test.id('S1'),'X','X'),(test.id('catY'),test.id('S1'),'Y','Y');
SQL

# ---------- C1 : derniers articles ----------
( "${P[@]}" -c "BEGIN; SELECT fn_validate_sale(test.id('CA'), test.id('admin')); SELECT pg_sleep(2); COMMIT;" >"$TMP/c1a" 2>&1 ) &
sleep 0.5
( "${P[@]}" -c "SELECT fn_validate_sale(test.id('CB'), test.id('admin'));" >"$TMP/c1b" 2>&1 ) &
wait
check "C1 vente A (6/10) validee pendant que B attend le verrou" \
  "(SELECT status FROM sales WHERE id=test.id('CA'))='VALIDATED'"
check "C1 vente B (6 de plus) refusee : stock insuffisant apres attente" \
  "$(grep -q 'FG001' "$TMP/c1b" && echo true || echo false) AND (SELECT status FROM sales WHERE id=test.id('CB'))='DRAFT'" "$(head -c 160 "$TMP/c1b")"
check "C1 stock final = 4, jamais negatif" "(test.bal('D2','huile')).qty = 4"

# ---------- C2 : double validation simultanee ----------
( "${P[@]}" -c "BEGIN; SELECT fn_validate_sale(test.id('CC'), test.id('admin')); SELECT pg_sleep(2); COMMIT;" >"$TMP/c2a" 2>&1 ) &
sleep 0.5
( "${P[@]}" -c "SELECT fn_validate_sale(test.id('CC'), test.id('admin'));" >"$TMP/c2b" 2>&1 ) &
wait
check "C2 double validation : la 2e session est refusee (deja VALIDATED)" \
  "$(grep -q 'FG002' "$TMP/c2b" && echo true || echo false)" "$(head -c 160 "$TMP/c2b")"
check "C2 un seul mouvement de sortie pour la ligne" \
  "(SELECT count(*) FROM stock_movements WHERE sale_item_id=test.id('CC_l'))=1"

# ---------- C3 : pas d'interblocage entre ventes multi-produits croisees ----------
for side in A B; do
  ( for i in $(seq 1 40); do
      "${P[@]}" -c "SELECT fn_validate_sale(test.id('D${side}${i}'), test.id('admin'));" >>"$TMP/c3$side" 2>&1
    done ) &
done
wait
DEAD=$(cat "$TMP/c3A" "$TMP/c3B" | grep -c '40P01' || true)
ERRS=$(cat "$TMP/c3A" "$TMP/c3B" | grep -c 'ERROR' || true)
check "C3 80 ventes croisees (riz+huile / huile+riz) sur 2 postes en parallele : 0 interblocage, 0 erreur" \
  "$DEAD = 0 AND $ERRS = 0 AND (SELECT count(*) FROM sales WHERE id IN (SELECT test.id(p||i) FROM generate_series(1,40) i, unnest(ARRAY['DA','DB']) p) AND status='VALIDATED')=80" \
  "interblocages=$DEAD erreurs=$ERRS"

# ---------- C4 : retours partiels simultanes ----------
( "${P[@]}" -c "BEGIN; SELECT fn_validate_sales_return(test.id('CRA'), test.id('admin')); SELECT pg_sleep(2); COMMIT;" >"$TMP/c4a" 2>&1 ) &
sleep 0.5
( "${P[@]}" -c "SELECT fn_validate_sales_return(test.id('CRB'), test.id('admin'));" >"$TMP/c4b" 2>&1 ) &
wait
check "C4 2 retours de 3 sur une vente de 5 en meme temps : le second est refuse" \
  "$(grep -q 'FG003' "$TMP/c4b" && echo true || echo false)" "$(head -c 160 "$TMP/c4b")"
check "C4 quantite retournee = 3 (<= 5), vente PARTIALLY_RETURNED" \
  "(SELECT returned_quantity FROM sale_items WHERE id=test.id('CR_l'))=3 AND (SELECT status FROM sales WHERE id=test.id('CR'))='PARTIALLY_RETURNED'"

# ---------- C5 : premiere entree simultanee d'un produit sans solde (CUMP) ----------
( "${P[@]}" -c "BEGIN; SELECT test.receive('SA','sucre_kg',100,700); SELECT pg_sleep(1.5); COMMIT;" >"$TMP/c5a" 2>&1 ) &
sleep 0.3
( "${P[@]}" -c "SELECT test.receive('SB','sucre_kg',100,800);" >"$TMP/c5b" 2>&1 ) &
wait
check "C5 deux receptions simultanees d'un produit neuf : 200 kg, CUMP 750" \
  "(test.bal('D1','sucre')).qty=200 AND (test.bal('D1','sucre')).cump=750" "$(cat "$TMP/c5a" "$TMP/c5b" | grep ERROR | head -c 160)"

# ---------- C6 : numerotation des documents ----------
for w in 1 2 3 4; do
  ( "${P[@]}" -c "DO \$\$ BEGIN FOR i IN 1..100 LOOP INSERT INTO test.numbers SELECT fn_next_document_number(test.id('S1'),'TEST','T'); END LOOP; END \$\$;" >"$TMP/c6$w" 2>&1 ) &
done
wait
check "C6 4 postes x 100 numeros en parallele : 400 numeros distincts, sans trou" \
  "(SELECT count(DISTINCT n)=400 AND max(n)='T-'||to_char(current_date,'YYYY')||'-000400' FROM test.numbers)"

# ---------- C7 : plafond de credit sur deux ventes simultanees ----------
( "${P[@]}" -c "BEGIN; SELECT fn_validate_sale(test.id('CLA'), test.id('admin')); SELECT pg_sleep(2); COMMIT;" >"$TMP/c7a" 2>&1 ) &
sleep 0.5
( "${P[@]}" -c "BEGIN; SELECT fn_validate_sale(test.id('CLB'), test.id('admin')); COMMIT;" >"$TMP/c7b" 2>&1 ) &
wait
check "C7 deux ventes a credit de 20 000 en parallele, plafond 30 000 : une seule acceptee" \
  "(SELECT count(*) FROM sales WHERE id IN (test.id('CLA'),test.id('CLB')) AND status='VALIDATED')=1 AND $(cat "$TMP/c7a" "$TMP/c7b" | grep -q FG008 && echo true || echo false) AND fn_customer_outstanding(test.id('C4'))=20000" \
  "$(cat "$TMP/c7a" "$TMP/c7b" | grep ERROR | head -c 160)"

# ---------- C8 : deux creations d'utilisateur simultanees a la limite ----------
( "${P[@]}" -c "BEGIN; INSERT INTO users(store_id,username,password_hash) VALUES (test.id('S2'),'s2u5','x'); SELECT pg_sleep(2); COMMIT;" >"$TMP/c8a" 2>&1 ) &
sleep 0.5
( "${P[@]}" -c "INSERT INTO users(store_id,username,password_hash) VALUES (test.id('S2'),'s2u6','x');" >"$TMP/c8b" 2>&1 ) &
wait
check "C8 formule PRO (5 max), 2 creations simultanees du 5e utilisateur : une seule acceptee" \
  "(SELECT count(*) FROM users WHERE store_id=test.id('S2') AND active)=5 AND $(grep -q FG009 "$TMP/c8b" && echo true || echo false)" \
  "$(head -c 160 "$TMP/c8b")"

# ---------- C9 : cycle de categories cree par deux postes en meme temps ----------
( "${P[@]}" -c "BEGIN; UPDATE categories SET parent_id=test.id('catY') WHERE id=test.id('catX'); SELECT pg_sleep(2); COMMIT;" >"$TMP/c9a" 2>&1 ) &
sleep 0.5
( "${P[@]}" -c "UPDATE categories SET parent_id=test.id('catX') WHERE id=test.id('catY');" >"$TMP/c9b" 2>&1 ) &
wait
check "C9 X sous Y et Y sous X en parallele : le second est refuse, pas de cycle" \
  "$(grep -q FG010 "$TMP/c9b" && echo true || echo false) AND (SELECT parent_id FROM categories WHERE id=test.id('catY')) IS NULL" \
  "$(head -c 160 "$TMP/c9b")"

# ---------- C10 (V8) : cloture de caisse et encaissement especes simultanes ----------
"${P[@]}" >/dev/null <<'SQL'
INSERT INTO customers(id,store_id,code,name) VALUES (test.id('C10'),test.id('S1'),'C10','Client C10');
INSERT INTO cash_registers(id,store_id,store_location_id,code,name) VALUES (test.id('CAISSE10'),test.id('S1'),test.id('PV1'),'C10','Caisse C10');
SELECT fn_open_cash_session(test.id('CAISSE10'), test.id('admin'), 1000);
SQL
S10=$("${P[@]}" -c "SELECT id FROM cash_sessions WHERE cash_register_id=test.id('CAISSE10') AND status='OPEN'")
# a) encaissement en cours (2 s) pendant la cloture : la cloture attend et le compte
( "${P[@]}" -c "BEGIN; SELECT fn_record_payment(test.id('S1'),test.id('admin'),'IN','CASH',500,p_customer=>test.id('C10'),p_cash_session=>'$S10'); SELECT pg_sleep(2); COMMIT;" >"$TMP/c10a" 2>&1 ) &
sleep 0.5
( "${P[@]}" -c "SELECT fn_close_cash_session('$S10', test.id('admin'), 1500);" >"$TMP/c10b" 2>&1 ) &
wait
check "C10 encaissement en cours pendant la cloture : la cloture l'attend et le compte (attendu 1 500, ecart 0)" \
  "(SELECT status='CLOSED' AND expected_closing_amount=1500 AND difference_amount=0 FROM cash_sessions WHERE id='$S10')" \
  "$(cat "$TMP/c10a" "$TMP/c10b" | grep ERROR | head -c 160)"
# b) cloture en cours (2 s) pendant un encaissement : l'encaissement attend puis est refuse
S10=$("${P[@]}" -c "SELECT fn_open_cash_session(test.id('CAISSE10'), test.id('admin'), 0)")
( "${P[@]}" -c "BEGIN; SELECT fn_close_cash_session('$S10', test.id('admin'), 0); SELECT pg_sleep(2); COMMIT;" >"$TMP/c10c" 2>&1 ) &
sleep 0.5
( "${P[@]}" -c "SELECT fn_record_payment(test.id('S1'),test.id('admin'),'IN','CASH',700,p_customer=>test.id('C10'),p_cash_session=>'$S10');" >"$TMP/c10d" 2>&1 ) &
wait
check "C10 cloture en cours pendant un encaissement especes : l'encaissement est refuse (FG002), aucun mouvement apres cloture" \
  "$(grep -q FG002 "$TMP/c10d" && echo true || echo false) AND NOT EXISTS (SELECT 1 FROM cash_movements WHERE cash_session_id='$S10') AND (SELECT expected_closing_amount=0 FROM cash_sessions WHERE id='$S10')" \
  "$(head -c 160 "$TMP/c10d")"

# ---------- Coherence finale ----------
check "Coherence finale : somme des mouvements = stock pour chaque (depot, produit)" \
  "NOT EXISTS (SELECT 1 FROM stock_balances sb LEFT JOIN (SELECT stock_location_id, product_id, sum(quantity_delta) q FROM stock_movements GROUP BY 1,2) m USING (stock_location_id, product_id) WHERE sb.quantity_on_hand <> COALESCE(m.q,0))"
echo "(journaux des sessions concurrentes : $TMP)"
