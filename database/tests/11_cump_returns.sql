-- Test 4a/4c : CUMP (receptions partielles, ventes, retours, transferts, inventaire) et retours partiels
\set ON_ERROR_STOP 1
DO $$
DECLARE v NUMERIC; e NUMERIC; b RECORD;
BEGIN
-- ===== Achat A1 : 10 sacs de riz a 12 500 (= 500 F/kg), recu en 2 fois =====
INSERT INTO purchases(id,store_id,supplier_id,purchase_number,created_by) VALUES (test.id('A1'),test.id('S1'),test.id('F1'),'A1',test.id('admin'));
INSERT INTO purchase_items(id,store_id,purchase_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_cost,line_total)
VALUES (test.id('A1_l'),test.id('S1'),test.id('A1'),test.id('riz'),test.id('riz_sac'),10,NULL,NULL,12500,125000);
UPDATE purchases SET status='CONFIRMED', subtotal=125000, total_amount=125000 WHERE id=test.id('A1');
INSERT INTO goods_receipts(id,store_id,purchase_id,stock_location_id,receipt_number,received_by)
VALUES (test.id('A1_r1'),test.id('S1'),test.id('A1'),test.id('D1'),'A1-R1',test.id('admin')),
       (test.id('A1_r2'),test.id('S1'),test.id('A1'),test.id('D1'),'A1-R2',test.id('admin')),
       (test.id('A1_r3'),test.id('S1'),test.id('A1'),test.id('D1'),'A1-R3',test.id('admin'));
INSERT INTO goods_receipt_items(id,store_id,goods_receipt_id,purchase_item_id,quantity_received,base_quantity,unit_cost) VALUES
 (test.id('A1_r1_l'),test.id('S1'),test.id('A1_r1'),test.id('A1_l'),4,NULL,NULL),
 (test.id('A1_r2_l'),test.id('S1'),test.id('A1_r2'),test.id('A1_l'),6,NULL,NULL),
 (test.id('A1_r3_l'),test.id('S1'),test.id('A1_r3'),test.id('A1_l'),1,NULL,NULL);
PERFORM fn_validate_goods_receipt(test.id('A1_r1'),test.id('admin'));
b := test.bal('D1','riz');
PERFORM test.check('CUMP','reception partielle 4 sacs -> 100 kg a 500 F/kg', b.qty=100 AND b.cump=500, b::text);
PERFORM test.check('CUMP','achat PARTIALLY_RECEIVED', (SELECT status FROM purchases WHERE id=test.id('A1'))='PARTIALLY_RECEIVED');
PERFORM fn_validate_goods_receipt(test.id('A1_r3'),test.id('admin'));
PERFORM test.expect_fail('CUMP','sur-reception refusee (5 recus + 6 > 10 commandes)',
  $q$SELECT fn_validate_goods_receipt(test.id('A1_r2'),test.id('admin'))$q$, 'FG003');
UPDATE goods_receipt_items SET quantity_received=5 WHERE id=test.id('A1_r2_l');
PERFORM fn_validate_goods_receipt(test.id('A1_r2'),test.id('admin'));
PERFORM test.check('CUMP','achat RECEIVED apres receptions 4 + 1 + 5', (SELECT status FROM purchases WHERE id=test.id('A1'))='RECEIVED');
PERFORM test.expect_fail('CUMP','reception sur un achat deja RECEIVED refusee',
  $q$INSERT INTO goods_receipts(id,store_id,purchase_id,stock_location_id,receipt_number,received_by) VALUES (test.id('A1_r4'),test.id('S1'),test.id('A1'),test.id('D1'),'A1-R4',test.id('admin'));
     INSERT INTO goods_receipt_items(store_id,goods_receipt_id,purchase_item_id,quantity_received,base_quantity,unit_cost) VALUES (test.id('S1'),test.id('A1_r4'),test.id('A1_l'),1,NULL,NULL);
     SELECT fn_validate_goods_receipt(test.id('A1_r4'),test.id('admin'))$q$, 'FG002');
PERFORM test.expect_fail('CUMP','double validation d une reception refusee',
  $q$SELECT fn_validate_goods_receipt(test.id('A1_r1'),test.id('admin'))$q$, 'FG002');
