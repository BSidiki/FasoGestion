-- Tests 1 a 3 : cles, conditionnements, multi-boutiques / multi-depots
\set ON_ERROR_STOP 1
-- brouillon de vente valide servant de parent
INSERT INTO sales(id,store_id,store_location_id,stock_location_id,sale_number,created_by)
VALUES (test.id('V_int'),test.id('S1'),test.id('PV1'),test.id('D1'),'INT-1',test.id('admin'));
INSERT INTO sales(id,store_id,store_location_id,stock_location_id,sale_number,created_by)
VALUES (test.id('V_int2'),test.id('S1'),test.id('PV1'),test.id('D1'),'INT-2',test.id('admin'));

DO $$ BEGIN
-- ---- 2. Conditionnement <-> produit
PERFORM test.expect_fail('conditionnement','ligne de vente: conditionnement Huile sur produit Riz refuse',
 $q$INSERT INTO sale_items(store_id,sale_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_price,line_total)
    VALUES (test.id('S1'),test.id('V_int'),test.id('riz'),test.id('huile_ct'),1,12,12,14500,14500)$q$, '23503');
PERFORM test.expect_fail('conditionnement','ligne d achat: conditionnement d un autre produit refuse',
 $q$INSERT INTO purchases(id,store_id,supplier_id,purchase_number,created_by) VALUES (test.id('A_int'),test.id('S1'),test.id('F1'),'A-INT',test.id('admin'));
    INSERT INTO purchase_items(store_id,purchase_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_cost,line_total)
    VALUES (test.id('S1'),test.id('A_int'),test.id('huile'),test.id('riz_sac'),1,25,25,12500,12500)$q$, '23503');
PERFORM test.expect_fail('conditionnement','unite de base differente de products.base_unit_id refusee',
 $q$INSERT INTO product_units(store_id,product_id,unit_id,conversion_factor,is_base_unit)
    VALUES (test.id('S1'),test.id('sucre'),(SELECT id FROM units WHERE code='G'),1,false);
    UPDATE product_units SET is_base_unit=false WHERE id=test.id('sucre_kg');
    UPDATE product_units SET is_base_unit=true WHERE product_id=test.id('sucre') AND unit_id=(SELECT id FROM units WHERE code='G')$q$, 'FG004');
PERFORM test.expect_fail('conditionnement','conditionnement de base avec facteur <> 1 refuse',
 $q$UPDATE product_units SET conversion_factor=25 WHERE id=test.id('riz_kg')$q$, '23514');
PERFORM test.expect_fail('conditionnement','deux conditionnements de base pour un produit refuses',
 $q$UPDATE product_units SET is_base_unit=true WHERE id=test.id('riz_sac')$q$);
PERFORM test.expect_fail('conditionnement','conditionnement d une autre entreprise refuse',
 $q$INSERT INTO sale_items(store_id,sale_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_price,line_total)
    VALUES (test.id('S1'),test.id('V_int'),test.id('riz'),test.id('S2riz_kg'),1,1,1,650,650)$q$, '23503');
-- Calcul automatique de base_quantity depuis le conditionnement
INSERT INTO sale_items(id,store_id,sale_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_price,line_total)
VALUES (test.id('VI_l1'),test.id('S1'),test.id('V_int'),test.id('riz'),test.id('riz_sac'),2,NULL,NULL,15500,31000);
PERFORM test.check('conditionnement','base_quantity recalculee (2 sacs = 50 kg, facteur fige 25)',
  (SELECT base_quantity=50 AND conversion_factor_snapshot=25 FROM sale_items WHERE id=test.id('VI_l1')));
PERFORM test.expect_fail('conditionnement','line_total incoherent refuse',
 $q$INSERT INTO sale_items(store_id,sale_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_price,line_total)
    VALUES (test.id('S1'),test.id('V_int'),test.id('riz'),test.id('riz_kg'),3,1,3,650,1)$q$, '23514');

-- ---- 1. Cles primaires / etrangeres
PERFORM test.expect_fail('cles','retour: ligne d une autre vente refusee',
 $q$INSERT INTO sales_returns(id,store_id,sale_id,return_number,created_by) VALUES (test.id('R_int'),test.id('S1'),test.id('V_int2'),'R-INT',test.id('admin'));
    INSERT INTO sales_return_items(store_id,sales_return_id,sale_item_id,quantity,base_quantity) VALUES (test.id('S1'),test.id('R_int'),test.id('VI_l1'),1,25)$q$, '23503');
