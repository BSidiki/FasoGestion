-- Paiements = source de verite financiere ; la caisse physique ne recoit que les especes
\set ON_ERROR_STOP 1
INSERT INTO cash_registers(id,store_id,store_location_id,code,name) VALUES
 (test.id('CAISSE1'),test.id('S1'),test.id('PV1'),'C1','Caisse PV1'),
 (test.id('CAISSE2'),test.id('S1'),test.id('PV2'),'C1','Caisse PV2');
INSERT INTO cash_sessions(id,store_id,cash_register_id,opened_by,opening_amount) VALUES
 (test.id('SESS1'),test.id('S1'),test.id('CAISSE1'),test.id('admin'),5000),
 (test.id('SESS2'),test.id('S1'),test.id('CAISSE2'),test.id('admin'),0);

DO $$
DECLARE v_rest NUMERIC; v_om UUID; v_cash UUID;
BEGIN
-- ===== Exemple : vente 25 000 F, 10 000 especes + 5 000 Orange Money, reste 10 000 a credit =====
PERFORM test.new_sale('EX','PV1','D1','C1');
PERFORM test.add_sale_line('EX','EX_l','riz_kg',20,1250);
v_rest := fn_checkout_sale(test.id('EX'), test.id('admin'),
  '[{"method":"CASH","amount":10000},{"method":"ORANGE_MONEY","amount":5000,"reference":"OM-778899"}]', test.id('SESS1'));
PERFORM test.check('paiements','exemple : total 25 000, encaisse 15 000, reste a payer 10 000',
  v_rest = 10000 AND (SELECT total_amount=25000 AND amount_paid=15000 AND remaining_due=10000 FROM v_sales_balance WHERE sale_id=test.id('EX')));
PERFORM test.check('paiements','exemple : detail par moyen = especes 10 000 + Orange Money 5 000',
  (SELECT jsonb_object_agg(payment_method, amount) FROM v_sale_payments_by_method WHERE sale_id=test.id('EX'))
    = '{"CASH":10000,"ORANGE_MONEY":5000}'::jsonb);
PERFORM test.check('caisse','exemple : la caisse physique n''augmente que de 10 000 (5 000 + 10 000 = 15 000 attendus)',
  (SELECT cash_in=10000 AND expected_cash=15000 FROM v_cash_session_totals WHERE cash_session_id=test.id('SESS1')));
PERFORM test.check('caisse','exemple : aucun mouvement de caisse pour le paiement Orange Money',
  NOT EXISTS (SELECT 1 FROM cash_movements m JOIN payments p ON p.id=m.payment_id WHERE p.payment_method<>'CASH'));

-- ===== amount_paid n'est plus une source independante =====
PERFORM test.expect_fail('paiements','modification directe de sales.amount_paid refusee',
  $q$UPDATE sales SET amount_paid=25000 WHERE id=test.id('EX')$q$, 'FG006');
PERFORM test.expect_fail('paiements','vente creee avec amount_paid deja renseigne refusee',
  $q$INSERT INTO sales(store_id,store_location_id,stock_location_id,customer_id,sale_number,created_by,subtotal,total_amount,amount_paid)
     VALUES (test.id('S1'),test.id('PV1'),test.id('D1'),test.id('C1'),'X-PAID',test.id('admin'),100,100,100)$q$, 'FG006');

-- ===== Reglement ulterieur du reste par Moov Money =====
PERFORM fn_record_payment(test.id('S1'),test.id('admin'),'IN','MOOV_MONEY',10000,
  p_customer=>test.id('C1'), p_sale=>test.id('EX'), p_reference=>'MV-1');
PERFORM test.check('paiements','reste regle par Moov Money : reste a payer 0, caisse inchangee',
  (SELECT remaining_due FROM v_sales_balance WHERE sale_id=test.id('EX'))=0
  AND (SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id=test.id('SESS1'))=15000);
PERFORM test.expect_fail('paiements','paiement au-dela du total de la vente refuse',
  $q$SELECT fn_record_payment(test.id('S1'),test.id('admin'),'IN','CASH',1,p_customer=>test.id('C1'),p_sale=>test.id('EX'),p_cash_session=>test.id('SESS1'))$q$, 'FG003');

