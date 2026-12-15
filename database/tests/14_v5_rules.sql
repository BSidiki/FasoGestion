-- V5 : annulation de vente, plafond de credit, limites d'abonnement, cycles de categories, retours arriere
\set ON_ERROR_STOP 1
INSERT INTO customers(id,store_id,code,name,credit_limit) VALUES
 (test.id('C3'),test.id('S1'),'C3','Client plafonne 30 000',30000),
 (test.id('C0'),test.id('S1'),'C0','Client sans credit',0);

DO $$
DECLARE b RECORD; b0 RECORD; v_cash0 NUMERIC; n INT;
BEGIN
-- =================== 1. Annulation d'une vente validee ===================
b0 := test.bal('D1','riz');
PERFORM test.new_sale('AN1','PV1','D1','C1');
PERFORM test.add_sale_line('AN1','AN1_a','riz_sac',2,15500);
PERFORM test.add_sale_line('AN1','AN1_b','riz_kg',10,650);
PERFORM fn_validate_sale(test.id('AN1'),test.id('admin'));
PERFORM fn_cancel_sale(test.id('AN1'),test.id('admin'),'Erreur de saisie');
b := test.bal('D1','riz');
PERFORM test.check('annulation','vente validee annulee : 60 kg remis en stock, CUMP inchange',
  b.qty = b0.qty AND b.cump = b0.cump, format('%s -> %s', b0, b));
PERFORM test.check('annulation','un mouvement REVERSAL par ligne, au cout fige de la vente',
  (SELECT count(*) FROM stock_movements m JOIN sale_items si ON si.id=m.sale_item_id
    WHERE si.sale_id=test.id('AN1') AND m.movement_type='REVERSAL' AND m.unit_cost=si.cost_unit_price_snapshot) = 2);
PERFORM test.check('annulation','statut CANCELLED avec auteur, date et motif',
  (SELECT status='CANCELLED' AND cancelled_by=test.id('admin') AND cancelled_at IS NOT NULL FROM sales WHERE id=test.id('AN1')));
PERFORM test.expect_fail('annulation','double annulation refusee',
  $q$SELECT fn_cancel_sale(test.id('AN1'),test.id('admin'),'encore')$q$, 'FG002');
PERFORM test.expect_fail('annulation','motif obligatoire',
  $q$SELECT test.new_sale('AN0','PV1','D1','C1'); SELECT fn_cancel_sale(test.id('AN0'),test.id('admin'),'  ')$q$, 'FG005');
PERFORM test.expect_fail('annulation','vente deja retournee : annulation refusee (passer par un retour)',
  $q$SELECT fn_cancel_sale(test.id('V1'),test.id('admin'),'test')$q$, 'FG002');
PERFORM test.expect_ok('annulation','brouillon annule sans mouvement de stock',
  $q$SELECT test.new_sale('AN2','PV1','D1','C1'); SELECT test.add_sale_line('AN2','AN2_l','riz_kg',1,650);
     SELECT fn_cancel_sale(test.id('AN2'),test.id('admin'),'Client parti')$q$);

-- annulation avec paiements
v_cash0 := (SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id=test.id('SESS1'));
PERFORM test.new_sale('AN3','PV1','D1','C1');
PERFORM test.add_sale_line('AN3','AN3_l','riz_kg',4,650);
PERFORM fn_checkout_sale(test.id('AN3'),test.id('admin'),'[{"method":"CASH","amount":2000},{"method":"ORANGE_MONEY","amount":600}]',test.id('SESS1'));
PERFORM test.expect_fail('annulation','vente payee : annulation refusee sans annuler les paiements',
  $q$SELECT fn_cancel_sale(test.id('AN3'),test.id('admin'),'Retour client')$q$, 'FG002');
PERFORM fn_cancel_sale(test.id('AN3'),test.id('admin'),'Retour client', p_cancel_payments => TRUE);
PERFORM test.check('annulation','avec annulation des paiements : especes contre-passees, caisse revenue au niveau initial',
  (SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id=test.id('SESS1')) = v_cash0
  AND NOT EXISTS (SELECT 1 FROM payment_allocations a JOIN payments p ON p.id=a.payment_id
                   WHERE a.sale_id=test.id('AN3') AND p.status<>'CANCELLED'));

