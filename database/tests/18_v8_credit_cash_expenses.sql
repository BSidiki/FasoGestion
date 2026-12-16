-- V8 : dette apres retour, acomptes, dettes fournisseurs, caisse et depenses par fonctions [C32] [C33] [C34]
\set ON_ERROR_STOP 1
INSERT INTO customers(id,store_id,code,name,credit_limit) VALUES
 (test.id('C8'),test.id('S1'),'C8','Client V8',100000);
INSERT INTO suppliers(id,store_id,code,name,opening_balance) VALUES
 (test.id('F8'),test.id('S1'),'F8','Fournisseur V8',5000);
INSERT INTO cash_registers(id,store_id,store_location_id,code,name) VALUES
 (test.id('CAISSE8'),test.id('S1'),test.id('PV1'),'C8','Caisse V8');
INSERT INTO expense_categories(id,store_id,code,name) VALUES
 (test.id('LOYER'),test.id('S1'),'LOYER','Loyer');

DO $$
DECLARE v_sess UUID; v_sess2 UUID; v_diff NUMERIC; v_exp UUID; v_pay UUID;
BEGIN
PERFORM test.receive('V8A','riz_kg',100,500);

-- ===== [C32] vente a credit entierement retournee : plus de dette =====
PERFORM test.new_sale('V8S','PV1','D1','C8');
PERFORM test.add_sale_line('V8S','V8S_l','riz_kg',10,1000);
PERFORM fn_validate_sale(test.id('V8S'),test.id('admin'));
PERFORM test.check('v8_dettes','vente a credit 10 000 : encours 10 000',
  fn_customer_outstanding(test.id('C8')) = 10000);
INSERT INTO sales_returns(id,store_id,sale_id,return_number,created_by)
VALUES (test.id('V8R'),test.id('S1'),test.id('V8S'),'RC-V8',test.id('admin'));
INSERT INTO sales_return_items(store_id,sales_return_id,sale_item_id,quantity,base_quantity,refund_amount)
VALUES (test.id('S1'),test.id('V8R'),test.id('V8S_l'),10,NULL,10000);
PERFORM fn_validate_sales_return(test.id('V8R'),test.id('admin'));
PERFORM test.check('v8_dettes','retour total valide : encours 0 (avant V8 : 10 000)',
  fn_customer_outstanding(test.id('C8')) = 0);
PERFORM test.check('v8_dettes','v_sales_balance : avoir 10 000, reste a payer 0',
  (SELECT returned_credit = 10000 AND remaining_due = 0 FROM v_sales_balance WHERE sale_id = test.id('V8S')));

-- ===== acompte non alloue puis remboursement =====
PERFORM test.new_sale('V8T','PV1','D1','C8');
PERFORM test.add_sale_line('V8T','V8T_l','riz_kg',4,1000);
PERFORM fn_validate_sale(test.id('V8T'),test.id('admin'));
v_pay := fn_record_payment(test.id('S1'),test.id('admin'),'IN','ORANGE_MONEY',6000,p_customer=>test.id('C8'));
PERFORM test.check('v8_dettes','encaissement non alloue de 6 000 sur une dette de 4 000 : avoir de 2 000',
  fn_customer_outstanding(test.id('C8')) = -2000);
PERFORM fn_record_payment(test.id('S1'),test.id('admin'),'OUT','ORANGE_MONEY',2000,p_customer=>test.id('C8'));
PERFORM test.check('v8_dettes','remboursement de l''avoir (paiement OUT) : encours 0',
  fn_customer_outstanding(test.id('C8')) = 0);
UPDATE payments SET status = 'CANCELLED' WHERE id = v_pay;
PERFORM test.check('v8_dettes','encaissement annule : la dette revient (4 000 + 2 000 rembourses)',
  fn_customer_outstanding(test.id('C8')) = 6000);
PERFORM test.check('v8_dettes','v_customer_balance identique a fn_customer_outstanding pour tous les clients',
  NOT EXISTS (SELECT 1 FROM v_customer_balance b WHERE b.outstanding <> fn_customer_outstanding(b.customer_id)));

-- ===== dette fournisseur =====
PERFORM test.check('v8_dettes','fournisseur : solde d''ouverture 5 000',
  (SELECT outstanding FROM v_supplier_balance WHERE supplier_id = test.id('F8')) = 5000);
PERFORM fn_record_payment(test.id('S1'),test.id('admin'),'OUT','BANK_TRANSFER',3000,p_supplier=>test.id('F8'));
PERFORM test.check('v8_dettes','fournisseur : reglement non alloue de 3 000 -> 2 000',
  (SELECT outstanding FROM v_supplier_balance WHERE supplier_id = test.id('F8')) = 2000);

-- ===== [C33] caisse =====
v_sess := fn_open_cash_session(test.id('CAISSE8'),test.id('admin'),10000);
PERFORM test.expect_fail('v8_caisse','seconde ouverture de la meme caisse refusee',
  format('SELECT fn_open_cash_session(%L,%L,0)', test.id('CAISSE8'), test.id('admin')), 'FG002');