-- ===== Annulations : le cache et la caisse suivent =====
SELECT id INTO v_om FROM payments WHERE external_reference='OM-778899';
UPDATE payments SET status='CANCELLED' WHERE id=v_om;
PERFORM test.check('paiements','annulation du paiement Orange Money : encaisse 20 000, reste 5 000, caisse inchangee',
  (SELECT amount_paid=20000 AND remaining_due=5000 FROM v_sales_balance WHERE sale_id=test.id('EX'))
  AND (SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id=test.id('SESS1'))=15000);
SELECT p.id INTO v_cash FROM payments p JOIN payment_allocations a ON a.payment_id=p.id
 WHERE a.sale_id=test.id('EX') AND p.payment_method='CASH';
UPDATE payments SET status='CANCELLED' WHERE id=v_cash;
PERFORM test.check('caisse','annulation du paiement especes : contre-passation, caisse revenue a 5 000',
  (SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id=test.id('SESS1'))=5000
  AND (SELECT amount_paid FROM sales WHERE id=test.id('EX'))=10000);

-- ===== Regles de caisse =====
PERFORM test.expect_fail('caisse','mouvement de caisse rattache a un paiement Mobile Money refuse',
  $q$INSERT INTO cash_movements(store_id,cash_session_id,payment_id,movement_type,direction,amount)
     SELECT test.id('S1'),test.id('SESS1'),id,'SALE','IN',amount FROM payments WHERE external_reference='MV-1'$q$, 'FG004');
PERFORM test.expect_fail('caisse','entree de caisse "vente" sans paiement refusee',
  $q$INSERT INTO cash_movements(store_id,cash_session_id,movement_type,direction,amount)
     VALUES (test.id('S1'),test.id('SESS1'),'SALE','IN',1000)$q$, 'FG004');
PERFORM test.expect_fail('caisse','paiement especes sans session de caisse refuse',
  $q$SELECT test.new_sale('EX2','PV1','D1','C1'); SELECT test.add_sale_line('EX2','EX2_l','riz_kg',1,650);
     SELECT fn_checkout_sale(test.id('EX2'),test.id('admin'),'[{"method":"CASH","amount":650}]',NULL)$q$, 'FG004');
PERFORM test.expect_fail('caisse','especes d''une vente PV1 encaissees dans la caisse de PV2 refusees',
  $q$SELECT test.new_sale('EX3','PV1','D1','C1'); SELECT test.add_sale_line('EX3','EX3_l','riz_kg',1,650);
     SELECT fn_checkout_sale(test.id('EX3'),test.id('admin'),'[{"method":"CASH","amount":650}]',test.id('SESS2'))$q$, 'FG004');
PERFORM test.expect_fail('caisse','Mobile Money passe avec une session de caisse refuse',
  $q$SELECT fn_record_payment(test.id('S1'),test.id('admin'),'IN','ORANGE_MONEY',100,p_customer=>test.id('C1'),p_cash_session=>test.id('SESS1'))$q$, 'FG004');

-- ===== Client de passage =====
PERFORM test.expect_ok('paiements','client de passage qui paie tout en especes : accepte',
  $q$SELECT test.new_sale('EX4','PV1','D1',''); SELECT test.add_sale_line('EX4','EX4_l','riz_kg',2,650);
     SELECT fn_checkout_sale(test.id('EX4'),test.id('admin'),'[{"method":"CASH","amount":1300}]',test.id('SESS1'));
     SET CONSTRAINTS ALL IMMEDIATE$q$);
SET CONSTRAINTS ALL DEFERRED;
PERFORM test.expect_fail('paiements','client de passage qui ne paie qu''une partie : refuse a la validation de la transaction',
  $q$SELECT test.new_sale('EX5','PV1','D1',''); SELECT test.add_sale_line('EX5','EX5_l','riz_kg',2,650);
     SELECT fn_checkout_sale(test.id('EX5'),test.id('admin'),'[{"method":"CASH","amount":1000}]',test.id('SESS1'));
     SET CONSTRAINTS ALL IMMEDIATE$q$, 'FG007');
SET CONSTRAINTS ALL DEFERRED;

-- ===== Dette fournisseur =====
PERFORM fn_record_payment(test.id('S1'),test.id('admin'),'OUT','BANK_TRANSFER',50000,
  p_supplier=>test.id('F1'), p_purchase=>test.id('A2'));
PERFORM test.check('paiements','virement de 50 000 au fournisseur : achat A2 (75 000) paye 50 000, reste 25 000',
  (SELECT amount_paid=50000 AND total_amount-amount_paid=25000 FROM purchases WHERE id=test.id('A2')));
END $$;
