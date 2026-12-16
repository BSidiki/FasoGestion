-- Outils de test (schema "test", a ne PAS deployer en production)
\set ON_ERROR_STOP 1
CREATE SCHEMA IF NOT EXISTS test;
CREATE OR REPLACE FUNCTION test.id(p TEXT) RETURNS UUID LANGUAGE sql IMMUTABLE AS $$ SELECT md5(p)::uuid $$;
CREATE TABLE IF NOT EXISTS test.results (n SERIAL, suite TEXT, label TEXT, ok BOOLEAN, detail TEXT);

CREATE OR REPLACE FUNCTION test.check(p_suite TEXT, p_label TEXT, p_ok BOOLEAN, p_detail TEXT DEFAULT NULL)
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO test.results(suite,label,ok,detail) VALUES (p_suite,p_label,COALESCE(p_ok,false),p_detail);
  RAISE NOTICE '% [%] % %', CASE WHEN COALESCE(p_ok,false) THEN 'PASS' ELSE 'FAIL' END, p_suite, p_label,
    COALESCE(' -> ' || p_detail, '');
END $$;

-- Execute p_sql dans un sous-bloc ; PASS si une erreur est levee (et si p_state correspond)
CREATE OR REPLACE FUNCTION test.expect_fail(p_suite TEXT, p_label TEXT, p_sql TEXT, p_state TEXT DEFAULT NULL)
RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_state TEXT; v_msg TEXT;
BEGIN
  BEGIN
    EXECUTE p_sql;
    RAISE EXCEPTION USING ERRCODE = 'TST01', MESSAGE = 'no error';
  EXCEPTION WHEN OTHERS THEN
    GET STACKED DIAGNOSTICS v_state = RETURNED_SQLSTATE, v_msg = MESSAGE_TEXT;
  END;
  PERFORM test.check(p_suite, p_label,
    v_state <> 'TST01' AND (p_state IS NULL OR v_state = p_state),
    'refuse: ' || v_state || ' ' || v_msg);
END $$;

CREATE OR REPLACE FUNCTION test.expect_ok(p_suite TEXT, p_label TEXT, p_sql TEXT)
RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_state TEXT; v_msg TEXT;
BEGIN
  BEGIN
    EXECUTE p_sql;
    PERFORM test.check(p_suite, p_label, TRUE);
  EXCEPTION WHEN OTHERS THEN
    GET STACKED DIAGNOSTICS v_state = RETURNED_SQLSTATE, v_msg = MESSAGE_TEXT;
    PERFORM test.check(p_suite, p_label, FALSE, v_state || ' ' || v_msg);
  END;
END $$;

-- Fabriques de documents pour les tests
-- client C1 par defaut (vente a credit autorisee) ; passer '' pour un client de passage
CREATE OR REPLACE FUNCTION test.new_sale(p_code TEXT, p_pv TEXT DEFAULT 'PV1', p_depot TEXT DEFAULT 'D1', p_customer TEXT DEFAULT 'C1')
RETURNS UUID LANGUAGE sql AS $$
  INSERT INTO sales(id,store_id,store_location_id,stock_location_id,customer_id,sale_number,created_by)
  VALUES (test.id(p_code),test.id('S1'),test.id(p_pv),test.id(p_depot),
          CASE WHEN NULLIF(p_customer,'') IS NOT NULL THEN test.id(p_customer) END,
          fn_next_document_number(test.id('S1'),'SALE','V'),test.id('admin'))
  RETURNING id $$;

CREATE OR REPLACE FUNCTION test.add_sale_line(p_sale TEXT, p_line TEXT, p_pu TEXT, p_qty NUMERIC, p_price NUMERIC)
RETURNS UUID LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO sale_items(id,store_id,sale_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_price,line_total)
  SELECT test.id(p_line),test.id('S1'),test.id(p_sale),pu.product_id,pu.id,p_qty,NULL,NULL,p_price,round(p_qty*p_price,2)
    FROM product_units pu WHERE pu.id = test.id(p_pu);
  UPDATE sales s SET subtotal = x.t, total_amount = x.t
    FROM (SELECT sum(line_total) t FROM sale_items WHERE sale_id = test.id(p_sale)) x
   WHERE s.id = test.id(p_sale);
  RETURN test.id(p_line);
END $$;

