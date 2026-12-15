-- FasoGestion - V4 : regles metier en base (CUMP, validations concurrentes, retours partiels)
--
-- Principe : les documents (ventes, receptions, retours, transferts, inventaires) sont saisis
-- en DRAFT par l'application, puis valides UNIQUEMENT via les fonctions fn_validate_*.
-- Ces fonctions :
--   * verrouillent le document (SELECT ... FOR UPDATE) => une double validation simultanee echoue proprement ;
--   * verrouillent les soldes de stock dans un ordre deterministe (depot, produit) => pas d'interblocage
--     entre deux ventes concurrentes portant sur les memes produits dans un ordre different ;
--   * refusent tout stock negatif (verification + CHECK quantity_on_hand >= 0) ;
--   * appliquent le CUMP (cout unitaire moyen pondere) par depot et par produit, en unite de base.
--
-- Codes d'erreur metier (SQLSTATE) renvoyes a l'application :
--   FG001 stock insuffisant           FG002 statut de document incompatible
--   FG003 quantite / montant depasse  FG004 incoherence de rattachement (boutique, depot, client...)
--   FG005 document vide ou totaux incoherents   FG006 modification interdite
--   FG007 vente a credit sans client (controle en fin de transaction)
--
-- Regles CUMP retenues :
--   Entree (achat, retour client, transfert entrant, stock initial) :
--       CUMP = (Q_avant * CUMP_avant + Q_entree * cout_entree) / (Q_avant + Q_entree)
--       Si Q_avant = 0 : CUMP = cout_entree.
--   Sortie (vente, transfert sortant, perte, ajustement negatif) : valorisee au CUMP courant,
--       le CUMP ne change pas. Quand le stock tombe a 0 le dernier CUMP est conserve.
--   Cout d'entree d'un achat = cout net d'un conditionnement / facteur de conversion.
--   Retour client : reintegre au cout fige sur la ligne de vente (cost_unit_price_snapshot).
--   Transfert : sort au CUMP du depot source, entre a ce meme cout dans le depot destination.
--   Ajustement d'inventaire positif : valorise au CUMP courant (CUMP inchange).
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)

-- ---------------------------------------------------------------------------
-- 1. Conditionnements : unite de base coherente avec products.base_unit_id [C05]
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_product_units_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_base UUID;
BEGIN
  IF NEW.is_base_unit THEN
    SELECT base_unit_id INTO v_base FROM products WHERE id = NEW.product_id;
    IF v_base IS DISTINCT FROM NEW.unit_id THEN
      RAISE EXCEPTION 'Le conditionnement de base doit utiliser l''unite de base du produit'
        USING ERRCODE = 'FG004';
    END IF;
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER product_units_check BEFORE INSERT OR UPDATE ON product_units
  FOR EACH ROW EXECUTE FUNCTION trg_product_units_check();

CREATE FUNCTION trg_products_base_unit_check() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.base_unit_id IS DISTINCT FROM OLD.base_unit_id AND EXISTS (
       SELECT 1 FROM product_units WHERE product_id = NEW.id AND is_base_unit AND unit_id <> NEW.base_unit_id) THEN
    RAISE EXCEPTION 'Changer l''unite de base exige de modifier d''abord le conditionnement de base'
      USING ERRCODE = 'FG004';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER products_base_unit_check BEFORE UPDATE OF base_unit_id ON products
  FOR EACH ROW EXECUTE FUNCTION trg_products_base_unit_check();

-- ---------------------------------------------------------------------------
-- 2. Lignes de documents : calcul des quantites de base et gel apres validation [C10]
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_sale_items_before() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_status TEXT; v_factor NUMERIC; v_active BOOLEAN;
BEGIN
  SELECT status INTO v_status FROM sales WHERE id = COALESCE(NEW.sale_id, OLD.sale_id);
  IF TG_OP = 'DELETE' THEN
    IF v_status <> 'DRAFT' THEN
      RAISE EXCEPTION 'Ligne d''une vente % non modifiable', v_status USING ERRCODE = 'FG006';
    END IF;
    RETURN OLD;
  END IF;
  IF v_status <> 'DRAFT' THEN
    -- apres validation seul le cumul des retours peut evoluer (via fn_validate_sales_return)
    IF TG_OP = 'INSERT' OR (to_jsonb(NEW) - 'returned_quantity') <> (to_jsonb(OLD) - 'returned_quantity') THEN
      RAISE EXCEPTION 'Ligne d''une vente % non modifiable', v_status USING ERRCODE = 'FG006';
    END IF;
    RETURN NEW;
  END IF;
  SELECT conversion_factor, active INTO v_factor, v_active FROM product_units WHERE id = NEW.product_unit_id;
  IF TG_OP = 'INSERT' AND NOT COALESCE(v_active, FALSE) THEN
    RAISE EXCEPTION 'Conditionnement inactif ou inconnu' USING ERRCODE = 'FG004';
  END IF;
  IF TG_OP = 'INSERT' OR NEW.product_unit_id IS DISTINCT FROM OLD.product_unit_id THEN
    NEW.conversion_factor_snapshot := v_factor;
  END IF;
  NEW.base_quantity := round(NEW.quantity * NEW.conversion_factor_snapshot, 3);
  NEW.returned_quantity := 0;
  NEW.cost_unit_price_snapshot := COALESCE(NEW.cost_unit_price_snapshot, 0);
  RETURN NEW;
END $$;
CREATE TRIGGER sale_items_before BEFORE INSERT OR UPDATE OR DELETE ON sale_items
  FOR EACH ROW EXECUTE FUNCTION trg_sale_items_before();