PERFORM test.expect_fail('CUMP','modification d une ligne d achat recue refusee',
  $q$UPDATE purchase_items SET unit_cost=1 , line_total=10 WHERE id=test.id('A1_l')$q$, 'FG006');

-- ===== Achat A2 : 5 sacs a 15 000 (600 F/kg) =====
PERFORM test.receive('A2','riz_sac',5,15000);
b := test.bal('D1','riz'); e := round((250*500 + 125*600)/375.0, 6);
PERFORM test.check('CUMP','entree 125 kg a 600 : CUMP = (250x500 + 125x600)/375 = 533,333333', b.qty=375 AND b.cump=e, b::text);

-- ===== Vente V1 : 2 sacs + 30 kg au detail (client a credit) =====
PERFORM test.new_sale('V1','PV1','D1','C1');
PERFORM test.add_sale_line('V1','V1_sac','riz_sac',2,15500);
PERFORM test.add_sale_line('V1','V1_kg','riz_kg',30,650);
PERFORM fn_validate_sale(test.id('V1'),test.id('admin'));
PERFORM fn_record_payment(test.id('S1'),test.id('admin'),'IN','ORANGE_MONEY',20000,p_customer=>test.id('C1'),p_sale=>test.id('V1'));
b := test.bal('D1','riz');
PERFORM test.check('CUMP','vente 80 kg : sortie au CUMP, CUMP inchange', b.qty=295 AND b.cump=e, b::text);
PERFORM test.check('CUMP','cout fige sur les lignes vendues = CUMP',
  (SELECT bool_and(cost_unit_price_snapshot=e) FROM sale_items WHERE sale_id=test.id('V1')));
PERFORM test.check('CUMP','mouvement SALE_EXIT valorise 50 kg x 533,333333',
  (SELECT total_cost=round(50*e,2) AND quantity_delta=-50 FROM stock_movements WHERE sale_item_id=test.id('V1_sac')));
PERFORM test.expect_fail('ventes','vente a credit sans client refusee (controle de fin de transaction)',
  $q$SELECT test.new_sale('V_nc','PV1','D1',''); SELECT test.add_sale_line('V_nc','V_nc_l','riz_kg',1,650);
     SELECT fn_validate_sale(test.id('V_nc'),test.id('admin'));
     SET CONSTRAINTS ALL IMMEDIATE$q$, 'FG007');
SET CONSTRAINTS ALL DEFERRED;
PERFORM test.expect_fail('ventes','vente sans ligne refusee',
  $q$SELECT test.new_sale('V_vide'); SELECT fn_validate_sale(test.id('V_vide'),test.id('admin'))$q$, 'FG005');
PERFORM test.expect_fail('ventes','vente au-dela du stock refusee (stock insuffisant)',
  $q$SELECT test.new_sale('V_big'); SELECT test.add_sale_line('V_big','V_big_l','riz_sac',12,15500);
     SELECT fn_validate_sale(test.id('V_big'),test.id('admin'))$q$, 'FG001');
PERFORM test.check('ventes','stock intact apres echec', (test.bal('D1','riz')).qty=295);
PERFORM test.expect_fail('ventes','vendeur PV2 ne peut pas valider une vente de PV1',
  $q$SELECT test.new_sale('V_pv'); SELECT test.add_sale_line('V_pv','V_pv_l','riz_kg',1,650);
     SELECT fn_validate_sale(test.id('V_pv'),test.id('vendeur_pv2'))$q$, 'FG004');
PERFORM test.expect_fail('ventes','ligne d une vente validee non modifiable',
  $q$UPDATE sale_items SET unit_price=1, line_total=2 WHERE id=test.id('V1_sac')$q$, 'FG006');
PERFORM test.expect_fail('ventes','journal de stock non modifiable',
  $q$DELETE FROM stock_movements$q$, 'FG006');

-- ===== Achat A3 : 3 sacs a 13 750 (550 F/kg) =====
PERFORM test.receive('A3','riz_sac',3,13750);
b := test.bal('D1','riz'); e := round((295*e + 75*550)/370.0, 6);
PERFORM test.check('CUMP','entree 75 kg a 550 : CUMP = (295xCUMP + 75x550)/370', b.qty=370 AND b.cump=e, b::text);

