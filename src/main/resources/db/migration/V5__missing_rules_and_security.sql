-- FasoGestion - V5 : regles metier complementaires et droits d'acces
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
--
--   1. Annulation d'une vente validee (mouvements REVERSAL)           [C22]
--   2. Plafond de credit client (controle au COMMIT, sur concurrence) [C23]
--   3. Limites d'utilisateurs et de boutiques selon l'abonnement     [C24]
--   4. Detection des cycles dans les categories                       [C25]
--   5. Gel des lignes de transferts / inventaires valides             [C26]
--   6. Fonctions de cycle de vie manquantes (achat, brouillons, stock initial, perte) [C27]
--   7. Index de performance                                            [C29]
--   8. Role applicatif fasogestion_app et droits minimaux              [C28]
--
-- Nouveaux codes d'erreur : FG008 plafond de credit depasse, FG009 limite d'abonnement atteinte,
--                           FG010 cycle dans les categories.
--
-- Prerequis : l'utilisateur Flyway doit pouvoir creer un role (CREATEROLE) ou le role
-- fasogestion_app doit deja exister. L'utilisateur de connexion de Spring Boot doit en etre membre :
--     CREATE ROLE fasogestion_api LOGIN PASSWORD '...' IN ROLE fasogestion_app;
-- et ne doit PAS etre proprietaire des tables (sinon les droits ci-dessous ne s'appliquent pas).

-- ---------------------------------------------------------------------------
-- 1. Annulation d'une vente [C22]
-- ---------------------------------------------------------------------------
ALTER TABLE sales
  ADD COLUMN cancelled_by UUID,
  ADD COLUMN cancellation_reason TEXT,
  ADD FOREIGN KEY (store_id, cancelled_by) REFERENCES users(store_id, id),
  ADD CHECK (status <> 'CANCELLED' OR validated_at IS NULL
             OR (cancelled_by IS NOT NULL AND cancellation_reason IS NOT NULL));

-- Annule une vente :
--   * DRAFT      : simple passage a CANCELLED ;
--   * VALIDATED  : remise en stock de chaque ligne au cout fige de la vente (mouvement REVERSAL),
--                  le CUMP est recalcule comme pour un retour.
--   * PARTIALLY_RETURNED / RETURNED : refuse (les retours deja faits rendent l'annulation ambigue).
-- Les paiements alloues doivent etre annules d'abord, ou p_cancel_payments => TRUE les annule
-- (les especes sont contre-passees dans la session de caisse, qui doit etre ouverte).
CREATE FUNCTION fn_cancel_sale(p_sale UUID, p_user UUID, p_reason TEXT,
                               p_cancel_payments BOOLEAN DEFAULT FALSE)
RETURNS void LANGUAGE plpgsql AS $$
DECLARE s sales%ROWTYPE; it RECORD; v_pay UUID;
BEGIN
  IF COALESCE(trim(p_reason), '') = '' THEN
    RAISE EXCEPTION 'Motif d''annulation obligatoire' USING ERRCODE = 'FG005';
  END IF;
  SELECT * INTO s FROM sales WHERE id = p_sale FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Vente introuvable' USING ERRCODE = 'FG005'; END IF;
  IF s.status NOT IN ('DRAFT','VALIDATED') THEN
    RAISE EXCEPTION 'Vente % : annulation impossible (statut %), passer par un retour', s.sale_number, s.status
      USING ERRCODE = 'FG002';
  END IF;
  PERFORM fn_check_user_location(s.store_id, p_user, s.store_location_id);

  -- paiements alloues a la vente
  FOR v_pay IN SELECT DISTINCT a.payment_id FROM payment_allocations a JOIN payments p ON p.id = a.payment_id
                WHERE a.sale_id = p_sale AND p.status <> 'CANCELLED' LOOP
    IF NOT p_cancel_payments THEN
      RAISE EXCEPTION 'Vente % : des paiements y sont alloues, les annuler d''abord', s.sale_number
        USING ERRCODE = 'FG002';
    END IF;
    IF EXISTS (SELECT 1 FROM payment_allocations WHERE payment_id = v_pay AND sale_id IS DISTINCT FROM p_sale) THEN
      RAISE EXCEPTION 'Un paiement de la vente couvre aussi d''autres documents : l''annuler manuellement'
        USING ERRCODE = 'FG002';
    END IF;
    UPDATE payments SET status = 'CANCELLED',
           notes = concat_ws(' | ', notes, 'Annule avec la vente ' || s.sale_number)
     WHERE id = v_pay;
  END LOOP;

  IF s.status = 'VALIDATED' THEN
    PERFORM fn_stock_lock_balances(s.store_id, array_agg(s.stock_location_id), array_agg(si.product_id))
       FROM sale_items si JOIN products p ON p.id = si.product_id
      WHERE si.sale_id = p_sale AND p.track_stock
     HAVING count(*) > 0;
    FOR it IN SELECT si.id, si.product_id, si.base_quantity, si.cost_unit_price_snapshot
                FROM sale_items si JOIN products p ON p.id = si.product_id
               WHERE si.sale_id = p_sale AND p.track_stock
               ORDER BY si.product_id, si.id LOOP
      PERFORM fn_stock_apply(s.store_id, s.stock_location_id, it.product_id, 'REVERSAL',
                             it.base_quantity, it.cost_unit_price_snapshot, p_user,
                             p_sale_item => it.id, p_note => 'Annulation vente ' || s.sale_number);
    END LOOP;
  END IF;

  UPDATE sales SET status = 'CANCELLED', cancelled_at = now(), cancelled_by = p_user,
                   cancellation_reason = p_reason
   WHERE id = p_sale;
END $$;

-- ---------------------------------------------------------------------------
-- 2. Plafond de credit client [C23]
--   Encours = solde d'ouverture + reste a payer des ventes validees (VALIDATED, PARTIALLY_RETURNED, RETURNED).
--   Controle en fin de transaction, pour qu'un encaissement fait juste apres la validation soit pris en compte.
--   Le verrou sur la fiche client serialise deux ventes a credit simultanees du meme client.
--   credit_limit NULL = pas de plafond ; 0 = aucun credit autorise.
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_customer_outstanding(p_customer UUID) RETURNS NUMERIC LANGUAGE sql STABLE AS $$
  SELECT c.opening_balance + COALESCE((
           SELECT sum(s.total_amount - s.amount_paid) FROM sales s
            WHERE s.customer_id = c.id AND s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')), 0)
    FROM customers c WHERE c.id = p_customer $$;

CREATE FUNCTION trg_sales_credit_limit_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE s sales%ROWTYPE; v_limit NUMERIC; v_out NUMERIC;
BEGIN
  SELECT * INTO s FROM sales WHERE id = NEW.id;
  IF s.customer_id IS NULL OR s.status NOT IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
     OR s.amount_paid >= s.total_amount THEN
    RETURN NULL;
  END IF;
  SELECT credit_limit INTO v_limit FROM customers WHERE id = s.customer_id FOR UPDATE;
  IF v_limit IS NULL THEN RETURN NULL; END IF;
  v_out := fn_customer_outstanding(s.customer_id);   -- nouvelle photo apres l'attente du verrou
  IF v_out > v_limit THEN
    RAISE EXCEPTION 'Plafond de credit depasse : encours % pour un plafond de % (vente %)',
      v_out, v_limit, s.sale_number USING ERRCODE = 'FG008';
  END IF;
  RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER sales_credit_limit_check AFTER UPDATE OF status ON sales
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
  WHEN (OLD.status = 'DRAFT' AND NEW.status = 'VALIDATED')
  EXECUTE FUNCTION trg_sales_credit_limit_check();

-- Vue ensembliste (une seule agregation des ventes) : 6x plus rapide qu'un appel par client sur 5 000 clients
CREATE VIEW v_customer_balance AS
SELECT c.store_id, c.id AS customer_id, c.name, c.credit_limit,
       c.opening_balance + COALESCE(x.due, 0) AS outstanding,
       c.credit_limit - (c.opening_balance + COALESCE(x.due, 0)) AS available_credit
  FROM customers c
  LEFT JOIN (SELECT customer_id, sum(total_amount - amount_paid) AS due FROM sales
              WHERE customer_id IS NOT NULL AND status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
              GROUP BY customer_id) x ON x.customer_id = c.id;

-- ---------------------------------------------------------------------------
-- 3. Limites d'abonnement [C24]
--   Appliquees seulement s'il existe un abonnement en cours (TRIAL, ACTIVE, GRACE) ;
--   sans abonnement en cours, c'est le module de licence de l'application qui decide.
--   Le verrou sur la ligne stores serialise les creations simultanees.
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_check_subscription_limits(p_store UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_max_users INT; v_max_loc INT; v_plan TEXT; v_users INT; v_locs INT;
BEGIN
  PERFORM 1 FROM stores WHERE id = p_store FOR UPDATE;
  SELECT sp.max_users, sp.max_locations, sp.code INTO v_max_users, v_max_loc, v_plan
    FROM subscriptions su JOIN subscription_plans sp ON sp.id = su.plan_id
   WHERE su.store_id = p_store AND su.status IN ('TRIAL','ACTIVE','GRACE');
  IF NOT FOUND THEN RETURN; END IF;
  SELECT count(*) INTO v_users FROM users WHERE store_id = p_store AND active;
  SELECT count(*) INTO v_locs FROM store_locations WHERE store_id = p_store AND active;
  IF v_max_users IS NOT NULL AND v_users > v_max_users THEN
    RAISE EXCEPTION 'Formule % : % utilisateurs actifs maximum (% demandes)', v_plan, v_max_users, v_users
      USING ERRCODE = 'FG009';
  END IF;
  IF v_max_loc IS NOT NULL AND v_locs > v_max_loc THEN
    RAISE EXCEPTION 'Formule % : % boutiques actives maximum (% demandees)', v_plan, v_max_loc, v_locs
      USING ERRCODE = 'FG009';
  END IF;
END $$;

CREATE FUNCTION trg_subscription_limits() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  PERFORM fn_check_subscription_limits(NEW.store_id);
  RETURN NULL;
END $$;
CREATE TRIGGER users_subscription_limits AFTER INSERT OR UPDATE OF active, store_id ON users
  FOR EACH ROW WHEN (NEW.active) EXECUTE FUNCTION trg_subscription_limits();
CREATE TRIGGER store_locations_subscription_limits AFTER INSERT OR UPDATE OF active, store_id ON store_locations
  FOR EACH ROW WHEN (NEW.active) EXECUTE FUNCTION trg_subscription_limits();
CREATE TRIGGER subscriptions_limits AFTER INSERT OR UPDATE OF status, plan_id ON subscriptions
  FOR EACH ROW WHEN (NEW.status IN ('TRIAL','ACTIVE','GRACE')) EXECUTE FUNCTION trg_subscription_limits();

-- ---------------------------------------------------------------------------
-- 4. Cycles dans les categories [C25]
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_categories_no_cycle() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.parent_id IS NULL THEN RETURN NEW; END IF;
  -- serialise les modifications d'arborescence d'une entreprise (A->B et B->A simultanes)
  PERFORM pg_advisory_xact_lock(hashtextextended('fasogestion.categories:' || NEW.store_id::text, 0));
  IF EXISTS (
       WITH RECURSIVE up(id, parent_id, depth) AS (
         SELECT c.id, c.parent_id, 1 FROM categories c WHERE c.id = NEW.parent_id
         UNION ALL
         SELECT c.id, c.parent_id, up.depth + 1 FROM categories c JOIN up ON c.id = up.parent_id
          WHERE up.depth < 100)
       SELECT 1 FROM up WHERE up.id = NEW.id) THEN
    RAISE EXCEPTION 'La categorie ne peut pas etre rangee sous l''une de ses sous-categories'
      USING ERRCODE = 'FG010';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER categories_no_cycle BEFORE INSERT OR UPDATE OF parent_id ON categories
  FOR EACH ROW EXECUTE FUNCTION trg_categories_no_cycle();

-- ---------------------------------------------------------------------------
-- 5. Lignes de transferts et d'inventaires figees apres validation [C26]
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_draft_only_lines() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_status TEXT;
BEGIN
  IF TG_TABLE_NAME = 'stock_transfer_items' THEN
    SELECT status INTO v_status FROM stock_transfers WHERE id = COALESCE(NEW.transfer_id, OLD.transfer_id);
  ELSE
    SELECT status INTO v_status FROM inventory_counts WHERE id = COALESCE(NEW.inventory_count_id, OLD.inventory_count_id);
  END IF;
  -- les fonctions de validation ecrivent les couts figes juste AVANT de changer le statut
  IF v_status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Ligne d''un document % non modifiable', v_status USING ERRCODE = 'FG006';
  END IF;
  RETURN COALESCE(NEW, OLD);
END $$;
CREATE TRIGGER stock_transfer_items_draft_only BEFORE INSERT OR UPDATE OR DELETE ON stock_transfer_items
  FOR EACH ROW EXECUTE FUNCTION trg_draft_only_lines();
CREATE TRIGGER inventory_count_items_draft_only BEFORE INSERT OR UPDATE OR DELETE ON inventory_count_items
  FOR EACH ROW EXECUTE FUNCTION trg_draft_only_lines();

-- ---------------------------------------------------------------------------
-- 6. Fonctions de cycle de vie manquantes [C27]
--    (le role applicatif ne peut plus ecrire directement les colonnes de statut)
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_confirm_purchase(p_purchase UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE pu purchases%ROWTYPE; v_n INT; v_sum NUMERIC;
BEGIN
  SELECT * INTO pu FROM purchases WHERE id = p_purchase FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Achat introuvable' USING ERRCODE = 'FG005'; END IF;
  IF pu.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Achat % deja %', pu.purchase_number, pu.status USING ERRCODE = 'FG002';
  END IF;
  SELECT count(*), COALESCE(sum(line_total), 0) INTO v_n, v_sum FROM purchase_items WHERE purchase_id = p_purchase;
  IF v_n = 0 THEN RAISE EXCEPTION 'Achat sans ligne' USING ERRCODE = 'FG005'; END IF;
  IF v_sum <> pu.subtotal THEN
    RAISE EXCEPTION 'Sous-total % different de la somme des lignes %', pu.subtotal, v_sum USING ERRCODE = 'FG005';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM users WHERE id = p_user AND store_id = pu.store_id AND active) THEN
    RAISE EXCEPTION 'Utilisateur invalide' USING ERRCODE = 'FG004';
  END IF;
  UPDATE purchases SET status = 'CONFIRMED' WHERE id = p_purchase;
END $$;

CREATE FUNCTION fn_cancel_purchase(p_purchase UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE pu purchases%ROWTYPE;
BEGIN
  SELECT * INTO pu FROM purchases WHERE id = p_purchase FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Achat introuvable' USING ERRCODE = 'FG005'; END IF;
  IF pu.status NOT IN ('DRAFT','CONFIRMED')
     OR EXISTS (SELECT 1 FROM goods_receipts WHERE purchase_id = p_purchase AND status = 'VALIDATED') THEN
    RAISE EXCEPTION 'Achat % : des receptions sont validees, annulation impossible', pu.purchase_number
      USING ERRCODE = 'FG002';
  END IF;
  IF EXISTS (SELECT 1 FROM payment_allocations a JOIN payments p ON p.id = a.payment_id
              WHERE a.purchase_id = p_purchase AND p.status <> 'CANCELLED') THEN
    RAISE EXCEPTION 'Achat % : des paiements y sont alloues', pu.purchase_number USING ERRCODE = 'FG002';
  END IF;
  UPDATE goods_receipts SET status = 'CANCELLED' WHERE purchase_id = p_purchase AND status = 'DRAFT';
  UPDATE purchases SET status = 'CANCELLED' WHERE id = p_purchase;
END $$;

-- Annule un brouillon : GOODS_RECEIPT, SALES_RETURN, STOCK_TRANSFER, INVENTORY_COUNT
CREATE FUNCTION fn_cancel_draft_document(p_type TEXT, p_id UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_table TEXT; v_status TEXT;
BEGIN
  v_table := CASE p_type WHEN 'GOODS_RECEIPT' THEN 'goods_receipts' WHEN 'SALES_RETURN' THEN 'sales_returns'
                         WHEN 'STOCK_TRANSFER' THEN 'stock_transfers' WHEN 'INVENTORY_COUNT' THEN 'inventory_counts' END;
  IF v_table IS NULL THEN RAISE EXCEPTION 'Type de document inconnu %', p_type USING ERRCODE = 'FG005'; END IF;
  EXECUTE format('SELECT status FROM %I WHERE id = $1 FOR UPDATE', v_table) INTO v_status USING p_id;
  IF v_status IS DISTINCT FROM 'DRAFT' THEN
    RAISE EXCEPTION 'Seul un brouillon peut etre annule (statut %)', v_status USING ERRCODE = 'FG002';
  END IF;
  EXECUTE format('UPDATE %I SET status = ''CANCELLED'' WHERE id = $1', v_table) USING p_id;
END $$;

-- Stock initial : une seule fois par (depot, produit), avant tout autre mouvement
CREATE FUNCTION fn_stock_initial(p_store UUID, p_location UUID, p_product UUID,
                                 p_quantity NUMERIC, p_unit_cost NUMERIC, p_user UUID)
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  IF p_quantity <= 0 OR p_unit_cost IS NULL OR p_unit_cost < 0 THEN
    RAISE EXCEPTION 'Quantite et cout initial obligatoires' USING ERRCODE = 'FG005';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM products WHERE id = p_product AND store_id = p_store AND track_stock) THEN
    RAISE EXCEPTION 'Produit inconnu ou non suivi en stock' USING ERRCODE = 'FG004';
  END IF;
  PERFORM fn_stock_lock_balances(p_store, ARRAY[p_location], ARRAY[p_product]);
  IF EXISTS (SELECT 1 FROM stock_movements WHERE stock_location_id = p_location AND product_id = p_product) THEN
    RAISE EXCEPTION 'Ce produit a deja des mouvements dans ce depot : utiliser un inventaire'
      USING ERRCODE = 'FG002';
  END IF;
  PERFORM fn_stock_apply(p_store, p_location, p_product, 'INITIAL_STOCK', p_quantity, p_unit_cost, p_user,
                         p_note => 'Stock initial');
END $$;

-- Perte / casse / peremption (sortie au CUMP)
CREATE FUNCTION fn_record_loss(p_store UUID, p_location UUID, p_product UUID,
                               p_quantity NUMERIC, p_user UUID, p_note TEXT)
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  IF p_quantity <= 0 OR COALESCE(trim(p_note), '') = '' THEN
    RAISE EXCEPTION 'Quantite et motif obligatoires' USING ERRCODE = 'FG005';
  END IF;
  PERFORM fn_stock_apply(p_store, p_location, p_product, 'LOSS', -p_quantity, NULL, p_user, p_note => p_note);
END $$;

-- ---------------------------------------------------------------------------
-- 7. Performance (mesures sur 300 000 ventes / 1,1 million de mouvements, voir tests/30_perf.sh) [C29]
-- ---------------------------------------------------------------------------
-- Encours client (plafond de credit) : uniquement les ventes validees non annulees
CREATE INDEX ix_sales_customer_open ON sales(customer_id)
  INCLUDE (total_amount, amount_paid)
  WHERE customer_id IS NOT NULL AND status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED');

-- ---------------------------------------------------------------------------
-- 8. Droits d'acces [C28]
-- ---------------------------------------------------------------------------
DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'fasogestion_app') THEN
    CREATE ROLE fasogestion_app NOLOGIN;
  END IF;
END $$;

-- Fonctions d'entree (API SQL de l'application) : SECURITY DEFINER, chemin de recherche fige.
ALTER FUNCTION fn_validate_sale(UUID, UUID)                SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_validate_sales_return(UUID, UUID)        SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_validate_goods_receipt(UUID, UUID)       SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_validate_stock_transfer(UUID, UUID)      SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_validate_inventory_count(UUID, UUID)     SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_checkout_sale(UUID, UUID, JSONB, UUID)   SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_record_payment(UUID, UUID, TEXT, TEXT, NUMERIC, UUID, UUID, UUID, UUID, UUID, TEXT)
                                                           SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_next_document_number(UUID, TEXT, TEXT, DATE) SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_cancel_sale(UUID, UUID, TEXT, BOOLEAN)   SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_confirm_purchase(UUID, UUID)             SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_cancel_purchase(UUID, UUID)              SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_cancel_draft_document(TEXT, UUID, UUID)  SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_stock_initial(UUID, UUID, UUID, NUMERIC, NUMERIC, UUID) SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_record_loss(UUID, UUID, UUID, NUMERIC, UUID, TEXT)      SECURITY DEFINER SET search_path = public, pg_temp;
-- Triggers qui ecrivent des colonnes protegees (cache amount_paid, contre-passation de caisse)
ALTER FUNCTION trg_payment_allocations_sync()  SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION trg_payments_after_update()     SECURITY DEFINER SET search_path = public, pg_temp;

REVOKE EXECUTE ON ALL FUNCTIONS IN SCHEMA public FROM PUBLIC;
ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM PUBLIC;

GRANT USAGE ON SCHEMA public TO fasogestion_app;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO fasogestion_app;
GRANT USAGE ON ALL SEQUENCES IN SCHEMA public TO fasogestion_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO fasogestion_app;

GRANT EXECUTE ON FUNCTION
  fn_validate_sale(UUID, UUID), fn_validate_sales_return(UUID, UUID), fn_validate_goods_receipt(UUID, UUID),
  fn_validate_stock_transfer(UUID, UUID), fn_validate_inventory_count(UUID, UUID),
  fn_checkout_sale(UUID, UUID, JSONB, UUID),
  fn_record_payment(UUID, UUID, TEXT, TEXT, NUMERIC, UUID, UUID, UUID, UUID, UUID, TEXT),
  fn_next_document_number(UUID, TEXT, TEXT, DATE), fn_cancel_sale(UUID, UUID, TEXT, BOOLEAN),
  fn_confirm_purchase(UUID, UUID), fn_cancel_purchase(UUID, UUID), fn_cancel_draft_document(TEXT, UUID, UUID),
  fn_stock_initial(UUID, UUID, UUID, NUMERIC, NUMERIC, UUID), fn_record_loss(UUID, UUID, UUID, NUMERIC, UUID, TEXT),
  fn_customer_outstanding(UUID)
TO fasogestion_app;
-- NON accordees (internes) : fn_stock_apply, fn_stock_lock_balances, fn_sync_amount_paid,
-- fn_check_user_location, fn_check_subscription_limits.

-- Donnees de reference et operations sans colonne protegee : lecture/ecriture complete
GRANT INSERT, UPDATE ON
  stores, store_locations, stock_locations, users, roles, categories, products, product_units,
  suppliers, customers, expense_categories, expenses, cash_registers, cash_sessions, cash_movements,
  payments, payment_allocations, subscriptions, licenses, backups
TO fasogestion_app;
GRANT INSERT, UPDATE, DELETE ON
  store_location_stock_locations, user_store_locations, user_roles, role_permissions
TO fasogestion_app;
GRANT INSERT ON product_price_history, audit_logs TO fasogestion_app;     -- historiques : ajout seul
GRANT DELETE ON payment_allocations TO fasogestion_app;
-- stock_balances, stock_movements, document_sequences, permissions, units, subscription_plans : lecture seule

-- Documents : colonnes de statut, de validation, de cout fige et caches exclues des droits d'ecriture.
DO $$
DECLARE r RECORD; v_cols TEXT;
BEGIN
  FOR r IN SELECT * FROM (VALUES
      ('sales',            ARRAY['id','status','amount_paid','validated_at','validated_by','cancelled_at','cancelled_by','cancellation_reason'], FALSE),
      ('sale_items',       ARRAY['id','cost_unit_price_snapshot','returned_quantity'], TRUE),
      ('purchases',        ARRAY['id','status','amount_paid','validated_at'], FALSE),
      ('purchase_items',   ARRAY['id','received_quantity'], TRUE),
      ('goods_receipts',   ARRAY['id','status','validated_at'], FALSE),
      ('goods_receipt_items', ARRAY['id'], TRUE),
      ('sales_returns',    ARRAY['id','status','validated_at','validated_by'], FALSE),
      ('sales_return_items', ARRAY['id'], TRUE),
      ('stock_transfers',  ARRAY['id','status','validated_at','validated_by'], FALSE),
      ('stock_transfer_items', ARRAY['id','unit_cost_snapshot'], TRUE),
      ('inventory_counts', ARRAY['id','status','validated_at','validated_by'], FALSE),
      ('inventory_count_items', ARRAY['id'], TRUE)
    ) AS t(tbl, excluded, can_delete) LOOP
    SELECT string_agg(quote_ident(column_name), ', ' ORDER BY ordinal_position) INTO v_cols
      FROM information_schema.columns
     WHERE table_schema = 'public' AND table_name = r.tbl AND column_name <> ALL (r.excluded);
    -- l'id peut etre fourni a l'insertion (UUID genere par l'application) mais jamais modifie
    EXECUTE format('GRANT INSERT (id, %s), UPDATE (%s) ON %I TO fasogestion_app', v_cols, v_cols, r.tbl);
    IF r.can_delete THEN
      EXECUTE format('GRANT DELETE ON %I TO fasogestion_app', r.tbl);   -- lignes : gardees par trigger (DRAFT)
    END IF;
  END LOOP;
END $$;