PERFORM test.expect_fail('cles','vente referencant un client d une autre entreprise refusee',
 $q$INSERT INTO customers(id,store_id,name) VALUES (test.id('C_S2'),test.id('S2'),'x');
    INSERT INTO sales(store_id,store_location_id,stock_location_id,customer_id,sale_number,created_by)
    VALUES (test.id('S1'),test.id('PV1'),test.id('D1'),test.id('C_S2'),'X1',test.id('admin'))$q$, '23503');
PERFORM test.expect_fail('cles','categorie parente d elle-meme refusee',
 $q$INSERT INTO categories(id,store_id,parent_id,name) VALUES (test.id('cat'),test.id('S1'),NULL,'c');
    UPDATE categories SET parent_id=id WHERE id=test.id('cat')$q$, 'FG010');
PERFORM test.expect_fail('cles','mouvement SALE_EXIT positif / sans piece refuse',
 $q$INSERT INTO stock_movements(store_id,stock_location_id,product_id,movement_type,quantity_delta,unit_cost,total_cost)
    VALUES (test.id('S1'),test.id('D1'),test.id('riz'),'SALE_EXIT',10,0,0)$q$, '23514');
PERFORM test.expect_fail('cles','code-barres en double dans une entreprise refuse',
 $q$UPDATE products SET barcode='6001234' WHERE id IN (test.id('riz'),test.id('huile'))$q$, '23505');
PERFORM test.expect_fail('cles','total vente <> sous-total - remise refuse',
 $q$UPDATE sales SET subtotal=1000, discount_amount=100, total_amount=1000 WHERE id=test.id('V_int2')$q$, '23514');

-- ---- 3. Multi-boutiques / multi-depots
PERFORM test.expect_fail('multi-sites','vente PV2 sortant du depot D1 (non rattache a PV2) refusee',
 $q$INSERT INTO sales(store_id,store_location_id,stock_location_id,sale_number,created_by)
    VALUES (test.id('S1'),test.id('PV2'),test.id('D1'),'MS-1',test.id('admin'))$q$, '23503');
PERFORM test.expect_ok('multi-sites','vente PV1 depuis le magasin central D3 (rattache) acceptee',
 $q$INSERT INTO sales(store_id,store_location_id,stock_location_id,sale_number,created_by)
    VALUES (test.id('S1'),test.id('PV1'),test.id('D3'),'MS-2',test.id('admin'))$q$);
PERFORM test.expect_fail('multi-sites','vente S1 sur un depot de S2 refusee',
 $q$INSERT INTO sales(store_id,store_location_id,stock_location_id,sale_number,created_by)
    VALUES (test.id('S1'),test.id('PV1'),test.id('S2D'),'MS-3',test.id('admin'))$q$, '23503');
PERFORM test.expect_fail('multi-sites','deux depots par defaut pour une boutique refuses',
 $q$UPDATE store_location_stock_locations SET is_default=true WHERE stock_location_id=test.id('D3')$q$, '23505');
PERFORM test.expect_fail('multi-sites','deux boutiques par defaut refusees',
 $q$UPDATE store_locations SET is_default=true WHERE id=test.id('PV2')$q$, '23505');
PERFORM test.expect_fail('multi-sites','transfert vers un depot d une autre entreprise refuse',
 $q$INSERT INTO stock_transfers(store_id,transfer_number,source_stock_location_id,destination_stock_location_id,created_by)
    VALUES (test.id('S1'),'T-X',test.id('D1'),test.id('S2D'),test.id('admin'))$q$, '23503');
PERFORM test.expect_fail('multi-sites','caisse rattachee a une boutique d une autre entreprise refusee',
 $q$INSERT INTO cash_registers(store_id,store_location_id,code,name) VALUES (test.id('S1'),test.id('S2PV'),'C1','x')$q$, '23503');
PERFORM test.expect_fail('multi-sites','deux abonnements en cours refuses',
 $q$INSERT INTO subscriptions(store_id,plan_id,billing_period,starts_at,ends_at,status)
    SELECT test.id('S1'),id,'MONTHLY',now(),now()+interval '1 month','ACTIVE' FROM subscription_plans WHERE code IN ('PRO','MULTI')$q$, '23505');
END $$;
