-- Droits d'acces : tout ce fichier s'execute sous le role applicatif fasogestion_app
\set ON_ERROR_STOP 1
GRANT USAGE ON SCHEMA test TO fasogestion_app;
GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA test TO fasogestion_app;
GRANT ALL ON ALL TABLES IN SCHEMA test TO fasogestion_app;
GRANT ALL ON ALL SEQUENCES IN SCHEMA test TO fasogestion_app;
SET ROLE fasogestion_app;

DO $$ BEGIN
PERFORM test.check('droits','les tests tournent bien sous fasogestion_app (ni superutilisateur, ni proprietaire)',
  current_user = 'fasogestion_app' AND NOT (SELECT rolsuper FROM pg_roles WHERE rolname = current_user));

-- ---- Ce que l'application PEUT faire (parcours normal) ----
PERFORM test.expect_ok('droits','parcours vente complet : brouillon, lignes, encaissement Orange Money',
  $q$SELECT test.new_sale('SEC1','PV1','D1','C1'); SELECT test.add_sale_line('SEC1','SEC1_l','riz_kg',2,650);
     SELECT fn_checkout_sale(test.id('SEC1'),test.id('admin'),'[{"method":"ORANGE_MONEY","amount":1300}]',NULL)$q$);
PERFORM test.expect_ok('droits','parcours achat complet : brouillon, confirmation, reception validee',
  $q$INSERT INTO purchases(id,store_id,supplier_id,purchase_number,created_by,subtotal,total_amount)
     VALUES (test.id('SECA'),test.id('S1'),test.id('F1'),'SEC-A',test.id('admin'),12500,12500);
     INSERT INTO purchase_items(id,store_id,purchase_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_cost,line_total)
     VALUES (test.id('SECA_l'),test.id('S1'),test.id('SECA'),test.id('riz'),test.id('riz_sac'),1,NULL,NULL,12500,12500);
     SELECT fn_confirm_purchase(test.id('SECA'),test.id('admin'));
     INSERT INTO goods_receipts(id,store_id,purchase_id,stock_location_id,receipt_number,received_by)
     VALUES (test.id('SECA_r'),test.id('S1'),test.id('SECA'),test.id('D1'),'SEC-A-R',test.id('admin'));
     INSERT INTO goods_receipt_items(store_id,goods_receipt_id,purchase_item_id,quantity_received,base_quantity,unit_cost)
     VALUES (test.id('S1'),test.id('SECA_r'),test.id('SECA_l'),1,NULL,NULL);
     SELECT fn_validate_goods_receipt(test.id('SECA_r'),test.id('admin'))$q$);
PERFORM test.expect_ok('droits','stock initial via fn_stock_initial',
  $q$SELECT fn_stock_initial(test.id('S1'),test.id('D2'),test.id('sucre'),50,700,test.id('admin'))$q$);
PERFORM test.expect_fail('droits','stock initial en double refuse (utiliser un inventaire)',
  $q$SELECT fn_stock_initial(test.id('S1'),test.id('D2'),test.id('sucre'),50,700,test.id('admin'))$q$, 'FG002');
PERFORM test.expect_ok('droits','perte declaree via fn_record_loss',
  $q$SELECT fn_record_loss(test.id('S1'),test.id('D2'),test.id('sucre'),2,test.id('admin'),'Sac perce')$q$);
PERFORM test.expect_ok('droits','journal d''audit : ajout autorise',
  $q$INSERT INTO audit_logs(store_id,user_id,entity_name,entity_id,action) VALUES (test.id('S1'),test.id('admin'),'sales','x','TEST')$q$);

-- ---- Ce que l'application ne peut PAS faire ----
PERFORM test.expect_fail('droits','ecrire directement dans le journal des mouvements',
  $q$INSERT INTO stock_movements(store_id,stock_location_id,product_id,movement_type,quantity_delta,unit_cost,total_cost)
     VALUES (test.id('S1'),test.id('D1'),test.id('riz'),'INITIAL_STOCK',1000,1,1000)$q$, '42501');
PERFORM test.expect_fail('droits','modifier un solde de stock',
  $q$UPDATE stock_balances SET quantity_on_hand = quantity_on_hand + 100$q$, '42501');
PERFORM test.expect_fail('droits','appeler le moteur interne fn_stock_apply',
  $q$SELECT fn_stock_apply(test.id('S1'),test.id('D1'),test.id('riz'),'INITIAL_STOCK',1000,1)$q$, '42501');
PERFORM test.expect_fail('droits','valider une vente en changeant son statut (sans sortie de stock)',
  $q$UPDATE sales SET status='VALIDATED' WHERE id=test.id('SEC1')$q$, '42501');
PERFORM test.expect_fail('droits','creer une vente directement VALIDATED',
  $q$INSERT INTO sales(store_id,store_location_id,stock_location_id,sale_number,created_by,status)
     VALUES (test.id('S1'),test.id('PV1'),test.id('D1'),'SEC-X',test.id('admin'),'VALIDATED')$q$, '42501');
PERFORM test.expect_fail('droits','contourner le cache amount_paid avec set_config',
  $q$SELECT set_config('fasogestion.paid_sync','on',true); UPDATE sales SET amount_paid=0 WHERE id=test.id('SEC1')$q$, '42501');
PERFORM test.expect_fail('droits','modifier la quantite deja retournee d''une ligne',
  $q$UPDATE sale_items SET returned_quantity=0 WHERE id=test.id('V1_kg')$q$, '42501');
PERFORM test.expect_fail('droits','modifier le cout fige d''une ligne vendue',
  $q$UPDATE sale_items SET cost_unit_price_snapshot=0 WHERE id=test.id('V1_kg')$q$, '42501');
PERFORM test.expect_fail('droits','passer un achat a RECEIVED sans reception',
  $q$UPDATE purchases SET status='RECEIVED' WHERE id=test.id('SECA')$q$, '42501');
PERFORM test.expect_fail('droits','supprimer une vente',
  $q$DELETE FROM sales WHERE id=test.id('SEC1')$q$, '42501');
PERFORM test.expect_fail('droits','modifier le journal d''audit',
  $q$UPDATE audit_logs SET action='X'$q$, '42501');
PERFORM test.expect_fail('droits','toucher a la numerotation des documents',
  $q$UPDATE document_sequences SET last_value=0$q$, '42501');
PERFORM test.expect_fail('droits','modifier le catalogue des formules d''abonnement',
  $q$UPDATE subscription_plans SET max_users=NULL$q$, '42501');
PERFORM test.expect_fail('droits','creer un objet dans le schema public',
  $q$CREATE FUNCTION public.fn_stock_apply(x int) RETURNS int LANGUAGE sql AS 'SELECT 1'$q$, '42501');
END $$;
RESET ROLE;