-- =================== 2. Plafond de credit ===================
PERFORM test.new_sale('CL1','PV1','D1','C3');
PERFORM test.add_sale_line('CL1','CL1_l','riz_kg',20,1000);          -- 20 000 a credit
PERFORM fn_validate_sale(test.id('CL1'),test.id('admin'));
SET CONSTRAINTS ALL IMMEDIATE; SET CONSTRAINTS ALL DEFERRED;
PERFORM test.check('credit','encours 20 000 / plafond 30 000 : accepte, credit disponible 10 000',
  (SELECT outstanding=20000 AND available_credit=10000 FROM v_customer_balance WHERE customer_id=test.id('C3')));
PERFORM test.expect_fail('credit','2e vente de 15 000 a credit : plafond depasse (35 000 > 30 000)',
  $q$SELECT test.new_sale('CL2','PV1','D1','C3'); SELECT test.add_sale_line('CL2','CL2_l','riz_kg',15,1000);
     SELECT fn_validate_sale(test.id('CL2'),test.id('admin')); SET CONSTRAINTS ALL IMMEDIATE$q$, 'FG008');
SET CONSTRAINTS ALL DEFERRED;
PERFORM test.expect_ok('credit','meme vente avec 5 000 payes au comptoir : encours 30 000, accepte',
  $q$SELECT test.new_sale('CL3','PV1','D1','C3'); SELECT test.add_sale_line('CL3','CL3_l','riz_kg',15,1000);
     SELECT fn_checkout_sale(test.id('CL3'),test.id('admin'),'[{"method":"MOOV_MONEY","amount":5000}]',NULL);
     SET CONSTRAINTS ALL IMMEDIATE$q$);
SET CONSTRAINTS ALL DEFERRED;
PERFORM test.expect_fail('credit','client a plafond 0 : aucun credit',
  $q$SELECT test.new_sale('CL4','PV1','D1','C0'); SELECT test.add_sale_line('CL4','CL4_l','riz_kg',1,1000);
     SELECT fn_validate_sale(test.id('CL4'),test.id('admin')); SET CONSTRAINTS ALL IMMEDIATE$q$, 'FG008');
SET CONSTRAINTS ALL DEFERRED;
PERFORM test.expect_ok('credit','client a plafond 0 qui paie comptant : accepte',
  $q$SELECT test.new_sale('CL5','PV1','D1','C0'); SELECT test.add_sale_line('CL5','CL5_l','riz_kg',1,1000);
     SELECT fn_checkout_sale(test.id('CL5'),test.id('admin'),'[{"method":"ORANGE_MONEY","amount":1000}]',NULL);
     SET CONSTRAINTS ALL IMMEDIATE$q$);
SET CONSTRAINTS ALL DEFERRED;

-- =================== 3. Limites d'abonnement (S1 : 2 utilisateurs, 2 boutiques actifs) ===================
PERFORM test.expect_fail('abonnement','passer en ESSENTIEL (1 boutique max) avec 2 boutiques actives : refuse',
  $q$UPDATE subscriptions SET plan_id=(SELECT id FROM subscription_plans WHERE code='ESSENTIEL') WHERE id=test.id('SUB1')$q$, 'FG009');
UPDATE subscriptions SET plan_id=(SELECT id FROM subscription_plans WHERE code='PRO'), status='ACTIVE' WHERE id=test.id('SUB1');
PERFORM test.expect_ok('abonnement','formule PRO : 3e boutique acceptee',
  $q$INSERT INTO store_locations(store_id,code,name) VALUES (test.id('S1'),'PV3','Boutique Pissy')$q$);
PERFORM test.expect_fail('abonnement','formule PRO : 4e boutique refusee',
  $q$INSERT INTO store_locations(store_id,code,name) VALUES (test.id('S1'),'PV4','Boutique 4')$q$, 'FG009');
PERFORM test.expect_ok('abonnement','formule PRO : utilisateurs 3 a 5 acceptes',
  $q$INSERT INTO users(store_id,username,password_hash) SELECT test.id('S1'),'u'||i,'x' FROM generate_series(3,5) i$q$);
PERFORM test.expect_fail('abonnement','formule PRO : 6e utilisateur refuse',
  $q$INSERT INTO users(store_id,username,password_hash) VALUES (test.id('S1'),'u6','x')$q$, 'FG009');
PERFORM test.expect_ok('abonnement','desactiver un utilisateur libere une place',
  $q$UPDATE users SET active=false WHERE store_id=test.id('S1') AND username='u5';
     INSERT INTO users(store_id,username,password_hash) VALUES (test.id('S1'),'u6','x')$q$);
