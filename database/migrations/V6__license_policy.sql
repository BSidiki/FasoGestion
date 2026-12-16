-- FasoGestion - V6 : politique de licence (active / periode de grace / expiree)   [C30]
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
--
-- Politique validee par NBS le 15/12/2026 :
--   Operation                         Licence active   Grace (apres echeance)   Expiree (apres la grace)
--   Consulter / exporter / sauvegarder   oui             oui                      oui
--   Creer ou reactiver un utilisateur    selon quota     non                      non
--   Creer ou reactiver une boutique      selon quota     non                      non
--   Enregistrer une vente                oui             oui                      non
--   Modifier le catalogue                oui             oui                      non
--   Autres operations commerciales       oui             oui                      non
--     (confirmation d'achat, reception, transfert entre depots)
--   Toujours autorises : encaissements et paiements, retours, annulations, inventaires, caisse.
--
-- Etat de licence d'une entreprise = abonnement le plus recent (hors CANCELLED) :
--   ACTIVE  : maintenant <= ends_at
--   GRACE   : ends_at < maintenant <= ends_at + grace_days (configurable par formule, 7 jours par defaut)
--   EXPIRED : au-dela, ou statut EXPIRED force (revocation)
--   NONE    : aucun abonnement (installation) : seuls le 1er utilisateur et la 1re boutique sont permis.
--
-- Rappel : la base applique la politique ; l'authenticite de la licence (signature de la table licenses)
-- reste verifiee par l'application, qui met a jour subscriptions.
-- Nouveau code d'erreur : FG011 licence expiree ou absente.

ALTER TABLE subscription_plans
  ADD COLUMN grace_days INTEGER NOT NULL DEFAULT 7 CHECK (grace_days BETWEEN 0 AND 90);

CREATE FUNCTION fn_license_state(p_store UUID) RETURNS TEXT LANGUAGE sql STABLE
SET search_path = public, pg_temp AS $$
  SELECT COALESCE((
    SELECT CASE
             WHEN su.status = 'EXPIRED' THEN 'EXPIRED'
             WHEN now() <= su.ends_at THEN 'ACTIVE'
             WHEN now() <= su.ends_at + make_interval(days => sp.grace_days) THEN 'GRACE'
             ELSE 'EXPIRED' END
      FROM subscriptions su JOIN subscription_plans sp ON sp.id = su.plan_id
     WHERE su.store_id = p_store AND su.status <> 'CANCELLED'
     ORDER BY su.ends_at DESC LIMIT 1), 'NONE') $$;

-- Vue pour l'ecran "Ma licence" de l'application
CREATE VIEW v_license_status AS
SELECT s.id AS store_id, fn_license_state(s.id) AS license_state,
       su.ends_at, sp.grace_days, su.ends_at + make_interval(days => sp.grace_days) AS restricted_from,
       sp.code AS plan_code, sp.max_users, sp.max_locations
  FROM stores s
  LEFT JOIN LATERAL (SELECT * FROM subscriptions x WHERE x.store_id = s.id AND x.status <> 'CANCELLED'
                      ORDER BY x.ends_at DESC LIMIT 1) su ON TRUE
  LEFT JOIN subscription_plans sp ON sp.id = su.plan_id;

-- Exige un etat de licence. p_level : 'ADMIN' (ACTIVE seulement) ou 'COMMERCIAL' (ACTIVE ou GRACE).
CREATE FUNCTION fn_require_license(p_store UUID, p_level TEXT, p_operation TEXT) RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_state TEXT := fn_license_state(p_store);
BEGIN
  IF v_state = 'ACTIVE' OR (p_level = 'COMMERCIAL' AND v_state = 'GRACE') THEN RETURN; END IF;
  RAISE EXCEPTION 'Licence % : operation "%" non autorisee', lower(v_state), p_operation
    USING ERRCODE = 'FG011',
          HINT = CASE p_level WHEN 'ADMIN' THEN 'Renouveler la licence pour creer des utilisateurs ou des boutiques'
                              ELSE 'Periode de grace depassee : renouveler la licence' END;
END $$;

-- ---- Utilisateurs et boutiques : licence ACTIVE + quota (remplace le controle V5) ----
-- Le controle de quota V5 est conserve tel quel ; il prend maintenant l'abonnement le plus recent.
CREATE OR REPLACE FUNCTION fn_check_subscription_limits(p_store UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_max_users INT; v_max_loc INT; v_plan TEXT; v_users INT; v_locs INT;
BEGIN
  PERFORM 1 FROM stores WHERE id = p_store FOR UPDATE;
  SELECT sp.max_users, sp.max_locations, sp.code INTO v_max_users, v_max_loc, v_plan
    FROM subscriptions su JOIN subscription_plans sp ON sp.id = su.plan_id
   WHERE su.store_id = p_store AND su.status <> 'CANCELLED'
   ORDER BY su.ends_at DESC LIMIT 1;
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

CREATE FUNCTION trg_license_admin() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_count INT;
BEGIN
  -- une ligne deja active qu'on met a jour (ex. changement de telephone) n'est pas une creation
  IF TG_OP = 'UPDATE' AND OLD.active AND OLD.store_id = NEW.store_id THEN RETURN NULL; END IF;
  IF fn_license_state(NEW.store_id) = 'NONE' THEN
    -- installation : premier utilisateur et premiere boutique autorises avant l'activation de la licence
    EXECUTE format('SELECT count(*) FROM %I WHERE store_id = $1 AND active', TG_TABLE_NAME)
      INTO v_count USING NEW.store_id;
    IF v_count <= 1 THEN RETURN NULL; END IF;
  END IF;
  PERFORM fn_require_license(NEW.store_id, 'ADMIN',
    CASE TG_TABLE_NAME WHEN 'users' THEN 'creer ou reactiver un utilisateur' ELSE 'creer ou reactiver une boutique' END);
  RETURN NULL;
END $$;
CREATE TRIGGER users_license AFTER INSERT OR UPDATE OF active, store_id ON users
  FOR EACH ROW WHEN (NEW.active) EXECUTE FUNCTION trg_license_admin();
CREATE TRIGGER store_locations_license AFTER INSERT OR UPDATE OF active, store_id ON store_locations
  FOR EACH ROW WHEN (NEW.active) EXECUTE FUNCTION trg_license_admin();

-- ---- Operations commerciales : licence ACTIVE ou en periode de grace ----
CREATE FUNCTION trg_license_commercial() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  PERFORM fn_require_license(NEW.store_id, 'COMMERCIAL', TG_ARGV[0]);
  RETURN NEW;
END $$;

-- ventes : au passage DRAFT -> VALIDATED (fn_validate_sale et fn_checkout_sale)
CREATE TRIGGER sales_license BEFORE UPDATE OF status ON sales
  FOR EACH ROW WHEN (OLD.status = 'DRAFT' AND NEW.status = 'VALIDATED')
  EXECUTE FUNCTION trg_license_commercial('enregistrer une vente');
CREATE TRIGGER purchases_license BEFORE UPDATE OF status ON purchases
  FOR EACH ROW WHEN (OLD.status = 'DRAFT' AND NEW.status = 'CONFIRMED')
  EXECUTE FUNCTION trg_license_commercial('confirmer un achat');
CREATE TRIGGER goods_receipts_license BEFORE UPDATE OF status ON goods_receipts
  FOR EACH ROW WHEN (OLD.status = 'DRAFT' AND NEW.status = 'VALIDATED')
  EXECUTE FUNCTION trg_license_commercial('receptionner un achat');
CREATE TRIGGER stock_transfers_license BEFORE UPDATE OF status ON stock_transfers
  FOR EACH ROW WHEN (OLD.status = 'DRAFT' AND NEW.status = 'VALIDATED')
  EXECUTE FUNCTION trg_license_commercial('transferer du stock');
-- catalogue
CREATE TRIGGER products_license BEFORE INSERT OR UPDATE ON products
  FOR EACH ROW EXECUTE FUNCTION trg_license_commercial('modifier le catalogue');
CREATE TRIGGER product_units_license BEFORE INSERT OR UPDATE ON product_units
  FOR EACH ROW EXECUTE FUNCTION trg_license_commercial('modifier le catalogue');
CREATE TRIGGER categories_license BEFORE INSERT OR UPDATE ON categories
  FOR EACH ROW EXECUTE FUNCTION trg_license_commercial('modifier le catalogue');
CREATE TRIGGER product_price_history_license BEFORE INSERT ON product_price_history
  FOR EACH ROW EXECUTE FUNCTION trg_license_commercial('modifier le catalogue');

-- ---- Droits ----
-- Les triggers s'executent avec les droits de l'appelant (fasogestion_app) : ceux qui appellent des
-- fonctions internes sont SECURITY DEFINER.
ALTER FUNCTION trg_license_admin()      SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION trg_license_commercial() SECURITY DEFINER SET search_path = public, pg_temp;
-- Correctif V5 : trg_subscription_limits appelait fn_check_subscription_limits, dont le droit
-- d'execution a ete retire a PUBLIC ; la creation d'un utilisateur par le role applicatif echouait.
ALTER FUNCTION trg_subscription_limits() SECURITY DEFINER SET search_path = public, pg_temp;
REVOKE EXECUTE ON FUNCTION fn_require_license(UUID, TEXT, TEXT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION fn_license_state(UUID) TO fasogestion_app;
GRANT SELECT ON v_license_status TO fasogestion_app;