CREATE OR REPLACE FUNCTION test.receive(p_code TEXT, p_pu TEXT, p_qty NUMERIC, p_cost NUMERIC, p_depot TEXT DEFAULT 'D1')
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO purchases(id,store_id,supplier_id,purchase_number,created_by)
  VALUES (test.id(p_code),test.id('S1'),test.id('F1'),p_code,test.id('admin'));
  INSERT INTO purchase_items(id,store_id,purchase_id,product_id,product_unit_id,quantity,conversion_factor_snapshot,base_quantity,unit_cost,line_total)
  SELECT test.id(p_code||'_l'),test.id('S1'),test.id(p_code),pu.product_id,pu.id,p_qty,NULL,NULL,p_cost,round(p_qty*p_cost,2)
    FROM product_units pu WHERE pu.id=test.id(p_pu);
  UPDATE purchases SET status='CONFIRMED', subtotal=round(p_qty*p_cost,2), total_amount=round(p_qty*p_cost,2) WHERE id=test.id(p_code);
  INSERT INTO goods_receipts(id,store_id,purchase_id,stock_location_id,receipt_number,received_by)
  VALUES (test.id(p_code||'_r'),test.id('S1'),test.id(p_code),test.id(p_depot),p_code||'-R',test.id('admin'));
  INSERT INTO goods_receipt_items(store_id,goods_receipt_id,purchase_item_id,quantity_received,base_quantity,unit_cost)
  VALUES (test.id('S1'),test.id(p_code||'_r'),test.id(p_code||'_l'),p_qty,NULL,NULL);
  PERFORM fn_validate_goods_receipt(test.id(p_code||'_r'),test.id('admin'));
END $$;

CREATE OR REPLACE FUNCTION test.bal(p_depot TEXT, p_product TEXT, OUT qty NUMERIC, OUT cump NUMERIC)
LANGUAGE sql AS $$
  SELECT quantity_on_hand, average_unit_cost FROM stock_balances
   WHERE stock_location_id=test.id(p_depot) AND product_id=test.id(p_product) $$;

-- Invariants globaux (doivent rester vrais quoi qu'il arrive : erreurs, concurrence, arret brutal).
-- Ecrits en jointures ensemblistes pour rester rapides sur un gros volume.
CREATE OR REPLACE FUNCTION test.invariants() RETURNS TEXT LANGUAGE sql AS $$
SELECT concat_ws(', ',
  CASE WHEN EXISTS (SELECT 1 FROM stock_balances sb FULL JOIN
        (SELECT stock_location_id, product_id, sum(quantity_delta) q FROM stock_movements GROUP BY 1,2) m
        USING (stock_location_id, product_id) WHERE COALESCE(sb.quantity_on_hand,0) <> COALESCE(m.q,0))
       THEN 'stock <> somme des mouvements' END,
  CASE WHEN EXISTS (SELECT 1 FROM sales s LEFT JOIN
        (SELECT a.sale_id, sum(a.allocated_amount) t FROM payment_allocations a JOIN payments p ON p.id=a.payment_id
          WHERE a.sale_id IS NOT NULL AND p.status='CONFIRMED' GROUP BY 1) x ON x.sale_id=s.id
        WHERE s.amount_paid <> COALESCE(x.t,0))
       THEN 'amount_paid <> allocations' END,
  CASE WHEN EXISTS (SELECT 1 FROM sale_items si LEFT JOIN
        (SELECT ri.sale_item_id, sum(ri.quantity) q FROM sales_return_items ri JOIN sales_returns r ON r.id=ri.sales_return_id
          WHERE r.status='VALIDATED' GROUP BY 1) x ON x.sale_item_id=si.id
        WHERE si.returned_quantity <> COALESCE(x.q,0))
       THEN 'returned_quantity <> retours valides' END,
  CASE WHEN EXISTS (SELECT 1 FROM purchase_items pi LEFT JOIN
        (SELECT gi.purchase_item_id, sum(gi.quantity_received) q FROM goods_receipt_items gi JOIN goods_receipts g ON g.id=gi.goods_receipt_id
          WHERE g.status='VALIDATED' GROUP BY 1) x ON x.purchase_item_id=pi.id
        WHERE pi.received_quantity <> COALESCE(x.q,0))
       THEN 'received_quantity <> receptions validees' END,
  CASE WHEN EXISTS (SELECT 1 FROM sales s JOIN sale_items si ON si.sale_id=s.id JOIN products p ON p.id=si.product_id
        LEFT JOIN stock_movements m ON m.sale_item_id=si.id AND m.movement_type='SALE_EXIT'
        WHERE p.track_stock AND s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED') AND m.id IS NULL)
       THEN 'vente validee sans sortie de stock' END,
  CASE WHEN EXISTS (SELECT 1 FROM sales s JOIN sale_items si ON si.sale_id=s.id
        JOIN stock_movements m ON m.sale_item_id=si.id WHERE s.status='DRAFT')
       THEN 'brouillon avec mouvement de stock' END) $$;
