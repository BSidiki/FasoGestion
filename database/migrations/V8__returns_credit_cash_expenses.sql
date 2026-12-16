-- FasoGestion - V8 : dettes apres retour, caisse et depenses par fonctions   [C32] [C33] [C34]
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
--
-- Constats (etape 5, suite : retours, caisse, dettes, depenses) :
--   [C32] Un retour valide ne diminuait pas la dette du client : une vente a credit entierement
--         retournee restait due (fn_customer_outstanding = total - paye). Un acompte ou le reglement
--         du solde d'ouverture (paiement client non alloue a une vente) ne diminuait pas non plus l'encours.
--         Nouveau calcul de l'encours client :
--           solde d'ouverture
--         + reste a payer des ventes validees (total - paye)
--         - avoirs des retours valides (somme des refund_amount)
--         - part non allouee des encaissements du client (acomptes, reglement du solde d'ouverture)
--         + remboursements verses au client (paiements OUT)
--         Une valeur negative = avoir du client. Meme calcul pour la vue v_customer_balance ;
--         nouvelle vue v_supplier_balance pour les dettes fournisseurs.
--   [C33] Caisse : le role applicatif pouvait cloturer une session avec un montant attendu invente,
--         la rouvrir, ou modifier un mouvement passe. Ouverture et cloture passent par
--         fn_open_cash_session / fn_close_cash_session (montant attendu calcule par la base) ; les
--         sessions et les mouvements ne sont plus modifiables par l'application. La cloture et les
--         encaissements especes simultanes sont serialises (verrou partage sur la session) : aucun
--         mouvement ne peut entrer dans une session apres le calcul de son montant attendu.
--   [C34] Depenses : creation et annulation par fn_record_expense / fn_cancel_expense. Le paiement,
--         le mouvement de caisse (type EXPENSE) et la depense sont ecrits ensemble ; l'application ne
--         peut plus changer le montant d'une depense deja payee.
-- Aucun nouveau code d'erreur. V1 a V7 inchangees.

-- ---------------------------------------------------------------------------
-- 1. Encours client et fournisseur [C32]
-- ---------------------------------------------------------------------------
-- Avoir des retours valides, par vente
CREATE VIEW v_sale_returned_credit AS
SELECT r.store_id, r.sale_id, sum(ri.refund_amount) AS returned_credit
  FROM sales_returns r JOIN sales_return_items ri ON ri.sales_return_id = r.id
 WHERE r.status = 'VALIDATED'
 GROUP BY r.store_id, r.sale_id;

-- Reste a payer d'une vente apres avoirs, jamais negatif : un trop-percu (avoir superieur au reste du)
-- est un avoir du client, suivi par fn_customer_outstanding. Colonne returned_credit ajoutee en fin.
CREATE OR REPLACE VIEW v_sales_balance AS
SELECT s.store_id, s.id AS sale_id, s.sale_number, s.customer_id, s.status, s.total_amount,
       s.amount_paid, greatest(s.total_amount - s.amount_paid - COALESCE(rc.returned_credit, 0), 0) AS remaining_due,
       COALESCE(rc.returned_credit, 0) AS returned_credit
  FROM sales s LEFT JOIN v_sale_returned_credit rc ON rc.sale_id = s.id;

CREATE OR REPLACE FUNCTION fn_customer_outstanding(p_customer UUID) RETURNS NUMERIC LANGUAGE sql STABLE AS $$
  SELECT c.opening_balance
       + COALESCE((SELECT sum(s.total_amount - s.amount_paid) FROM sales s
                    WHERE s.customer_id = c.id AND s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')), 0)
       - COALESCE((SELECT sum(ri.refund_amount) FROM sales s
                     JOIN sales_returns r ON r.sale_id = s.id AND r.status = 'VALIDATED'
                     JOIN sales_return_items ri ON ri.sales_return_id = r.id
                    WHERE s.customer_id = c.id AND s.status IN ('PARTIALLY_RETURNED','RETURNED')), 0)
       - COALESCE((SELECT sum(p.amount - COALESCE((SELECT sum(a.allocated_amount) FROM payment_allocations a
                                                    WHERE a.payment_id = p.id), 0))
                     FROM payments p
                    WHERE p.customer_id = c.id AND p.direction = 'IN' AND p.status = 'CONFIRMED'), 0)
       + COALESCE((SELECT sum(p.amount) FROM payments p
                    WHERE p.customer_id = c.id AND p.direction = 'OUT' AND p.status = 'CONFIRMED'), 0)
    FROM customers c WHERE c.id = p_customer $$;

-- Meme calcul en une passe pour toutes les fiches (memes colonnes qu'en V5)
CREATE OR REPLACE VIEW v_customer_balance AS
SELECT b.store_id, b.customer_id, b.name, b.credit_limit, b.outstanding,
       b.credit_limit - b.outstanding AS available_credit
  FROM (SELECT c.store_id, c.id AS customer_id, c.name, c.credit_limit,
               c.opening_balance + COALESCE(x.due, 0) - COALESCE(r.credit, 0)
                 - COALESCE(y.unallocated, 0) + COALESCE(y.refunded, 0) AS outstanding
          FROM customers c
          LEFT JOIN (SELECT customer_id, sum(total_amount - amount_paid) AS due FROM sales
                      WHERE customer_id IS NOT NULL AND status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
                      GROUP BY customer_id) x ON x.customer_id = c.id
          LEFT JOIN (SELECT s.customer_id, sum(ri.refund_amount) AS credit
                       FROM sales s
                       JOIN sales_returns rr ON rr.sale_id = s.id AND rr.status = 'VALIDATED'
                       JOIN sales_return_items ri ON ri.sales_return_id = rr.id
                      WHERE s.customer_id IS NOT NULL AND s.status IN ('PARTIALLY_RETURNED','RETURNED')
                      GROUP BY s.customer_id) r ON r.customer_id = c.id
          LEFT JOIN (SELECT p.customer_id,
                            sum(p.amount - COALESCE(al.allocated, 0)) FILTER (WHERE p.direction = 'IN') AS unallocated,
                            sum(p.amount) FILTER (WHERE p.direction = 'OUT') AS refunded
                       FROM payments p
                       LEFT JOIN (SELECT payment_id, sum(allocated_amount) AS allocated FROM payment_allocations
                                   GROUP BY payment_id) al ON al.payment_id = p.id
                      WHERE p.customer_id IS NOT NULL AND p.status = 'CONFIRMED'
                      GROUP BY p.customer_id) y ON y.customer_id = c.id) b;

-- Dette fournisseur : solde d'ouverture + reste a payer des achats confirmes (non brouillon, non annules)
-- - part non allouee des decaissements (acomptes) + remboursements recus du fournisseur.
CREATE VIEW v_supplier_balance AS
SELECT b.store_id, b.supplier_id, b.name, b.outstanding
  FROM (SELECT f.store_id, f.id AS supplier_id, f.name,
               f.opening_balance + COALESCE(x.due, 0) - COALESCE(y.unallocated, 0) + COALESCE(y.refunded, 0)
                 AS outstanding
          FROM suppliers f
          LEFT JOIN (SELECT supplier_id, sum(total_amount - amount_paid) AS due FROM purchases
                      WHERE status IN ('CONFIRMED','PARTIALLY_RECEIVED','RECEIVED')
                      GROUP BY supplier_id) x ON x.supplier_id = f.id
          LEFT JOIN (SELECT p.supplier_id,
                            sum(p.amount - COALESCE(al.allocated, 0)) FILTER (WHERE p.direction = 'OUT') AS unallocated,
                            sum(p.amount) FILTER (WHERE p.direction = 'IN') AS refunded
                       FROM payments p
                       LEFT JOIN (SELECT payment_id, sum(allocated_amount) AS allocated FROM payment_allocations
                                   GROUP BY payment_id) al ON al.payment_id = p.id
                      WHERE p.supplier_id IS NOT NULL AND p.status = 'CONFIRMED'
                      GROUP BY p.supplier_id) y ON y.supplier_id = f.id) b;

-- ---------------------------------------------------------------------------
-- 2. Caisse [C33]
-- ---------------------------------------------------------------------------
-- Controle des mouvements (V4) + verrou partage sur la session : une cloture en cours (FOR UPDATE)
-- fait attendre l'encaissement, qui voit ensuite la session fermee (FG002) ; un encaissement en cours
-- fait attendre la cloture, qui le compte dans le montant attendu.
CREATE OR REPLACE FUNCTION trg_cash_movements_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE pay payments%ROWTYPE; v_status TEXT;
BEGIN
  SELECT status INTO v_status FROM cash_sessions WHERE id = NEW.cash_session_id FOR SHARE;
  IF v_status IS DISTINCT FROM 'OPEN' THEN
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

-- Ouvre une session : caisse active de l'entreprise, boutique autorisee, une seule session ouverte
-- par caisse (index ux_cash_sessions_one_open : la seconde ouverture simultanee attend puis echoue).
CREATE FUNCTION fn_open_cash_session(p_register UUID, p_user UUID, p_opening_amount NUMERIC)
RETURNS UUID LANGUAGE plpgsql AS $$
DECLARE r cash_registers%ROWTYPE; v_id UUID;
BEGIN
  SELECT * INTO r FROM cash_registers WHERE id = p_register FOR SHARE;
  IF NOT FOUND OR NOT r.active THEN
    RAISE EXCEPTION 'Caisse introuvable ou inactive' USING ERRCODE = 'FG005';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM users WHERE id = p_user AND store_id = r.store_id AND active) THEN
    RAISE EXCEPTION 'Utilisateur invalide' USING ERRCODE = 'FG004';
  END IF;
  PERFORM fn_check_user_location(r.store_id, p_user, r.store_location_id);
  IF COALESCE(p_opening_amount, -1) < 0 THEN
    RAISE EXCEPTION 'Fond de caisse obligatoire (0 ou plus)' USING ERRCODE = 'FG005';
  END IF;
  IF EXISTS (SELECT 1 FROM cash_sessions WHERE cash_register_id = p_register AND status = 'OPEN') THEN
    RAISE EXCEPTION 'Une session est deja ouverte sur la caisse %', r.code USING ERRCODE = 'FG002';
  END IF;
  INSERT INTO cash_sessions(store_id, cash_register_id, opened_by, opening_amount)
  VALUES (r.store_id, p_register, p_user, p_opening_amount)
  RETURNING id INTO v_id;
  RETURN v_id;
END $$;

-- Cloture : montant attendu = fond de caisse + entrees - sorties (calcule ici, jamais fourni) ;
-- renvoie l'ecart (compte - attendu). Une session fermee ne se rouvre pas.
CREATE FUNCTION fn_close_cash_session(p_session UUID, p_user UUID, p_actual_amount NUMERIC)
RETURNS NUMERIC LANGUAGE plpgsql AS $$
DECLARE cs cash_sessions%ROWTYPE; v_loc UUID; v_expected NUMERIC(15,2);
BEGIN
  SELECT * INTO cs FROM cash_sessions WHERE id = p_session FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Session de caisse introuvable' USING ERRCODE = 'FG005'; END IF;
  IF cs.status <> 'OPEN' THEN
    RAISE EXCEPTION 'Session de caisse deja cloturee' USING ERRCODE = 'FG002';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM users WHERE id = p_user AND store_id = cs.store_id AND active) THEN
    RAISE EXCEPTION 'Utilisateur invalide' USING ERRCODE = 'FG004';
  END IF;
  SELECT store_location_id INTO v_loc FROM cash_registers WHERE id = cs.cash_register_id;
  PERFORM fn_check_user_location(cs.store_id, p_user, v_loc);
  IF COALESCE(p_actual_amount, -1) < 0 THEN
    RAISE EXCEPTION 'Montant compte obligatoire (0 ou plus)' USING ERRCODE = 'FG005';
  END IF;
  SELECT cs.opening_amount + COALESCE(sum(CASE direction WHEN 'IN' THEN amount ELSE -amount END), 0)
    INTO v_expected FROM cash_movements WHERE cash_session_id = p_session;
  UPDATE cash_sessions
     SET status = 'CLOSED', closed_at = now(), closed_by = p_user,
         expected_closing_amount = v_expected, actual_closing_amount = p_actual_amount,
         difference_amount = p_actual_amount - v_expected
   WHERE id = p_session;
  RETURN p_actual_amount - v_expected;
END $$;

-- ---------------------------------------------------------------------------
-- 3. Depenses [C34]
-- ---------------------------------------------------------------------------
-- Enregistre une depense payee : decaissement (fn_record_payment, sans tiers), mouvement de caisse
-- EXPENSE pour les especes, puis la depense numerotee. Renvoie l'identifiant de la depense.
-- Boutique : celle de la caisse pour les especes (une autre boutique est refusee), sinon facultative.
CREATE FUNCTION fn_record_expense(p_store UUID, p_user UUID, p_category UUID, p_store_location UUID,
                                  p_description TEXT, p_amount NUMERIC, p_method TEXT,
                                  p_cash_session UUID DEFAULT NULL, p_reference TEXT DEFAULT NULL,
                                  p_expense_date TIMESTAMPTZ DEFAULT NULL)
RETURNS UUID LANGUAGE plpgsql AS $$
DECLARE v_loc UUID := p_store_location; v_reg_loc UUID; v_pay UUID; v_id UUID; v_number TEXT;
BEGIN
  IF COALESCE(trim(p_description), '') = '' OR COALESCE(p_amount, 0) <= 0 THEN
    RAISE EXCEPTION 'Libelle et montant positif obligatoires' USING ERRCODE = 'FG005';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM users WHERE id = p_user AND store_id = p_store AND active) THEN
    RAISE EXCEPTION 'Utilisateur invalide' USING ERRCODE = 'FG004';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM expense_categories WHERE id = p_category AND store_id = p_store AND active) THEN
    RAISE EXCEPTION 'Categorie de depense inconnue ou inactive' USING ERRCODE = 'FG004';
  END IF;
  IF p_cash_session IS NOT NULL THEN
    SELECT r.store_location_id INTO v_reg_loc FROM cash_sessions cs JOIN cash_registers r ON r.id = cs.cash_register_id
     WHERE cs.id = p_cash_session AND cs.store_id = p_store;
    IF NOT FOUND THEN RAISE EXCEPTION 'Session de caisse inconnue' USING ERRCODE = 'FG004'; END IF;
    IF v_loc IS NOT NULL AND v_loc <> v_reg_loc THEN
      RAISE EXCEPTION 'La caisse n''appartient pas a la boutique de la depense' USING ERRCODE = 'FG004';
    END IF;
    v_loc := v_reg_loc;
  END IF;
  IF v_loc IS NOT NULL THEN
    IF NOT EXISTS (SELECT 1 FROM store_locations WHERE id = v_loc AND store_id = p_store) THEN
      RAISE EXCEPTION 'Boutique inconnue' USING ERRCODE = 'FG004';
    END IF;
    PERFORM fn_check_user_location(p_store, p_user, v_loc);
  END IF;

  v_number := fn_next_document_number(p_store, 'EXPENSE', 'DEP');
  v_pay := fn_record_payment(p_store, p_user, 'OUT', p_method, p_amount,
                             p_cash_session => p_cash_session, p_reference => p_reference);
  UPDATE payments SET notes = 'Depense ' || v_number WHERE id = v_pay;
  UPDATE cash_movements SET movement_type = 'EXPENSE', description = left(p_description, 500)
   WHERE payment_id = v_pay;
  INSERT INTO expenses(store_id, store_location_id, expense_category_id, expense_number, expense_date,
                       description, amount, payment_id, status, created_by)
  VALUES (p_store, v_loc, p_category, v_number, COALESCE(p_expense_date, now()),
          p_description, p_amount, v_pay, 'CONFIRMED', p_user)
  RETURNING id INTO v_id;
  RETURN v_id;
