-- V9 : activation d'une licence par cle signee (fn_activate_license), executee sous le role applicatif.
-- La signature est verifiee par l'application ; ici on teste les regles et les droits de la base.
\set ON_ERROR_STOP 1
-- Entreprise A9 sans licence, avec un administrateur (role ADMIN = toutes les permissions) et un vendeur
INSERT INTO stores(id,code,name) VALUES (test.id('A9'),'A9','Boutique activation');
INSERT INTO users(id,store_id,username,password_hash) VALUES (test.id('A9adm'),test.id('A9'),'admin','x');
INSERT INTO roles(id,store_id,code,name,system_role) VALUES
 (test.id('A9rA'),test.id('A9'),'ADMIN','Administrateur',true),
 (test.id('A9rV'),test.id('A9'),'VENDEUR','Vendeur',true);
INSERT INTO role_permissions(role_id,permission_id) SELECT test.id('A9rA'),id FROM permissions;
INSERT INTO role_permissions(role_id,permission_id) SELECT test.id('A9rV'),id FROM permissions WHERE code IN ('SALE_CREATE','PRODUCT_READ');
INSERT INTO user_roles(store_id,user_id,role_id) VALUES (test.id('A9'),test.id('A9adm'),test.id('A9rA'));

CREATE FUNCTION test.a9_activate(p_serial TEXT, p_plan TEXT, p_ends TIMESTAMPTZ, p_user TEXT DEFAULT 'A9adm',
                                 p_store TEXT DEFAULT 'A9') RETURNS UUID LANGUAGE sql AS $$
  SELECT fn_activate_license(test.id(p_store), test.id(p_user), p_serial,
    jsonb_build_object('v',1,'serial',p_serial,'plan',p_plan), 'signature-de-test', p_plan, 'YEARLY',
    now() - interval '1 day', p_ends, now() - interval '1 day') $$;
GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA test TO fasogestion_app;

SET ROLE fasogestion_app;
DO $$ BEGIN
PERFORM test.check('v9-licence','installation : etat NONE', fn_license_state(test.id('A9'))='NONE');
PERFORM test.expect_fail('v9-licence','installation : catalogue bloque avant activation',
  $q$INSERT INTO categories(store_id,name) VALUES (test.id('A9'),'Boissons')$q$, 'FG011');

-- ecriture directe interdite : seul fn_activate_license enregistre une licence
PERFORM test.expect_fail('v9-licence','l''application ne peut pas inserer un abonnement directement',
  $q$INSERT INTO subscriptions(store_id,plan_id,billing_period,starts_at,ends_at,status)
     SELECT test.id('A9'),id,'YEARLY',now(),now()+interval '1 year','ACTIVE' FROM subscription_plans WHERE code='MULTI'$q$, '42501');
PERFORM test.expect_fail('v9-licence','l''application ne peut pas prolonger un abonnement',
  $q$UPDATE subscriptions SET ends_at = ends_at + interval '10 years'$q$, '42501');
PERFORM test.expect_fail('v9-licence','l''application ne peut pas inserer une licence directement',
  $q$INSERT INTO licenses(store_id,installation_uuid,license_serial,payload,digital_signature,issued_at)
     VALUES (test.id('A9'),test.id('A9'),'X','{}','x',now())$q$, '42501');

-- regles de fn_activate_license
PERFORM test.expect_fail('v9-licence','activation refusee a un utilisateur d''une autre entreprise',
  $q$SELECT test.a9_activate('A9-K0','PRO',now()+interval '1 year','A9adm','S1')$q$, 'FG004');
PERFORM test.expect_fail('v9-licence','formule inconnue refusee',
  $q$SELECT test.a9_activate('A9-K0','OR',now()+interval '1 year')$q$, 'FG012');
PERFORM test.expect_fail('v9-licence','cle deja expiree refusee',
  $q$SELECT test.a9_activate('A9-K0','PRO',now()-interval '1 hour')$q$, 'FG012');
PERFORM test.expect_ok('v9-licence','activation d''une cle PRO valable un an',
  $q$SELECT test.a9_activate('A9-K1','PRO',now()+interval '1 year')$q$);
PERFORM test.check('v9-licence','apres activation : etat ACTIVE, formule PRO, numero de cle visible',
  (SELECT license_state='ACTIVE' AND plan_code='PRO' AND license_serial='A9-K1' AND store_code='A9'
     FROM v_license_status WHERE store_id=test.id('A9')));
PERFORM test.expect_ok('v9-licence','apres activation : catalogue debloque',
  $q$INSERT INTO categories(store_id,name) VALUES (test.id('A9'),'Boissons')$q$);
INSERT INTO users(id,store_id,username,password_hash) VALUES (test.id('A9vdr'),test.id('A9'),'vendeur','x');
INSERT INTO user_roles(store_id,user_id,role_id) VALUES (test.id('A9'),test.id('A9vdr'),test.id('A9rV'));
PERFORM test.expect_fail('v9-licence','activation refusee a un vendeur (sans SETTINGS_MANAGE)',
  $q$SELECT test.a9_activate('A9-K9','MULTI',now()+interval '3 years','A9vdr')$q$, 'FG004');
PERFORM test.expect_fail('v9-licence','une cle ne s''enregistre qu''une fois',
  $q$SELECT test.a9_activate('A9-K1','PRO',now()+interval '2 years')$q$, 'FG012');
PERFORM test.expect_fail('v9-licence','une cle ne raccourcit pas la licence en cours',
  $q$SELECT test.a9_activate('A9-K2','MULTI',now()+interval '6 months')$q$, 'FG012');
PERFORM test.expect_ok('v9-licence','renouvellement : nouvelle cle MULTI sur deux ans',
  $q$SELECT test.a9_activate('A9-K3','MULTI',now()+interval '2 years')$q$);
PERFORM test.check('v9-licence','renouvellement : un seul abonnement courant, l''ancien remplace',
  (SELECT count(*) FILTER (WHERE status <> 'CANCELLED') = 1 AND count(*) = 2 FROM subscriptions WHERE store_id=test.id('A9'))
  AND (SELECT plan_code='MULTI' AND license_serial='A9-K3' FROM v_license_status WHERE store_id=test.id('A9')));
PERFORM test.check('v9-licence','renouvellement : l''ancienne cle passe en EXPIRED, la nouvelle est ACTIVE',
  (SELECT string_agg(license_serial || '=' || status, ',' ORDER BY license_serial) = 'A9-K1=EXPIRED,A9-K3=ACTIVE'
     FROM licenses WHERE store_id=test.id('A9')));
END $$;
RESET ROLE;

-- licence revoquee par l'editeur (statut EXPIRED force) : une nouvelle cle, meme plus courte, la remplace
UPDATE subscriptions SET status='EXPIRED' WHERE store_id=test.id('A9') AND status='ACTIVE';
SET ROLE fasogestion_app;
DO $$ BEGIN
PERFORM test.check('v9-licence','revocation : etat EXPIRED', fn_license_state(test.id('A9'))='EXPIRED');
PERFORM test.expect_ok('v9-licence','revocation levee par une nouvelle cle',
  $q$SELECT test.a9_activate('A9-K4','PRO',now()+interval '1 month')$q$);
PERFORM test.check('v9-licence','apres nouvelle cle : etat ACTIVE', fn_license_state(test.id('A9'))='ACTIVE');
END $$;
RESET ROLE;
