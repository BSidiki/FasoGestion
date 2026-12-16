-- V10 : rapports (CA, marges CUMP, meilleures ventes, alertes de stock, depenses, isolement)
-- Les documents sont dates de mars 2020 : la periode du rapport ne contient que les donnees de ce test.
\set ON_ERROR_STOP 1
INSERT INTO products(id,store_id,name,base_unit_id,minimum_stock) VALUES
 (test.id('mil'),  test.id('S1'),'Mil',  (SELECT id FROM units WHERE code='KG'),90),
 (test.id('fonio'),test.id('S1'),'Fonio',(SELECT id FROM units WHERE code='KG'),5);
INSERT INTO product_units(id,store_id,product_id,unit_id,conversion_factor,is_base_unit,purchase_price,selling_price) VALUES
 (test.id('mil_kg'),  test.id('S1'),test.id('mil'),  (SELECT id FROM units WHERE code='KG'),1,true,400,600),
 (test.id('fonio_kg'),test.id('S1'),test.id('fonio'),(SELECT id FROM units WHERE code='KG'),1,true,900,1200);
INSERT INTO expense_categories(id,store_id,code,name) VALUES (test.id('R10_TR'),test.id('S1'),'R10TR','Transport R10');

DO $$
DECLARE
  f TIMESTAMPTZ := '2020-03-01 00:00+00'; t TIMESTAMPTZ := '2020-04-01 00:00+00';
  r RECORD; n INT;
BEGIN
PERFORM test.receive('R10A','mil_kg',100,400);                    -- CUMP du mil dans D1 : 400

-- vente A (credit C1) : 10 kg x 600 = 6 000, remise de pied 500 -> 5 500
PERFORM test.new_sale('R10SA');
UPDATE sales SET sale_date = '2020-03-10 10:00+00' WHERE id = test.id('R10SA');
PERFORM test.add_sale_line('R10SA','R10SA_l','mil_kg',10,600);
UPDATE sales SET discount_amount = 500, total_amount = subtotal - 500 WHERE id = test.id('R10SA');
PERFORM fn_validate_sale(test.id('R10SA'),test.id('admin'));
-- vente B : 5 kg x 600 = 3 000
PERFORM test.new_sale('R10SB');
UPDATE sales SET sale_date = '2020-03-12 09:00+00' WHERE id = test.id('R10SB');
PERFORM test.add_sale_line('R10SB','R10SB_l','mil_kg',5,600);
PERFORM fn_validate_sale(test.id('R10SB'),test.id('admin'));
-- brouillon et vente annulee : exclus
PERFORM test.new_sale('R10SC');
UPDATE sales SET sale_date = '2020-03-12 11:00+00' WHERE id = test.id('R10SC');
PERFORM test.add_sale_line('R10SC','R10SC_l','mil_kg',1,600);
PERFORM test.new_sale('R10SD');
UPDATE sales SET sale_date = '2020-03-12 12:00+00' WHERE id = test.id('R10SD');
PERFORM test.add_sale_line('R10SD','R10SD_l','mil_kg',7,600);
PERFORM fn_validate_sale(test.id('R10SD'),test.id('admin'));
PERFORM fn_cancel_sale(test.id('R10SD'),test.id('admin'),'erreur de saisie');
-- retour de 2 kg de la vente A, avoir 1 100, remis en stock (cout 2 x 400 = 800)
INSERT INTO sales_returns(id,store_id,sale_id,return_number,created_by,returned_at)
VALUES (test.id('R10R'),test.id('S1'),test.id('R10SA'),'RC-R10',test.id('admin'),'2020-03-15 08:00+00');
INSERT INTO sales_return_items(store_id,sales_return_id,sale_item_id,quantity,base_quantity,refund_amount)
VALUES (test.id('S1'),test.id('R10R'),test.id('R10SA_l'),2,NULL,1100);
PERFORM fn_validate_sales_return(test.id('R10R'),test.id('admin'));

SELECT * INTO r FROM fn_report_sales(test.id('S1'), NULL, NULL, f, t, 'all');
PERFORM test.check('v10_rapports','mars 2020 : 2 ventes retenues (brouillon et annulee exclus)', r.sales_count = 2, r.sales_count::text);
PERFORM test.check('v10_rapports','CA brut 9 000, remises 500, CA 8 500',
  r.gross_amount = 9000 AND r.discount_amount = 500 AND r.revenue = 8500, format('%s %s %s', r.gross_amount, r.discount_amount, r.revenue));
PERFORM test.check('v10_rapports','retours 1 100, CA net 7 400', r.returns_amount = 1100 AND r.net_revenue = 7400);
PERFORM test.check('v10_rapports','cout CUMP 15 x 400 = 6 000, net du retour remis en stock 5 200',
  r.cost = 6000 AND r.net_cost = 5200, format('%s %s', r.cost, r.net_cost));