-- ===== Retours partiels sur V1 =====
INSERT INTO sales_returns(id,store_id,sale_id,return_number,created_by) VALUES
 (test.id('R1'),test.id('S1'),test.id('V1'),'R1',test.id('admin')),
 (test.id('R2'),test.id('S1'),test.id('V1'),'R2',test.id('admin')),
 (test.id('R3'),test.id('S1'),test.id('V1'),'R3',test.id('admin')),
 (test.id('R4'),test.id('S1'),test.id('V1'),'R4',test.id('admin')),
 (test.id('R5'),test.id('S1'),test.id('V1'),'R5',test.id('admin'));
INSERT INTO sales_return_items(id,store_id,sales_return_id,sale_item_id,quantity,base_quantity,refund_amount,restock) VALUES
 (test.id('R1_l'),test.id('S1'),test.id('R1'),test.id('V1_sac'),1,NULL,15500,true),
 (test.id('R2_l'),test.id('S1'),test.id('R2'),test.id('V1_sac'),1,NULL,15500,false),
 (test.id('R3_l'),test.id('S1'),test.id('R3'),test.id('V1_sac'),1,NULL,15500,true),
 (test.id('R4_l'),test.id('S1'),test.id('R4'),test.id('V1_kg'),10,NULL,7000,true),
 (test.id('R5_l'),test.id('S1'),test.id('R5'),test.id('V1_kg'),20,NULL,12500,true);
PERFORM test.check('retours','base_quantity du retour calculee avec le facteur fige (1 sac = 25 kg)',
  (SELECT base_quantity=25 AND sale_id=test.id('V1') FROM sales_return_items WHERE id=test.id('R1_l')));

v := (test.bal('D1','riz')).cump;
PERFORM fn_validate_sales_return(test.id('R1'),test.id('admin'));
b := test.bal('D1','riz'); e := round((370*v + 25*(SELECT cost_unit_price_snapshot FROM sale_items WHERE id=test.id('V1_sac')))/395.0, 6);
PERFORM test.check('CUMP','retour 1 sac reintegre au cout de la vente, CUMP recalcule', b.qty=395 AND b.cump=e, b::text);
PERFORM test.check('retours','vente PARTIALLY_RETURNED', (SELECT status FROM sales WHERE id=test.id('V1'))='PARTIALLY_RETURNED');

PERFORM fn_validate_sales_return(test.id('R2'),test.id('admin'));
PERFORM test.check('retours','retour non remis en stock (produit abime) : pas de mouvement, stock inchange',
  (test.bal('D1','riz')).qty=395 AND NOT EXISTS (SELECT 1 FROM stock_movements WHERE sales_return_item_id=test.id('R2_l')));
PERFORM test.check('retours','ligne sac totalement retournee (2/2)', (SELECT returned_quantity FROM sale_items WHERE id=test.id('V1_sac'))=2);
PERFORM test.expect_fail('retours','3e sac retourne alors que 2 vendus : refuse',
  $q$SELECT fn_validate_sales_return(test.id('R3'),test.id('admin'))$q$, 'FG003');
PERFORM test.expect_fail('retours','remboursement superieur au montant de la ligne refuse',
  $q$UPDATE sales_return_items SET refund_amount=19501 WHERE id=test.id('R4_l');
     SELECT fn_validate_sales_return(test.id('R4'),test.id('admin'))$q$, 'FG003');
PERFORM fn_validate_sales_return(test.id('R4'),test.id('admin'));
PERFORM test.check('retours','retour 10 kg sur 30 : toujours PARTIALLY_RETURNED', (SELECT status FROM sales WHERE id=test.id('V1'))='PARTIALLY_RETURNED');
PERFORM fn_validate_sales_return(test.id('R5'),test.id('admin'));
PERFORM test.check('retours','tout retourne : vente RETURNED', (SELECT status FROM sales WHERE id=test.id('V1'))='RETURNED');
PERFORM test.expect_fail('retours','retour sur une vente deja totalement retournee refuse',
  $q$INSERT INTO sales_returns(id,store_id,sale_id,return_number,created_by) VALUES (test.id('R6'),test.id('S1'),test.id('V1'),'R6',test.id('admin'));
     INSERT INTO sales_return_items(store_id,sales_return_id,sale_item_id,quantity,base_quantity) VALUES (test.id('S1'),test.id('R6'),test.id('V1_kg'),1,NULL);
     SELECT fn_validate_sales_return(test.id('R6'),test.id('admin'))$q$, 'FG002');