END $$;

-- Annule une depense et son paiement ; les especes sont contre-passees dans leur session,
-- qui doit etre encore ouverte (FG002 sinon, comme pour tout paiement especes).
CREATE FUNCTION fn_cancel_expense(p_expense UUID, p_user UUID, p_reason TEXT) RETURNS void LANGUAGE plpgsql AS $$
DECLARE e expenses%ROWTYPE;
BEGIN
  IF COALESCE(trim(p_reason), '') = '' THEN
    RAISE EXCEPTION 'Motif d''annulation obligatoire' USING ERRCODE = 'FG005';
  END IF;
  SELECT * INTO e FROM expenses WHERE id = p_expense FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Depense introuvable' USING ERRCODE = 'FG005'; END IF;
  IF e.status <> 'CONFIRMED' THEN
    RAISE EXCEPTION 'Depense % deja %', e.expense_number, e.status USING ERRCODE = 'FG002';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM users WHERE id = p_user AND store_id = e.store_id AND active) THEN
    RAISE EXCEPTION 'Utilisateur invalide' USING ERRCODE = 'FG004';
  END IF;
  IF e.store_location_id IS NOT NULL THEN
    PERFORM fn_check_user_location(e.store_id, p_user, e.store_location_id);
  END IF;
  IF e.payment_id IS NOT NULL THEN
    UPDATE payments SET status = 'CANCELLED',
           notes = concat_ws(' | ', notes, 'Annulation : ' || p_reason)
     WHERE id = e.payment_id AND status <> 'CANCELLED';
  END IF;
  UPDATE expenses SET status = 'CANCELLED' WHERE id = p_expense;
