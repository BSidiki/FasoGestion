-- V6 : politique de licence (active / grace / expiree / absente), executee sous le role applicatif
\set ON_ERROR_STOP 1
-- Entreprise S3 en formule PRO active (preparee par l'administrateur)
INSERT INTO stores(id,code,name) VALUES (test.id('S3'),'S3','Boutique licence');
INSERT INTO subscriptions(id,store_id,plan_id,billing_period,starts_at,ends_at,status)
SELECT test.id('SUB3'),test.id('S3'),id,'MONTHLY',now()-interval '20 days',now()+interval '10 days','ACTIVE'
  FROM subscription_plans WHERE code='PRO';
INSERT INTO users(id,store_id,username,password_hash) VALUES (test.id('S3u'),test.id('S3'),'gerant','x');
INSERT INTO store_locations(id,store_id,code,name) VALUES (test.id('S3PV'),test.id('S3'),'PV1','PV');
INSERT INTO stock_locations(id,store_id,code,name) VALUES (test.id('S3D'),test.id('S3'),'D1','Depot');
INSERT INTO store_location_stock_locations VALUES (test.id('S3'),test.id('S3PV'),test.id('S3D'),true);
INSERT INTO customers(id,store_id,code,name) VALUES (test.id('S3c'),test.id('S3'),'C1','Client S3');
INSERT INTO products(id,store_id,name,base_unit_id) VALUES (test.id('S3p'),test.id('S3'),'Savon',(SELECT id FROM units WHERE code='UNIT'));
INSERT INTO product_units(id,store_id,product_id,unit_id,conversion_factor,is_base_unit) VALUES
 (test.id('S3pu'),test.id('S3'),test.id('S3p'),(SELECT id FROM units WHERE code='UNIT'),1,true);
SELECT fn_stock_initial(test.id('S3'),test.id('S3D'),test.id('S3p'),100,250,test.id('S3u'));

CREATE FUNCTION test.s3_sale(p_code TEXT) RETURNS UUID LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO sales(id,store_id,store_location_id,stock_location_id,customer_id,sale_number,created_by,subtotal,total_amount)
  VALUES (test.id(p_code),test.id('S3'),test.id('S3PV'),test.id('S3D'),test.id('S3c'),p_code,test.id('S3u'),300,300);
  INSERT INTO sale_items(store_id,sale_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_price,line_total)
  VALUES (test.id('S3'),test.id(p_code),test.id('S3p'),test.id('S3pu'),1,NULL,NULL,300,300);
  RETURN test.id(p_code);
END $$;
-- uniquement pour le test : deplacer l'echeance de la licence (role proprietaire)
CREATE FUNCTION test.s3_due(p_ends TIMESTAMPTZ) RETURNS void LANGUAGE sql SECURITY DEFINER AS $$
  UPDATE subscriptions SET starts_at = p_ends - interval '30 days', ends_at = p_ends WHERE id = test.id('SUB3') $$;
GRANT USAGE ON SCHEMA test TO fasogestion_app;
GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA test TO fasogestion_app;
GRANT ALL ON ALL TABLES IN SCHEMA test TO fasogestion_app;
GRANT ALL ON ALL SEQUENCES IN SCHEMA test TO fasogestion_app;
-- vente a credit validee pendant que la licence est active (pour tester l'encaissement apres expiration)
SELECT test.s3_sale('S3V0'); SELECT fn_validate_sale(test.id('S3V0'),test.id('S3u'));

SET ROLE fasogestion_app;
DO $$ BEGIN
-- ===================== Licence ACTIVE =====================
PERFORM test.check('licence','etat ACTIVE', fn_license_state(test.id('S3'))='ACTIVE');
PERFORM test.expect_ok('licence','active : creation d''un utilisateur par l''application (quota PRO)',
  $q$INSERT INTO users(store_id,username,password_hash) VALUES (test.id('S3'),'caissier1','x')$q$);
PERFORM test.expect_ok('licence','active : creation d''une boutique',
  $q$INSERT INTO store_locations(store_id,code,name) VALUES (test.id('S3'),'PV2','PV 2')$q$);

-- ===================== Periode de grace (echeance depassee de 2 jours, grace 7 jours) =====================
PERFORM test.s3_due(now() - interval '2 days');
PERFORM test.check('licence','etat GRACE, restrictions dans 5 jours',
  (SELECT license_state='GRACE' AND restricted_from::date = (now()+interval '5 days')::date FROM v_license_status WHERE store_id=test.id('S3')));
PERFORM test.expect_fail('licence','grace : creation d''un utilisateur refusee',
  $q$INSERT INTO users(store_id,username,password_hash) VALUES (test.id('S3'),'caissier2','x')$q$, 'FG011');
PERFORM test.expect_fail('licence','grace : creation d''une boutique refusee',
  $q$INSERT INTO store_locations(store_id,code,name) VALUES (test.id('S3'),'PV3','PV 3')$q$, 'FG011');
PERFORM test.expect_ok('licence','grace : vente enregistree',
  $q$SELECT test.s3_sale('S3V1'); SELECT fn_checkout_sale(test.id('S3V1'),test.id('S3u'),'[{"method":"ORANGE_MONEY","amount":300}]',NULL)$q$);
PERFORM test.expect_ok('licence','grace : catalogue modifiable',
  $q$UPDATE products SET name='Savon de Marseille' WHERE id=test.id('S3p')$q$);
PERFORM test.expect_ok('licence','grace : modification d''un utilisateur existant (pas une creation)',
  $q$UPDATE users SET phone='70000000' WHERE id=test.id('S3u')$q$);

-- ===================== Licence expiree (echeance depassee de 10 jours) =====================
PERFORM test.s3_due(now() - interval '10 days');
PERFORM test.check('licence','etat EXPIRED', fn_license_state(test.id('S3'))='EXPIRED');
PERFORM test.expect_fail('licence','expiree : vente refusee',
  $q$SELECT test.s3_sale('S3V2'); SELECT fn_checkout_sale(test.id('S3V2'),test.id('S3u'),'[{"method":"ORANGE_MONEY","amount":300}]',NULL)$q$, 'FG011');
PERFORM test.expect_fail('licence','expiree : modification du catalogue refusee',
  $q$UPDATE products SET name='Savon' WHERE id=test.id('S3p')$q$, 'FG011');
PERFORM test.expect_fail('licence','expiree : nouveau produit refuse',
  $q$INSERT INTO products(store_id,name,base_unit_id) VALUES (test.id('S3'),'Lessive',(SELECT id FROM units WHERE code='UNIT'))$q$, 'FG011');
PERFORM test.expect_fail('licence','expiree : reactivation d''un utilisateur refusee',
  $q$UPDATE users SET active=false WHERE username='caissier1' AND store_id=test.id('S3');
     UPDATE users SET active=true WHERE username='caissier1' AND store_id=test.id('S3')$q$, 'FG011');
PERFORM test.expect_ok('licence','expiree : consultation et export (lecture des ventes, du stock, des encours)',
  $q$SELECT count(*) FROM sales WHERE store_id=test.id('S3'); SELECT count(*) FROM stock_balances; SELECT count(*) FROM v_customer_balance$q$);
PERFORM test.expect_ok('licence','expiree : enregistrement d''une sauvegarde',
  $q$INSERT INTO backups(store_id,file_name,destination,status) VALUES (test.id('S3'),'s3.dump','D:/sauvegardes','RUNNING')$q$);
PERFORM test.expect_ok('licence','expiree : encaissement d''une creance client toujours possible',
  $q$SELECT fn_record_payment(test.id('S3'),test.id('S3u'),'IN','MOOV_MONEY',300,p_customer=>test.id('S3c'),p_sale=>test.id('S3V0'))$q$);
PERFORM test.expect_ok('licence','expiree : desactivation d''un utilisateur possible',
  $q$UPDATE users SET active=false WHERE username='caissier1' AND store_id=test.id('S3')$q$);
PERFORM test.expect_ok('licence','expiree : retour client possible',
  $q$INSERT INTO sales_returns(id,store_id,sale_id,return_number,created_by) VALUES (test.id('S3R'),test.id('S3'),test.id('S3V1'),'S3R',test.id('S3u'));
     INSERT INTO sales_return_items(store_id,sales_return_id,sale_item_id,quantity,base_quantity)
     SELECT test.id('S3'),test.id('S3R'),id,1,NULL FROM sale_items WHERE sale_id=test.id('S3V1');
     SELECT fn_validate_sales_return(test.id('S3R'),test.id('S3u'))$q$);
PERFORM test.expect_fail('licence','l''application ne peut pas prolonger la periode de grace',
  $q$UPDATE subscription_plans SET grace_days=90$q$, '42501');

-- ===================== Renouvellement =====================
PERFORM test.s3_due(now() + interval '30 days');
PERFORM test.expect_ok('licence','apres renouvellement : ventes a nouveau possibles',
  $q$SELECT test.s3_sale('S3V3'); SELECT fn_checkout_sale(test.id('S3V3'),test.id('S3u'),'[{"method":"ORANGE_MONEY","amount":300}]',NULL)$q$);
END $$;
RESET ROLE;

DO $$ BEGIN
-- ===================== Grace configurable et revocation =====================
UPDATE subscription_plans SET grace_days=0 WHERE code='PRO';
PERFORM test.s3_due(now() - interval '1 hour');
PERFORM test.check('licence','grace configuree a 0 jour : expiree des l''echeance', fn_license_state(test.id('S3'))='EXPIRED');
UPDATE subscription_plans SET grace_days=7 WHERE code='PRO';
PERFORM test.s3_due(now() + interval '30 days');
UPDATE subscriptions SET status='EXPIRED' WHERE id=test.id('SUB3');
PERFORM test.check('licence','licence revoquee (statut EXPIRED) : expiree meme avant l''echeance', fn_license_state(test.id('S3'))='EXPIRED');

-- ===================== Installation sans licence =====================
INSERT INTO stores(id,code,name) VALUES (test.id('S4'),'S4','Nouvelle installation');
PERFORM test.check('licence','sans abonnement : etat NONE', fn_license_state(test.id('S4'))='NONE');
PERFORM test.expect_ok('licence','installation : premier utilisateur et premiere boutique autorises',
  $q$INSERT INTO users(store_id,username,password_hash) VALUES (test.id('S4'),'admin','x');
     INSERT INTO store_locations(store_id,code,name) VALUES (test.id('S4'),'PV1','PV')$q$);
PERFORM test.expect_fail('licence','installation : 2e utilisateur refuse sans licence',
  $q$INSERT INTO users(store_id,username,password_hash) VALUES (test.id('S4'),'u2','x')$q$, 'FG011');
PERFORM test.expect_fail('licence','installation : catalogue refuse sans licence',
  $q$INSERT INTO products(store_id,name,base_unit_id) VALUES (test.id('S4'),'Riz',(SELECT id FROM units WHERE code='KG'))$q$, 'FG011');
END $$;
