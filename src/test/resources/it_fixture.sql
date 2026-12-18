-- Jeu de donnees des tests d'integration (charge par fasogestion_owner, apres Flyway)
-- Identifiants : md5('NOM')::uuid (meme convention que test.id() du pack SQL).
CREATE FUNCTION pg_temp.id(p TEXT) RETURNS UUID LANGUAGE sql IMMUTABLE AS $$ SELECT md5(p)::uuid $$;

-- ===== S1 : entreprise principale, formule MULTI en essai =====
INSERT INTO stores(id,code,name) VALUES (pg_temp.id('S1'),'S1','Alimentation Wend-Konta');
INSERT INTO subscriptions(store_id,plan_id,billing_period,starts_at,ends_at,status)
SELECT pg_temp.id('S1'),id,'MONTHLY',now()-interval '1 day',now()+interval '30 days','TRIAL' FROM subscription_plans WHERE code='MULTI';
INSERT INTO users(id,store_id,username,password_hash) VALUES
 (pg_temp.id('admin'),pg_temp.id('S1'),'admin','x'),
 (pg_temp.id('vendeur_pv2'),pg_temp.id('S1'),'vendeur2','x');
INSERT INTO store_locations(id,store_id,code,name,is_default) VALUES
 (pg_temp.id('PV1'),pg_temp.id('S1'),'PV1','Boutique Gounghin',true),
 (pg_temp.id('PV2'),pg_temp.id('S1'),'PV2','Boutique Tampouy',false);
INSERT INTO stock_locations(id,store_id,code,name,location_type) VALUES
 (pg_temp.id('D1'),pg_temp.id('S1'),'D1','Rayon PV1','SHOP_FLOOR'),
 (pg_temp.id('D2'),pg_temp.id('S1'),'D2','Rayon PV2','SHOP_FLOOR');
INSERT INTO store_location_stock_locations(store_id,store_location_id,stock_location_id,is_default) VALUES
 (pg_temp.id('S1'),pg_temp.id('PV1'),pg_temp.id('D1'),true),
 (pg_temp.id('S1'),pg_temp.id('PV2'),pg_temp.id('D2'),true);
INSERT INTO user_store_locations(store_id,user_id,store_location_id) VALUES
 (pg_temp.id('S1'),pg_temp.id('vendeur_pv2'),pg_temp.id('PV2'));
INSERT INTO products(id,store_id,name,base_unit_id) VALUES
 (pg_temp.id('riz'),  pg_temp.id('S1'),'Riz parfume',(SELECT id FROM units WHERE code='KG')),
 (pg_temp.id('sucre'),pg_temp.id('S1'),'Sucre',      (SELECT id FROM units WHERE code='KG'));
INSERT INTO product_units(id,store_id,product_id,unit_id,conversion_factor,is_base_unit,purchase_price,selling_price) VALUES
 (pg_temp.id('riz_kg'),  pg_temp.id('S1'),pg_temp.id('riz'),  (SELECT id FROM units WHERE code='KG'),1,true,500,1250),
 (pg_temp.id('sucre_kg'),pg_temp.id('S1'),pg_temp.id('sucre'),(SELECT id FROM units WHERE code='KG'),1,true,700,800);
INSERT INTO customers(id,store_id,code,name,credit_limit) VALUES
 (pg_temp.id('C1'),pg_temp.id('S1'),'C1','Client Ouedraogo',NULL),
 (pg_temp.id('C2'),pg_temp.id('S1'),'C2','Client Kabore (plafond 30 000)',30000);
INSERT INTO categories(id,store_id,code,name) VALUES
 (pg_temp.id('CAT_A'),pg_temp.id('S1'),'A','Alimentation');
INSERT INTO categories(id,store_id,code,name,parent_id) VALUES
 (pg_temp.id('CAT_B'),pg_temp.id('S1'),'B','Cereales',pg_temp.id('CAT_A'));
INSERT INTO cash_registers(id,store_id,store_location_id,code,name) VALUES
 (pg_temp.id('CAISSE1'),pg_temp.id('S1'),pg_temp.id('PV1'),'C1','Caisse PV1');
