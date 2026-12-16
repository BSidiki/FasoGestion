#!/usr/bin/env bash
# Performances des rapports (V10) sur un gros volume. Usage : ./31_perf_rapports.sh [nom_base]
# Reutilise la base de 30_perf.sh (300 000 ventes sur 1 an, 900 000 lignes, 20 000 produits, 10 boutiques) ;
# la cree en lancant 30_perf.sh si elle n'existe pas. Ajoute ensuite des retours, des depenses, des
# mouvements de caisse et des produits sous le minimum, puis mesure les requetes EXACTES de l'application
# (fonctions fn_report_* appelees avec les memes parametres que ReportService).
set -euo pipefail
DB="${1:-fasogestion_perf}"
HERE="$(cd "$(dirname "$0")" && pwd)"
PSQL=(psql -X -v ON_ERROR_STOP=1 -q -d "$DB")

if ! psql -X -At -d "$DB" -c "SELECT 1 FROM stores WHERE id = md5('P')::uuid" 2>/dev/null | grep -q 1; then
  echo "== Base $DB absente : generation par 30_perf.sh (quelques minutes)"
  bash "$HERE/30_perf.sh" "$DB"
fi
if ! psql -X -At -d "$DB" -c "SELECT 1 FROM pg_proc WHERE proname = 'fn_report_sales'" | grep -q 1; then
  echo "== Application de V10 sur $DB"
  psql -X -v ON_ERROR_STOP=1 -q -1 -d "$DB" -f "$HERE/../migrations/V10__reports.sql"
fi

echo "== Volume complementaire (retours, depenses, caisse, alertes de stock)"
"${PSQL[@]}" <<'SQL'
SET session_replication_role = replica;
DO $$
BEGIN
  IF EXISTS (SELECT 1 FROM sales_returns WHERE store_id = test.id('P')) THEN RETURN; END IF;
  -- 6 000 retours valides (1 ligne, remis en stock) repartis sur l'annee
  INSERT INTO sales_returns(id,store_id,sale_id,return_number,returned_at,status,created_by,validated_by,validated_at)
    SELECT test.id('ret'||n),test.id('P'),test.id('v'||n),'RC-'||n,s.sale_date + interval '1 day','VALIDATED',
           test.id('Pu'),test.id('Pu'),s.sale_date + interval '1 day'
      FROM generate_series(50, 300000, 50) n JOIN sales s ON s.id = test.id('v'||n);
  INSERT INTO sales_return_items(store_id,sales_return_id,sale_item_id,sale_id,quantity,base_quantity,refund_amount,restock)
    SELECT test.id('P'),test.id('ret'||n),test.id('vi'||n||'-1'),test.id('v'||n),1,1,650,true
      FROM generate_series(50, 300000, 50) n;
  -- 12 depenses par jour (365 jours), 8 categories, boutiques 1 a 10 ou generales
  INSERT INTO expense_categories(id,store_id,code,name)
    SELECT test.id('ec'||i),test.id('P'),'EC'||i,'Categorie depense '||i FROM generate_series(1,8) i;
  INSERT INTO payments(id,store_id,direction,payment_number,payment_date,amount,payment_method,created_by)
    SELECT test.id('epay'||n),test.id('P'),'OUT','PD-'||n,now() - (n%365)*interval '1 day',1000 + n%9000,'CASH',test.id('Pu')
      FROM generate_series(1,4380) n;
  INSERT INTO expenses(store_id,store_location_id,expense_category_id,expense_number,expense_date,description,amount,payment_id,created_by)
    SELECT test.id('P'),CASE WHEN n%11 = 0 THEN NULL ELSE test.id('PV'||(n%10+1)) END,test.id('ec'||(n%8+1)),'D-'||n,
           now() - (n%365)*interval '1 day','Depense '||n,1000 + n%9000,test.id('epay'||n),test.id('Pu')
      FROM generate_series(1,4380) n;
  -- 300 000 mouvements de caisse (un par vente especes ou non) dans les 10 sessions ouvertes
  INSERT INTO cash_movements(store_id,cash_session_id,movement_type,direction,amount,occurred_at)
    SELECT test.id('P'),test.id('S'||(n%10+1)),'SALE','IN',3900,now() - (n%365)*interval '1 day'
      FROM generate_series(1,300000) n;
  -- 2 000 produits dont le minimum depasse le stock : alertes FAIBLE ; 200 en rupture
  UPDATE products SET minimum_stock = 1000000 WHERE id IN (SELECT test.id('p'||i) FROM generate_series(1,2000) i);
END $$;
SET session_replication_role = origin;
ANALYZE;
SQL
"${PSQL[@]}" -At -c "SELECT format('   %s ventes, %s lignes, %s retours, %s depenses, %s mouvements de caisse, taille %s',
  (SELECT count(*) FROM sales),(SELECT count(*) FROM sale_items),(SELECT count(*) FROM sales_returns),
  (SELECT count(*) FROM expenses),(SELECT count(*) FROM cash_movements),pg_size_pretty(pg_database_size(current_database())))"

