-- FasoGestion - V2 : index et contraintes complementaires (version corrigee)
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)

-- Unicites partielles -------------------------------------------------------
CREATE UNIQUE INDEX ux_store_locations_one_default
  ON store_locations(store_id) WHERE is_default;
-- [C18] un seul depot par defaut par boutique
CREATE UNIQUE INDEX ux_store_location_stock_one_default
  ON store_location_stock_locations(store_location_id) WHERE is_default;
CREATE UNIQUE INDEX ux_product_units_one_base
  ON product_units(product_id) WHERE is_base_unit;
CREATE UNIQUE INDEX ux_cash_sessions_one_open
  ON cash_sessions(cash_register_id) WHERE status = 'OPEN';
-- [C18] un code-barres ne peut designer qu'un seul produit dans une entreprise
CREATE UNIQUE INDEX ux_products_barcode
  ON products(store_id, barcode) WHERE barcode IS NOT NULL;
-- [C18] un seul abonnement en cours par entreprise
CREATE UNIQUE INDEX ux_subscriptions_one_current
  ON subscriptions(store_id) WHERE status IN ('TRIAL','ACTIVE','GRACE');
-- [C18] une ligne de vente / d'achat ne peut etre allouee qu'une fois par paiement
CREATE UNIQUE INDEX ux_payment_alloc_sale
  ON payment_allocations(payment_id, sale_id) WHERE sale_id IS NOT NULL;
CREATE UNIQUE INDEX ux_payment_alloc_purchase
  ON payment_allocations(payment_id, purchase_id) WHERE purchase_id IS NOT NULL;
-- [C18] une ligne de document ne genere qu'un seul mouvement de chaque type
CREATE UNIQUE INDEX ux_stock_mov_sale_item
  ON stock_movements(sale_item_id, movement_type) WHERE sale_item_id IS NOT NULL;
CREATE UNIQUE INDEX ux_stock_mov_receipt_item
  ON stock_movements(goods_receipt_item_id) WHERE goods_receipt_item_id IS NOT NULL;
CREATE UNIQUE INDEX ux_stock_mov_return_item
  ON stock_movements(sales_return_item_id) WHERE sales_return_item_id IS NOT NULL;
CREATE UNIQUE INDEX ux_stock_mov_transfer_item
  ON stock_movements(stock_transfer_item_id, movement_type) WHERE stock_transfer_item_id IS NOT NULL;

-- Index de recherche ----------------------------------------------------------
CREATE INDEX ix_products_store_name ON products(store_id, name);
CREATE INDEX ix_product_units_product ON product_units(product_id);
CREATE INDEX ix_sales_store_date ON sales(store_id, sale_date DESC);
CREATE INDEX ix_sales_location_date ON sales(store_location_id, sale_date DESC);
CREATE INDEX ix_sales_customer ON sales(customer_id) WHERE customer_id IS NOT NULL;
CREATE INDEX ix_sales_status ON sales(store_id, status);
CREATE INDEX ix_sale_items_sale ON sale_items(sale_id);
CREATE INDEX ix_sale_items_product ON sale_items(product_id);
CREATE INDEX ix_purchase_supplier_date ON purchases(supplier_id, purchase_date DESC);
CREATE INDEX ix_purchase_items_purchase ON purchase_items(purchase_id);
CREATE INDEX ix_receipts_purchase ON goods_receipts(purchase_id, received_at);
CREATE INDEX ix_receipt_items_receipt ON goods_receipt_items(goods_receipt_id);
CREATE INDEX ix_receipt_items_purchase_item ON goods_receipt_items(purchase_item_id);
CREATE INDEX ix_stock_balance_product ON stock_balances(product_id);
CREATE INDEX ix_stock_movements_product_date ON stock_movements(product_id, occurred_at DESC);
CREATE INDEX ix_stock_movements_location_date ON stock_movements(stock_location_id, occurred_at DESC);
CREATE INDEX ix_returns_sale ON sales_returns(sale_id, returned_at DESC);
CREATE INDEX ix_return_items_return ON sales_return_items(sales_return_id);
CREATE INDEX ix_return_items_sale_item ON sales_return_items(sale_item_id);
CREATE INDEX ix_transfer_items_transfer ON stock_transfer_items(transfer_id);
CREATE INDEX ix_inventory_items_count ON inventory_count_items(inventory_count_id);
CREATE INDEX ix_payments_date ON payments(store_id, payment_date DESC);
CREATE INDEX ix_payments_customer ON payments(customer_id) WHERE customer_id IS NOT NULL;
CREATE INDEX ix_payments_supplier ON payments(supplier_id) WHERE supplier_id IS NOT NULL;
CREATE INDEX ix_payment_allocations_payment ON payment_allocations(payment_id);
CREATE INDEX ix_payment_allocations_sale ON payment_allocations(sale_id) WHERE sale_id IS NOT NULL;
CREATE INDEX ix_payment_allocations_purchase ON payment_allocations(purchase_id) WHERE purchase_id IS NOT NULL;
CREATE INDEX ix_expenses_date ON expenses(store_id, expense_date DESC);
CREATE INDEX ix_cash_sessions_register_status ON cash_sessions(cash_register_id, status);
CREATE INDEX ix_cash_movements_session_date ON cash_movements(cash_session_id, occurred_at);
CREATE INDEX ix_audit_logs_store_date ON audit_logs(store_id, occurred_at DESC);
CREATE INDEX ix_audit_logs_entity ON audit_logs(store_id, entity_name, entity_id);
CREATE INDEX ix_subscriptions_store_status ON subscriptions(store_id, status);
CREATE INDEX ix_licenses_store_expiry ON licenses(store_id, expires_at);
CREATE INDEX ix_backups_store_date ON backups(store_id, started_at DESC);
CREATE INDEX ix_user_store_locations_location ON user_store_locations(store_location_id);

-- Evite de supprimer les donnees de reference utilisees par les operations.
-- Les suppressions metier doivent etre logiques (active=false / statut CANCELLED).