INSERT INTO cash_sessions(id,store_id,cash_register_id,opened_by,opening_amount) VALUES
 (pg_temp.id('SESS1'),pg_temp.id('S1'),pg_temp.id('CAISSE1'),pg_temp.id('admin'),5000);
SELECT fn_stock_initial(pg_temp.id('S1'),pg_temp.id('D1'),pg_temp.id('riz'),  100000,500,pg_temp.id('admin'));
SELECT fn_stock_initial(pg_temp.id('S1'),pg_temp.id('D1'),pg_temp.id('sucre'),10,    700,pg_temp.id('admin'));

-- ===== SP : formule PRO (5 utilisateurs maximum), deja 5 utilisateurs =====
INSERT INTO stores(id,code,name) VALUES (pg_temp.id('SP'),'SP','Boutique PRO');
INSERT INTO subscriptions(store_id,plan_id,billing_period,starts_at,ends_at,status)
SELECT pg_temp.id('SP'),id,'MONTHLY',now()-interval '1 day',now()+interval '30 days','ACTIVE' FROM subscription_plans WHERE code='PRO';
INSERT INTO users(store_id,username,password_hash)
SELECT pg_temp.id('SP'),'u'||g,'x' FROM generate_series(1,5) g;

-- ===== SX : licence revoquee (statut EXPIRED force) apres la mise en place =====
INSERT INTO stores(id,code,name) VALUES (pg_temp.id('SX'),'SX','Boutique licence expiree');
INSERT INTO subscriptions(id,store_id,plan_id,billing_period,starts_at,ends_at,status)
SELECT pg_temp.id('SX_SUB'),pg_temp.id('SX'),id,'MONTHLY',now()-interval '1 day',now()+interval '30 days','ACTIVE' FROM subscription_plans WHERE code='PRO';
INSERT INTO users(id,store_id,username,password_hash) VALUES (pg_temp.id('SX_admin'),pg_temp.id('SX'),'admin','x');
INSERT INTO store_locations(id,store_id,code,name,is_default) VALUES (pg_temp.id('SX_PV'),pg_temp.id('SX'),'PV1','PV',true);
INSERT INTO stock_locations(id,store_id,code,name) VALUES (pg_temp.id('SX_D'),pg_temp.id('SX'),'D1','Depot');
INSERT INTO store_location_stock_locations VALUES (pg_temp.id('SX'),pg_temp.id('SX_PV'),pg_temp.id('SX_D'),true);
INSERT INTO products(id,store_id,name,base_unit_id) VALUES (pg_temp.id('SX_riz'),pg_temp.id('SX'),'Riz',(SELECT id FROM units WHERE code='KG'));
INSERT INTO product_units(id,store_id,product_id,unit_id,conversion_factor,is_base_unit,selling_price) VALUES
 (pg_temp.id('SX_riz_kg'),pg_temp.id('SX'),pg_temp.id('SX_riz'),(SELECT id FROM units WHERE code='KG'),1,true,600);
SELECT fn_stock_initial(pg_temp.id('SX'),pg_temp.id('SX_D'),pg_temp.id('SX_riz'),100,500,pg_temp.id('SX_admin'));
-- personnalisation (V12) : un administrateur des parametres de SX, refuse tant que la licence est expiree
INSERT INTO roles(id,store_id,code,name) VALUES (pg_temp.id('RX_REGLAGES'),pg_temp.id('SX'),'REGLAGES','Parametres');
INSERT INTO role_permissions(role_id,permission_id) SELECT pg_temp.id('RX_REGLAGES'), id FROM permissions WHERE code = 'SETTINGS_MANAGE';
INSERT INTO users(id,store_id,username,password_hash) VALUES (pg_temp.id('SX_reglages'),pg_temp.id('SX'),'reglages','x');
INSERT INTO user_roles(store_id,user_id,role_id) VALUES (pg_temp.id('SX'),pg_temp.id('SX_reglages'),pg_temp.id('RX_REGLAGES'));
UPDATE subscriptions SET status = 'EXPIRED' WHERE id = pg_temp.id('SX_SUB');

