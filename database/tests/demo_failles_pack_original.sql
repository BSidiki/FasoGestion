-- Démontre les failles du pack ORIGINAL (chaque INSERT devrait être refusé mais passe)
\set ON_ERROR_STOP 1
BEGIN;
INSERT INTO stores(id,code,name) VALUES ('00000000-0000-0000-0000-000000000001','S1','Boutique');
INSERT INTO users(id,store_id,username,password_hash) VALUES ('00000000-0000-0000-0000-0000000000a1','00000000-0000-0000-0000-000000000001','u','x');
INSERT INTO store_locations(id,store_id,code,name) VALUES ('00000000-0000-0000-0000-0000000000b1','00000000-0000-0000-0000-000000000001','PV1','PV1'),('00000000-0000-0000-0000-0000000000b2','00000000-0000-0000-0000-000000000001','PV2','PV2');
INSERT INTO stock_locations(id,store_id,code,name) VALUES ('00000000-0000-0000-0000-0000000000c1','00000000-0000-0000-0000-000000000001','D1','D1'),('00000000-0000-0000-0000-0000000000c2','00000000-0000-0000-0000-000000000001','D2','D2');
INSERT INTO store_location_stock_locations VALUES ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000b1','00000000-0000-0000-0000-0000000000c1',true);
INSERT INTO products(id,store_id,name,base_unit_id) SELECT '00000000-0000-0000-0000-0000000000d1','00000000-0000-0000-0000-000000000001','Riz',id FROM units WHERE code='KG';
INSERT INTO products(id,store_id,name,base_unit_id) SELECT '00000000-0000-0000-0000-0000000000d2','00000000-0000-0000-0000-000000000001','Huile',id FROM units WHERE code='L';
INSERT INTO product_units(id,store_id,product_id,unit_id,conversion_factor,is_base_unit) SELECT '00000000-0000-0000-0000-0000000000e1','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000d1',id,25,true FROM units WHERE code='BAG';
INSERT INTO product_units(id,store_id,product_id,unit_id,conversion_factor) SELECT '00000000-0000-0000-0000-0000000000e2','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000d2',id,1 FROM units WHERE code='L';
-- D1: vente PV2 sortant du dépôt D2, non rattaché à PV2
INSERT INTO sales(id,store_id,store_location_id,stock_location_id,sale_number,created_by) VALUES ('00000000-0000-0000-0000-0000000000f1','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000b2','00000000-0000-0000-0000-0000000000c2','V1','00000000-0000-0000-0000-0000000000a1');
\echo 'FAILLE: vente PV2 / dépôt D2 non rattaché acceptée'
-- D2: ligne "Riz" avec le conditionnement de l'Huile ; base_quantity incohérente
INSERT INTO sale_items(id,store_id,sale_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_price,line_total) VALUES ('00000000-0000-0000-0000-0000000000f2','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000f1','00000000-0000-0000-0000-0000000000d1','00000000-0000-0000-0000-0000000000e2',2,1,999,500,1);
\echo 'FAILLE: conditionnement Huile sur produit Riz accepté, base_quantity=999 pour qty 2 accepté, line_total incohérent accepté'
\echo 'FAILLE: unité de base SAC (facteur 25) différente de products.base_unit_id KG acceptée'
-- D3: retour d'une ligne vendue sur une autre vente, quantité > vendue
INSERT INTO sales(id,store_id,store_location_id,stock_location_id,sale_number,created_by) VALUES ('00000000-0000-0000-0000-0000000000f3','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000b1','00000000-0000-0000-0000-0000000000c1','V2','00000000-0000-0000-0000-0000000000a1');
INSERT INTO sales_returns(id,store_id,sale_id,return_number,created_by) VALUES ('00000000-0000-0000-0000-0000000000f4','00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000f3','R1','00000000-0000-0000-0000-0000000000a1');
INSERT INTO sales_return_items(store_id,sales_return_id,sale_item_id,quantity,base_quantity) VALUES ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000f4','00000000-0000-0000-0000-0000000000f2',50,50);
\echo 'FAILLE: retour de 50 sur la vente V2 d une ligne appartenant à V1 (vendue 2) accepté'
-- D4: mouvement SALE_EXIT positif sans référence
INSERT INTO stock_movements(store_id,stock_location_id,product_id,movement_type,quantity_delta,unit_cost,total_cost) VALUES ('00000000-0000-0000-0000-000000000001','00000000-0000-0000-0000-0000000000c1','00000000-0000-0000-0000-0000000000d1','SALE_EXIT',10,0,0);
\echo 'FAILLE: SALE_EXIT positif sans ligne de vente accepté'
ROLLBACK;