PERFORM test.check('v10_rapports','marge = 7 400 - 5 200 = 2 200', r.margin = 2200, r.margin::text);
PERFORM test.check('v10_rapports','vente a credit : encaisse 0, credit 8 500', r.amount_paid = 0 AND r.credit_amount = 8500);

SELECT count(*) INTO n FROM fn_report_sales(test.id('S1'), NULL, NULL, f, t, 'day');
PERFORM test.check('v10_rapports','par jour : 3 jours (10, 12 et 15 mars)', n = 3, n::text);
SELECT * INTO r FROM fn_report_sales(test.id('S1'), NULL, NULL, f, t, 'day') WHERE period_start::date = '2020-03-15';
PERFORM test.check('v10_rapports','15 mars : aucune vente, retour 1 100, marge -300',
  r.sales_count = 0 AND r.returns_amount = 1100 AND r.margin = -300, format('%s %s %s', r.sales_count, r.returns_amount, r.margin));

SELECT * INTO r FROM fn_report_products(test.id('S1'), NULL, NULL, f, t) WHERE product_id = test.id('mil');
PERFORM test.check('v10_rapports','produit mil : 13 kg, CA 7 400 (remise repartie), cout 5 200, marge 2 200',
  r.quantity = 13 AND r.revenue = 7400 AND r.cost = 5200 AND r.margin = 2200,
  format('%s %s %s %s', r.quantity, r.revenue, r.cost, r.margin));

PERFORM test.check('v10_rapports','filtre boutique PV2 : aucune vente',
  NOT EXISTS (SELECT 1 FROM fn_report_sales(test.id('S1'), ARRAY[test.id('PV2')], NULL, f, t, 'all')));
PERFORM test.check('v10_rapports','filtre depot D1 : les 2 ventes',
  (SELECT sales_count FROM fn_report_sales(test.id('S1'), NULL, ARRAY[test.id('D1')], f, t, 'all')) = 2);
PERFORM test.check('v10_rapports','isolement : l''entreprise S2 ne voit rien de S1',
  NOT EXISTS (SELECT 1 FROM fn_report_sales(test.id('S2'), NULL, NULL, f, t, 'all'))
  AND NOT EXISTS (SELECT 1 FROM fn_report_products(test.id('S2'), NULL, NULL, f, t))
  AND NOT EXISTS (SELECT 1 FROM fn_report_stock_alerts(test.id('S2'), NULL) WHERE product_id = test.id('mil')));

-- alertes : mil 87 kg <= minimum 90 -> FAIBLE dans D1 ; fonio jamais recu -> RUPTURE sans depot
SELECT * INTO r FROM fn_report_stock_alerts(test.id('S1'), NULL) WHERE product_id = test.id('mil');
PERFORM test.check('v10_rapports','mil 87 kg sous le minimum 90 : FAIBLE dans D1',
  r.alert = 'FAIBLE' AND r.quantity_on_hand = 87 AND r.stock_location_id = test.id('D1'), format('%s %s', r.alert, r.quantity_on_hand));
SELECT * INTO r FROM fn_report_stock_alerts(test.id('S1'), NULL) WHERE product_id = test.id('fonio');
PERFORM test.check('v10_rapports','fonio jamais recu : RUPTURE, sans depot', r.alert = 'RUPTURE' AND r.stock_location_id IS NULL);
PERFORM test.check('v10_rapports','filtre depot D2 : le mil (stocke en D1) n''y est pas signale',
  NOT EXISTS (SELECT 1 FROM fn_report_stock_alerts(test.id('S1'), ARRAY[test.id('D2')]) WHERE product_id = test.id('mil')));

-- depenses et decaissements : une depense datee de mars 2020 payee par virement, boutique PV2
PERFORM fn_record_expense(test.id('S1'),test.id('admin'),test.id('R10_TR'),test.id('PV2'),'Transport sacs',2500,
                          'BANK_TRANSFER',NULL,NULL,'2020-03-20 10:00+00');
SELECT * INTO r FROM fn_report_expenses(test.id('S1'), NULL, f, t) WHERE expense_category_id = test.id('R10_TR');
PERFORM test.check('v10_rapports','depenses de mars par categorie : Transport 2 500', r.amount = 2500 AND r.expenses_count = 1);
PERFORM test.check('v10_rapports','filtre boutique PV1 : la depense de PV2 n''est pas comptee',
  NOT EXISTS (SELECT 1 FROM fn_report_expenses(test.id('S1'), ARRAY[test.id('PV1')], f, t)));
END $$;

-- lecture seule : le role applicatif peut executer les fonctions de rapport
SELECT test.check('v10_rapports','fasogestion_app peut executer fn_report_sales',
  has_function_privilege('fasogestion_app','fn_report_sales(uuid,uuid[],uuid[],timestamptz,timestamptz,text)','EXECUTE'));
SELECT test.check('v10_rapports','PUBLIC ne peut pas executer fn_report_products',
  NOT has_function_privilege('public','fn_report_products(uuid,uuid[],uuid[],timestamptz,timestamptz)','EXECUTE'));
