-- Allocations de paiements : client/fournisseur, sens et plafonds
\set ON_ERROR_STOP 1
INSERT INTO customers(id,store_id,code,name) VALUES (test.id('C2'),test.id('S1'),'C2','Autre client');
SELECT test.new_sale('VP','PV1','D1','C1');
SELECT test.add_sale_line('VP','VP_l','riz_kg',10,650);
SELECT fn_validate_sale(test.id('VP'),test.id('admin'));
INSERT INTO payments(id,store_id,direction,payment_number,amount,payment_method,customer_id,created_by) VALUES
 (test.id('P1'),test.id('S1'),'IN','P1',5000,'ORANGE_MONEY',test.id('C1'),test.id('admin')),
 (test.id('P2'),test.id('S1'),'IN','P2',5000,'CASH',test.id('C2'),test.id('admin')),
 (test.id('P3'),test.id('S1'),'IN','P3',5000,'CASH',test.id('C1'),test.id('admin'));
DO $$ BEGIN
PERFORM test.expect_ok('paiements','encaissement Orange Money de 4 000 du client C1 alloue a sa vente',
 $q$INSERT INTO payment_allocations(store_id,payment_id,sale_id,allocated_amount) VALUES (test.id('S1'),test.id('P1'),test.id('VP'),4000)$q$);
PERFORM test.expect_fail('paiements','paiement du client C2 alloue a la vente de C1 refuse',
 $q$INSERT INTO payment_allocations(store_id,payment_id,sale_id,allocated_amount) VALUES (test.id('S1'),test.id('P2'),test.id('VP'),1000)$q$, 'FG004');
PERFORM test.expect_fail('paiements','allocations superieures au montant du paiement refusees',
 $q$INSERT INTO payment_allocations(store_id,payment_id,sale_id,allocated_amount) VALUES (test.id('S1'),test.id('P1'),test.id('VP'),1500)$q$, 'FG003');
PERFORM test.expect_fail('paiements','allocations superieures au total de la vente refusees (4 000 + 3 000 > 6 500)',
 $q$INSERT INTO payment_allocations(store_id,payment_id,sale_id,allocated_amount) VALUES (test.id('S1'),test.id('P3'),test.id('VP'),3000)$q$, 'FG003');
PERFORM test.expect_fail('paiements','encaissement client alloue a un achat fournisseur refuse',
 $q$INSERT INTO payment_allocations(store_id,payment_id,purchase_id,allocated_amount) VALUES (test.id('S1'),test.id('P3'),test.id('A2'),100)$q$, 'FG004');
END $$;