-- ===== Etape 5 : roles et permissions (Spring Security) =====
-- S1 : ADMIN = toutes les permissions ; VENDEUR = vendre et consulter ; stagiaire sans role ; ancien inactif.
INSERT INTO roles(id,store_id,code,name,system_role) VALUES
 (pg_temp.id('R_ADMIN'),  pg_temp.id('S1'),'ADMIN','Administrateur',true),
 (pg_temp.id('R_VENDEUR'),pg_temp.id('S1'),'VENDEUR','Vendeur',true),
 (pg_temp.id('RX_ADMIN'), pg_temp.id('SX'),'ADMIN','Administrateur',true);
INSERT INTO role_permissions(role_id,permission_id)
SELECT r.id, p.id FROM permissions p CROSS JOIN (VALUES (pg_temp.id('R_ADMIN')),(pg_temp.id('RX_ADMIN'))) r(id);
INSERT INTO role_permissions(role_id,permission_id)
SELECT pg_temp.id('R_VENDEUR'), id FROM permissions
 WHERE code IN ('SALE_CREATE','SALE_VALIDATE','PRODUCT_READ','STOCK_READ');
INSERT INTO users(id,store_id,username,password_hash) VALUES
 (pg_temp.id('stagiaire'),pg_temp.id('S1'),'stagiaire','x');
INSERT INTO users(id,store_id,username,password_hash,active) VALUES
 (pg_temp.id('ancien'),pg_temp.id('S1'),'ancien','x',false);
INSERT INTO user_roles(store_id,user_id,role_id) VALUES
 (pg_temp.id('S1'),pg_temp.id('admin'),pg_temp.id('R_ADMIN')),
 (pg_temp.id('S1'),pg_temp.id('vendeur_pv2'),pg_temp.id('R_VENDEUR')),
 (pg_temp.id('S1'),pg_temp.id('ancien'),pg_temp.id('R_ADMIN')),
 (pg_temp.id('SX'),pg_temp.id('SX_admin'),pg_temp.id('RX_ADMIN'));
INSERT INTO suppliers(id,store_id,code,name) VALUES (pg_temp.id('F1'),pg_temp.id('S1'),'F1','Grossiste Sankara');
-- les mots de passe (BCrypt) sont poses par ItDatabase apres ce script : voir ItDatabase.PASSWORD

-- ===== SL : entreprise qui vient d'etre installee, sans licence (activation par cle, V9) =====
INSERT INTO stores(id,code,name) VALUES (pg_temp.id('SL'),'SL','Boutique a activer');
INSERT INTO users(id,store_id,username,password_hash) VALUES (pg_temp.id('SL_admin'),pg_temp.id('SL'),'admin','x');
INSERT INTO roles(id,store_id,code,name,system_role) VALUES (pg_temp.id('RL_ADMIN'),pg_temp.id('SL'),'ADMIN','Administrateur',true);
INSERT INTO role_permissions(role_id,permission_id) SELECT pg_temp.id('RL_ADMIN'), id FROM permissions;
INSERT INTO user_roles(store_id,user_id,role_id) VALUES (pg_temp.id('SL'),pg_temp.id('SL_admin'),pg_temp.id('RL_ADMIN'));

-- ===== Rapports (V10) : gerant de la boutique PV2, qui consulte les rapports sans pouvoir vendre ailleurs =====
INSERT INTO roles(id,store_id,code,name) VALUES (pg_temp.id('R_GERANT'),pg_temp.id('S1'),'GERANT','Gerant de boutique');
INSERT INTO role_permissions(role_id,permission_id)
SELECT pg_temp.id('R_GERANT'), id FROM permissions WHERE code IN ('REPORT_READ','STOCK_READ');
INSERT INTO users(id,store_id,username,password_hash) VALUES (pg_temp.id('gerant_pv2'),pg_temp.id('S1'),'gerant2','x');
INSERT INTO user_roles(store_id,user_id,role_id) VALUES (pg_temp.id('S1'),pg_temp.id('gerant_pv2'),pg_temp.id('R_GERANT'));
INSERT INTO user_store_locations(store_id,user_id,store_location_id) VALUES
 (pg_temp.id('S1'),pg_temp.id('gerant_pv2'),pg_temp.id('PV2'));