bench() {  # $1 libelle, $2 requete ; mediane de 5 executions, cache chaud
  local times=()
  for i in 1 2 3 4 5; do
    times+=("$("${PSQL[@]}" -At -c "SET TIME ZONE 'Africa/Ouagadougou'" -c "EXPLAIN (ANALYZE, FORMAT JSON) $2" | python3 -c 'import json,sys; print(json.load(sys.stdin)[0]["Execution Time"])')")
  done
  local m; m="$(printf '%s\n' "${times[@]}" | sort -g | sed -n 3p)"
  TOTAL=$(python3 -c "print($TOTAL + $m)")
  printf '   %-66s %8.2f ms\n' "$1" "$m"
}
P="test.id('P')"
M="date_trunc('month', now())"
D30="date_trunc('day', now()) - interval '29 days'"
END="date_trunc('day', now()) + interval '1 day'"
PV="ARRAY[test.id('PV3')]"

dashboard() {  # $1 titre, $2 boutiques (NULL = toutes)
  local L="$2"
  echo "== $1"
  TOTAL=0
  bench "Ventes par jour, 30 derniers jours (jour, semaine, mois, graphique)" "SELECT * FROM fn_report_sales($P, $L, NULL, least($M, $D30), $END, 'day')"
  bench "5 meilleures ventes du mois"                    "SELECT * FROM fn_report_products($P, $L, NULL, $M, $END) ORDER BY revenue DESC LIMIT 5"
  bench "Ruptures et stocks faibles"                     "SELECT a.*, count(*) OVER () FROM fn_report_stock_alerts($P, CASE WHEN $L IS NULL THEN NULL ELSE ARRAY[test.id('D3')] END) a ORDER BY (alert = 'RUPTURE') DESC, sold_30d DESC, lower(product_name)"
  bench "Dettes clients : total et 5 plus gros (une requete)"  "WITH b AS MATERIALIZED (SELECT customer_id AS id, name, outstanding FROM v_customer_balance WHERE store_id = $P AND outstanding > 0), t AS (SELECT sum(outstanding), count(*) FROM b), top AS (SELECT * FROM b ORDER BY outstanding DESC, name LIMIT 5) SELECT t.*, top.*, (SELECT min(s.sale_date) FROM sales s WHERE s.customer_id = top.id AND s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED') AND s.total_amount > s.amount_paid), (SELECT max(p.payment_date) FROM payments p WHERE p.customer_id = top.id AND p.direction = 'IN' AND p.status = 'CONFIRMED') FROM t LEFT JOIN top ON true"
  bench "Dettes fournisseurs : total"                    "SELECT COALESCE(sum(outstanding), 0), count(*) FROM v_supplier_balance WHERE store_id = $P AND outstanding > 0"
  bench "Etat des caisses"                               "SELECT * FROM fn_report_cash_registers($P, $L)"
  bench "Paiements du jour par moyen"                    "SELECT * FROM fn_report_payments($P, $L, date_trunc('day', now()), $END)"
  bench "Depenses du mois par categorie"                 "SELECT * FROM fn_report_expenses($P, $L, $M, $END)"
  printf '   %-66s %8.2f ms\n' "TOTAL tableau de bord" "$TOTAL"
}
dashboard "Tableau de bord, entreprise entiere (10 boutiques, 300 000 ventes par an)" "NULL"
dashboard "Tableau de bord d'une boutique (filtre boutique, 30 000 ventes par an)" "$PV"

echo "== Rapports detailles (entreprise entiere sauf mention)"
TOTAL=0
bench "Ventes d'une annee par mois (300 000 ventes)"   "SELECT * FROM fn_report_sales($P, NULL, NULL, now() - interval '1 year', $END, 'month')"
bench "Ventes d'un mois par jour, une boutique"        "SELECT * FROM fn_report_sales($P, $PV, NULL, $M, $END, 'day')"
bench "Produits d'un mois, classes par marge (200)"    "SELECT * FROM fn_report_products($P, NULL, NULL, $M, $END) ORDER BY margin DESC LIMIT 200"
bench "Produits d'une annee, export complet"           "SELECT * FROM fn_report_products($P, NULL, NULL, now() - interval '1 year', $END)"
bench "Ruptures d'un depot"                            "SELECT * FROM fn_report_stock_alerts($P, ARRAY[test.id('D3')])"
bench "Caisse d'un mois : mouvements par type"         "SELECT * FROM fn_report_cash_movements($P, NULL, $M, $END)"
bench "Paiements d'un mois par moyen, une boutique"    "SELECT * FROM fn_report_payments($P, $PV, $M, $END)"
bench "Depenses d'une annee par categorie"             "SELECT * FROM fn_report_expenses($P, NULL, now() - interval '1 year', $END)"