PERFORM test.expect_fail('abonnement','reactiver un utilisateur au-dela de la limite refuse',
  $q$UPDATE users SET active=true WHERE store_id=test.id('S1') AND username='u5'$q$, 'FG009');
PERFORM test.expect_ok('abonnement','passage a la formule MULTI : limites levees',
  $q$UPDATE subscriptions SET plan_id=(SELECT id FROM subscription_plans WHERE code='MULTI') WHERE id=test.id('SUB1');
     INSERT INTO store_locations(store_id,code,name) VALUES (test.id('S1'),'PV4','Boutique 4')$q$);
PERFORM test.expect_fail('abonnement','retour a ESSENTIEL avec 4 boutiques refuse',
  $q$UPDATE subscriptions SET plan_id=(SELECT id FROM subscription_plans WHERE code='ESSENTIEL') WHERE id=test.id('SUB1')$q$, 'FG009');
PERFORM test.check('abonnement','plan MULTI : credit client et caisse inclus',
  (SELECT features @> '{"customers_credit":true,"cash":true,"multi_location":true}' FROM subscription_plans WHERE code='MULTI'));

-- =================== 4. Cycles de categories ===================
INSERT INTO categories(id,store_id,code,name) VALUES
 (test.id('catA'),test.id('S1'),'ALIM','Alimentation'),
 (test.id('catB'),test.id('S1'),'CER','Cereales'),
 (test.id('catC'),test.id('S1'),'RIZ','Riz');
UPDATE categories SET parent_id=test.id('catA') WHERE id=test.id('catB');
UPDATE categories SET parent_id=test.id('catB') WHERE id=test.id('catC');
PERFORM test.expect_fail('categories','A -> B -> C puis A sous C : cycle refuse',
  $q$UPDATE categories SET parent_id=test.id('catC') WHERE id=test.id('catA')$q$, 'FG010');
PERFORM test.expect_fail('categories','A sous B (son enfant direct) refuse',
  $q$UPDATE categories SET parent_id=test.id('catB') WHERE id=test.id('catA')$q$, 'FG010');
PERFORM test.expect_ok('categories','deplacer C sous A (pas de cycle) accepte',
  $q$UPDATE categories SET parent_id=test.id('catA') WHERE id=test.id('catC')$q$);

-- =================== 5. Retours arriere : echec au milieu d'une validation ===================
b0 := test.bal('D1','riz');
SELECT count(*) INTO n FROM stock_movements;
PERFORM test.new_sale('RB1','PV1','D1','C1');
PERFORM test.add_sale_line('RB1','RB1_a','riz_kg',5,650);         -- possible
PERFORM test.add_sale_line('RB1','RB1_b','sucre_kg',100000,800);   -- impossible
PERFORM test.expect_fail('retour arriere','vente a 2 lignes dont la 2e en rupture : refusee',
  $q$SELECT fn_validate_sale(test.id('RB1'),test.id('admin'))$q$, 'FG001');
PERFORM test.check('retour arriere','aucun effet partiel : stock riz, CUMP et journal inchanges, vente toujours DRAFT',
  (test.bal('D1','riz')).qty = b0.qty AND (test.bal('D1','riz')).cump = b0.cump
  AND (SELECT count(*) FROM stock_movements) = n
  AND (SELECT status FROM sales WHERE id=test.id('RB1'))='DRAFT'
  AND (SELECT cost_unit_price_snapshot FROM sale_items WHERE id=test.id('RB1_a'))=0);
PERFORM test.new_sale('RB2','PV1','D1','C1');
PERFORM test.add_sale_line('RB2','RB2_l','riz_kg',5,650);
PERFORM test.expect_fail('retour arriere','vente validee puis paiement refuse (caisse d''une autre boutique) : tout est annule',
  $q$SELECT fn_checkout_sale(test.id('RB2'),test.id('admin'),'[{"method":"CASH","amount":3250}]',test.id('SESS2'))$q$, 'FG004');
PERFORM test.check('retour arriere','apres l''echec du checkout : vente DRAFT, aucun paiement, stock et journal inchanges',
  (SELECT status FROM sales WHERE id=test.id('RB2'))='DRAFT'
  AND NOT EXISTS (SELECT 1 FROM payment_allocations WHERE sale_id=test.id('RB2'))
  AND (SELECT count(*) FROM stock_movements) = n AND (test.bal('D1','riz')).qty = b0.qty);
END $$;