CREATE FUNCTION trg_purchase_items_before() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_status TEXT; v_factor NUMERIC; v_active BOOLEAN;
BEGIN
  SELECT status INTO v_status FROM purchases WHERE id = COALESCE(NEW.purchase_id, OLD.purchase_id);
  IF TG_OP = 'DELETE' THEN
    IF v_status <> 'DRAFT' THEN
      RAISE EXCEPTION 'Ligne d''un achat % non modifiable', v_status USING ERRCODE = 'FG006';
    END IF;
    RETURN OLD;
  END IF;
  IF v_status <> 'DRAFT' THEN
    IF TG_OP = 'INSERT' OR (to_jsonb(NEW) - 'received_quantity') <> (to_jsonb(OLD) - 'received_quantity') THEN
      RAISE EXCEPTION 'Ligne d''un achat % non modifiable', v_status USING ERRCODE = 'FG006';
    END IF;
    RETURN NEW;
  END IF;
  SELECT conversion_factor, active INTO v_factor, v_active FROM product_units WHERE id = NEW.product_unit_id;
  IF TG_OP = 'INSERT' AND NOT COALESCE(v_active, FALSE) THEN
    RAISE EXCEPTION 'Conditionnement inactif ou inconnu' USING ERRCODE = 'FG004';
  END IF;
  IF TG_OP = 'INSERT' OR NEW.product_unit_id IS DISTINCT FROM OLD.product_unit_id THEN
    NEW.conversion_factor_snapshot := v_factor;
  END IF;
  NEW.base_quantity := round(NEW.quantity * NEW.conversion_factor_snapshot, 3);
  NEW.received_quantity := 0;
  RETURN NEW;
END $$;
CREATE TRIGGER purchase_items_before BEFORE INSERT OR UPDATE OR DELETE ON purchase_items
  FOR EACH ROW EXECUTE FUNCTION trg_purchase_items_before();

CREATE FUNCTION trg_goods_receipt_items_before() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_status TEXT; pi RECORD;
BEGIN
  SELECT status INTO v_status FROM goods_receipts WHERE id = COALESCE(NEW.goods_receipt_id, OLD.goods_receipt_id);
  IF v_status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Reception % non modifiable', v_status USING ERRCODE = 'FG006';
  END IF;
  IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
  SELECT purchase_id, conversion_factor_snapshot, quantity, line_total INTO pi
    FROM purchase_items WHERE id = NEW.purchase_item_id;
  NEW.purchase_id := COALESCE(NEW.purchase_id, pi.purchase_id);
  NEW.base_quantity := round(NEW.quantity_received * pi.conversion_factor_snapshot, 3);
  -- cout par defaut = cout net (remise de ligne deduite) d'un conditionnement
  NEW.unit_cost := COALESCE(NEW.unit_cost, round(pi.line_total / pi.quantity, 2));
  RETURN NEW;
END $$;
CREATE TRIGGER goods_receipt_items_before BEFORE INSERT OR UPDATE OR DELETE ON goods_receipt_items
  FOR EACH ROW EXECUTE FUNCTION trg_goods_receipt_items_before();

CREATE FUNCTION trg_sales_return_items_before() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_status TEXT; v_sale UUID; v_factor NUMERIC;
BEGIN
  SELECT status, sale_id INTO v_status, v_sale FROM sales_returns
   WHERE id = COALESCE(NEW.sales_return_id, OLD.sales_return_id);
  IF v_status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Retour % non modifiable', v_status USING ERRCODE = 'FG006';
  END IF;
  IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
  NEW.sale_id := COALESCE(NEW.sale_id, v_sale);
  SELECT conversion_factor_snapshot INTO v_factor FROM sale_items WHERE id = NEW.sale_item_id;
  NEW.base_quantity := round(NEW.quantity * v_factor, 3);
  RETURN NEW;
END $$;
CREATE TRIGGER sales_return_items_before BEFORE INSERT OR UPDATE OR DELETE ON sales_return_items
  FOR EACH ROW EXECUTE FUNCTION trg_sales_return_items_before();

-- Journal des mouvements en ajout seul [C15]
CREATE FUNCTION trg_stock_movements_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'Le journal des mouvements de stock est en ajout seul (utiliser un mouvement REVERSAL)'
    USING ERRCODE = 'FG006';
END $$;
CREATE TRIGGER stock_movements_immutable BEFORE UPDATE OR DELETE ON stock_movements
  FOR EACH ROW EXECUTE FUNCTION trg_stock_movements_immutable();

-- ---------------------------------------------------------------------------
-- 3. Numerotation concurrente des documents [C06]
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_next_document_number(p_store UUID, p_type TEXT, p_prefix TEXT,
                                        p_date DATE DEFAULT current_date)
RETURNS TEXT LANGUAGE plpgsql AS $$
DECLARE v_period TEXT := to_char(p_date, 'YYYY'); v_n BIGINT;
BEGIN
  INSERT INTO document_sequences(store_id, document_type, period_key, last_value)
  VALUES (p_store, p_type, v_period, 1)
  ON CONFLICT (store_id, document_type, period_key)
  DO UPDATE SET last_value = document_sequences.last_value + 1
  RETURNING last_value INTO v_n;
  RETURN p_prefix || '-' || v_period || '-' || lpad(v_n::text, 6, '0');
END $$;

-- ---------------------------------------------------------------------------
-- 4. Moteur de stock et CUMP [C12] [C14]
-- ---------------------------------------------------------------------------
-- Cree si besoin puis verrouille, dans un ordre deterministe, les soldes (depot, produit).
CREATE FUNCTION fn_stock_lock_balances(p_store UUID, p_locations UUID[], p_products UUID[])
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO stock_balances(store_id, stock_location_id, product_id)
  SELECT p_store, l, p FROM unnest(p_locations, p_products) AS t(l, p)
  GROUP BY l, p ORDER BY l, p
  ON CONFLICT (store_id, stock_location_id, product_id) DO NOTHING;

  PERFORM 1 FROM stock_balances b
   WHERE b.store_id = p_store
     AND (b.stock_location_id, b.product_id) IN (SELECT l, p FROM unnest(p_locations, p_products) AS t(l, p))
   ORDER BY b.stock_location_id, b.product_id
   FOR UPDATE;
