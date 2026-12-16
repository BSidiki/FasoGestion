#!/usr/bin/env bash
# Performances en volume (base separee, plusieurs minutes). Usage : ./30_perf.sh [nom_base]
# Volume genere : 10 boutiques / 10 depots, 20 000 produits, 5 000 clients,
#                 300 000 ventes validees (900 000 lignes et mouvements), 200 000 soldes de stock.
# Puis : temps des requetes courantes (EXPLAIN ANALYZE) et debit de fn_checkout_sale sous 8 postes (pgbench).
set -euo pipefail
DB="${1:-fasogestion_perf}"
HERE="$(cd "$(dirname "$0")" && pwd)"
MIG="$HERE/../migrations"
PSQL=(psql -X -v ON_ERROR_STOP=1 -q -d "$DB")
dropdb --if-exists "$DB" >/dev/null 2>&1 || true
createdb "$DB"
for f in $(ls "$MIG"/V*__*.sql | sort -V); do psql -X -v ON_ERROR_STOP=1 -q -1 -d "$DB" -f "$f"; done
"${PSQL[@]}" -f "$HERE/00_test_helpers.sql" >/dev/null

echo "== Generation du volume"
T0=$(date +%s)
"${PSQL[@]}" <<'SQL'
-- chargement en masse : triggers desactives le temps du chargement, donnees generees coherentes
SET session_replication_role = replica;
INSERT INTO stores(id,code,name) VALUES (test.id('P'),'P','Grossiste perf');
-- abonnement actif (V6) : sans lui, fn_checkout_sale refuse la vente (licence absente)
INSERT INTO subscriptions(store_id,plan_id,billing_period,starts_at,ends_at,status)
  SELECT test.id('P'),id,'YEARLY',now()-interval '400 days',now()+interval '365 days','ACTIVE' FROM subscription_plans WHERE code='MULTI';
INSERT INTO users(id,store_id,username,password_hash) VALUES (test.id('Pu'),test.id('P'),'caisse','x');
INSERT INTO store_locations(id,store_id,code,name,is_default)
  SELECT test.id('PV'||i),test.id('P'),'PV'||i,'Boutique '||i,i=1 FROM generate_series(1,10) i;
INSERT INTO stock_locations(id,store_id,code,name)
  SELECT test.id('D'||i),test.id('P'),'D'||i,'Depot '||i FROM generate_series(1,10) i;
INSERT INTO store_location_stock_locations SELECT test.id('P'),test.id('PV'||i),test.id('D'||i),true FROM generate_series(1,10) i;
INSERT INTO cash_registers(id,store_id,store_location_id,code,name) SELECT test.id('R'||i),test.id('P'),test.id('PV'||i),'C1','Caisse' FROM generate_series(1,10) i;
INSERT INTO cash_sessions(id,store_id,cash_register_id,opened_by) SELECT test.id('S'||i),test.id('P'),test.id('R'||i),test.id('Pu') FROM generate_series(1,10) i;
INSERT INTO categories(id,store_id,code,name) SELECT test.id('cat'||i),test.id('P'),'CAT'||i,'Categorie '||i FROM generate_series(1,50) i;
INSERT INTO products(id,store_id,category_id,reference,barcode,name,base_unit_id,minimum_stock)
  SELECT test.id('p'||i),test.id('P'),test.id('cat'||(i%50+1)),'REF'||i,'600'||lpad(i::text,10,'0'),
         (ARRAY['Riz','Huile','Sucre','Lait','Savon','Pates','Farine','The','Cafe','Sardine'])[i%10+1]||' article '||i,
         (SELECT id FROM units WHERE code='UNIT'), 20
    FROM generate_series(1,20000) i;
INSERT INTO product_units(id,store_id,product_id,unit_id,conversion_factor,is_base_unit,purchase_price,selling_price)
  SELECT test.id('pu'||i),test.id('P'),test.id('p'||i),(SELECT id FROM units WHERE code='UNIT'),1,true,500+i%500,650+i%500
    FROM generate_series(1,20000) i;
INSERT INTO customers(id,store_id,code,name,credit_limit)
  SELECT test.id('c'||i),test.id('P'),'CL'||i,'Client '||i, CASE WHEN i%2=0 THEN 500000 END FROM generate_series(1,5000) i;
-- stock initial : 20 000 produits x 10 depots
INSERT INTO stock_movements(store_id,stock_location_id,product_id,movement_type,quantity_delta,unit_cost,total_cost,occurred_at,quantity_after,average_cost_after)
  SELECT test.id('P'),test.id('D'||d),test.id('p'||i),'INITIAL_STOCK',10000,500+i%500,10000*(500+i%500),now()-interval '400 days',10000,500+i%500
    FROM generate_series(1,20000) i, generate_series(1,10) d;
