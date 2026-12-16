-- FasoGestion : creation d'une entreprise et de son premier administrateur (installation).
-- A executer UNE fois par entreprise, avec le compte proprietaire (fasogestion_owner), apres Flyway.
--
-- Hachage du mot de passe (BCrypt), par exemple :
--   htpasswd -bnBC 10 "" 'MotDePasse' | tr -d ':\n'
-- Usage :
--   psql -U fasogestion_owner -d fasogestion \
--        -v code="'WK'" -v nom="'Alimentation Wend-Konta'" -v login="'admin'" \
--        -v hash="'\$2y\$10\$....'" -f docs/premier_administrateur.sql
-- Ensuite : se connecter, ouvrir le menu Administration > Licence, envoyer le code d'installation a l'editeur
-- et coller la cle recue (voir docs/LICENCE.md). Sans licence, catalogue et ventes restent bloques.
\set ON_ERROR_STOP 1
BEGIN;
INSERT INTO stores(code, name) VALUES (:code, :nom);
INSERT INTO store_locations(store_id, code, name, is_default)
SELECT id, 'PV1', 'Boutique principale', true FROM stores WHERE code = :code;
INSERT INTO stock_locations(store_id, code, name, location_type)
SELECT id, 'D1', 'Rayon boutique principale', 'SHOP_FLOOR' FROM stores WHERE code = :code;
INSERT INTO store_location_stock_locations(store_id, store_location_id, stock_location_id, is_default)
SELECT s.id, pv.id, d.id, true FROM stores s
  JOIN store_locations pv ON pv.store_id = s.id AND pv.code = 'PV1'
  JOIN stock_locations d ON d.store_id = s.id AND d.code = 'D1'
 WHERE s.code = :code;
-- roles par defaut : ADMIN (toutes les permissions), VENDEUR (vendre et consulter)
INSERT INTO roles(store_id, code, name, system_role)
SELECT id, r.code, r.name, true FROM stores, (VALUES ('ADMIN','Administrateur'), ('VENDEUR','Vendeur')) r(code, name)
 WHERE stores.code = :code;
INSERT INTO role_permissions(role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN stores s ON s.id = r.store_id, permissions p
 WHERE s.code = :code AND (r.code = 'ADMIN'
    OR (r.code = 'VENDEUR' AND p.code IN ('SALE_CREATE','SALE_VALIDATE','PRODUCT_READ','STOCK_READ','CUSTOMER_MANAGE')));
INSERT INTO users(store_id, username, password_hash)
SELECT id, :login, '{bcrypt}' || :hash FROM stores WHERE code = :code;
INSERT INTO user_roles(store_id, user_id, role_id)
SELECT s.id, u.id, r.id FROM stores s
  JOIN users u ON u.store_id = s.id AND u.username = :login
  JOIN roles r ON r.store_id = s.id AND r.code = 'ADMIN'
 WHERE s.code = :code;
COMMIT;
