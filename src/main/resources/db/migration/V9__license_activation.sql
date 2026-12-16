-- FasoGestion - V9 : activation d'une licence par cle signee
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
--
-- Principe (voir docs/LICENCE.md) :
--   - l'editeur signe une cle (Ed25519) qui contient l'identifiant de l'entreprise, la formule et les dates ;
--   - l'application verifie la signature avec la cle publique de l'editeur, hors ligne, puis appelle
--     fn_activate_license, seul chemin d'ecriture des tables licenses et subscriptions pour le role applicatif ;
--   - la base garde la cle complete (payload + signature) pour pouvoir la reverifier plus tard.
-- Nouveau code d'erreur : FG012 cle de licence refusee.

-- Abonnement <-> cle qui l'a cree (NULL pour les abonnements poses a la main avant V9 ou par l'editeur)
ALTER TABLE subscriptions ADD COLUMN license_id UUID REFERENCES licenses(id);
CREATE UNIQUE INDEX ux_subscriptions_license ON subscriptions(license_id) WHERE license_id IS NOT NULL;

-- Enregistre une cle deja verifiee par l'application et en fait l'abonnement courant de l'entreprise.
-- Les abonnements precedents (non annules) passent en CANCELLED : la nouvelle cle les remplace
-- (renouvellement, changement de formule, ou leve d'une revocation par une nouvelle cle de l'editeur).
CREATE FUNCTION fn_activate_license(p_store UUID, p_user UUID, p_serial TEXT, p_payload JSONB, p_signature TEXT,
                                    p_plan_code TEXT, p_period TEXT, p_starts TIMESTAMPTZ, p_ends TIMESTAMPTZ,
                                    p_issued TIMESTAMPTZ)
RETURNS UUID LANGUAGE plpgsql AS $$
DECLARE v_plan UUID; v_lic UUID; v_sub UUID; v_cur_end TIMESTAMPTZ;
BEGIN
  -- verrou de l'entreprise : deux activations simultanees passent l'une apres l'autre
  PERFORM 1 FROM stores WHERE id = p_store FOR UPDATE;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Entreprise introuvable' USING ERRCODE = 'FG004';
  END IF;
  IF NOT EXISTS (
      SELECT 1 FROM users u
        JOIN user_roles ur ON ur.user_id = u.id AND ur.store_id = u.store_id
        JOIN role_permissions rp ON rp.role_id = ur.role_id
        JOIN permissions pe ON pe.id = rp.permission_id AND pe.code = 'SETTINGS_MANAGE'
       WHERE u.id = p_user AND u.store_id = p_store AND u.active) THEN
    RAISE EXCEPTION 'Utilisateur invalide ou sans le droit SETTINGS_MANAGE' USING ERRCODE = 'FG004';
  END IF;
  SELECT id INTO v_plan FROM subscription_plans WHERE code = p_plan_code AND active;
  IF NOT FOUND THEN
    RAISE EXCEPTION 'Formule % inconnue', p_plan_code USING ERRCODE = 'FG012';
  END IF;
  IF p_period NOT IN ('MONTHLY', 'YEARLY') OR p_starts IS NULL OR p_ends IS NULL OR p_ends <= p_starts THEN
    RAISE EXCEPTION 'Dates ou periodicite de la cle incoherentes' USING ERRCODE = 'FG012';
  END IF;
  IF p_ends <= now() THEN
    RAISE EXCEPTION 'Cle expiree le %', p_ends USING ERRCODE = 'FG012';
  END IF;
  IF EXISTS (SELECT 1 FROM licenses WHERE license_serial = p_serial) THEN
    RAISE EXCEPTION 'Cle % deja enregistree', p_serial USING ERRCODE = 'FG012',
      HINT = 'Chaque cle ne s''enregistre qu''une fois : demandez une nouvelle cle pour renouveler';
  END IF;
  -- une cle ne raccourcit pas une licence en cours (une licence revoquee, statut EXPIRED, ne compte pas)
  SELECT max(ends_at) INTO v_cur_end FROM subscriptions
   WHERE store_id = p_store AND status NOT IN ('CANCELLED', 'EXPIRED');
  IF v_cur_end IS NOT NULL AND p_ends < v_cur_end THEN
    RAISE EXCEPTION 'Cette cle se termine avant la licence en cours (%)', v_cur_end USING ERRCODE = 'FG012';
  END IF;

  INSERT INTO licenses(store_id, installation_uuid, license_serial, payload, digital_signature,
                       issued_at, expires_at, status)
  VALUES (p_store, p_store, p_serial, p_payload, p_signature, LEAST(p_issued, p_starts), p_ends, 'ACTIVE')
  RETURNING id INTO v_lic;
  UPDATE licenses SET status = 'EXPIRED'
   WHERE store_id = p_store AND id <> v_lic AND status IN ('ACTIVE', 'GRACE');
  UPDATE subscriptions SET status = 'CANCELLED'
   WHERE store_id = p_store AND status <> 'CANCELLED';
  INSERT INTO subscriptions(store_id, plan_id, billing_period, starts_at, ends_at, status, license_id)
  VALUES (p_store, v_plan, p_period, p_starts, p_ends, 'ACTIVE', v_lic)
  RETURNING id INTO v_sub;
  RETURN v_sub;
END $$;

-- Ecran "Licence" : memes colonnes que V6, plus celles utiles a l'affichage (ajoutees en fin de vue)
CREATE OR REPLACE VIEW v_license_status AS
SELECT s.id AS store_id, fn_license_state(s.id) AS license_state,
       su.ends_at, sp.grace_days, su.ends_at + make_interval(days => sp.grace_days) AS restricted_from,
       sp.code AS plan_code, sp.max_users, sp.max_locations,
       s.code AS store_code, s.name AS store_name, sp.name AS plan_name, su.billing_period, su.starts_at,
       l.license_serial, l.created_at AS activated_at
  FROM stores s
  LEFT JOIN LATERAL (SELECT * FROM subscriptions x WHERE x.store_id = s.id AND x.status <> 'CANCELLED'
                      ORDER BY x.ends_at DESC LIMIT 1) su ON TRUE
  LEFT JOIN subscription_plans sp ON sp.id = su.plan_id
  LEFT JOIN licenses l ON l.id = su.license_id;

-- ---- Droits ----
-- Le role applicatif n'ecrit plus directement licences et abonnements : uniquement par fn_activate_license,
-- appelee apres verification de la signature. (Le proprietaire du schema garde tous les droits.)
ALTER FUNCTION fn_activate_license(UUID, UUID, TEXT, JSONB, TEXT, TEXT, TEXT, TIMESTAMPTZ, TIMESTAMPTZ, TIMESTAMPTZ)
  SECURITY DEFINER SET search_path = public, pg_temp;
REVOKE EXECUTE ON FUNCTION fn_activate_license(UUID, UUID, TEXT, JSONB, TEXT, TEXT, TEXT, TIMESTAMPTZ, TIMESTAMPTZ, TIMESTAMPTZ)
  FROM PUBLIC;
GRANT EXECUTE ON FUNCTION fn_activate_license(UUID, UUID, TEXT, JSONB, TEXT, TEXT, TEXT, TIMESTAMPTZ, TIMESTAMPTZ, TIMESTAMPTZ)
  TO fasogestion_app;
REVOKE INSERT, UPDATE, DELETE ON subscriptions, licenses FROM fasogestion_app;
GRANT SELECT ON v_license_status TO fasogestion_app;