-- 300 000 ventes validees sur 365 jours, 3 lignes chacune
CREATE TEMP TABLE g AS
  SELECT n, test.id('v'||n) AS sid, (n%10)+1 AS loc, now() - (n%365)*interval '1 day' - (n%600)*interval '1 minute' AS dt,
         CASE WHEN n%3=0 THEN test.id('c'||(n%5000+1)) END AS cust
    FROM generate_series(1,300000) n;
CREATE TEMP TABLE gl AS
  SELECT g.*, l, ((n*7 + l*7919) % 20000) + 1 AS p FROM g, generate_series(1,3) l;
INSERT INTO sales(id,store_id,store_location_id,stock_location_id,customer_id,sale_number,sale_date,status,subtotal,total_amount,amount_paid,created_by,validated_by,validated_at,created_at)
  SELECT sid,test.id('P'),test.id('PV'||loc),test.id('D'||loc),cust,'V-'||n,dt,'VALIDATED',3*1300,3*1300,
         CASE WHEN cust IS NULL THEN 3*1300 ELSE 1300 END,test.id('Pu'),test.id('Pu'),dt,dt FROM g;
INSERT INTO sale_items(id,store_id,sale_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_price,cost_unit_price_snapshot,line_total)
  SELECT test.id('vi'||n||'-'||l),test.id('P'),sid,test.id('p'||p),test.id('pu'||p),2,1,2,650,500+p%500,1300 FROM gl;
INSERT INTO stock_movements(store_id,stock_location_id,product_id,movement_type,quantity_delta,unit_cost,total_cost,occurred_at,sale_item_id)
  SELECT test.id('P'),test.id('D'||loc),test.id('p'||p),'SALE_EXIT',-2,500+p%500,2*(500+p%500),dt,test.id('vi'||n||'-'||l) FROM gl;
-- paiements correspondants (source de verite) : 1 paiement par vente
INSERT INTO payments(id,store_id,direction,payment_number,payment_date,amount,payment_method,customer_id,created_by)
  SELECT test.id('pay'||n),test.id('P'),'IN','P-'||n,dt,CASE WHEN cust IS NULL THEN 3900 ELSE 1300 END,
         (ARRAY['CASH','ORANGE_MONEY','MOOV_MONEY'])[n%3+1],cust,test.id('Pu') FROM g;
INSERT INTO payment_allocations(store_id,payment_id,sale_id,allocated_amount)
  SELECT test.id('P'),test.id('pay'||n),sid,CASE WHEN cust IS NULL THEN 3900 ELSE 1300 END FROM g;
INSERT INTO stock_balances(store_id,stock_location_id,product_id,quantity_on_hand,average_unit_cost)
  SELECT store_id,stock_location_id,product_id,sum(quantity_delta),max(unit_cost)
    FROM stock_movements GROUP BY 1,2,3;
SET session_replication_role = origin;
VACUUM ANALYZE;
SQL
echo "   genere en $(( $(date +%s) - T0 )) s"
"${PSQL[@]}" -At -c "SELECT format('   %s produits, %s ventes, %s lignes, %s mouvements, %s soldes, %s paiements, taille %s',
  (SELECT count(*) FROM products),(SELECT count(*) FROM sales),(SELECT count(*) FROM sale_items),
  (SELECT count(*) FROM stock_movements),(SELECT count(*) FROM stock_balances),(SELECT count(*) FROM payments),
  pg_size_pretty(pg_database_size(current_database())))"
"${PSQL[@]}" -At -c "SELECT '   invariants : ' || CASE WHEN test.invariants()='' THEN 'OK' ELSE test.invariants() END"