END $$;

-- ---------------------------------------------------------------------------
-- 4. Droits
-- ---------------------------------------------------------------------------
-- le verrou FOR SHARE exige un droit UPDATE, retire ci-dessous a l'application : SECURITY DEFINER
ALTER FUNCTION trg_cash_movements_check() SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_open_cash_session(UUID, UUID, NUMERIC)  SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_close_cash_session(UUID, UUID, NUMERIC) SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_record_expense(UUID, UUID, UUID, UUID, TEXT, NUMERIC, TEXT, UUID, TEXT, TIMESTAMPTZ)
                                                          SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_cancel_expense(UUID, UUID, TEXT)        SECURITY DEFINER SET search_path = public, pg_temp;

REVOKE EXECUTE ON FUNCTION trg_cash_movements_check(), fn_open_cash_session(UUID, UUID, NUMERIC),
  fn_close_cash_session(UUID, UUID, NUMERIC),
  fn_record_expense(UUID, UUID, UUID, UUID, TEXT, NUMERIC, TEXT, UUID, TEXT, TIMESTAMPTZ),
  fn_cancel_expense(UUID, UUID, TEXT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION fn_open_cash_session(UUID, UUID, NUMERIC), fn_close_cash_session(UUID, UUID, NUMERIC),
  fn_record_expense(UUID, UUID, UUID, UUID, TEXT, NUMERIC, TEXT, UUID, TEXT, TIMESTAMPTZ),
  fn_cancel_expense(UUID, UUID, TEXT)
TO fasogestion_app;

-- sessions de caisse et depenses : lecture seule pour l'application (fonctions ci-dessus)
REVOKE INSERT, UPDATE ON cash_sessions, expenses FROM fasogestion_app;
-- mouvements de caisse : ajout seul (apports et retraits manuels), jamais de modification
REVOKE UPDATE ON cash_movements FROM fasogestion_app;
GRANT SELECT ON v_sale_returned_credit, v_sales_balance, v_customer_balance, v_supplier_balance TO fasogestion_app;