END $$;

-- Applique un mouvement et met a jour le solde + CUMP. Renvoie le cout unitaire retenu.
-- p_unit_cost : cout d'entree (unite de base). Ignore pour les sorties (CUMP courant).
CREATE FUNCTION fn_stock_apply(
  p_store UUID, p_location UUID, p_product UUID, p_type TEXT,
  p_delta NUMERIC, p_unit_cost NUMERIC DEFAULT NULL, p_user UUID DEFAULT NULL,
  p_goods_receipt_item UUID DEFAULT NULL, p_sale_item UUID DEFAULT NULL,
  p_sales_return_item UUID DEFAULT NULL, p_inventory_count_item UUID DEFAULT NULL,
  p_stock_transfer_item UUID DEFAULT NULL, p_note TEXT DEFAULT NULL)
RETURNS NUMERIC LANGUAGE plpgsql AS $$
DECLARE b stock_balances%ROWTYPE; v_cost NUMERIC(18,6); v_avg NUMERIC(18,6); v_qty NUMERIC(15,3);
BEGIN
  IF p_delta = 0 THEN RETURN NULL; END IF;
  SELECT * INTO b FROM stock_balances
   WHERE store_id = p_store AND stock_location_id = p_location AND product_id = p_product FOR UPDATE;
  IF NOT FOUND THEN
    PERFORM fn_stock_lock_balances(p_store, ARRAY[p_location], ARRAY[p_product]);
    SELECT * INTO b FROM stock_balances
     WHERE store_id = p_store AND stock_location_id = p_location AND product_id = p_product FOR UPDATE;
  END IF;

  v_qty := b.quantity_on_hand + p_delta;
  IF p_delta < 0 THEN
    IF v_qty < 0 THEN
      RAISE EXCEPTION 'Stock insuffisant pour le produit % (disponible %, demande %)',
        p_product, b.quantity_on_hand, -p_delta USING ERRCODE = 'FG001';
    END IF;
    v_cost := b.average_unit_cost;
    v_avg  := b.average_unit_cost;
  ELSE
    v_cost := COALESCE(p_unit_cost, b.average_unit_cost);
    IF b.quantity_on_hand <= 0 THEN
      v_avg := v_cost;
    ELSE
      v_avg := round((b.quantity_on_hand * b.average_unit_cost + p_delta * v_cost) / v_qty, 6);
    END IF;
  END IF;

  UPDATE stock_balances
     SET quantity_on_hand = v_qty, average_unit_cost = v_avg,
         version = version + 1, updated_at = now()
   WHERE id = b.id;

  INSERT INTO stock_movements(store_id, stock_location_id, product_id, movement_type,
         quantity_delta, unit_cost, total_cost, quantity_after, average_cost_after,
         goods_receipt_item_id, sale_item_id, sales_return_item_id, inventory_count_item_id,
         stock_transfer_item_id, reference_note, created_by)
  VALUES (p_store, p_location, p_product, p_type,
         p_delta, v_cost, round(abs(p_delta) * v_cost, 2), v_qty, v_avg,
         p_goods_receipt_item, p_sale_item, p_sales_return_item, p_inventory_count_item,
         p_stock_transfer_item, p_note, p_user);
  RETURN v_cost;
END $$;