PERFORM test.expect_fail('v8_caisse','vendeur hors de sa boutique : ouverture refusee',
  format('SELECT fn_open_cash_session(%L,%L,0)', test.id('CAISSE8'), test.id('vendeur_pv2')), 'FG004');
PERFORM fn_record_payment(test.id('S1'),test.id('admin'),'IN','CASH',2500,p_customer=>test.id('C8'),p_cash_session=>v_sess);
INSERT INTO cash_movements(store_id,cash_session_id,movement_type,direction,amount,description)
VALUES (test.id('S1'),v_sess,'WITHDRAWAL','OUT',500,'Depot en banque');
v_diff := fn_close_cash_session(v_sess,test.id('admin'),11900);
PERFORM test.check('v8_caisse','cloture : attendu 10 000 + 2 500 - 500 = 12 000, ecart -100',
  v_diff = -100 AND (SELECT expected_closing_amount = 12000 AND actual_closing_amount = 11900
                            AND difference_amount = -100 AND status = 'CLOSED' FROM cash_sessions WHERE id = v_sess));
PERFORM test.expect_fail('v8_caisse','session cloturee : nouvel encaissement especes refuse',
  format('SELECT fn_record_payment(%L,%L,''IN'',''CASH'',100,p_customer=>%L,p_cash_session=>%L)',
         test.id('S1'), test.id('admin'), test.id('C8'), v_sess), 'FG002');
PERFORM test.expect_fail('v8_caisse','session cloturee : seconde cloture refusee',
  format('SELECT fn_close_cash_session(%L,%L,0)', v_sess, test.id('admin')), 'FG002');

-- ===== [C34] depenses =====
v_sess2 := fn_open_cash_session(test.id('CAISSE8'),test.id('admin'),20000);
v_exp := fn_record_expense(test.id('S1'),test.id('admin'),test.id('LOYER'),NULL,'Loyer decembre',15000,'CASH',v_sess2);
PERFORM test.check('v8_depenses','depense especes : numero DEP, boutique de la caisse, mouvement EXPENSE de 15 000',
  (SELECT e.expense_number LIKE 'DEP-%' AND e.store_location_id = test.id('PV1') AND m.movement_type = 'EXPENSE'
          AND m.direction = 'OUT' AND m.amount = 15000
     FROM expenses e JOIN cash_movements m ON m.payment_id = e.payment_id WHERE e.id = v_exp));
PERFORM test.expect_fail('v8_depenses','depense especes sans session refusee',
  format('SELECT fn_record_expense(%L,%L,%L,NULL,''x'',10,''CASH'')', test.id('S1'), test.id('admin'), test.id('LOYER')), 'FG004');
PERFORM test.expect_fail('v8_depenses','depense dans une boutique differente de la caisse refusee',
  format('SELECT fn_record_expense(%L,%L,%L,%L,''x'',10,''CASH'',%L)', test.id('S1'), test.id('admin'),
         test.id('LOYER'), test.id('PV2'), v_sess2), 'FG004');
PERFORM fn_cancel_expense(v_exp,test.id('admin'),'Saisie en double');
PERFORM test.check('v8_depenses','annulation : depense et paiement annules, especes contre-passees (attendu 20 000)',
  (SELECT status FROM expenses WHERE id = v_exp) = 'CANCELLED'
  AND (SELECT p.status FROM payments p JOIN expenses e ON e.payment_id = p.id WHERE e.id = v_exp) = 'CANCELLED'
  AND (SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id = v_sess2) = 20000);
PERFORM test.expect_fail('v8_depenses','seconde annulation refusee',
  format('SELECT fn_cancel_expense(%L,%L,''x'')', v_exp, test.id('admin')), 'FG002');
PERFORM fn_close_cash_session(v_sess2,test.id('admin'),20000);
END $$;

-- ===== droits : le role applicatif passe par les fonctions =====
SET ROLE fasogestion_app;
DO $$
BEGIN
PERFORM test.expect_fail('v8_droits','application : cloture directe d''une session refusee',
  $q$UPDATE cash_sessions SET status = 'OPEN', closed_at = NULL, closed_by = NULL, actual_closing_amount = NULL$q$, '42501');
PERFORM test.expect_fail('v8_droits','application : session inseree directement refusee',
  format('INSERT INTO cash_sessions(store_id,cash_register_id,opened_by) VALUES (%L,%L,%L)',
         test.id('S1'), test.id('CAISSE8'), test.id('admin')), '42501');
PERFORM test.expect_fail('v8_droits','application : mouvement de caisse modifie refuse',
  $q$UPDATE cash_movements SET amount = 1$q$, '42501');
PERFORM test.expect_fail('v8_droits','application : montant d''une depense modifie refuse',
  $q$UPDATE expenses SET amount = 1$q$, '42501');
PERFORM test.expect_ok('v8_droits','application : ouverture et cloture par les fonctions',
  format('SELECT fn_close_cash_session(fn_open_cash_session(%L,%L,0),%L,0)',
         test.id('CAISSE8'), test.id('admin'), test.id('admin')));
END $$;
RESET ROLE;
