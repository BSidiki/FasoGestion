-- FasoGestion - V10 : rapports et tableau de bord (lecture seule)
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
--
-- Les calculs des rapports sont ici, en SQL, pour que l'application, les tests du pack et la mesure de
-- performance (tests/31_perf_rapports.sh) executent exactement les memes requetes.
-- Toutes les fonctions sont en LECTURE SEULE et SECURITY INVOKER : elles lisent avec les droits SELECT
-- du role applicatif et ne contournent aucune regle. Elles ne verifient pas la licence : consulter et
-- exporter restent permis avec une licence expiree (politique V6).
--
-- Parametres communs :
--   p_store   entreprise (toujours filtre : isolement entre entreprises)
--   p_locs    boutiques retenues (store_locations), NULL = toutes
--   p_depots  depots retenus (stock_locations), NULL = tous
--   p_from / p_to  periode [p_from, p_to[ (fuseau de la session : Africa/Ouagadougou cote application)
--
-- Definitions :
--   ventes retenues = statut VALIDATED, PARTIALLY_RETURNED ou RETURNED (brouillons et annulees exclues),
--                     comptees a leur date (sale_date) ;
--   chiffre d'affaires (CA) = total TTC apres remises ; retours = avoirs des retours VALIDES, comptes a la
--                     date du retour (returned_at) ; CA net = CA - retours ;
--   cout des ventes = quantite (unite de base) x CUMP fige sur la ligne a la validation
--                     (sale_items.cost_unit_price_snapshot) ; un retour remis en stock retire son cout ;
--   marge = CA net - cout net. Produits non suivis en stock (services) : cout 0.
-- V1 a V9 inchangees. Aucun nouveau code d'erreur.

-- ---------------------------------------------------------------------------
-- 1. Index pour les periodes
-- ---------------------------------------------------------------------------
CREATE INDEX ix_sales_returns_store_date ON sales_returns(store_id, returned_at) WHERE status = 'VALIDATED';
CREATE INDEX ix_cash_movements_store_date ON cash_movements(store_id, occurred_at);
CREATE INDEX ix_stock_balances_store_location ON stock_balances(store_id, stock_location_id);
-- Lignes de vente lues sans toucher la table (index-only) : cout, CA et quantites par periode.
-- Mesure sur 300 000 ventes (tests/31_perf_rapports.sh) : ventes par jour sur 45 jours 450 -> 110 ms.
CREATE INDEX ix_sale_items_report ON sale_items(sale_id)
  INCLUDE (product_id, base_quantity, cost_unit_price_snapshot, line_total);
-- Montants alloues par paiement (index-only) : accelere v_customer_balance / v_supplier_balance (V8)
-- sans les modifier : encours de 5 000 clients 900 -> 400 ms.
CREATE INDEX ix_payment_allocations_payment_amount ON payment_allocations(payment_id) INCLUDE (allocated_amount);

-- ---------------------------------------------------------------------------
-- 2. Ventes par periode
-- ---------------------------------------------------------------------------
-- p_bucket : 'day', 'week' (lundi), 'month' ou 'all' (une seule ligne, period_start = p_from).
-- Les periodes sans vente ni retour n'apparaissent pas.
CREATE FUNCTION fn_report_sales(p_store UUID, p_locs UUID[], p_depots UUID[], p_from TIMESTAMPTZ,
                                p_to TIMESTAMPTZ, p_bucket TEXT)
RETURNS TABLE(period_start TIMESTAMPTZ, sales_count BIGINT, gross_amount NUMERIC, discount_amount NUMERIC,
              revenue NUMERIC, returns_amount NUMERIC, net_revenue NUMERIC, cost NUMERIC, net_cost NUMERIC,
              margin NUMERIC, amount_paid NUMERIC, credit_amount NUMERIC)
LANGUAGE sql STABLE AS $$
  WITH s AS (
    SELECT CASE WHEN p_bucket = 'all' THEN p_from ELSE date_trunc(p_bucket, s.sale_date) END AS b,
           s.id, s.subtotal, s.discount_amount, s.total_amount, s.amount_paid
      FROM sales s
     WHERE s.store_id = p_store AND s.sale_date >= p_from AND s.sale_date < p_to
       AND s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
       AND (p_locs IS NULL OR s.store_location_id = ANY(p_locs))
       AND (p_depots IS NULL OR s.stock_location_id = ANY(p_depots))
  ), sa AS (
    SELECT b, count(*) AS n, sum(subtotal) AS gross, sum(discount_amount) AS disc, sum(total_amount) AS rev,
           sum(amount_paid) AS paid
      FROM s GROUP BY b
  ), sc AS (
    SELECT s.b, sum(round(si.base_quantity * si.cost_unit_price_snapshot, 2)) AS cost
      FROM s JOIN sale_items si ON si.sale_id = s.id
     GROUP BY s.b
  ), r AS (
    SELECT CASE WHEN p_bucket = 'all' THEN p_from ELSE date_trunc(p_bucket, r.returned_at) END AS b,
           sum(ri.refund_amount) AS refunds,
           sum(round(ri.base_quantity * si.cost_unit_price_snapshot, 2)) FILTER (WHERE ri.restock) AS rcost
      FROM sales_returns r
      JOIN sales s ON s.id = r.sale_id
      JOIN sales_return_items ri ON ri.sales_return_id = r.id
      JOIN sale_items si ON si.id = ri.sale_item_id
     WHERE r.store_id = p_store AND r.status = 'VALIDATED' AND r.returned_at >= p_from AND r.returned_at < p_to
       AND (p_locs IS NULL OR s.store_location_id = ANY(p_locs))
       AND (p_depots IS NULL OR s.stock_location_id = ANY(p_depots))
     GROUP BY 1
  )
  SELECT k.b, COALESCE(sa.n, 0), COALESCE(sa.gross, 0), COALESCE(sa.disc, 0), COALESCE(sa.rev, 0),
         COALESCE(r.refunds, 0), COALESCE(sa.rev, 0) - COALESCE(r.refunds, 0),
         COALESCE(sc.cost, 0), COALESCE(sc.cost, 0) - COALESCE(r.rcost, 0),
         (COALESCE(sa.rev, 0) - COALESCE(r.refunds, 0)) - (COALESCE(sc.cost, 0) - COALESCE(r.rcost, 0)),
         COALESCE(sa.paid, 0), COALESCE(sa.rev, 0) - COALESCE(sa.paid, 0)
    FROM (SELECT b FROM sa UNION SELECT b FROM r) k
    LEFT JOIN sa ON sa.b = k.b
    LEFT JOIN sc ON sc.b = k.b
    LEFT JOIN r ON r.b = k.b
   ORDER BY k.b
$$;

-- ---------------------------------------------------------------------------
-- 3. Ventes par produit (meilleures ventes, marges par produit)
-- ---------------------------------------------------------------------------
-- quantity = quantite vendue en unite de base, moins les retours de la periode ;
-- revenue = montant des lignes apres remise de pied (repartie au prorata), moins les avoirs.
CREATE FUNCTION fn_report_products(p_store UUID, p_locs UUID[], p_depots UUID[], p_from TIMESTAMPTZ,
                                   p_to TIMESTAMPTZ)
RETURNS TABLE(product_id UUID, product_name TEXT, reference TEXT, unit_symbol TEXT, category_name TEXT,
              quantity NUMERIC, revenue NUMERIC, cost NUMERIC, margin NUMERIC, sales_count BIGINT)
LANGUAGE sql STABLE AS $$
  WITH sold AS (
    SELECT si.product_id, sum(si.base_quantity) AS qty,
           sum(CASE WHEN s.subtotal > 0 THEN si.line_total * s.total_amount / s.subtotal ELSE 0 END) AS rev,
           sum(round(si.base_quantity * si.cost_unit_price_snapshot, 2)) AS cost,
           count(DISTINCT s.id) AS n
      FROM sales s JOIN sale_items si ON si.sale_id = s.id
     WHERE s.store_id = p_store AND s.sale_date >= p_from AND s.sale_date < p_to
       AND s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
       AND (p_locs IS NULL OR s.store_location_id = ANY(p_locs))
       AND (p_depots IS NULL OR s.stock_location_id = ANY(p_depots))
     GROUP BY si.product_id
  ), ret AS (
    SELECT si.product_id, sum(ri.base_quantity) AS qty, sum(ri.refund_amount) AS refunds,
           COALESCE(sum(round(ri.base_quantity * si.cost_unit_price_snapshot, 2)) FILTER (WHERE ri.restock), 0) AS rcost
      FROM sales_returns r
      JOIN sales s ON s.id = r.sale_id
      JOIN sales_return_items ri ON ri.sales_return_id = r.id
      JOIN sale_items si ON si.id = ri.sale_item_id
     WHERE r.store_id = p_store AND r.status = 'VALIDATED' AND r.returned_at >= p_from AND r.returned_at < p_to
       AND (p_locs IS NULL OR s.store_location_id = ANY(p_locs))
       AND (p_depots IS NULL OR s.stock_location_id = ANY(p_depots))
     GROUP BY si.product_id
  ), k AS (
    SELECT product_id FROM sold UNION SELECT product_id FROM ret
  )
  SELECT p.id, p.name::text, p.reference::text, u.symbol::text, c.name::text,
         COALESCE(sold.qty, 0) - COALESCE(ret.qty, 0),
         round(COALESCE(sold.rev, 0) - COALESCE(ret.refunds, 0), 2),
         COALESCE(sold.cost, 0) - COALESCE(ret.rcost, 0),
         round(COALESCE(sold.rev, 0) - COALESCE(ret.refunds, 0), 2) - (COALESCE(sold.cost, 0) - COALESCE(ret.rcost, 0)),
         COALESCE(sold.n, 0)
    FROM k
    JOIN products p ON p.id = k.product_id AND p.store_id = p_store
    JOIN units u ON u.id = p.base_unit_id
    LEFT JOIN categories c ON c.id = p.category_id
    LEFT JOIN sold ON sold.product_id = k.product_id
    LEFT JOIN ret ON ret.product_id = k.product_id
$$;

-- ---------------------------------------------------------------------------
-- 4. Ruptures et stocks faibles
-- ---------------------------------------------------------------------------
-- Produits actifs suivis en stock : RUPTURE si quantite <= 0, FAIBLE si quantite <= stock minimum.
-- Un produit qui n'a encore aucun solde dans aucun depot (jamais recu) est en RUPTURE, sans depot.
-- sold_30d = quantite vendue sur les 30 derniers jours dans ce depot (aide a commander).
CREATE FUNCTION fn_report_stock_alerts(p_store UUID, p_depots UUID[])
RETURNS TABLE(product_id UUID, product_name TEXT, reference TEXT, unit_symbol TEXT, stock_location_id UUID,
              stock_location_name TEXT, quantity_on_hand NUMERIC, minimum_stock NUMERIC, average_unit_cost NUMERIC,
              alert TEXT, sold_30d NUMERIC)
LANGUAGE sql STABLE AS $$
  WITH b AS (
    SELECT sb.product_id, sb.stock_location_id, sb.quantity_on_hand, sb.average_unit_cost
      FROM stock_balances sb
     WHERE sb.store_id = p_store AND (p_depots IS NULL OR sb.stock_location_id = ANY(p_depots))
  ), alerts AS (
    SELECT p.id AS product_id, b.stock_location_id, b.quantity_on_hand, b.average_unit_cost, p.minimum_stock
      FROM b JOIN products p ON p.id = b.product_id
     WHERE p.active AND p.track_stock AND b.quantity_on_hand <= p.minimum_stock
    UNION ALL
    SELECT p.id, NULL, 0, 0, p.minimum_stock
      FROM products p
     WHERE p.store_id = p_store AND p.active AND p.track_stock
       AND NOT EXISTS (SELECT 1 FROM stock_balances x WHERE x.store_id = p_store AND x.product_id = p.id)
  ), sold AS (
    SELECT si.product_id, s.stock_location_id, sum(si.base_quantity) AS qty
      FROM sales s JOIN sale_items si ON si.sale_id = s.id
     WHERE s.store_id = p_store AND s.sale_date >= now() - interval '30 days'
       AND s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
       AND (p_depots IS NULL OR s.stock_location_id = ANY(p_depots))
       AND si.product_id IN (SELECT a.product_id FROM alerts a)
     GROUP BY si.product_id, s.stock_location_id
  )
  SELECT a.product_id, p.name::text, p.reference::text, u.symbol::text, a.stock_location_id, sl.name::text,
         a.quantity_on_hand, a.minimum_stock, a.average_unit_cost,
         CASE WHEN a.quantity_on_hand <= 0 THEN 'RUPTURE' ELSE 'FAIBLE' END,
         COALESCE(sold.qty, 0)
    FROM alerts a
    JOIN products p ON p.id = a.product_id
    JOIN units u ON u.id = p.base_unit_id
    LEFT JOIN stock_locations sl ON sl.id = a.stock_location_id
    LEFT JOIN sold ON sold.product_id = a.product_id AND sold.stock_location_id = a.stock_location_id
$$;

-- ---------------------------------------------------------------------------
-- 5. Encaissements et decaissements par moyen de paiement
-- ---------------------------------------------------------------------------
-- Paiements CONFIRMES de la periode. Avec un filtre de boutique, seuls les montants alloues a des ventes
-- (encaissements) ou des achats (decaissements, jamais rattaches a une boutique) ne peuvent etre situes :
-- on retient alors les allocations aux ventes des boutiques choisies et les depenses de ces boutiques.
CREATE FUNCTION fn_report_payments(p_store UUID, p_locs UUID[], p_from TIMESTAMPTZ, p_to TIMESTAMPTZ)
RETURNS TABLE(direction TEXT, payment_method TEXT, amount NUMERIC, payments_count BIGINT)
LANGUAGE sql STABLE AS $$
  SELECT p.direction::text, p.payment_method::text, sum(p.amount), count(*)
    FROM payments p
   WHERE p_locs IS NULL AND p.store_id = p_store AND p.status = 'CONFIRMED'
     AND p.payment_date >= p_from AND p.payment_date < p_to
   GROUP BY 1, 2
  UNION ALL
  SELECT x.direction, x.payment_method, sum(x.amount), count(DISTINCT x.id)
    FROM (SELECT p.id, 'IN'::text AS direction, p.payment_method::text AS payment_method, a.allocated_amount AS amount
            FROM payments p
            JOIN payment_allocations a ON a.payment_id = p.id
            JOIN sales s ON s.id = a.sale_id
           WHERE p_locs IS NOT NULL AND p.store_id = p_store AND p.status = 'CONFIRMED' AND p.direction = 'IN'
             AND p.payment_date >= p_from AND p.payment_date < p_to AND s.store_location_id = ANY(p_locs)
          UNION ALL
          SELECT p.id, 'OUT', p.payment_method::text, p.amount
            FROM expenses e JOIN payments p ON p.id = e.payment_id
           WHERE p_locs IS NOT NULL AND e.store_id = p_store AND e.status = 'CONFIRMED' AND p.status = 'CONFIRMED'
             AND p.payment_date >= p_from AND p.payment_date < p_to AND e.store_location_id = ANY(p_locs)) x
   GROUP BY 1, 2
$$;

-- ---------------------------------------------------------------------------
-- 6. Depenses par categorie
-- ---------------------------------------------------------------------------
-- Avec un filtre de boutique, les depenses generales (sans boutique) ne sont pas comptees.
CREATE FUNCTION fn_report_expenses(p_store UUID, p_locs UUID[], p_from TIMESTAMPTZ, p_to TIMESTAMPTZ)
RETURNS TABLE(expense_category_id UUID, category_name TEXT, amount NUMERIC, expenses_count BIGINT)
LANGUAGE sql STABLE AS $$
  SELECT c.id, c.name::text, sum(e.amount), count(*)
    FROM expenses e JOIN expense_categories c ON c.id = e.expense_category_id
   WHERE e.store_id = p_store AND e.status = 'CONFIRMED'
     AND e.expense_date >= p_from AND e.expense_date < p_to
     AND (p_locs IS NULL OR e.store_location_id = ANY(p_locs))
   GROUP BY c.id, c.name
$$;

-- ---------------------------------------------------------------------------
-- 7. Caisse : mouvements de la periode par type, et etat de chaque caisse
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_report_cash_movements(p_store UUID, p_locs UUID[], p_from TIMESTAMPTZ, p_to TIMESTAMPTZ)
RETURNS TABLE(cash_register_id UUID, movement_type TEXT, direction TEXT, amount NUMERIC, movements_count BIGINT)
LANGUAGE sql STABLE AS $$
  SELECT cs.cash_register_id, m.movement_type::text, m.direction::text, sum(m.amount), count(*)
    FROM cash_movements m
    JOIN cash_sessions cs ON cs.id = m.cash_session_id
    JOIN cash_registers cr ON cr.id = cs.cash_register_id
   WHERE m.store_id = p_store AND m.occurred_at >= p_from AND m.occurred_at < p_to
     AND (p_locs IS NULL OR cr.store_location_id = ANY(p_locs))
   GROUP BY 1, 2, 3
$$;

-- Etat de chaque caisse : session ouverte (especes attendues) et derniere cloture (ecart).
CREATE FUNCTION fn_report_cash_registers(p_store UUID, p_locs UUID[])
RETURNS TABLE(cash_register_id UUID, register_name TEXT, store_location_id UUID, store_location_name TEXT,
              active BOOLEAN, open_session_id UUID, opened_at TIMESTAMPTZ, opening_amount NUMERIC,
              cash_in NUMERIC, cash_out NUMERIC, expected_cash NUMERIC, last_closed_at TIMESTAMPTZ,
              last_difference NUMERIC)
LANGUAGE sql STABLE AS $$
  SELECT cr.id, cr.name::text, cr.store_location_id, sl.name::text, cr.active,
         o.id, o.opened_at, o.opening_amount, t.cash_in, t.cash_out, t.expected_cash,
         lc.closed_at, lc.difference_amount
    FROM cash_registers cr
    JOIN store_locations sl ON sl.id = cr.store_location_id
    LEFT JOIN cash_sessions o ON o.cash_register_id = cr.id AND o.status = 'OPEN'
    LEFT JOIN v_cash_session_totals t ON t.cash_session_id = o.id
    LEFT JOIN LATERAL (SELECT c.closed_at, c.difference_amount FROM cash_sessions c
                        WHERE c.cash_register_id = cr.id AND c.status = 'CLOSED'
                        ORDER BY c.closed_at DESC LIMIT 1) lc ON true
   WHERE cr.store_id = p_store AND (p_locs IS NULL OR cr.store_location_id = ANY(p_locs))
$$;

-- ---------------------------------------------------------------------------
-- 8. Droits : lecture seule pour le role applicatif
-- ---------------------------------------------------------------------------
REVOKE EXECUTE ON FUNCTION
  fn_report_sales(UUID, UUID[], UUID[], TIMESTAMPTZ, TIMESTAMPTZ, TEXT),
  fn_report_products(UUID, UUID[], UUID[], TIMESTAMPTZ, TIMESTAMPTZ),
  fn_report_stock_alerts(UUID, UUID[]),
  fn_report_payments(UUID, UUID[], TIMESTAMPTZ, TIMESTAMPTZ),
  fn_report_expenses(UUID, UUID[], TIMESTAMPTZ, TIMESTAMPTZ),
  fn_report_cash_movements(UUID, UUID[], TIMESTAMPTZ, TIMESTAMPTZ),
  fn_report_cash_registers(UUID, UUID[])
FROM PUBLIC;
GRANT EXECUTE ON FUNCTION
  fn_report_sales(UUID, UUID[], UUID[], TIMESTAMPTZ, TIMESTAMPTZ, TEXT),
  fn_report_products(UUID, UUID[], UUID[], TIMESTAMPTZ, TIMESTAMPTZ),
  fn_report_stock_alerts(UUID, UUID[]),
  fn_report_payments(UUID, UUID[], TIMESTAMPTZ, TIMESTAMPTZ),
  fn_report_expenses(UUID, UUID[], TIMESTAMPTZ, TIMESTAMPTZ),
  fn_report_cash_movements(UUID, UUID[], TIMESTAMPTZ, TIMESTAMPTZ),
  fn_report_cash_registers(UUID, UUID[])
TO fasogestion_app;
