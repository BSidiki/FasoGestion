-- Jeu de donnees de test : 2 entreprises, 2 boutiques, 3 depots, 2 produits multi-conditionnements
\set ON_ERROR_STOP 1
BEGIN;
-- Entreprise S1
INSERT INTO stores(id,code,name) VALUES (test.id('S1'),'S1','Alimentation Wend-Konta');
-- licence active (essai MULTI) avant toute creation d'utilisateur, de boutique ou de catalogue
INSERT INTO subscriptions(id,store_id,plan_id,billing_period,starts_at,ends_at,status)
SELECT test.id('SUB1'),test.id('S1'),id,'MONTHLY',now()-interval '1 day',now()+interval '30 days','TRIAL' FROM subscription_plans WHERE code='MULTI';
INSERT INTO users(id,store_id,username,password_hash) VALUES
 (test.id('admin'),test.id('S1'),'admin','x'),
 (test.id('vendeur_pv2'),test.id('S1'),'vendeur2','x');
INSERT INTO store_locations(id,store_id,code,name,is_default) VALUES
 (test.id('PV1'),test.id('S1'),'PV1','Boutique Gounghin',true),
 (test.id('PV2'),test.id('S1'),'PV2','Boutique Tampouy',false);
INSERT INTO stock_locations(id,store_id,code,name,location_type) VALUES
 (test.id('D1'),test.id('S1'),'D1','Rayon PV1','SHOP_FLOOR'),
 (test.id('D2'),test.id('S1'),'D2','Rayon PV2','SHOP_FLOOR'),
 (test.id('D3'),test.id('S1'),'D3','Magasin central','WAREHOUSE');
INSERT INTO store_location_stock_locations(store_id,store_location_id,stock_location_id,is_default) VALUES
 (test.id('S1'),test.id('PV1'),test.id('D1'),true),
 (test.id('S1'),test.id('PV1'),test.id('D3'),false),
 (test.id('S1'),test.id('PV2'),test.id('D2'),true);
INSERT INTO user_store_locations(store_id,user_id,store_location_id) VALUES
 (test.id('S1'),test.id('vendeur_pv2'),test.id('PV2'));
INSERT INTO products(id,store_id,name,base_unit_id) VALUES
 (test.id('riz'),  test.id('S1'),'Riz parfume',  (SELECT id FROM units WHERE code='KG')),
 (test.id('huile'),test.id('S1'),'Huile 1L',     (SELECT id FROM units WHERE code='UNIT')),
 (test.id('sucre'),test.id('S1'),'Sucre',        (SELECT id FROM units WHERE code='KG'));
INSERT INTO product_units(id,store_id,product_id,unit_id,conversion_factor,is_base_unit,purchase_price,selling_price) VALUES
 (test.id('riz_kg'),  test.id('S1'),test.id('riz'),  (SELECT id FROM units WHERE code='KG'),  1, true, 500, 650),
 (test.id('riz_sac'), test.id('S1'),test.id('riz'),  (SELECT id FROM units WHERE code='BAG'), 25,false,12500,15500),
 (test.id('huile_u'), test.id('S1'),test.id('huile'),(SELECT id FROM units WHERE code='UNIT'),1, true, 1000,1250),
 (test.id('huile_ct'),test.id('S1'),test.id('huile'),(SELECT id FROM units WHERE code='BOX'), 12,false,11500,14500),
 (test.id('sucre_kg'),test.id('S1'),test.id('sucre'),(SELECT id FROM units WHERE code='KG'),  1, true, 700, 800);
INSERT INTO customers(id,store_id,code,name) VALUES (test.id('C1'),test.id('S1'),'C1','Client Ouedraogo');
INSERT INTO suppliers(id,store_id,code,name) VALUES (test.id('F1'),test.id('S1'),'F1','Grossiste Sankara');

-- Entreprise S2 (pour les tests d'isolement)
INSERT INTO stores(id,code,name) VALUES (test.id('S2'),'S2','Autre entreprise');
INSERT INTO subscriptions(store_id,plan_id,billing_period,starts_at,ends_at,status)
SELECT test.id('S2'),id,'MONTHLY',now()-interval '1 day',now()+interval '30 days','ACTIVE' FROM subscription_plans WHERE code='PRO';
INSERT INTO users(id,store_id,username,password_hash) VALUES (test.id('admin2'),test.id('S2'),'admin','x');
INSERT INTO store_locations(id,store_id,code,name) VALUES (test.id('S2PV'),test.id('S2'),'PV1','PV S2');
INSERT INTO stock_locations(id,store_id,code,name) VALUES (test.id('S2D'),test.id('S2'),'D1','Depot S2');
INSERT INTO store_location_stock_locations VALUES (test.id('S2'),test.id('S2PV'),test.id('S2D'),true);
INSERT INTO products(id,store_id,name,base_unit_id) VALUES (test.id('S2riz'),test.id('S2'),'Riz S2',(SELECT id FROM units WHERE code='KG'));
INSERT INTO product_units(id,store_id,product_id,unit_id,conversion_factor,is_base_unit) VALUES
 (test.id('S2riz_kg'),test.id('S2'),test.id('S2riz'),(SELECT id FROM units WHERE code='KG'),1,true);
COMMIT;