-- Perimetre multi-boutiques d'un utilisateur [C02]
CREATE FUNCTION fn_check_user_location(p_store UUID, p_user UUID, p_store_location UUID)
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  IF EXISTS (SELECT 1 FROM user_store_locations WHERE store_id = p_store AND user_id = p_user)
     AND NOT EXISTS (SELECT 1 FROM user_store_locations
                      WHERE store_id = p_store AND user_id = p_user AND store_location_id = p_store_location) THEN
    RAISE EXCEPTION 'Utilisateur non autorise sur cette boutique' USING ERRCODE = 'FG004';
  END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 5. Validation d'une vente (ventes concurrentes) [C13] [C14]
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_validate_sale(p_sale UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE s sales%ROWTYPE; it RECORD; v_cost NUMERIC; v_sum NUMERIC; v_n INT;
BEGIN
  SELECT * INTO s FROM sales WHERE id = p_sale FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Vente introuvable' USING ERRCODE = 'FG005'; END IF;
  IF s.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Vente % deja %', s.sale_number, s.status USING ERRCODE = 'FG002';
  END IF;
  PERFORM fn_check_user_location(s.store_id, p_user, s.store_location_id);
  IF NOT EXISTS (SELECT 1 FROM store_locations WHERE id = s.store_location_id AND active)
     OR NOT EXISTS (SELECT 1 FROM stock_locations WHERE id = s.stock_location_id AND active) THEN
    RAISE EXCEPTION 'Boutique ou depot inactif' USING ERRCODE = 'FG004';
  END IF;

  SELECT count(*), COALESCE(sum(line_total), 0) INTO v_n, v_sum FROM sale_items WHERE sale_id = p_sale;
  IF v_n = 0 THEN RAISE EXCEPTION 'Vente sans ligne' USING ERRCODE = 'FG005'; END IF;
  IF v_sum <> s.subtotal THEN
    RAISE EXCEPTION 'Sous-total % different de la somme des lignes %', s.subtotal, v_sum USING ERRCODE = 'FG005';
  END IF;

  -- verrouillage ordonne des soldes => pas d'interblocage entre ventes concurrentes
  PERFORM fn_stock_lock_balances(s.store_id,
            array_agg(s.stock_location_id), array_agg(si.product_id))
     FROM sale_items si JOIN products p ON p.id = si.product_id
    WHERE si.sale_id = p_sale AND p.track_stock
   HAVING count(*) > 0;

  FOR it IN SELECT si.id, si.product_id, si.base_quantity, p.track_stock
              FROM sale_items si JOIN products p ON p.id = si.product_id
             WHERE si.sale_id = p_sale ORDER BY si.product_id, si.id LOOP
    IF it.track_stock THEN
      v_cost := fn_stock_apply(s.store_id, s.stock_location_id, it.product_id, 'SALE_EXIT',
                               -it.base_quantity, NULL, p_user, p_sale_item => it.id);
      UPDATE sale_items SET cost_unit_price_snapshot = v_cost WHERE id = it.id;
    END IF;
  END LOOP;

  UPDATE sales SET status = 'VALIDATED', validated_at = now(), validated_by = p_user WHERE id = p_sale;
END $$;

-- ---------------------------------------------------------------------------
-- 6. Retour client partiel ou total [C13]
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_validate_sales_return(p_return UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE r sales_returns%ROWTYPE; s sales%ROWTYPE; it RECORD; v_loc UUID; v_refunded NUMERIC;
BEGIN
  SELECT * INTO r FROM sales_returns WHERE id = p_return FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Retour introuvable' USING ERRCODE = 'FG005'; END IF;
  IF r.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Retour % deja %', r.return_number, r.status USING ERRCODE = 'FG002';
  END IF;
  -- le verrou sur la vente serialise les retours concurrents d'une meme vente
  SELECT * INTO s FROM sales WHERE id = r.sale_id FOR UPDATE;
  IF s.status NOT IN ('VALIDATED','PARTIALLY_RETURNED') THEN
    RAISE EXCEPTION 'Impossible de retourner une vente %', s.status USING ERRCODE = 'FG002';
  END IF;
  PERFORM fn_check_user_location(s.store_id, p_user, s.store_location_id);
  IF NOT EXISTS (SELECT 1 FROM sales_return_items WHERE sales_return_id = p_return) THEN
    RAISE EXCEPTION 'Retour sans ligne' USING ERRCODE = 'FG005';
  END IF;

  -- depot de reintegration : celui de la vente par defaut, sinon un depot rattache a la boutique
  v_loc := COALESCE(r.restock_stock_location_id, s.stock_location_id);
  IF NOT EXISTS (SELECT 1 FROM store_location_stock_locations
                  WHERE store_id = s.store_id AND store_location_id = s.store_location_id
                    AND stock_location_id = v_loc) THEN
    RAISE EXCEPTION 'Le depot de reintegration n''est pas rattache a la boutique de la vente'
      USING ERRCODE = 'FG004';
  END IF;

  PERFORM fn_stock_lock_balances(s.store_id, array_agg(v_loc), array_agg(si.product_id))
     FROM sales_return_items ri JOIN sale_items si ON si.id = ri.sale_item_id
     JOIN products p ON p.id = si.product_id
    WHERE ri.sales_return_id = p_return AND ri.restock AND p.track_stock
   HAVING count(*) > 0;

  FOR it IN SELECT ri.id, ri.quantity, ri.base_quantity, ri.refund_amount, ri.restock,
                   si.id AS sale_item_id, si.product_id, si.quantity AS sold, si.returned_quantity,
                   si.line_total, si.cost_unit_price_snapshot, p.track_stock
              FROM sales_return_items ri
              JOIN sale_items si ON si.id = ri.sale_item_id
              JOIN products p ON p.id = si.product_id
             WHERE ri.sales_return_id = p_return
             ORDER BY si.product_id, si.id
               FOR UPDATE OF si LOOP
    IF it.quantity > it.sold - it.returned_quantity THEN
      RAISE EXCEPTION 'Quantite retournee % superieure au reste retournable % (ligne %)',
        it.quantity, it.sold - it.returned_quantity, it.sale_item_id USING ERRCODE = 'FG003';
    END IF;
    SELECT COALESCE(sum(x.refund_amount), 0) INTO v_refunded
      FROM sales_return_items x JOIN sales_returns y ON y.id = x.sales_return_id
     WHERE x.sale_item_id = it.sale_item_id AND y.status = 'VALIDATED';
    IF v_refunded + it.refund_amount > it.line_total THEN
      RAISE EXCEPTION 'Remboursement cumule % superieur au montant de la ligne %',
        v_refunded + it.refund_amount, it.line_total USING ERRCODE = 'FG003';
    END IF;

    UPDATE sale_items SET returned_quantity = returned_quantity + it.quantity WHERE id = it.sale_item_id;

    IF it.restock AND it.track_stock THEN
      PERFORM fn_stock_apply(s.store_id, v_loc, it.product_id, 'CUSTOMER_RETURN',
                             it.base_quantity, it.cost_unit_price_snapshot, p_user,
                             p_sales_return_item => it.id);
    END IF;
  END LOOP;

  UPDATE sales_returns
     SET status = 'VALIDATED', validated_at = now(), validated_by = p_user,
         restock_stock_location_id = v_loc
   WHERE id = p_return;

  UPDATE sales SET status = CASE
           WHEN NOT EXISTS (SELECT 1 FROM sale_items WHERE sale_id = s.id AND returned_quantity < quantity)
           THEN 'RETURNED' ELSE 'PARTIALLY_RETURNED' END
   WHERE id = s.id;
END $$;

-- ---------------------------------------------------------------------------
-- 7. Reception d'achat (entree au CUMP) [C08]
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_validate_goods_receipt(p_receipt UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE g goods_receipts%ROWTYPE; pu purchases%ROWTYPE; it RECORD;
BEGIN
  SELECT * INTO g FROM goods_receipts WHERE id = p_receipt FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Reception introuvable' USING ERRCODE = 'FG005'; END IF;
  IF g.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Reception % deja %', g.receipt_number, g.status USING ERRCODE = 'FG002';
  END IF;
  SELECT * INTO pu FROM purchases WHERE id = g.purchase_id FOR UPDATE;
  IF pu.status NOT IN ('CONFIRMED','PARTIALLY_RECEIVED') THEN
    RAISE EXCEPTION 'Achat % : reception impossible (statut %)', pu.purchase_number, pu.status
      USING ERRCODE = 'FG002';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM goods_receipt_items WHERE goods_receipt_id = p_receipt) THEN
    RAISE EXCEPTION 'Reception sans ligne' USING ERRCODE = 'FG005';
  END IF;

  PERFORM fn_stock_lock_balances(g.store_id, array_agg(g.stock_location_id), array_agg(pi.product_id))
     FROM goods_receipt_items gi JOIN purchase_items pi ON pi.id = gi.purchase_item_id
     JOIN products p ON p.id = pi.product_id
    WHERE gi.goods_receipt_id = p_receipt AND p.track_stock
   HAVING count(*) > 0;

  FOR it IN SELECT gi.id, gi.quantity_received, gi.base_quantity, gi.unit_cost,
                   pi.id AS purchase_item_id, pi.product_id, pi.quantity, pi.received_quantity,
                   pi.conversion_factor_snapshot, p.track_stock
              FROM goods_receipt_items gi
              JOIN purchase_items pi ON pi.id = gi.purchase_item_id
              JOIN products p ON p.id = pi.product_id
             WHERE gi.goods_receipt_id = p_receipt
             ORDER BY pi.product_id, pi.id
               FOR UPDATE OF pi LOOP
    IF it.quantity_received > it.quantity - it.received_quantity THEN
      RAISE EXCEPTION 'Quantite recue % superieure au reste a recevoir %',
        it.quantity_received, it.quantity - it.received_quantity USING ERRCODE = 'FG003';
    END IF;
    UPDATE purchase_items SET received_quantity = received_quantity + it.quantity_received
     WHERE id = it.purchase_item_id;
    IF it.track_stock THEN
      PERFORM fn_stock_apply(g.store_id, g.stock_location_id, it.product_id, 'PURCHASE_ENTRY',
                             it.base_quantity, round(it.unit_cost / it.conversion_factor_snapshot, 6),
                             p_user, p_goods_receipt_item => it.id);
    END IF;
  END LOOP;

  UPDATE goods_receipts SET status = 'VALIDATED', validated_at = now() WHERE id = p_receipt;
  UPDATE purchases SET status = CASE
           WHEN NOT EXISTS (SELECT 1 FROM purchase_items WHERE purchase_id = pu.id AND received_quantity < quantity)
           THEN 'RECEIVED' ELSE 'PARTIALLY_RECEIVED' END,
         validated_at = COALESCE(validated_at, now())
   WHERE id = pu.id;
END $$;

-- ---------------------------------------------------------------------------
-- 8. Transfert entre depots (multi-depots)
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_validate_stock_transfer(p_transfer UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE t stock_transfers%ROWTYPE; it RECORD; v_cost NUMERIC;
BEGIN
  SELECT * INTO t FROM stock_transfers WHERE id = p_transfer FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Transfert introuvable' USING ERRCODE = 'FG005'; END IF;
  IF t.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Transfert % deja %', t.transfer_number, t.status USING ERRCODE = 'FG002';
  END IF;
  IF (SELECT count(*) FROM stock_locations
       WHERE id IN (t.source_stock_location_id, t.destination_stock_location_id) AND active) <> 2 THEN
    RAISE EXCEPTION 'Depot source ou destination inactif' USING ERRCODE = 'FG004';
  END IF;

  -- verrouille source ET destination dans le meme ordre global => transferts croises A->B / B->A sans interblocage
  PERFORM fn_stock_lock_balances(t.store_id, array_agg(l), array_agg(ti.product_id))
     FROM stock_transfer_items ti
     CROSS JOIN LATERAL unnest(ARRAY[t.source_stock_location_id, t.destination_stock_location_id]) AS l
    WHERE ti.transfer_id = p_transfer
   HAVING count(*) > 0;

  FOR it IN SELECT id, product_id, quantity FROM stock_transfer_items
             WHERE transfer_id = p_transfer ORDER BY product_id LOOP
    v_cost := fn_stock_apply(t.store_id, t.source_stock_location_id, it.product_id, 'TRANSFER_OUT',
                             -it.quantity, NULL, p_user, p_stock_transfer_item => it.id);
    UPDATE stock_transfer_items SET unit_cost_snapshot = v_cost WHERE id = it.id;
    PERFORM fn_stock_apply(t.store_id, t.destination_stock_location_id, it.product_id, 'TRANSFER_IN',
                           it.quantity, v_cost, p_user, p_stock_transfer_item => it.id);
  END LOOP;

  UPDATE stock_transfers SET status = 'VALIDATED', validated_at = now(), validated_by = p_user
   WHERE id = p_transfer;
END $$;

-- ---------------------------------------------------------------------------
-- 9. Inventaire : ajuste au stock compte, ecart calcule a la validation
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_validate_inventory_count(p_count UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE c inventory_counts%ROWTYPE; it RECORD; b stock_balances%ROWTYPE;
BEGIN
  SELECT * INTO c FROM inventory_counts WHERE id = p_count FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Inventaire introuvable' USING ERRCODE = 'FG005'; END IF;
  IF c.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Inventaire % deja %', c.count_number, c.status USING ERRCODE = 'FG002';
  END IF;

  PERFORM fn_stock_lock_balances(c.store_id, array_agg(c.stock_location_id), array_agg(product_id))
     FROM inventory_count_items WHERE inventory_count_id = p_count HAVING count(*) > 0;

  FOR it IN SELECT id, product_id, counted_quantity FROM inventory_count_items
             WHERE inventory_count_id = p_count ORDER BY product_id LOOP
    SELECT * INTO b FROM stock_balances
     WHERE store_id = c.store_id AND stock_location_id = c.stock_location_id AND product_id = it.product_id;
    -- l'ecart est recalcule sur le stock reel au moment de la validation (ventes faites pendant le comptage)
    UPDATE inventory_count_items
       SET theoretical_quantity = b.quantity_on_hand,
           difference_quantity = it.counted_quantity - b.quantity_on_hand,
           unit_cost_snapshot = b.average_unit_cost
     WHERE id = it.id;
    PERFORM fn_stock_apply(c.store_id, c.stock_location_id, it.product_id, 'INVENTORY_ADJUSTMENT',
                           it.counted_quantity - b.quantity_on_hand, NULL, p_user,
                           p_inventory_count_item => it.id);
  END LOOP;

  UPDATE inventory_counts SET status = 'VALIDATED', validated_at = now(), validated_by = p_user
   WHERE id = p_count;
END $$;

-- ---------------------------------------------------------------------------
-- 10. Allocations de paiements [C16]
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_payment_allocations_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE pay payments%ROWTYPE; v_party UUID; v_status TEXT; v_total NUMERIC; v_used NUMERIC;
BEGIN
  SELECT * INTO pay FROM payments WHERE id = NEW.payment_id FOR UPDATE;
  IF pay.status = 'CANCELLED' THEN
    RAISE EXCEPTION 'Paiement annule' USING ERRCODE = 'FG002';
  END IF;

  SELECT COALESCE(sum(allocated_amount), 0) INTO v_used FROM payment_allocations
   WHERE payment_id = NEW.payment_id AND id <> NEW.id;
  IF v_used + NEW.allocated_amount > pay.amount THEN
    RAISE EXCEPTION 'Allocations % superieures au montant du paiement %', v_used + NEW.allocated_amount, pay.amount
      USING ERRCODE = 'FG003';
  END IF;

  IF NEW.sale_id IS NOT NULL THEN
    SELECT customer_id, status, total_amount INTO v_party, v_status, v_total FROM sales WHERE id = NEW.sale_id FOR UPDATE;
    IF pay.direction <> 'IN' OR pay.supplier_id IS NOT NULL OR pay.customer_id IS DISTINCT FROM v_party THEN
      RAISE EXCEPTION 'Le paiement doit etre un encaissement du client de la vente' USING ERRCODE = 'FG004';
    END IF;
    SELECT COALESCE(sum(allocated_amount), 0) INTO v_used FROM payment_allocations
     WHERE sale_id = NEW.sale_id AND id <> NEW.id;
  ELSE
    SELECT supplier_id, status, total_amount INTO v_party, v_status, v_total FROM purchases WHERE id = NEW.purchase_id FOR UPDATE;
    IF pay.direction <> 'OUT' OR pay.customer_id IS NOT NULL OR pay.supplier_id IS DISTINCT FROM v_party THEN
      RAISE EXCEPTION 'Le paiement doit etre un decaissement vers le fournisseur de l''achat' USING ERRCODE = 'FG004';
    END IF;
    SELECT COALESCE(sum(allocated_amount), 0) INTO v_used FROM payment_allocations
     WHERE purchase_id = NEW.purchase_id AND id <> NEW.id;
  END IF;
  IF v_status IN ('DRAFT','CANCELLED') THEN
    RAISE EXCEPTION 'Document % : allocation impossible', v_status USING ERRCODE = 'FG002';
  END IF;
  IF v_used + NEW.allocated_amount > v_total THEN
    RAISE EXCEPTION 'Allocations % superieures au total du document %', v_used + NEW.allocated_amount, v_total
      USING ERRCODE = 'FG003';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER payment_allocations_check BEFORE INSERT OR UPDATE ON payment_allocations
  FOR EACH ROW EXECUTE FUNCTION trg_payment_allocations_check();

-- ---------------------------------------------------------------------------
-- 11. Paiements = source de verite financiere [C20] [C21]
--   * sales.amount_paid / purchases.amount_paid sont des CACHES recalcules a partir de
--     payment_allocations (paiements CONFIRMED uniquement). Toute modification directe est refusee.
--   * La caisse physique (cash_movements) ne bouge que pour les paiements en especes (CASH).
--     Orange Money, Moov Money, virement... restent dans payments avec leur propre moyen.
--   * Vente a credit => client obligatoire : verifie en FIN de transaction (contrainte differee),
--     ce qui permet "valider la vente puis enregistrer les paiements" dans une seule transaction.
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_amount_paid_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF current_setting('fasogestion.paid_sync', true) IS DISTINCT FROM 'on' THEN
    IF TG_OP = 'INSERT' AND NEW.amount_paid <> 0 THEN
      RAISE EXCEPTION 'amount_paid est calcule a partir des paiements : enregistrer un paiement'
        USING ERRCODE = 'FG006';
    ELSIF TG_OP = 'UPDATE' AND NEW.amount_paid IS DISTINCT FROM OLD.amount_paid THEN
      RAISE EXCEPTION 'amount_paid est calcule a partir des paiements : enregistrer un paiement'
        USING ERRCODE = 'FG006';
    END IF;
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER sales_amount_paid_guard BEFORE INSERT OR UPDATE OF amount_paid ON sales
  FOR EACH ROW EXECUTE FUNCTION trg_amount_paid_guard();
CREATE TRIGGER purchases_amount_paid_guard BEFORE INSERT OR UPDATE OF amount_paid ON purchases
  FOR EACH ROW EXECUTE FUNCTION trg_amount_paid_guard();

CREATE FUNCTION fn_sync_amount_paid(p_sale UUID, p_purchase UUID) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  PERFORM set_config('fasogestion.paid_sync', 'on', true);
  IF p_sale IS NOT NULL THEN
    UPDATE sales SET amount_paid = (
      SELECT COALESCE(sum(a.allocated_amount), 0) FROM payment_allocations a
        JOIN payments p ON p.id = a.payment_id
       WHERE a.sale_id = p_sale AND p.status = 'CONFIRMED')
     WHERE id = p_sale;
  END IF;
  IF p_purchase IS NOT NULL THEN
    UPDATE purchases SET amount_paid = (
      SELECT COALESCE(sum(a.allocated_amount), 0) FROM payment_allocations a
        JOIN payments p ON p.id = a.payment_id
       WHERE a.purchase_id = p_purchase AND p.status = 'CONFIRMED')
     WHERE id = p_purchase;
  END IF;
  PERFORM set_config('fasogestion.paid_sync', 'off', true);
END $$;

CREATE FUNCTION trg_payment_allocations_sync() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP IN ('UPDATE','DELETE') THEN PERFORM fn_sync_amount_paid(OLD.sale_id, OLD.purchase_id); END IF;
  IF TG_OP IN ('INSERT','UPDATE') THEN PERFORM fn_sync_amount_paid(NEW.sale_id, NEW.purchase_id); END IF;
  RETURN NULL;
END $$;
CREATE TRIGGER payment_allocations_sync AFTER INSERT OR UPDATE OR DELETE ON payment_allocations
  FOR EACH ROW EXECUTE FUNCTION trg_payment_allocations_sync();

CREATE FUNCTION trg_payments_after_update() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE a RECORD; cm cash_movements%ROWTYPE; v_session_status TEXT;
BEGIN
  IF (SELECT COALESCE(sum(allocated_amount), 0) FROM payment_allocations WHERE payment_id = NEW.id) > NEW.amount THEN
    RAISE EXCEPTION 'Montant du paiement inferieur aux allocations existantes' USING ERRCODE = 'FG003';
  END IF;
  -- annulation d'un paiement especes : contre-passation dans la meme session de caisse (si ouverte)
  IF NEW.status = 'CANCELLED' AND OLD.status <> 'CANCELLED' THEN
    SELECT * INTO cm FROM cash_movements WHERE payment_id = NEW.id;
    IF FOUND THEN
      SELECT status INTO v_session_status FROM cash_sessions WHERE id = cm.cash_session_id;
      IF v_session_status <> 'OPEN' THEN
        RAISE EXCEPTION 'Paiement especes d''une session de caisse cloturee : passer un ajustement'
          USING ERRCODE = 'FG002';
      END IF;
      INSERT INTO cash_movements(store_id, cash_session_id, movement_type, direction, amount, description)
      VALUES (cm.store_id, cm.cash_session_id, 'ADJUSTMENT',
              CASE cm.direction WHEN 'IN' THEN 'OUT' ELSE 'IN' END, cm.amount,
              'Annulation du paiement ' || NEW.payment_number);
    END IF;
  END IF;
  FOR a IN SELECT DISTINCT sale_id, purchase_id FROM payment_allocations WHERE payment_id = NEW.id LOOP
    PERFORM fn_sync_amount_paid(a.sale_id, a.purchase_id);
  END LOOP;
  RETURN NULL;
END $$;
CREATE TRIGGER payments_after_update AFTER UPDATE OF status, amount ON payments
  FOR EACH ROW EXECUTE FUNCTION trg_payments_after_update();

-- Caisse physique : uniquement des especes, session ouverte, montants identiques au paiement [C21]
CREATE FUNCTION trg_cash_movements_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE pay payments%ROWTYPE;
BEGIN
  IF (SELECT status FROM cash_sessions WHERE id = NEW.cash_session_id) <> 'OPEN' THEN
    RAISE EXCEPTION 'Session de caisse fermee' USING ERRCODE = 'FG002';
  END IF;
  IF NEW.movement_type IN ('SALE','CUSTOMER_PAYMENT','SUPPLIER_PAYMENT') AND NEW.payment_id IS NULL THEN
    RAISE EXCEPTION 'Un mouvement de caisse % doit provenir d''un paiement', NEW.movement_type
      USING ERRCODE = 'FG004';
  END IF;
  IF NEW.payment_id IS NOT NULL THEN
    SELECT * INTO pay FROM payments WHERE id = NEW.payment_id;
    IF pay.payment_method <> 'CASH' THEN
      RAISE EXCEPTION 'Seuls les paiements en especes entrent dans la caisse (paiement %)', pay.payment_method
        USING ERRCODE = 'FG004';
    END IF;
    IF pay.status <> 'CONFIRMED' OR pay.amount <> NEW.amount OR pay.direction <> NEW.direction THEN
      RAISE EXCEPTION 'Mouvement de caisse incoherent avec le paiement %', pay.payment_number
        USING ERRCODE = 'FG004';
    END IF;
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER cash_movements_check BEFORE INSERT OR UPDATE ON cash_movements
  FOR EACH ROW EXECUTE FUNCTION trg_cash_movements_check();

-- Vente a credit => client obligatoire, verifie au COMMIT [C11]
CREATE FUNCTION trg_sales_credit_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE s sales%ROWTYPE;
BEGIN
  SELECT * INTO s FROM sales WHERE id = NEW.id;
  IF s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
     AND s.customer_id IS NULL AND s.amount_paid < s.total_amount THEN
    RAISE EXCEPTION 'Vente % : reste a payer % sans client (credit interdit au client de passage)',
      s.sale_number, s.total_amount - s.amount_paid USING ERRCODE = 'FG007';
  END IF;
  RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER sales_credit_check AFTER INSERT OR UPDATE ON sales
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION trg_sales_credit_check();

-- Enregistre un paiement, son allocation et, pour les especes seulement, le mouvement de caisse.
CREATE FUNCTION fn_record_payment(
  p_store UUID, p_user UUID, p_direction TEXT, p_method TEXT, p_amount NUMERIC,
  p_customer UUID DEFAULT NULL, p_supplier UUID DEFAULT NULL,
  p_sale UUID DEFAULT NULL, p_purchase UUID DEFAULT NULL,
  p_cash_session UUID DEFAULT NULL, p_reference TEXT DEFAULT NULL)
RETURNS UUID LANGUAGE plpgsql AS $$
DECLARE v_id UUID; v_loc UUID; v_reg_loc UUID;
BEGIN
  IF p_method = 'CASH' AND p_cash_session IS NULL THEN
    RAISE EXCEPTION 'Paiement en especes : session de caisse obligatoire' USING ERRCODE = 'FG004';
  END IF;
  IF p_method <> 'CASH' AND p_cash_session IS NOT NULL THEN
    RAISE EXCEPTION 'Paiement % : ne passe pas par la caisse physique', p_method USING ERRCODE = 'FG004';
  END IF;
  IF p_method = 'CASH' AND p_sale IS NOT NULL THEN
    -- multi-boutiques : la caisse doit etre celle de la boutique de la vente
    SELECT store_location_id INTO v_loc FROM sales WHERE id = p_sale;
    SELECT r.store_location_id INTO v_reg_loc FROM cash_sessions cs JOIN cash_registers r ON r.id = cs.cash_register_id
     WHERE cs.id = p_cash_session;
    IF v_loc IS DISTINCT FROM v_reg_loc THEN
      RAISE EXCEPTION 'La caisse n''appartient pas a la boutique de la vente' USING ERRCODE = 'FG004';
    END IF;
  END IF;

  INSERT INTO payments(store_id, direction, payment_number, amount, payment_method,
                       customer_id, supplier_id, external_reference, status, created_by)
  VALUES (p_store, p_direction, fn_next_document_number(p_store, 'PAYMENT', 'P'), p_amount, p_method,
          p_customer, p_supplier, p_reference, 'CONFIRMED', p_user)
  RETURNING id INTO v_id;

  IF p_sale IS NOT NULL OR p_purchase IS NOT NULL THEN
    INSERT INTO payment_allocations(store_id, payment_id, sale_id, purchase_id, allocated_amount)
    VALUES (p_store, v_id, p_sale, p_purchase, p_amount);
  END IF;

  IF p_method = 'CASH' THEN
    INSERT INTO cash_movements(store_id, cash_session_id, payment_id, movement_type, direction, amount)
    VALUES (p_store, p_cash_session, v_id,
            CASE WHEN p_sale IS NOT NULL THEN 'SALE'
                 WHEN p_customer IS NOT NULL THEN 'CUSTOMER_PAYMENT'
                 WHEN p_supplier IS NOT NULL THEN 'SUPPLIER_PAYMENT'
                 WHEN p_direction = 'IN' THEN 'DEPOSIT' ELSE 'WITHDRAWAL' END,
            p_direction, p_amount);
  END IF;
  RETURN v_id;
END $$;

-- Encaissement au comptoir : valide la vente puis enregistre les reglements (plusieurs moyens possibles).
-- p_payments = '[{"method":"CASH","amount":10000},{"method":"ORANGE_MONEY","amount":5000,"reference":"OM123"}]'
-- Renvoie le reste a payer (credit client).
CREATE FUNCTION fn_checkout_sale(p_sale UUID, p_user UUID, p_payments JSONB DEFAULT '[]'::jsonb,
                                 p_cash_session UUID DEFAULT NULL)
RETURNS NUMERIC LANGUAGE plpgsql AS $$
DECLARE s sales%ROWTYPE; p JSONB;
BEGIN
  PERFORM fn_validate_sale(p_sale, p_user);
  SELECT * INTO s FROM sales WHERE id = p_sale;
  FOR p IN SELECT * FROM jsonb_array_elements(p_payments) LOOP
    PERFORM fn_record_payment(s.store_id, p_user, 'IN', p->>'method', (p->>'amount')::numeric,
              p_customer => s.customer_id, p_sale => s.id,
              p_cash_session => CASE WHEN p->>'method' = 'CASH' THEN p_cash_session END,
              p_reference => p->>'reference');
  END LOOP;
  RETURN (SELECT total_amount - amount_paid FROM sales WHERE id = p_sale);
END $$;

-- Vues de lecture
CREATE VIEW v_sales_balance AS
SELECT s.store_id, s.id AS sale_id, s.sale_number, s.customer_id, s.status, s.total_amount,
       s.amount_paid, s.total_amount - s.amount_paid AS remaining_due
  FROM sales s;

CREATE VIEW v_sale_payments_by_method AS
SELECT a.store_id, a.sale_id, p.payment_method, sum(a.allocated_amount) AS amount
  FROM payment_allocations a JOIN payments p ON p.id = a.payment_id
 WHERE a.sale_id IS NOT NULL AND p.status = 'CONFIRMED'
 GROUP BY a.store_id, a.sale_id, p.payment_method;

CREATE VIEW v_cash_session_totals AS
SELECT cs.store_id, cs.id AS cash_session_id, cs.status, cs.opening_amount,
       COALESCE(sum(m.amount) FILTER (WHERE m.direction = 'IN'), 0)  AS cash_in,
       COALESCE(sum(m.amount) FILTER (WHERE m.direction = 'OUT'), 0) AS cash_out,
       cs.opening_amount + COALESCE(sum(CASE m.direction WHEN 'IN' THEN m.amount ELSE -m.amount END), 0)
         AS expected_cash
  FROM cash_sessions cs LEFT JOIN cash_movements m ON m.cash_session_id = cs.id
 GROUP BY cs.id;

