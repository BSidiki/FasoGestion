-- FasoGestion - V3 : referentiel initial (version corrigee)
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
INSERT INTO units(code,name,symbol) VALUES
 ('UNIT','Unite','u'), ('KG','Kilogramme','kg'), ('G','Gramme','g'),
 ('L','Litre','L'), ('ML','Millilitre','ml'), ('M','Metre','m'),
 ('BOX','Carton','carton'), ('PACK','Paquet','paq'), ('BAG','Sac','sac')
ON CONFLICT (code) DO NOTHING;

-- [C19] description NULL plutot que chaine vide ; ajout des permissions manquantes
--       pour les transferts, inventaires, clients, fournisseurs et receptions.
INSERT INTO permissions(code,name) VALUES
 ('PRODUCT_READ','Consulter les produits'),
 ('PRODUCT_MANAGE','Gerer les produits'),
 ('STOCK_READ','Consulter le stock'),
 ('STOCK_ADJUST','Ajuster le stock'),
 ('STOCK_TRANSFER','Transferer du stock entre depots'),
 ('INVENTORY_MANAGE','Gerer les inventaires'),
 ('PURCHASE_MANAGE','Gerer les achats'),
 ('PURCHASE_RECEIVE','Receptionner les achats'),
 ('SUPPLIER_MANAGE','Gerer les fournisseurs'),
 ('CUSTOMER_MANAGE','Gerer les clients'),
 ('SALE_CREATE','Creer une vente'),
 ('SALE_VALIDATE','Valider une vente'),
 ('SALE_CANCEL','Annuler une vente'),
 ('RETURN_MANAGE','Gerer les retours'),
 ('PAYMENT_MANAGE','Gerer les paiements'),
 ('EXPENSE_MANAGE','Gerer les depenses'),
 ('CASH_OPEN_CLOSE','Ouvrir et fermer la caisse'),
 ('REPORT_READ','Consulter les rapports'),
 ('USER_MANAGE','Gerer les utilisateurs'),
 ('BACKUP_MANAGE','Gerer les sauvegardes'),
 ('SETTINGS_MANAGE','Gerer les parametres')
ON CONFLICT (code) DO NOTHING;

INSERT INTO subscription_plans(code,name,price_monthly,price_yearly,max_users,max_locations,features) VALUES
 ('ESSENTIEL','Essentiel',3000,30000,2,1,'{"stock":true,"sales":true,"reports":true}'::jsonb),
 ('PRO','Pro',5000,50000,5,3,'{"stock":true,"sales":true,"reports":true,"customers_credit":true,"cash":true}'::jsonb),
 ('MULTI','Multi-boutiques',10000,100000,NULL,NULL,'{"stock":true,"sales":true,"reports":true,"customers_credit":true,"cash":true,"multi_location":true}'::jsonb)
ON CONFLICT (code) DO NOTHING;