PERFORM test.expect_fail('retours','reintegration dans un depot non rattache a la boutique refusee',
  $q$SELECT test.new_sale('V2'); SELECT test.add_sale_line('V2','V2_l','riz_kg',5,650);
     SELECT fn_validate_sale(test.id('V2'),test.id('admin'));
     INSERT INTO sales_returns(id,store_id,sale_id,return_number,created_by,restock_stock_location_id) VALUES (test.id('R7'),test.id('S1'),test.id('V2'),'R7',test.id('admin'),test.id('D2'));
     INSERT INTO sales_return_items(store_id,sales_return_id,sale_item_id,quantity,base_quantity) VALUES (test.id('S1'),test.id('R7'),test.id('V2_l'),1,NULL);
     SELECT fn_validate_sales_return(test.id('R7'),test.id('admin'))$q$, 'FG004');

-- ===== Transfert D1 -> D3 (multi-depots) =====
v := (test.bal('D1','riz')).cump;
INSERT INTO stock_transfers(id,store_id,transfer_number,source_stock_location_id,destination_stock_location_id,created_by)
VALUES (test.id('T1'),test.id('S1'),'T1',test.id('D1'),test.id('D3'),test.id('admin'));
INSERT INTO stock_transfer_items(id,store_id,transfer_id,product_id,quantity) VALUES (test.id('T1_l'),test.id('S1'),test.id('T1'),test.id('riz'),100);
PERFORM fn_validate_stock_transfer(test.id('T1'),test.id('admin'));
PERFORM test.check('CUMP','transfert 100 kg : CUMP du depot destination = CUMP source',
  (test.bal('D3','riz')).qty=100 AND (test.bal('D3','riz')).cump=v AND (test.bal('D1','riz')).cump=v);
PERFORM test.receive('A4','riz_kg',100,450,'D3');
PERFORM test.check('CUMP','les CUMP sont tenus par depot (D3 change, D1 inchange)',
  (test.bal('D3','riz')).cump=round((100*v+100*450)/200.0,6) AND (test.bal('D1','riz')).cump=v);

-- ===== Inventaire D1 : on compte 10 kg de moins =====
b := test.bal('D1','riz');
INSERT INTO inventory_counts(id,store_id,stock_location_id,count_number,created_by) VALUES (test.id('I1'),test.id('S1'),test.id('D1'),'I1',test.id('admin'));
INSERT INTO inventory_count_items(store_id,inventory_count_id,product_id,theoretical_quantity,counted_quantity,difference_quantity)
VALUES (test.id('S1'),test.id('I1'),test.id('riz'),b.qty,b.qty-10,-10);
PERFORM fn_validate_inventory_count(test.id('I1'),test.id('admin'));
PERFORM test.check('CUMP','inventaire -10 kg : stock ajuste, CUMP inchange',
  (test.bal('D1','riz')).qty=b.qty-10 AND (test.bal('D1','riz')).cump=b.cump);

-- ===== Stock a zero puis nouvelle entree =====
INSERT INTO stock_transfers(id,store_id,transfer_number,source_stock_location_id,destination_stock_location_id,created_by)
VALUES (test.id('T2'),test.id('S1'),'T2',test.id('D3'),test.id('D1'),test.id('admin'));
INSERT INTO stock_transfer_items(store_id,transfer_id,product_id,quantity) VALUES (test.id('S1'),test.id('T2'),test.id('riz'),200);
PERFORM fn_validate_stock_transfer(test.id('T2'),test.id('admin'));
PERFORM test.receive('A5','riz_kg',40,480,'D3');
PERFORM test.check('CUMP','depot vide puis entree a 480 : CUMP = 480', (test.bal('D3','riz')).qty=40 AND (test.bal('D3','riz')).cump=480);

-- ===== Coherence globale journal <-> soldes =====
PERFORM test.check('CUMP','pour chaque (depot, produit) : somme des mouvements = stock',
  NOT EXISTS (SELECT 1 FROM stock_balances sb
               LEFT JOIN (SELECT stock_location_id, product_id, sum(quantity_delta) q FROM stock_movements GROUP BY 1,2) m
                 USING (stock_location_id, product_id)
              WHERE sb.quantity_on_hand <> COALESCE(m.q,0)));
END $$;