echo "== Requetes courantes (temps d'execution, cache chaud, mediane de 5 executions)"
bench() {  # $1 libelle, $2 requete
  local times=()
  for i in 1 2 3 4 5; do
    times+=("$("${PSQL[@]}" -At -c "EXPLAIN (ANALYZE, FORMAT JSON) $2" | python3 -c 'import json,sys; print(json.load(sys.stdin)[0]["Execution Time"])')")
  done
  printf '   %-62s %8.2f ms\n' "$1" "$(printf '%s\n' "${times[@]}" | sort -g | sed -n 3p)"
}
P="test.id('P')"
bench "Recherche produit par debut de nom (POS)"           "SELECT id,name FROM products WHERE store_id=$P AND name ILIKE 'sucre article 12%' ORDER BY name LIMIT 20"
bench "Recherche produit par mot contenu (POS)"             "SELECT id,name FROM products WHERE store_id=$P AND name ILIKE '%article 1234%' ORDER BY name LIMIT 20"
bench "Lecture code-barres"                                 "SELECT id,name FROM products WHERE store_id=$P AND barcode='6000000012345'"
bench "Stock d'un depot, page de 50 avec noms"              "SELECT p.name,b.quantity_on_hand FROM stock_balances b JOIN products p ON p.id=b.product_id WHERE b.store_id=$P AND b.stock_location_id=test.id('D3') ORDER BY p.name LIMIT 50"
bench "Alerte stock minimum (toute l'entreprise)"           "SELECT count(*) FROM stock_balances b JOIN products p ON p.id=b.product_id WHERE b.store_id=$P AND b.quantity_on_hand < p.minimum_stock"
bench "Historique des 50 derniers mouvements d'un produit"  "SELECT * FROM stock_movements WHERE product_id=test.id('p777') ORDER BY occurred_at DESC LIMIT 50"
bench "Ventes par jour d'une boutique sur 30 jours"         "SELECT date_trunc('day',sale_date),count(*),sum(total_amount) FROM sales WHERE store_location_id=test.id('PV2') AND sale_date >= now()-interval '30 days' AND status<>'CANCELLED' GROUP BY 1"
bench "Top 20 produits sur 30 jours (entreprise)"           "SELECT si.product_id,sum(si.quantity) q FROM sales s JOIN sale_items si ON si.sale_id=s.id WHERE s.store_id=$P AND s.sale_date >= now()-interval '30 days' AND s.status<>'CANCELLED' GROUP BY 1 ORDER BY q DESC LIMIT 20"
bench "Marge brute du mois (entreprise)"                    "SELECT sum(si.line_total - si.base_quantity*si.cost_unit_price_snapshot) FROM sales s JOIN sale_items si ON si.sale_id=s.id WHERE s.store_id=$P AND s.sale_date >= date_trunc('month',now()) AND s.status<>'CANCELLED'"
bench "Encours d'un client (controle du plafond)"           "SELECT fn_customer_outstanding(test.id('c42'))"
bench "Liste des encours clients (5 000 clients)"           "SELECT * FROM v_customer_balance WHERE store_id=$P AND outstanding > 0"
bench "Paiements par moyen sur la journee"                  "SELECT payment_method,sum(amount) FROM payments WHERE store_id=$P AND payment_date >= date_trunc('day',now()) AND status='CONFIRMED' GROUP BY 1"
bench "Especes attendues dans une session de caisse"        "SELECT * FROM v_cash_session_totals WHERE cash_session_id=test.id('S1')"

echo "== Debit d'encaissement : 8 postes en parallele, ventes de 3 lignes, especes ou Orange Money"
"${PSQL[@]}" <<'SQL'
CREATE TABLE test.q(n SERIAL PRIMARY KEY, sale_id UUID, loc INT);
CREATE SEQUENCE test.q_seq;
DO $$ DECLARE s UUID; loc INT; BEGIN
  FOR i IN 1..8000 LOOP
    loc := i%10+1;
    INSERT INTO sales(store_id,store_location_id,stock_location_id,customer_id,sale_number,created_by,subtotal,total_amount)
    VALUES (test.id('P'),test.id('PV'||loc),test.id('D'||loc),test.id('c'||(i%5000+1)),'B-'||i,test.id('Pu'),3900,3900) RETURNING id INTO s;
    INSERT INTO sale_items(store_id,sale_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_price,line_total)
    SELECT test.id('P'),s,test.id('p'||p),test.id('pu'||p),2,NULL,NULL,650,1300
      FROM (SELECT ((i*31 + l*4099) % 20000) + 1 AS p FROM generate_series(1,3) l) x;
    INSERT INTO test.q(sale_id,loc) VALUES (s,loc);
  END LOOP; END $$;
GRANT ALL ON SCHEMA test TO PUBLIC;
SQL
cat > /tmp/fasogestion_checkout.sql <<'EOF'
SELECT fn_checkout_sale(q.sale_id, test.id('Pu'),
         CASE WHEN q.n % 2 = 0 THEN '[{"method":"CASH","amount":3900}]'::jsonb
              ELSE '[{"method":"ORANGE_MONEY","amount":3900}]'::jsonb END,
         CASE WHEN q.n % 2 = 0 THEN test.id('S'||q.loc) END)
  FROM test.q q WHERE q.n = (SELECT nextval('test.q_seq'));
EOF
pgbench -n -c 8 -j 8 -t 1000 -f /tmp/fasogestion_checkout.sql "$DB" 2>&1 | grep -E "number of failed|latency average|tps =|transactions actually"
"${PSQL[@]}" -At -c "SELECT format('   ventes validees par le test : %s / 8000', count(*)) FROM sales WHERE sale_number LIKE 'B-%' AND status='VALIDATED'"
"${PSQL[@]}" -At -c "SELECT '   invariants apres le test de debit : ' || CASE WHEN test.invariants()='' THEN 'OK' ELSE test.invariants() END"
