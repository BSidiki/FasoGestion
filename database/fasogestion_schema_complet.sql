-- FasoGestion - V1 : structure relationnelle (version corrigee et validee)
-- PostgreSQL 15+ requis (teste sur PostgreSQL 16). UUID generes par gen_random_uuid().
-- Les montants sont en XOF (NUMERIC), jamais en flottant.
--
-- Modele multi-boutiques / multi-depots :
--   stores            = entreprise cliente (locataire). Toutes les tables metier portent store_id
--                       et toutes les cles etrangeres internes sont COMPOSITES (store_id, ...)
--                       pour qu'aucune ligne ne puisse referencer une donnee d'une autre entreprise.
--   store_locations   = boutiques / points de vente.
--   stock_locations   = depots / emplacements de stock.
--   store_location_stock_locations = depots autorises pour chaque boutique.
--
-- Corrections par rapport a la version initiale : voir RAPPORT.md (marqueurs [Cxx] ci-dessous).
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)

CREATE TABLE stores (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code VARCHAR(30) NOT NULL UNIQUE,
  name VARCHAR(160) NOT NULL,
  legal_name VARCHAR(180),
  phone VARCHAR(30), email VARCHAR(160), address TEXT, city VARCHAR(100),
  country_code CHAR(2) NOT NULL DEFAULT 'BF',
  currency CHAR(3) NOT NULL DEFAULT 'XOF',
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT ck_stores_country CHECK (country_code ~ '^[A-Z]{2}$'),
  CONSTRAINT ck_stores_currency CHECK (currency ~ '^[A-Z]{3}$')
);

CREATE TABLE store_locations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  code VARCHAR(30) NOT NULL, name VARCHAR(120) NOT NULL,
  address TEXT, phone VARCHAR(30), active BOOLEAN NOT NULL DEFAULT TRUE,
  is_default BOOLEAN NOT NULL DEFAULT FALSE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (store_id, id), UNIQUE (store_id, code)
);

CREATE TABLE stock_locations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  code VARCHAR(30) NOT NULL, name VARCHAR(120) NOT NULL,
  location_type VARCHAR(20) NOT NULL DEFAULT 'WAREHOUSE',
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (store_id, id), UNIQUE (store_id, code),
  CHECK (location_type IN ('WAREHOUSE','SHOP_FLOOR','VIRTUAL'))
);

CREATE TABLE store_location_stock_locations (
  store_id UUID NOT NULL REFERENCES stores(id),
  store_location_id UUID NOT NULL,
  stock_location_id UUID NOT NULL,
  is_default BOOLEAN NOT NULL DEFAULT FALSE,
  PRIMARY KEY (store_location_id, stock_location_id),
  -- [C01] cle cible des ventes : (boutique, depot) doit etre un couple autorise
  UNIQUE (store_id, store_location_id, stock_location_id),
  FOREIGN KEY (store_id, store_location_id) REFERENCES store_locations(store_id, id),
  FOREIGN KEY (store_id, stock_location_id) REFERENCES stock_locations(store_id, id)
);

CREATE TABLE users (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  username VARCHAR(80) NOT NULL, password_hash TEXT NOT NULL,
  first_name VARCHAR(100), last_name VARCHAR(100),
  phone VARCHAR(30), email VARCHAR(160),
  active BOOLEAN NOT NULL DEFAULT TRUE,
  last_login_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (store_id, id), UNIQUE (store_id, username)
);

-- [C02] perimetre multi-boutiques des utilisateurs : boutiques auxquelles un utilisateur a acces.
-- Aucune ligne = l'application decide (ex. administrateur = toutes les boutiques).
CREATE TABLE user_store_locations (
  store_id UUID NOT NULL,
  user_id UUID NOT NULL,
  store_location_id UUID NOT NULL,
  PRIMARY KEY (user_id, store_location_id),
  FOREIGN KEY (store_id, user_id) REFERENCES users(store_id, id) ON DELETE CASCADE,
  FOREIGN KEY (store_id, store_location_id) REFERENCES store_locations(store_id, id)
);

CREATE TABLE roles (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  code VARCHAR(40) NOT NULL, name VARCHAR(100) NOT NULL,
  description TEXT, system_role BOOLEAN NOT NULL DEFAULT FALSE,
  UNIQUE (store_id, id), UNIQUE (store_id, code)
);

CREATE TABLE permissions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code VARCHAR(80) NOT NULL UNIQUE, name VARCHAR(120) NOT NULL,
  description TEXT
);

CREATE TABLE user_roles (
  store_id UUID NOT NULL,
  user_id UUID NOT NULL,
  role_id UUID NOT NULL,
  PRIMARY KEY (user_id, role_id),
  FOREIGN KEY (store_id, user_id) REFERENCES users(store_id, id) ON DELETE CASCADE,
  FOREIGN KEY (store_id, role_id) REFERENCES roles(store_id, id) ON DELETE CASCADE
);

CREATE TABLE role_permissions (
  role_id UUID NOT NULL REFERENCES roles(id) ON DELETE CASCADE,
  permission_id UUID NOT NULL REFERENCES permissions(id) ON DELETE RESTRICT,
  PRIMARY KEY (role_id, permission_id)
);

CREATE TABLE categories (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  parent_id UUID,
  code VARCHAR(40), name VARCHAR(120) NOT NULL,
  description TEXT, active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (store_id, id), UNIQUE (store_id, code),
  FOREIGN KEY (store_id, parent_id) REFERENCES categories(store_id, id),
  CHECK (parent_id IS NULL OR parent_id <> id)                      -- [C03]
);

CREATE TABLE units (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code VARCHAR(20) NOT NULL UNIQUE, name VARCHAR(60) NOT NULL,
  symbol VARCHAR(15) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE products (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  category_id UUID, reference VARCHAR(60), barcode VARCHAR(80),
  name VARCHAR(180) NOT NULL, description TEXT,
  base_unit_id UUID NOT NULL REFERENCES units(id),
  minimum_stock NUMERIC(15,3) NOT NULL DEFAULT 0,
  track_stock BOOLEAN NOT NULL DEFAULT TRUE,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (store_id, id),
  FOREIGN KEY (store_id, category_id) REFERENCES categories(store_id, id),
  UNIQUE (store_id, reference),
  CHECK (minimum_stock >= 0)
);

-- Conditionnements d'un produit (sac de 25 kg, carton de 12, ...).
-- conversion_factor = nombre d'unites de base contenues dans 1 conditionnement.
CREATE TABLE product_units (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  product_id UUID NOT NULL, unit_id UUID NOT NULL REFERENCES units(id),
  conversion_factor NUMERIC(15,6) NOT NULL,
  purchase_price NUMERIC(15,2) NOT NULL DEFAULT 0,
  selling_price NUMERIC(15,2) NOT NULL DEFAULT 0,
  is_base_unit BOOLEAN NOT NULL DEFAULT FALSE,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (store_id, id), UNIQUE (product_id, unit_id),
  -- [C04] cle cible permettant aux lignes de documents de garantir que le
  --       conditionnement appartient bien au produit de la ligne
  UNIQUE (store_id, product_id, id),
  FOREIGN KEY (store_id, product_id) REFERENCES products(store_id, id),
  CHECK (conversion_factor > 0),
  CHECK (purchase_price >= 0 AND selling_price >= 0),
  CHECK (NOT is_base_unit OR conversion_factor = 1)                  -- [C05]
  -- [C05] is_base_unit => unit_id = products.base_unit_id : trigger en V4
);

CREATE TABLE product_price_history (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  product_unit_id UUID NOT NULL,
  purchase_price NUMERIC(15,2) NOT NULL,
  selling_price NUMERIC(15,2) NOT NULL,
  effective_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  changed_by UUID,
  FOREIGN KEY (store_id, product_unit_id) REFERENCES product_units(store_id, id),
  FOREIGN KEY (store_id, changed_by) REFERENCES users(store_id, id),
  CHECK (purchase_price >= 0 AND selling_price >= 0)
);

CREATE TABLE suppliers (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  code VARCHAR(40), name VARCHAR(160) NOT NULL,
  phone VARCHAR(30), email VARCHAR(160), address TEXT,
  opening_balance NUMERIC(15,2) NOT NULL DEFAULT 0,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (store_id, id), UNIQUE (store_id, code),
  CHECK (opening_balance >= 0)
);

CREATE TABLE customers (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  code VARCHAR(40), name VARCHAR(160) NOT NULL,
  phone VARCHAR(30), email VARCHAR(160), address TEXT,
  credit_limit NUMERIC(15,2),
  opening_balance NUMERIC(15,2) NOT NULL DEFAULT 0,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (store_id, id), UNIQUE (store_id, code),
  CHECK (credit_limit IS NULL OR credit_limit >= 0),
  CHECK (opening_balance >= 0)
);

-- [C06] numerotation des documents sans collision en cas de saisies simultanees
CREATE TABLE document_sequences (
  store_id UUID NOT NULL REFERENCES stores(id),
  document_type VARCHAR(30) NOT NULL,
  period_key VARCHAR(10) NOT NULL DEFAULT '',
  last_value BIGINT NOT NULL DEFAULT 0,
  PRIMARY KEY (store_id, document_type, period_key),
  CHECK (last_value >= 0)
);

CREATE TABLE purchases (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  supplier_id UUID NOT NULL,
  purchase_number VARCHAR(50) NOT NULL,
  purchase_date TIMESTAMPTZ NOT NULL DEFAULT now(),
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  subtotal NUMERIC(15,2) NOT NULL DEFAULT 0,
  discount_amount NUMERIC(15,2) NOT NULL DEFAULT 0,
  total_amount NUMERIC(15,2) NOT NULL DEFAULT 0,
  amount_paid NUMERIC(15,2) NOT NULL DEFAULT 0,      -- [C20] cache = allocations de paiements CONFIRMED
  notes TEXT, created_by UUID NOT NULL,
  validated_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (store_id, id), UNIQUE (store_id, purchase_number),
  FOREIGN KEY (store_id, supplier_id) REFERENCES suppliers(store_id, id),
  FOREIGN KEY (store_id, created_by) REFERENCES users(store_id, id),
  CHECK (status IN ('DRAFT','CONFIRMED','PARTIALLY_RECEIVED','RECEIVED','CANCELLED')),
  CHECK (subtotal >= 0 AND discount_amount >= 0 AND total_amount >= 0),
  CHECK (discount_amount <= subtotal),                               -- [C07]
  CHECK (total_amount = subtotal - discount_amount),                 -- [C07]
  CHECK (amount_paid >= 0 AND amount_paid <= total_amount)           -- [C20]
);

CREATE TABLE purchase_items (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  purchase_id UUID NOT NULL, product_id UUID NOT NULL, product_unit_id UUID NOT NULL,
  quantity NUMERIC(15,3) NOT NULL,
  conversion_factor_snapshot NUMERIC(15,6) NOT NULL,
  base_quantity NUMERIC(15,3) NOT NULL,
  unit_cost NUMERIC(15,2) NOT NULL,              -- cout d'UN conditionnement (product_unit)
  discount_amount NUMERIC(15,2) NOT NULL DEFAULT 0,
  line_total NUMERIC(15,2) NOT NULL,
  received_quantity NUMERIC(15,3) NOT NULL DEFAULT 0,   -- [C08] cumul des receptions validees
  FOREIGN KEY (store_id, purchase_id) REFERENCES purchases(store_id, id),
  FOREIGN KEY (store_id, product_id) REFERENCES products(store_id, id),
  -- [C04] le conditionnement doit appartenir au produit de la ligne
  FOREIGN KEY (store_id, product_id, product_unit_id) REFERENCES product_units(store_id, product_id, id),
  UNIQUE (store_id, id),
  UNIQUE (store_id, purchase_id, id),                                -- [C09]
  CHECK (quantity > 0 AND conversion_factor_snapshot > 0 AND base_quantity > 0),
  CHECK (unit_cost >= 0 AND discount_amount >= 0 AND line_total >= 0),
  CHECK (base_quantity = round(quantity * conversion_factor_snapshot, 3)),        -- [C10]
  CHECK (line_total = round(quantity * unit_cost, 2) - discount_amount),          -- [C10]
  CHECK (received_quantity >= 0 AND received_quantity <= quantity)                -- [C08]
);

CREATE TABLE goods_receipts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  purchase_id UUID NOT NULL, stock_location_id UUID NOT NULL,
  receipt_number VARCHAR(50) NOT NULL,
  received_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  received_by UUID NOT NULL, notes TEXT,
  validated_at TIMESTAMPTZ,
  UNIQUE (store_id, id), UNIQUE (store_id, receipt_number),
  UNIQUE (store_id, purchase_id, id),                                -- [C09]
  FOREIGN KEY (store_id, purchase_id) REFERENCES purchases(store_id, id),
  FOREIGN KEY (store_id, stock_location_id) REFERENCES stock_locations(store_id, id),
  FOREIGN KEY (store_id, received_by) REFERENCES users(store_id, id),
  CHECK (status IN ('DRAFT','VALIDATED','CANCELLED'))
);

CREATE TABLE goods_receipt_items (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  goods_receipt_id UUID NOT NULL, purchase_item_id UUID NOT NULL,
  purchase_id UUID NOT NULL,                     -- [C09] renseigne par trigger (V4)
  quantity_received NUMERIC(15,3) NOT NULL,      -- en conditionnements de la ligne d'achat
  base_quantity NUMERIC(15,3) NOT NULL,          -- calcule par trigger (V4)
  unit_cost NUMERIC(15,2) NOT NULL,              -- cout d'UN conditionnement
  -- [C09] la ligne d'achat recue doit appartenir a l'achat de la reception
  FOREIGN KEY (store_id, purchase_id, goods_receipt_id) REFERENCES goods_receipts(store_id, purchase_id, id),
  FOREIGN KEY (store_id, purchase_id, purchase_item_id) REFERENCES purchase_items(store_id, purchase_id, id),
  UNIQUE (store_id, id),
  UNIQUE (goods_receipt_id, purchase_item_id),
  CHECK (quantity_received > 0 AND base_quantity > 0 AND unit_cost >= 0)
);

CREATE TABLE sales (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  store_location_id UUID NOT NULL, stock_location_id UUID NOT NULL,
  customer_id UUID, sale_number VARCHAR(50) NOT NULL,
  sale_date TIMESTAMPTZ NOT NULL DEFAULT now(),
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  subtotal NUMERIC(15,2) NOT NULL DEFAULT 0,
  discount_amount NUMERIC(15,2) NOT NULL DEFAULT 0,
  total_amount NUMERIC(15,2) NOT NULL DEFAULT 0,
  -- [C20] CACHE en lecture seule = somme des allocations de paiements CONFIRMED.
  --       La source de verite financiere est payments + payment_allocations.
  amount_paid NUMERIC(15,2) NOT NULL DEFAULT 0,
  notes TEXT, created_by UUID NOT NULL, validated_by UUID,
  validated_at TIMESTAMPTZ, cancelled_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (store_id, id), UNIQUE (store_id, sale_number),
  FOREIGN KEY (store_id, store_location_id) REFERENCES store_locations(store_id, id),
  FOREIGN KEY (store_id, stock_location_id) REFERENCES stock_locations(store_id, id),
  -- [C01] le depot de sortie doit etre rattache a la boutique de vente
  FOREIGN KEY (store_id, store_location_id, stock_location_id)
    REFERENCES store_location_stock_locations(store_id, store_location_id, stock_location_id),
  FOREIGN KEY (store_id, customer_id) REFERENCES customers(store_id, id),
  FOREIGN KEY (store_id, created_by) REFERENCES users(store_id, id),
  FOREIGN KEY (store_id, validated_by) REFERENCES users(store_id, id),
  CHECK (status IN ('DRAFT','VALIDATED','PARTIALLY_RETURNED','RETURNED','CANCELLED')),
  CHECK (subtotal >= 0 AND discount_amount >= 0 AND total_amount >= 0 AND amount_paid >= 0),
  CHECK (discount_amount <= subtotal),                               -- [C07]
  CHECK (total_amount = subtotal - discount_amount),                 -- [C07]
  CHECK (amount_paid <= total_amount),                               -- [C07] la monnaie rendue n'est pas un encaissement
  -- [C11] vente a credit => client obligatoire : controle DIFFERE en fin de transaction (V4),
  --       car les paiements sont enregistres juste apres la validation, dans la meme transaction.
  -- [C11] coherence statut / horodatages
  CHECK (status = 'DRAFT' OR status = 'CANCELLED' OR (validated_at IS NOT NULL AND validated_by IS NOT NULL)),
  CHECK ((status = 'CANCELLED') = (cancelled_at IS NOT NULL))
);

CREATE TABLE sale_items (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  sale_id UUID NOT NULL, product_id UUID NOT NULL, product_unit_id UUID NOT NULL,
  quantity NUMERIC(15,3) NOT NULL,
  conversion_factor_snapshot NUMERIC(15,6) NOT NULL,
  base_quantity NUMERIC(15,3) NOT NULL,
  unit_price NUMERIC(15,2) NOT NULL,
  discount_amount NUMERIC(15,2) NOT NULL DEFAULT 0,
  cost_unit_price_snapshot NUMERIC(18,6) NOT NULL DEFAULT 0,   -- [C12] CUMP par unite de base, fige a la validation
  line_total NUMERIC(15,2) NOT NULL,
  returned_quantity NUMERIC(15,3) NOT NULL DEFAULT 0,          -- [C13] cumul des retours valides
  FOREIGN KEY (store_id, sale_id) REFERENCES sales(store_id, id),
  FOREIGN KEY (store_id, product_id) REFERENCES products(store_id, id),
  -- [C04] le conditionnement doit appartenir au produit de la ligne
  FOREIGN KEY (store_id, product_id, product_unit_id) REFERENCES product_units(store_id, product_id, id),
  UNIQUE (store_id, id),
  UNIQUE (store_id, sale_id, id),                                    -- [C09]
  CHECK (quantity > 0 AND conversion_factor_snapshot > 0 AND base_quantity > 0),
  CHECK (unit_price >= 0 AND discount_amount >= 0 AND cost_unit_price_snapshot >= 0 AND line_total >= 0),
  CHECK (base_quantity = round(quantity * conversion_factor_snapshot, 3)),        -- [C10]
  CHECK (line_total = round(quantity * unit_price, 2) - discount_amount),         -- [C10]
  CHECK (returned_quantity >= 0 AND returned_quantity <= quantity)                -- [C13]
);

CREATE TABLE sales_returns (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  sale_id UUID NOT NULL, return_number VARCHAR(50) NOT NULL,
  returned_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  reason TEXT, status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  restock_stock_location_id UUID,      -- NULL = depot de la vente
  created_by UUID NOT NULL, validated_by UUID, validated_at TIMESTAMPTZ,
  UNIQUE (store_id, id), UNIQUE (store_id, return_number),
  UNIQUE (store_id, sale_id, id),                                    -- [C09]
  FOREIGN KEY (store_id, sale_id) REFERENCES sales(store_id, id),
  FOREIGN KEY (store_id, restock_stock_location_id) REFERENCES stock_locations(store_id, id),
  FOREIGN KEY (store_id, created_by) REFERENCES users(store_id, id),
  FOREIGN KEY (store_id, validated_by) REFERENCES users(store_id, id),
  CHECK (status IN ('DRAFT','VALIDATED','CANCELLED')),
  CHECK (status <> 'VALIDATED' OR (validated_at IS NOT NULL AND validated_by IS NOT NULL))
);

CREATE TABLE sales_return_items (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  sales_return_id UUID NOT NULL, sale_item_id UUID NOT NULL,
  sale_id UUID NOT NULL,                         -- [C09] renseigne par trigger (V4)
  quantity NUMERIC(15,3) NOT NULL,               -- en conditionnements de la ligne vendue
  base_quantity NUMERIC(15,3) NOT NULL,          -- calcule par trigger (V4)
  refund_amount NUMERIC(15,2) NOT NULL DEFAULT 0,
  restock BOOLEAN NOT NULL DEFAULT TRUE,
  condition_note TEXT,
  -- [C09] la ligne retournee doit appartenir a la vente du retour
  FOREIGN KEY (store_id, sale_id, sales_return_id) REFERENCES sales_returns(store_id, sale_id, id),
  FOREIGN KEY (store_id, sale_id, sale_item_id) REFERENCES sale_items(store_id, sale_id, id),
  UNIQUE (store_id, id),
  UNIQUE (sales_return_id, sale_item_id),
  CHECK (quantity > 0 AND base_quantity > 0 AND refund_amount >= 0)
);

-- Stock et CUMP par (depot, produit), en unite de base.
CREATE TABLE stock_balances (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  stock_location_id UUID NOT NULL, product_id UUID NOT NULL,
  quantity_on_hand NUMERIC(15,3) NOT NULL DEFAULT 0,
  average_unit_cost NUMERIC(18,6) NOT NULL DEFAULT 0,     -- [C12] precision CUMP
  version BIGINT NOT NULL DEFAULT 0,                      -- [C14] verrouillage optimiste cote application
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (store_id, stock_location_id, product_id),
  FOREIGN KEY (store_id, stock_location_id) REFERENCES stock_locations(store_id, id),
  FOREIGN KEY (store_id, product_id) REFERENCES products(store_id, id),
  CHECK (quantity_on_hand >= 0 AND average_unit_cost >= 0)
);

CREATE TABLE inventory_counts (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  stock_location_id UUID NOT NULL,
  count_number VARCHAR(50) NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  counted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_by UUID NOT NULL, validated_by UUID, validated_at TIMESTAMPTZ,
  UNIQUE (store_id, id), UNIQUE (store_id, count_number),
  FOREIGN KEY (store_id, stock_location_id) REFERENCES stock_locations(store_id, id),
  FOREIGN KEY (store_id, created_by) REFERENCES users(store_id, id),
  FOREIGN KEY (store_id, validated_by) REFERENCES users(store_id, id),
  CHECK (status IN ('DRAFT','VALIDATED','CANCELLED'))
);

CREATE TABLE inventory_count_items (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  inventory_count_id UUID NOT NULL, product_id UUID NOT NULL,
  theoretical_quantity NUMERIC(15,3) NOT NULL,
  counted_quantity NUMERIC(15,3) NOT NULL,
  difference_quantity NUMERIC(15,3) NOT NULL,
  unit_cost_snapshot NUMERIC(18,6) NOT NULL DEFAULT 0,
  FOREIGN KEY (store_id, inventory_count_id) REFERENCES inventory_counts(store_id, id),
  FOREIGN KEY (store_id, product_id) REFERENCES products(store_id, id),
  UNIQUE (inventory_count_id, product_id),
  UNIQUE (store_id, id),
  CHECK (theoretical_quantity >= 0 AND counted_quantity >= 0 AND unit_cost_snapshot >= 0),
  CHECK (difference_quantity = counted_quantity - theoretical_quantity)          -- [C10]
);

CREATE TABLE stock_transfers (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  transfer_number VARCHAR(50) NOT NULL,
  source_stock_location_id UUID NOT NULL,
  destination_stock_location_id UUID NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'DRAFT',
  transferred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  created_by UUID NOT NULL, validated_by UUID, validated_at TIMESTAMPTZ,
  UNIQUE (store_id, id), UNIQUE (store_id, transfer_number),
  FOREIGN KEY (store_id, source_stock_location_id) REFERENCES stock_locations(store_id, id),
  FOREIGN KEY (store_id, destination_stock_location_id) REFERENCES stock_locations(store_id, id),
  FOREIGN KEY (store_id, created_by) REFERENCES users(store_id, id),
  FOREIGN KEY (store_id, validated_by) REFERENCES users(store_id, id),
  CHECK (source_stock_location_id <> destination_stock_location_id),
  CHECK (status IN ('DRAFT','VALIDATED','CANCELLED'))
);

CREATE TABLE stock_transfer_items (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  transfer_id UUID NOT NULL, product_id UUID NOT NULL,
  quantity NUMERIC(15,3) NOT NULL,                       -- en unite de base
  unit_cost_snapshot NUMERIC(18,6) NOT NULL DEFAULT 0,   -- CUMP source, fige a la validation
  FOREIGN KEY (store_id, transfer_id) REFERENCES stock_transfers(store_id, id),
  FOREIGN KEY (store_id, product_id) REFERENCES products(store_id, id),
  UNIQUE (store_id, id),
  UNIQUE (transfer_id, product_id),
  CHECK (quantity > 0 AND unit_cost_snapshot >= 0)
);

-- Journal des mouvements (append-only). Ecrit uniquement par fn_stock_apply (V4).
CREATE TABLE stock_movements (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  stock_location_id UUID NOT NULL, product_id UUID NOT NULL,
  movement_type VARCHAR(30) NOT NULL,
  quantity_delta NUMERIC(15,3) NOT NULL,                 -- en unite de base
  unit_cost NUMERIC(18,6) NOT NULL,                      -- [C12]
  total_cost NUMERIC(15,2) NOT NULL,
  quantity_after NUMERIC(15,3),                          -- [C15] etat apres mouvement (audit CUMP)
  average_cost_after NUMERIC(18,6),                      -- [C15]
  occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  goods_receipt_item_id UUID, sale_item_id UUID,
  sales_return_item_id UUID, inventory_count_item_id UUID,
  stock_transfer_item_id UUID,
  reference_note TEXT, created_by UUID,
  FOREIGN KEY (store_id, stock_location_id) REFERENCES stock_locations(store_id, id),
  FOREIGN KEY (store_id, product_id) REFERENCES products(store_id, id),
  FOREIGN KEY (store_id, goods_receipt_item_id) REFERENCES goods_receipt_items(store_id, id),
  FOREIGN KEY (store_id, sale_item_id) REFERENCES sale_items(store_id, id),
  FOREIGN KEY (store_id, sales_return_item_id) REFERENCES sales_return_items(store_id, id),
  FOREIGN KEY (store_id, inventory_count_item_id) REFERENCES inventory_count_items(store_id, id),
  FOREIGN KEY (store_id, stock_transfer_item_id) REFERENCES stock_transfer_items(store_id, id),
  FOREIGN KEY (store_id, created_by) REFERENCES users(store_id, id),
  CHECK (movement_type IN ('INITIAL_STOCK','PURCHASE_ENTRY','SALE_EXIT','CUSTOMER_RETURN','INVENTORY_ADJUSTMENT','LOSS','TRANSFER_IN','TRANSFER_OUT','REVERSAL')),
  CHECK (quantity_delta <> 0 AND unit_cost >= 0 AND total_cost >= 0),
  CHECK (num_nonnulls(goods_receipt_item_id,sale_item_id,sales_return_item_id,inventory_count_item_id,stock_transfer_item_id) <= 1),
  CHECK (total_cost = round(abs(quantity_delta) * unit_cost, 2)),               -- [C15]
  -- [C15] sens et piece justificative obligatoires selon le type
  CHECK (CASE movement_type
           WHEN 'INITIAL_STOCK'        THEN quantity_delta > 0
           WHEN 'PURCHASE_ENTRY'       THEN quantity_delta > 0 AND goods_receipt_item_id IS NOT NULL
           WHEN 'SALE_EXIT'            THEN quantity_delta < 0 AND sale_item_id IS NOT NULL
           WHEN 'CUSTOMER_RETURN'      THEN quantity_delta > 0 AND sales_return_item_id IS NOT NULL
           WHEN 'INVENTORY_ADJUSTMENT' THEN inventory_count_item_id IS NOT NULL
           WHEN 'LOSS'                 THEN quantity_delta < 0
           WHEN 'TRANSFER_IN'          THEN quantity_delta > 0 AND stock_transfer_item_id IS NOT NULL
           WHEN 'TRANSFER_OUT'         THEN quantity_delta < 0 AND stock_transfer_item_id IS NOT NULL
           ELSE TRUE END)
);

CREATE TABLE payments (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  direction VARCHAR(10) NOT NULL,
  payment_number VARCHAR(50) NOT NULL,
  payment_date TIMESTAMPTZ NOT NULL DEFAULT now(),
  amount NUMERIC(15,2) NOT NULL,
  payment_method VARCHAR(20) NOT NULL,
  customer_id UUID, supplier_id UUID,
  external_reference VARCHAR(120), status VARCHAR(20) NOT NULL DEFAULT 'CONFIRMED',
  notes TEXT, created_by UUID NOT NULL,
  UNIQUE (store_id, id), UNIQUE (store_id, payment_number),
  FOREIGN KEY (store_id, customer_id) REFERENCES customers(store_id, id),
  FOREIGN KEY (store_id, supplier_id) REFERENCES suppliers(store_id, id),
  FOREIGN KEY (store_id, created_by) REFERENCES users(store_id, id),
  CHECK (direction IN ('IN','OUT')),
  CHECK (amount > 0),
  CHECK (payment_method IN ('CASH','ORANGE_MONEY','MOOV_MONEY','BANK_TRANSFER','OTHER')),
  CHECK (status IN ('PENDING','CONFIRMED','CANCELLED')),
  CHECK (num_nonnulls(customer_id,supplier_id) <= 1)
);

-- Coherence client/fournisseur, sens et plafonds : trigger en V4 [C16]
CREATE TABLE payment_allocations (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  payment_id UUID NOT NULL, sale_id UUID, purchase_id UUID,
  allocated_amount NUMERIC(15,2) NOT NULL,
  UNIQUE (store_id, id),
  FOREIGN KEY (store_id, payment_id) REFERENCES payments(store_id, id),
  FOREIGN KEY (store_id, sale_id) REFERENCES sales(store_id, id),
  FOREIGN KEY (store_id, purchase_id) REFERENCES purchases(store_id, id),
  CHECK (allocated_amount > 0),
  CHECK (num_nonnulls(sale_id,purchase_id) = 1)
);

CREATE TABLE expense_categories (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  code VARCHAR(40) NOT NULL, name VARCHAR(120) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (store_id, id), UNIQUE (store_id, code)
);

CREATE TABLE expenses (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  store_location_id UUID, expense_category_id UUID NOT NULL,
  expense_number VARCHAR(50) NOT NULL, expense_date TIMESTAMPTZ NOT NULL DEFAULT now(),
  description TEXT NOT NULL, amount NUMERIC(15,2) NOT NULL,
  payment_id UUID, status VARCHAR(20) NOT NULL DEFAULT 'CONFIRMED',
  created_by UUID NOT NULL,
  UNIQUE (store_id, id), UNIQUE (store_id, expense_number),
  FOREIGN KEY (store_id, store_location_id) REFERENCES store_locations(store_id, id),
  FOREIGN KEY (store_id, expense_category_id) REFERENCES expense_categories(store_id, id),
  FOREIGN KEY (store_id, payment_id) REFERENCES payments(store_id, id),
  FOREIGN KEY (store_id, created_by) REFERENCES users(store_id, id),
  CHECK (amount > 0 AND status IN ('DRAFT','CONFIRMED','CANCELLED'))
);

CREATE TABLE cash_registers (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  store_location_id UUID NOT NULL, code VARCHAR(30) NOT NULL,
  name VARCHAR(100) NOT NULL, active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (store_id, id), UNIQUE (store_location_id, code),
  FOREIGN KEY (store_id, store_location_id) REFERENCES store_locations(store_id, id)
);

CREATE TABLE cash_sessions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  cash_register_id UUID NOT NULL, opened_by UUID NOT NULL,
  opened_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  opening_amount NUMERIC(15,2) NOT NULL DEFAULT 0,
  expected_closing_amount NUMERIC(15,2),
  actual_closing_amount NUMERIC(15,2),
  difference_amount NUMERIC(15,2),
  closed_by UUID, closed_at TIMESTAMPTZ,
  status VARCHAR(15) NOT NULL DEFAULT 'OPEN',
  FOREIGN KEY (store_id, cash_register_id) REFERENCES cash_registers(store_id, id),
  FOREIGN KEY (store_id, opened_by) REFERENCES users(store_id, id),
  FOREIGN KEY (store_id, closed_by) REFERENCES users(store_id, id),
  CHECK (opening_amount >= 0),
  UNIQUE (store_id, id),
  CHECK (status IN ('OPEN','CLOSED')),
  -- [C17] une session fermee a toutes ses informations de cloture, une session ouverte aucune
  CHECK ((status = 'CLOSED') = (closed_at IS NOT NULL AND closed_by IS NOT NULL AND actual_closing_amount IS NOT NULL)),
  CHECK (closed_at IS NULL OR closed_at >= opened_at),
  CHECK (difference_amount IS NULL OR difference_amount = actual_closing_amount - expected_closing_amount)
);

CREATE TABLE cash_movements (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  cash_session_id UUID NOT NULL, payment_id UUID,
  movement_type VARCHAR(20) NOT NULL,
  direction VARCHAR(5) NOT NULL,
  amount NUMERIC(15,2) NOT NULL,
  occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  description TEXT,
  UNIQUE (store_id, id),
  FOREIGN KEY (store_id, cash_session_id) REFERENCES cash_sessions(store_id, id),
  FOREIGN KEY (store_id, payment_id) REFERENCES payments(store_id, id),
  -- [C21] un paiement en especes genere au plus un mouvement de caisse ; coherence controlee en V4
  UNIQUE (payment_id),
  CHECK (movement_type IN ('SALE','CUSTOMER_PAYMENT','SUPPLIER_PAYMENT','EXPENSE','DEPOSIT','WITHDRAWAL','OPENING','CLOSING','ADJUSTMENT')),
  CHECK (direction IN ('IN','OUT') AND amount > 0)
);

CREATE TABLE subscription_plans (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  code VARCHAR(30) NOT NULL UNIQUE, name VARCHAR(100) NOT NULL,
  price_monthly NUMERIC(15,2) NOT NULL DEFAULT 0,
  price_yearly NUMERIC(15,2) NOT NULL DEFAULT 0,
  max_users INTEGER, max_locations INTEGER,
  features JSONB NOT NULL DEFAULT '{}'::jsonb,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  CHECK (price_monthly >= 0 AND price_yearly >= 0),
  CHECK (max_users IS NULL OR max_users > 0),
  CHECK (max_locations IS NULL OR max_locations > 0)
);

CREATE TABLE subscriptions (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  plan_id UUID NOT NULL REFERENCES subscription_plans(id),
  billing_period VARCHAR(10) NOT NULL,
  starts_at TIMESTAMPTZ NOT NULL, ends_at TIMESTAMPTZ NOT NULL,
  status VARCHAR(20) NOT NULL DEFAULT 'TRIAL',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (billing_period IN ('MONTHLY','YEARLY')),
  CHECK (ends_at > starts_at),
  CHECK (status IN ('TRIAL','ACTIVE','GRACE','EXPIRED','CANCELLED'))
);

CREATE TABLE licenses (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  installation_uuid UUID NOT NULL,
  license_serial VARCHAR(80) NOT NULL UNIQUE,
  payload JSONB NOT NULL,
  digital_signature TEXT NOT NULL,
  issued_at TIMESTAMPTZ NOT NULL,
  expires_at TIMESTAMPTZ,
  status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  CHECK (status IN ('ACTIVE','GRACE','EXPIRED','REVOKED')),
  CHECK (expires_at IS NULL OR expires_at > issued_at)
);

CREATE TABLE audit_logs (
  id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  store_id UUID NOT NULL REFERENCES stores(id),
  user_id UUID,
  entity_name VARCHAR(100) NOT NULL, entity_id VARCHAR(100) NOT NULL,
  action VARCHAR(30) NOT NULL,
  old_values JSONB, new_values JSONB,
  ip_address INET, occurred_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  FOREIGN KEY (store_id, user_id) REFERENCES users(store_id, id)
);

CREATE TABLE backups (
  id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
  store_id UUID NOT NULL REFERENCES stores(id),
  file_name VARCHAR(255) NOT NULL, destination TEXT NOT NULL,
  checksum_sha256 CHAR(64), encrypted BOOLEAN NOT NULL DEFAULT TRUE,
  status VARCHAR(20) NOT NULL,
  started_at TIMESTAMPTZ NOT NULL DEFAULT now(), completed_at TIMESTAMPTZ,
  size_bytes BIGINT, error_message TEXT,
  CHECK (status IN ('RUNNING','SUCCESS','FAILED')),
  CHECK (size_bytes IS NULL OR size_bytes >= 0),
  CHECK (status <> 'SUCCESS' OR (completed_at IS NOT NULL AND checksum_sha256 IS NOT NULL))
);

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
-- FasoGestion - V4 : regles metier en base (CUMP, validations concurrentes, retours partiels)
--
-- Principe : les documents (ventes, receptions, retours, transferts, inventaires) sont saisis
-- en DRAFT par l'application, puis valides UNIQUEMENT via les fonctions fn_validate_*.
-- Ces fonctions :
--   * verrouillent le document (SELECT ... FOR UPDATE) => une double validation simultanee echoue proprement ;
--   * verrouillent les soldes de stock dans un ordre deterministe (depot, produit) => pas d'interblocage
--     entre deux ventes concurrentes portant sur les memes produits dans un ordre different ;
--   * refusent tout stock negatif (verification + CHECK quantity_on_hand >= 0) ;
--   * appliquent le CUMP (cout unitaire moyen pondere) par depot et par produit, en unite de base.
--
-- Codes d'erreur metier (SQLSTATE) renvoyes a l'application :
--   FG001 stock insuffisant           FG002 statut de document incompatible
--   FG003 quantite / montant depasse  FG004 incoherence de rattachement (boutique, depot, client...)
--   FG005 document vide ou totaux incoherents   FG006 modification interdite
--   FG007 vente a credit sans client (controle en fin de transaction)
--
-- Regles CUMP retenues :
--   Entree (achat, retour client, transfert entrant, stock initial) :
--       CUMP = (Q_avant * CUMP_avant + Q_entree * cout_entree) / (Q_avant + Q_entree)
--       Si Q_avant = 0 : CUMP = cout_entree.
--   Sortie (vente, transfert sortant, perte, ajustement negatif) : valorisee au CUMP courant,
--       le CUMP ne change pas. Quand le stock tombe a 0 le dernier CUMP est conserve.
--   Cout d'entree d'un achat = cout net d'un conditionnement / facteur de conversion.
--   Retour client : reintegre au cout fige sur la ligne de vente (cost_unit_price_snapshot).
--   Transfert : sort au CUMP du depot source, entre a ce meme cout dans le depot destination.
--   Ajustement d'inventaire positif : valorise au CUMP courant (CUMP inchange).
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)

-- ---------------------------------------------------------------------------
-- 1. Conditionnements : unite de base coherente avec products.base_unit_id [C05]
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_product_units_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_base UUID;
BEGIN
  IF NEW.is_base_unit THEN
    SELECT base_unit_id INTO v_base FROM products WHERE id = NEW.product_id;
    IF v_base IS DISTINCT FROM NEW.unit_id THEN
      RAISE EXCEPTION 'Le conditionnement de base doit utiliser l''unite de base du produit'
        USING ERRCODE = 'FG004';
    END IF;
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER product_units_check BEFORE INSERT OR UPDATE ON product_units
  FOR EACH ROW EXECUTE FUNCTION trg_product_units_check();

CREATE FUNCTION trg_products_base_unit_check() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.base_unit_id IS DISTINCT FROM OLD.base_unit_id AND EXISTS (
       SELECT 1 FROM product_units WHERE product_id = NEW.id AND is_base_unit AND unit_id <> NEW.base_unit_id) THEN
    RAISE EXCEPTION 'Changer l''unite de base exige de modifier d''abord le conditionnement de base'
      USING ERRCODE = 'FG004';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER products_base_unit_check BEFORE UPDATE OF base_unit_id ON products
  FOR EACH ROW EXECUTE FUNCTION trg_products_base_unit_check();

-- ---------------------------------------------------------------------------
-- 2. Lignes de documents : calcul des quantites de base et gel apres validation [C10]
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_sale_items_before() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_status TEXT; v_factor NUMERIC; v_active BOOLEAN;
BEGIN
  SELECT status INTO v_status FROM sales WHERE id = COALESCE(NEW.sale_id, OLD.sale_id);
  IF TG_OP = 'DELETE' THEN
    IF v_status <> 'DRAFT' THEN
      RAISE EXCEPTION 'Ligne d''une vente % non modifiable', v_status USING ERRCODE = 'FG006';
    END IF;
    RETURN OLD;
  END IF;
  IF v_status <> 'DRAFT' THEN
    -- apres validation seul le cumul des retours peut evoluer (via fn_validate_sales_return)
    IF TG_OP = 'INSERT' OR (to_jsonb(NEW) - 'returned_quantity') <> (to_jsonb(OLD) - 'returned_quantity') THEN
      RAISE EXCEPTION 'Ligne d''une vente % non modifiable', v_status USING ERRCODE = 'FG006';
    END IF;
    RETURN NEW;
  END IF;
  SELECT conversion_factor, active INTO v_factor, v_active FROM product_units WHERE id = NEW.product_unit_id;
  IF TG_OP = 'INSERT' AND NOT COALESCE(v_active, FALSE) THEN
    RAISE EXCEPTION 'Conditionnement inactif ou inconnu' USING ERRCODE = 'FG004';
  END IF;
  IF TG_OP = 'INSERT' OR NEW.product_unit_id IS DISTINCT FROM OLD.product_unit_id THEN
    NEW.conversion_factor_snapshot := v_factor;
  END IF;
  NEW.base_quantity := round(NEW.quantity * NEW.conversion_factor_snapshot, 3);
  NEW.returned_quantity := 0;
  NEW.cost_unit_price_snapshot := COALESCE(NEW.cost_unit_price_snapshot, 0);
  RETURN NEW;
END $$;
CREATE TRIGGER sale_items_before BEFORE INSERT OR UPDATE OR DELETE ON sale_items
  FOR EACH ROW EXECUTE FUNCTION trg_sale_items_before();

CREATE FUNCTION trg_purchase_items_before() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_status TEXT; v_factor NUMERIC; v_active BOOLEAN;
BEGIN
  SELECT status INTO v_status FROM purchases WHERE id = COALESCE(NEW.purchase_id, OLD.purchase_id);
  IF TG_OP = 'DELETE' THEN
    IF v_status <> 'DRAFT' THEN
      RAISE EXCEPTION 'Ligne d''un achat % non modifiable', v_status USING ERRCODE = 'FG006';
    END IF;
    RETURN OLD;
  END IF;
  IF v_status <> 'DRAFT' THEN
    IF TG_OP = 'INSERT' OR (to_jsonb(NEW) - 'received_quantity') <> (to_jsonb(OLD) - 'received_quantity') THEN
      RAISE EXCEPTION 'Ligne d''un achat % non modifiable', v_status USING ERRCODE = 'FG006';
    END IF;
    RETURN NEW;
  END IF;
  SELECT conversion_factor, active INTO v_factor, v_active FROM product_units WHERE id = NEW.product_unit_id;
  IF TG_OP = 'INSERT' AND NOT COALESCE(v_active, FALSE) THEN
    RAISE EXCEPTION 'Conditionnement inactif ou inconnu' USING ERRCODE = 'FG004';
  END IF;
  IF TG_OP = 'INSERT' OR NEW.product_unit_id IS DISTINCT FROM OLD.product_unit_id THEN
    NEW.conversion_factor_snapshot := v_factor;
  END IF;
  NEW.base_quantity := round(NEW.quantity * NEW.conversion_factor_snapshot, 3);
  NEW.received_quantity := 0;
  RETURN NEW;
END $$;
CREATE TRIGGER purchase_items_before BEFORE INSERT OR UPDATE OR DELETE ON purchase_items
  FOR EACH ROW EXECUTE FUNCTION trg_purchase_items_before();

CREATE FUNCTION trg_goods_receipt_items_before() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_status TEXT; pi RECORD;
BEGIN
  SELECT status INTO v_status FROM goods_receipts WHERE id = COALESCE(NEW.goods_receipt_id, OLD.goods_receipt_id);
  IF v_status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Reception % non modifiable', v_status USING ERRCODE = 'FG006';
  END IF;
  IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
  SELECT purchase_id, conversion_factor_snapshot, quantity, line_total INTO pi
    FROM purchase_items WHERE id = NEW.purchase_item_id;
  NEW.purchase_id := COALESCE(NEW.purchase_id, pi.purchase_id);
  NEW.base_quantity := round(NEW.quantity_received * pi.conversion_factor_snapshot, 3);
  -- cout par defaut = cout net (remise de ligne deduite) d'un conditionnement
  NEW.unit_cost := COALESCE(NEW.unit_cost, round(pi.line_total / pi.quantity, 2));
  RETURN NEW;
END $$;
CREATE TRIGGER goods_receipt_items_before BEFORE INSERT OR UPDATE OR DELETE ON goods_receipt_items
  FOR EACH ROW EXECUTE FUNCTION trg_goods_receipt_items_before();

CREATE FUNCTION trg_sales_return_items_before() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_status TEXT; v_sale UUID; v_factor NUMERIC;
BEGIN
  SELECT status, sale_id INTO v_status, v_sale FROM sales_returns
   WHERE id = COALESCE(NEW.sales_return_id, OLD.sales_return_id);
  IF v_status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Retour % non modifiable', v_status USING ERRCODE = 'FG006';
  END IF;
  IF TG_OP = 'DELETE' THEN RETURN OLD; END IF;
  NEW.sale_id := COALESCE(NEW.sale_id, v_sale);
  SELECT conversion_factor_snapshot INTO v_factor FROM sale_items WHERE id = NEW.sale_item_id;
  NEW.base_quantity := round(NEW.quantity * v_factor, 3);
  RETURN NEW;
END $$;
CREATE TRIGGER sales_return_items_before BEFORE INSERT OR UPDATE OR DELETE ON sales_return_items
  FOR EACH ROW EXECUTE FUNCTION trg_sales_return_items_before();

-- Journal des mouvements en ajout seul [C15]
CREATE FUNCTION trg_stock_movements_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'Le journal des mouvements de stock est en ajout seul (utiliser un mouvement REVERSAL)'
    USING ERRCODE = 'FG006';
END $$;
CREATE TRIGGER stock_movements_immutable BEFORE UPDATE OR DELETE ON stock_movements
  FOR EACH ROW EXECUTE FUNCTION trg_stock_movements_immutable();

-- ---------------------------------------------------------------------------
-- 3. Numerotation concurrente des documents [C06]
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_next_document_number(p_store UUID, p_type TEXT, p_prefix TEXT,
                                        p_date DATE DEFAULT current_date)
RETURNS TEXT LANGUAGE plpgsql AS $$
DECLARE v_period TEXT := to_char(p_date, 'YYYY'); v_n BIGINT;
BEGIN
  INSERT INTO document_sequences(store_id, document_type, period_key, last_value)
  VALUES (p_store, p_type, v_period, 1)
  ON CONFLICT (store_id, document_type, period_key)
  DO UPDATE SET last_value = document_sequences.last_value + 1
  RETURNING last_value INTO v_n;
  RETURN p_prefix || '-' || v_period || '-' || lpad(v_n::text, 6, '0');
END $$;

-- ---------------------------------------------------------------------------
-- 4. Moteur de stock et CUMP [C12] [C14]
-- ---------------------------------------------------------------------------
-- Cree si besoin puis verrouille, dans un ordre deterministe, les soldes (depot, produit).
CREATE FUNCTION fn_stock_lock_balances(p_store UUID, p_locations UUID[], p_products UUID[])
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  INSERT INTO stock_balances(store_id, stock_location_id, product_id)
  SELECT p_store, l, p FROM unnest(p_locations, p_products) AS t(l, p)
  GROUP BY l, p ORDER BY l, p
  ON CONFLICT (store_id, stock_location_id, product_id) DO NOTHING;

  PERFORM 1 FROM stock_balances b
   WHERE b.store_id = p_store
     AND (b.stock_location_id, b.product_id) IN (SELECT l, p FROM unnest(p_locations, p_products) AS t(l, p))
   ORDER BY b.stock_location_id, b.product_id
   FOR UPDATE;
END $$;

-- Applique un mouvement et met a jour le solde + CUMP. Renvoie le cout unitaire retenu.
-- p_unit_cost : cout d'entree (unite de base). Ignore pour les sorties (CUMP courant).
CREATE FUNCTION fn_stock_apply(
  p_store UUID, p_location UUID, p_product UUID, p_type TEXT,
  p_delta NUMERIC, p_unit_cost NUMERIC DEFAULT NULL, p_user UUID DEFAULT NULL,
  p_goods_receipt_item UUID DEFAULT NULL, p_sale_item UUID DEFAULT NULL,
  p_sales_return_item UUID DEFAULT NULL, p_inventory_count_item UUID DEFAULT NULL,
  p_stock_transfer_item UUID DEFAULT NULL, p_note TEXT DEFAULT NULL)
RETURNS NUMERIC LANGUAGE plpgsql AS $$
DECLARE b stock_balances%ROWTYPE; v_cost NUMERIC(18,6); v_avg NUMERIC(18,6); v_qty NUMERIC(15,3);
BEGIN
  IF p_delta = 0 THEN RETURN NULL; END IF;
  SELECT * INTO b FROM stock_balances
   WHERE store_id = p_store AND stock_location_id = p_location AND product_id = p_product FOR UPDATE;
  IF NOT FOUND THEN
    PERFORM fn_stock_lock_balances(p_store, ARRAY[p_location], ARRAY[p_product]);
    SELECT * INTO b FROM stock_balances
     WHERE store_id = p_store AND stock_location_id = p_location AND product_id = p_product FOR UPDATE;
  END IF;

  v_qty := b.quantity_on_hand + p_delta;
  IF p_delta < 0 THEN
    IF v_qty < 0 THEN
      RAISE EXCEPTION 'Stock insuffisant pour le produit % (disponible %, demande %)',
        p_product, b.quantity_on_hand, -p_delta USING ERRCODE = 'FG001';
    END IF;
    v_cost := b.average_unit_cost;
    v_avg  := b.average_unit_cost;
  ELSE
    v_cost := COALESCE(p_unit_cost, b.average_unit_cost);
    IF b.quantity_on_hand <= 0 THEN
      v_avg := v_cost;
    ELSE
      v_avg := round((b.quantity_on_hand * b.average_unit_cost + p_delta * v_cost) / v_qty, 6);
    END IF;
  END IF;

  UPDATE stock_balances
     SET quantity_on_hand = v_qty, average_unit_cost = v_avg,
         version = version + 1, updated_at = now()
   WHERE id = b.id;

  INSERT INTO stock_movements(store_id, stock_location_id, product_id, movement_type,
         quantity_delta, unit_cost, total_cost, quantity_after, average_cost_after,
         goods_receipt_item_id, sale_item_id, sales_return_item_id, inventory_count_item_id,
         stock_transfer_item_id, reference_note, created_by)
  VALUES (p_store, p_location, p_product, p_type,
         p_delta, v_cost, round(abs(p_delta) * v_cost, 2), v_qty, v_avg,
         p_goods_receipt_item, p_sale_item, p_sales_return_item, p_inventory_count_item,
         p_stock_transfer_item, p_note, p_user);
  RETURN v_cost;
END $$;

-- Perimetre multi-boutiques d'un utilisateur [C02]
CREATE FUNCTION fn_check_user_location(p_store UUID, p_user UUID, p_store_location UUID)
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  IF EXISTS (SELECT 1 FROM user_store_locations WHERE store_id = p_store AND user_id = p_user)
     AND NOT EXISTS (SELECT 1 FROM user_store_locations
                      WHERE store_id = p_store AND user_id = p_user AND store_location_id = p_store_location) THEN
    RAISE EXCEPTION 'Utilisateur non autorise sur cette boutique' USING ERRCODE = 'FG004';
  END IF;
END $$;

-- ---------------------------------------------------------------------------
-- 5. Validation d'une vente (ventes concurrentes) [C13] [C14]
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_validate_sale(p_sale UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE s sales%ROWTYPE; it RECORD; v_cost NUMERIC; v_sum NUMERIC; v_n INT;
BEGIN
  SELECT * INTO s FROM sales WHERE id = p_sale FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Vente introuvable' USING ERRCODE = 'FG005'; END IF;
  IF s.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Vente % deja %', s.sale_number, s.status USING ERRCODE = 'FG002';
  END IF;
  PERFORM fn_check_user_location(s.store_id, p_user, s.store_location_id);
  IF NOT EXISTS (SELECT 1 FROM store_locations WHERE id = s.store_location_id AND active)
     OR NOT EXISTS (SELECT 1 FROM stock_locations WHERE id = s.stock_location_id AND active) THEN
    RAISE EXCEPTION 'Boutique ou depot inactif' USING ERRCODE = 'FG004';
  END IF;

  SELECT count(*), COALESCE(sum(line_total), 0) INTO v_n, v_sum FROM sale_items WHERE sale_id = p_sale;
  IF v_n = 0 THEN RAISE EXCEPTION 'Vente sans ligne' USING ERRCODE = 'FG005'; END IF;
  IF v_sum <> s.subtotal THEN
    RAISE EXCEPTION 'Sous-total % different de la somme des lignes %', s.subtotal, v_sum USING ERRCODE = 'FG005';
  END IF;

  -- verrouillage ordonne des soldes => pas d'interblocage entre ventes concurrentes
  PERFORM fn_stock_lock_balances(s.store_id,
            array_agg(s.stock_location_id), array_agg(si.product_id))
     FROM sale_items si JOIN products p ON p.id = si.product_id
    WHERE si.sale_id = p_sale AND p.track_stock
   HAVING count(*) > 0;

  FOR it IN SELECT si.id, si.product_id, si.base_quantity, p.track_stock
              FROM sale_items si JOIN products p ON p.id = si.product_id
             WHERE si.sale_id = p_sale ORDER BY si.product_id, si.id LOOP
    IF it.track_stock THEN
      v_cost := fn_stock_apply(s.store_id, s.stock_location_id, it.product_id, 'SALE_EXIT',
                               -it.base_quantity, NULL, p_user, p_sale_item => it.id);
      UPDATE sale_items SET cost_unit_price_snapshot = v_cost WHERE id = it.id;
    END IF;
  END LOOP;

  UPDATE sales SET status = 'VALIDATED', validated_at = now(), validated_by = p_user WHERE id = p_sale;
END $$;

-- ---------------------------------------------------------------------------
-- 6. Retour client partiel ou total [C13]
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_validate_sales_return(p_return UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE r sales_returns%ROWTYPE; s sales%ROWTYPE; it RECORD; v_loc UUID; v_refunded NUMERIC;
BEGIN
  SELECT * INTO r FROM sales_returns WHERE id = p_return FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Retour introuvable' USING ERRCODE = 'FG005'; END IF;
  IF r.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Retour % deja %', r.return_number, r.status USING ERRCODE = 'FG002';
  END IF;
  -- le verrou sur la vente serialise les retours concurrents d'une meme vente
  SELECT * INTO s FROM sales WHERE id = r.sale_id FOR UPDATE;
  IF s.status NOT IN ('VALIDATED','PARTIALLY_RETURNED') THEN
    RAISE EXCEPTION 'Impossible de retourner une vente %', s.status USING ERRCODE = 'FG002';
  END IF;
  PERFORM fn_check_user_location(s.store_id, p_user, s.store_location_id);
  IF NOT EXISTS (SELECT 1 FROM sales_return_items WHERE sales_return_id = p_return) THEN
    RAISE EXCEPTION 'Retour sans ligne' USING ERRCODE = 'FG005';
  END IF;

  -- depot de reintegration : celui de la vente par defaut, sinon un depot rattache a la boutique
  v_loc := COALESCE(r.restock_stock_location_id, s.stock_location_id);
  IF NOT EXISTS (SELECT 1 FROM store_location_stock_locations
                  WHERE store_id = s.store_id AND store_location_id = s.store_location_id
                    AND stock_location_id = v_loc) THEN
    RAISE EXCEPTION 'Le depot de reintegration n''est pas rattache a la boutique de la vente'
      USING ERRCODE = 'FG004';
  END IF;

  PERFORM fn_stock_lock_balances(s.store_id, array_agg(v_loc), array_agg(si.product_id))
     FROM sales_return_items ri JOIN sale_items si ON si.id = ri.sale_item_id
     JOIN products p ON p.id = si.product_id
    WHERE ri.sales_return_id = p_return AND ri.restock AND p.track_stock
   HAVING count(*) > 0;

  FOR it IN SELECT ri.id, ri.quantity, ri.base_quantity, ri.refund_amount, ri.restock,
                   si.id AS sale_item_id, si.product_id, si.quantity AS sold, si.returned_quantity,
                   si.line_total, si.cost_unit_price_snapshot, p.track_stock
              FROM sales_return_items ri
              JOIN sale_items si ON si.id = ri.sale_item_id
              JOIN products p ON p.id = si.product_id
             WHERE ri.sales_return_id = p_return
             ORDER BY si.product_id, si.id
               FOR UPDATE OF si LOOP
    IF it.quantity > it.sold - it.returned_quantity THEN
      RAISE EXCEPTION 'Quantite retournee % superieure au reste retournable % (ligne %)',
        it.quantity, it.sold - it.returned_quantity, it.sale_item_id USING ERRCODE = 'FG003';
    END IF;
    SELECT COALESCE(sum(x.refund_amount), 0) INTO v_refunded
      FROM sales_return_items x JOIN sales_returns y ON y.id = x.sales_return_id
     WHERE x.sale_item_id = it.sale_item_id AND y.status = 'VALIDATED';
    IF v_refunded + it.refund_amount > it.line_total THEN
      RAISE EXCEPTION 'Remboursement cumule % superieur au montant de la ligne %',
        v_refunded + it.refund_amount, it.line_total USING ERRCODE = 'FG003';
    END IF;

    UPDATE sale_items SET returned_quantity = returned_quantity + it.quantity WHERE id = it.sale_item_id;

    IF it.restock AND it.track_stock THEN
      PERFORM fn_stock_apply(s.store_id, v_loc, it.product_id, 'CUSTOMER_RETURN',
                             it.base_quantity, it.cost_unit_price_snapshot, p_user,
                             p_sales_return_item => it.id);
    END IF;
  END LOOP;

  UPDATE sales_returns
     SET status = 'VALIDATED', validated_at = now(), validated_by = p_user,
         restock_stock_location_id = v_loc
   WHERE id = p_return;

  UPDATE sales SET status = CASE
           WHEN NOT EXISTS (SELECT 1 FROM sale_items WHERE sale_id = s.id AND returned_quantity < quantity)
           THEN 'RETURNED' ELSE 'PARTIALLY_RETURNED' END
   WHERE id = s.id;
END $$;

-- ---------------------------------------------------------------------------
-- 7. Reception d'achat (entree au CUMP) [C08]
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_validate_goods_receipt(p_receipt UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE g goods_receipts%ROWTYPE; pu purchases%ROWTYPE; it RECORD;
BEGIN
  SELECT * INTO g FROM goods_receipts WHERE id = p_receipt FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Reception introuvable' USING ERRCODE = 'FG005'; END IF;
  IF g.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Reception % deja %', g.receipt_number, g.status USING ERRCODE = 'FG002';
  END IF;
  SELECT * INTO pu FROM purchases WHERE id = g.purchase_id FOR UPDATE;
  IF pu.status NOT IN ('CONFIRMED','PARTIALLY_RECEIVED') THEN
    RAISE EXCEPTION 'Achat % : reception impossible (statut %)', pu.purchase_number, pu.status
      USING ERRCODE = 'FG002';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM goods_receipt_items WHERE goods_receipt_id = p_receipt) THEN
    RAISE EXCEPTION 'Reception sans ligne' USING ERRCODE = 'FG005';
  END IF;

  PERFORM fn_stock_lock_balances(g.store_id, array_agg(g.stock_location_id), array_agg(pi.product_id))
     FROM goods_receipt_items gi JOIN purchase_items pi ON pi.id = gi.purchase_item_id
     JOIN products p ON p.id = pi.product_id
    WHERE gi.goods_receipt_id = p_receipt AND p.track_stock
   HAVING count(*) > 0;

  FOR it IN SELECT gi.id, gi.quantity_received, gi.base_quantity, gi.unit_cost,
                   pi.id AS purchase_item_id, pi.product_id, pi.quantity, pi.received_quantity,
                   pi.conversion_factor_snapshot, p.track_stock
              FROM goods_receipt_items gi
              JOIN purchase_items pi ON pi.id = gi.purchase_item_id
              JOIN products p ON p.id = pi.product_id
             WHERE gi.goods_receipt_id = p_receipt
             ORDER BY pi.product_id, pi.id
               FOR UPDATE OF pi LOOP
    IF it.quantity_received > it.quantity - it.received_quantity THEN
      RAISE EXCEPTION 'Quantite recue % superieure au reste a recevoir %',
        it.quantity_received, it.quantity - it.received_quantity USING ERRCODE = 'FG003';
    END IF;
    UPDATE purchase_items SET received_quantity = received_quantity + it.quantity_received
     WHERE id = it.purchase_item_id;
    IF it.track_stock THEN
      PERFORM fn_stock_apply(g.store_id, g.stock_location_id, it.product_id, 'PURCHASE_ENTRY',
                             it.base_quantity, round(it.unit_cost / it.conversion_factor_snapshot, 6),
                             p_user, p_goods_receipt_item => it.id);
    END IF;
  END LOOP;

  UPDATE goods_receipts SET status = 'VALIDATED', validated_at = now() WHERE id = p_receipt;
  UPDATE purchases SET status = CASE
           WHEN NOT EXISTS (SELECT 1 FROM purchase_items WHERE purchase_id = pu.id AND received_quantity < quantity)
           THEN 'RECEIVED' ELSE 'PARTIALLY_RECEIVED' END,
         validated_at = COALESCE(validated_at, now())
   WHERE id = pu.id;
END $$;

-- ---------------------------------------------------------------------------
-- 8. Transfert entre depots (multi-depots)
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_validate_stock_transfer(p_transfer UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE t stock_transfers%ROWTYPE; it RECORD; v_cost NUMERIC;
BEGIN
  SELECT * INTO t FROM stock_transfers WHERE id = p_transfer FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Transfert introuvable' USING ERRCODE = 'FG005'; END IF;
  IF t.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Transfert % deja %', t.transfer_number, t.status USING ERRCODE = 'FG002';
  END IF;
  IF (SELECT count(*) FROM stock_locations
       WHERE id IN (t.source_stock_location_id, t.destination_stock_location_id) AND active) <> 2 THEN
    RAISE EXCEPTION 'Depot source ou destination inactif' USING ERRCODE = 'FG004';
  END IF;

  -- verrouille source ET destination dans le meme ordre global => transferts croises A->B / B->A sans interblocage
  PERFORM fn_stock_lock_balances(t.store_id, array_agg(l), array_agg(ti.product_id))
     FROM stock_transfer_items ti
     CROSS JOIN LATERAL unnest(ARRAY[t.source_stock_location_id, t.destination_stock_location_id]) AS l
    WHERE ti.transfer_id = p_transfer
   HAVING count(*) > 0;

  FOR it IN SELECT id, product_id, quantity FROM stock_transfer_items
             WHERE transfer_id = p_transfer ORDER BY product_id LOOP
    v_cost := fn_stock_apply(t.store_id, t.source_stock_location_id, it.product_id, 'TRANSFER_OUT',
                             -it.quantity, NULL, p_user, p_stock_transfer_item => it.id);
    UPDATE stock_transfer_items SET unit_cost_snapshot = v_cost WHERE id = it.id;
    PERFORM fn_stock_apply(t.store_id, t.destination_stock_location_id, it.product_id, 'TRANSFER_IN',
                           it.quantity, v_cost, p_user, p_stock_transfer_item => it.id);
  END LOOP;

  UPDATE stock_transfers SET status = 'VALIDATED', validated_at = now(), validated_by = p_user
   WHERE id = p_transfer;
END $$;

-- ---------------------------------------------------------------------------
-- 9. Inventaire : ajuste au stock compte, ecart calcule a la validation
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_validate_inventory_count(p_count UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE c inventory_counts%ROWTYPE; it RECORD; b stock_balances%ROWTYPE;
BEGIN
  SELECT * INTO c FROM inventory_counts WHERE id = p_count FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Inventaire introuvable' USING ERRCODE = 'FG005'; END IF;
  IF c.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Inventaire % deja %', c.count_number, c.status USING ERRCODE = 'FG002';
  END IF;

  PERFORM fn_stock_lock_balances(c.store_id, array_agg(c.stock_location_id), array_agg(product_id))
     FROM inventory_count_items WHERE inventory_count_id = p_count HAVING count(*) > 0;

  FOR it IN SELECT id, product_id, counted_quantity FROM inventory_count_items
             WHERE inventory_count_id = p_count ORDER BY product_id LOOP
    SELECT * INTO b FROM stock_balances
     WHERE store_id = c.store_id AND stock_location_id = c.stock_location_id AND product_id = it.product_id;
    -- l'ecart est recalcule sur le stock reel au moment de la validation (ventes faites pendant le comptage)
    UPDATE inventory_count_items
       SET theoretical_quantity = b.quantity_on_hand,
           difference_quantity = it.counted_quantity - b.quantity_on_hand,
           unit_cost_snapshot = b.average_unit_cost
     WHERE id = it.id;
    PERFORM fn_stock_apply(c.store_id, c.stock_location_id, it.product_id, 'INVENTORY_ADJUSTMENT',
                           it.counted_quantity - b.quantity_on_hand, NULL, p_user,
                           p_inventory_count_item => it.id);
  END LOOP;

  UPDATE inventory_counts SET status = 'VALIDATED', validated_at = now(), validated_by = p_user
   WHERE id = p_count;
END $$;

-- ---------------------------------------------------------------------------
-- 10. Allocations de paiements [C16]
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_payment_allocations_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE pay payments%ROWTYPE; v_party UUID; v_status TEXT; v_total NUMERIC; v_used NUMERIC;
BEGIN
  SELECT * INTO pay FROM payments WHERE id = NEW.payment_id FOR UPDATE;
  IF pay.status = 'CANCELLED' THEN
    RAISE EXCEPTION 'Paiement annule' USING ERRCODE = 'FG002';
  END IF;

  SELECT COALESCE(sum(allocated_amount), 0) INTO v_used FROM payment_allocations
   WHERE payment_id = NEW.payment_id AND id <> NEW.id;
  IF v_used + NEW.allocated_amount > pay.amount THEN
    RAISE EXCEPTION 'Allocations % superieures au montant du paiement %', v_used + NEW.allocated_amount, pay.amount
      USING ERRCODE = 'FG003';
  END IF;

  IF NEW.sale_id IS NOT NULL THEN
    SELECT customer_id, status, total_amount INTO v_party, v_status, v_total FROM sales WHERE id = NEW.sale_id FOR UPDATE;
    IF pay.direction <> 'IN' OR pay.supplier_id IS NOT NULL OR pay.customer_id IS DISTINCT FROM v_party THEN
      RAISE EXCEPTION 'Le paiement doit etre un encaissement du client de la vente' USING ERRCODE = 'FG004';
    END IF;
    SELECT COALESCE(sum(allocated_amount), 0) INTO v_used FROM payment_allocations
     WHERE sale_id = NEW.sale_id AND id <> NEW.id;
  ELSE
    SELECT supplier_id, status, total_amount INTO v_party, v_status, v_total FROM purchases WHERE id = NEW.purchase_id FOR UPDATE;
    IF pay.direction <> 'OUT' OR pay.customer_id IS NOT NULL OR pay.supplier_id IS DISTINCT FROM v_party THEN
      RAISE EXCEPTION 'Le paiement doit etre un decaissement vers le fournisseur de l''achat' USING ERRCODE = 'FG004';
    END IF;
    SELECT COALESCE(sum(allocated_amount), 0) INTO v_used FROM payment_allocations
     WHERE purchase_id = NEW.purchase_id AND id <> NEW.id;
  END IF;
  IF v_status IN ('DRAFT','CANCELLED') THEN
    RAISE EXCEPTION 'Document % : allocation impossible', v_status USING ERRCODE = 'FG002';
  END IF;
  IF v_used + NEW.allocated_amount > v_total THEN
    RAISE EXCEPTION 'Allocations % superieures au total du document %', v_used + NEW.allocated_amount, v_total
      USING ERRCODE = 'FG003';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER payment_allocations_check BEFORE INSERT OR UPDATE ON payment_allocations
  FOR EACH ROW EXECUTE FUNCTION trg_payment_allocations_check();

-- ---------------------------------------------------------------------------
-- 11. Paiements = source de verite financiere [C20] [C21]
--   * sales.amount_paid / purchases.amount_paid sont des CACHES recalcules a partir de
--     payment_allocations (paiements CONFIRMED uniquement). Toute modification directe est refusee.
--   * La caisse physique (cash_movements) ne bouge que pour les paiements en especes (CASH).
--     Orange Money, Moov Money, virement... restent dans payments avec leur propre moyen.
--   * Vente a credit => client obligatoire : verifie en FIN de transaction (contrainte differee),
--     ce qui permet "valider la vente puis enregistrer les paiements" dans une seule transaction.
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_amount_paid_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF current_setting('fasogestion.paid_sync', true) IS DISTINCT FROM 'on' THEN
    IF TG_OP = 'INSERT' AND NEW.amount_paid <> 0 THEN
      RAISE EXCEPTION 'amount_paid est calcule a partir des paiements : enregistrer un paiement'
        USING ERRCODE = 'FG006';
    ELSIF TG_OP = 'UPDATE' AND NEW.amount_paid IS DISTINCT FROM OLD.amount_paid THEN
      RAISE EXCEPTION 'amount_paid est calcule a partir des paiements : enregistrer un paiement'
        USING ERRCODE = 'FG006';
    END IF;
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER sales_amount_paid_guard BEFORE INSERT OR UPDATE OF amount_paid ON sales
  FOR EACH ROW EXECUTE FUNCTION trg_amount_paid_guard();
CREATE TRIGGER purchases_amount_paid_guard BEFORE INSERT OR UPDATE OF amount_paid ON purchases
  FOR EACH ROW EXECUTE FUNCTION trg_amount_paid_guard();

CREATE FUNCTION fn_sync_amount_paid(p_sale UUID, p_purchase UUID) RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  PERFORM set_config('fasogestion.paid_sync', 'on', true);
  IF p_sale IS NOT NULL THEN
    UPDATE sales SET amount_paid = (
      SELECT COALESCE(sum(a.allocated_amount), 0) FROM payment_allocations a
        JOIN payments p ON p.id = a.payment_id
       WHERE a.sale_id = p_sale AND p.status = 'CONFIRMED')
     WHERE id = p_sale;
  END IF;
  IF p_purchase IS NOT NULL THEN
    UPDATE purchases SET amount_paid = (
      SELECT COALESCE(sum(a.allocated_amount), 0) FROM payment_allocations a
        JOIN payments p ON p.id = a.payment_id
       WHERE a.purchase_id = p_purchase AND p.status = 'CONFIRMED')
     WHERE id = p_purchase;
  END IF;
  PERFORM set_config('fasogestion.paid_sync', 'off', true);
END $$;

CREATE FUNCTION trg_payment_allocations_sync() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP IN ('UPDATE','DELETE') THEN PERFORM fn_sync_amount_paid(OLD.sale_id, OLD.purchase_id); END IF;
  IF TG_OP IN ('INSERT','UPDATE') THEN PERFORM fn_sync_amount_paid(NEW.sale_id, NEW.purchase_id); END IF;
  RETURN NULL;
END $$;
CREATE TRIGGER payment_allocations_sync AFTER INSERT OR UPDATE OR DELETE ON payment_allocations
  FOR EACH ROW EXECUTE FUNCTION trg_payment_allocations_sync();

CREATE FUNCTION trg_payments_after_update() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE a RECORD; cm cash_movements%ROWTYPE; v_session_status TEXT;
BEGIN
  IF (SELECT COALESCE(sum(allocated_amount), 0) FROM payment_allocations WHERE payment_id = NEW.id) > NEW.amount THEN
    RAISE EXCEPTION 'Montant du paiement inferieur aux allocations existantes' USING ERRCODE = 'FG003';
  END IF;
  -- annulation d'un paiement especes : contre-passation dans la meme session de caisse (si ouverte)
  IF NEW.status = 'CANCELLED' AND OLD.status <> 'CANCELLED' THEN
    SELECT * INTO cm FROM cash_movements WHERE payment_id = NEW.id;
    IF FOUND THEN
      SELECT status INTO v_session_status FROM cash_sessions WHERE id = cm.cash_session_id;
      IF v_session_status <> 'OPEN' THEN
        RAISE EXCEPTION 'Paiement especes d''une session de caisse cloturee : passer un ajustement'
          USING ERRCODE = 'FG002';
      END IF;
      INSERT INTO cash_movements(store_id, cash_session_id, movement_type, direction, amount, description)
      VALUES (cm.store_id, cm.cash_session_id, 'ADJUSTMENT',
              CASE cm.direction WHEN 'IN' THEN 'OUT' ELSE 'IN' END, cm.amount,
              'Annulation du paiement ' || NEW.payment_number);
    END IF;
  END IF;
  FOR a IN SELECT DISTINCT sale_id, purchase_id FROM payment_allocations WHERE payment_id = NEW.id LOOP
    PERFORM fn_sync_amount_paid(a.sale_id, a.purchase_id);
  END LOOP;
  RETURN NULL;
END $$;
CREATE TRIGGER payments_after_update AFTER UPDATE OF status, amount ON payments
  FOR EACH ROW EXECUTE FUNCTION trg_payments_after_update();

-- Caisse physique : uniquement des especes, session ouverte, montants identiques au paiement [C21]
CREATE FUNCTION trg_cash_movements_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE pay payments%ROWTYPE;
BEGIN
  IF (SELECT status FROM cash_sessions WHERE id = NEW.cash_session_id) <> 'OPEN' THEN
    RAISE EXCEPTION 'Session de caisse fermee' USING ERRCODE = 'FG002';
  END IF;
  IF NEW.movement_type IN ('SALE','CUSTOMER_PAYMENT','SUPPLIER_PAYMENT') AND NEW.payment_id IS NULL THEN
    RAISE EXCEPTION 'Un mouvement de caisse % doit provenir d''un paiement', NEW.movement_type
      USING ERRCODE = 'FG004';
  END IF;
  IF NEW.payment_id IS NOT NULL THEN
    SELECT * INTO pay FROM payments WHERE id = NEW.payment_id;
    IF pay.payment_method <> 'CASH' THEN
      RAISE EXCEPTION 'Seuls les paiements en especes entrent dans la caisse (paiement %)', pay.payment_method
        USING ERRCODE = 'FG004';
    END IF;
    IF pay.status <> 'CONFIRMED' OR pay.amount <> NEW.amount OR pay.direction <> NEW.direction THEN
      RAISE EXCEPTION 'Mouvement de caisse incoherent avec le paiement %', pay.payment_number
        USING ERRCODE = 'FG004';
    END IF;
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER cash_movements_check BEFORE INSERT OR UPDATE ON cash_movements
  FOR EACH ROW EXECUTE FUNCTION trg_cash_movements_check();

-- Vente a credit => client obligatoire, verifie au COMMIT [C11]
CREATE FUNCTION trg_sales_credit_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE s sales%ROWTYPE;
BEGIN
  SELECT * INTO s FROM sales WHERE id = NEW.id;
  IF s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
     AND s.customer_id IS NULL AND s.amount_paid < s.total_amount THEN
    RAISE EXCEPTION 'Vente % : reste a payer % sans client (credit interdit au client de passage)',
      s.sale_number, s.total_amount - s.amount_paid USING ERRCODE = 'FG007';
  END IF;
  RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER sales_credit_check AFTER INSERT OR UPDATE ON sales
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION trg_sales_credit_check();

-- Enregistre un paiement, son allocation et, pour les especes seulement, le mouvement de caisse.
CREATE FUNCTION fn_record_payment(
  p_store UUID, p_user UUID, p_direction TEXT, p_method TEXT, p_amount NUMERIC,
  p_customer UUID DEFAULT NULL, p_supplier UUID DEFAULT NULL,
  p_sale UUID DEFAULT NULL, p_purchase UUID DEFAULT NULL,
  p_cash_session UUID DEFAULT NULL, p_reference TEXT DEFAULT NULL)
RETURNS UUID LANGUAGE plpgsql AS $$
DECLARE v_id UUID; v_loc UUID; v_reg_loc UUID;
BEGIN
  IF p_method = 'CASH' AND p_cash_session IS NULL THEN
    RAISE EXCEPTION 'Paiement en especes : session de caisse obligatoire' USING ERRCODE = 'FG004';
  END IF;
  IF p_method <> 'CASH' AND p_cash_session IS NOT NULL THEN
    RAISE EXCEPTION 'Paiement % : ne passe pas par la caisse physique', p_method USING ERRCODE = 'FG004';
  END IF;
  IF p_method = 'CASH' AND p_sale IS NOT NULL THEN
    -- multi-boutiques : la caisse doit etre celle de la boutique de la vente
    SELECT store_location_id INTO v_loc FROM sales WHERE id = p_sale;
    SELECT r.store_location_id INTO v_reg_loc FROM cash_sessions cs JOIN cash_registers r ON r.id = cs.cash_register_id
     WHERE cs.id = p_cash_session;
    IF v_loc IS DISTINCT FROM v_reg_loc THEN
      RAISE EXCEPTION 'La caisse n''appartient pas a la boutique de la vente' USING ERRCODE = 'FG004';
    END IF;
  END IF;

  INSERT INTO payments(store_id, direction, payment_number, amount, payment_method,
                       customer_id, supplier_id, external_reference, status, created_by)
  VALUES (p_store, p_direction, fn_next_document_number(p_store, 'PAYMENT', 'P'), p_amount, p_method,
          p_customer, p_supplier, p_reference, 'CONFIRMED', p_user)
  RETURNING id INTO v_id;

  IF p_sale IS NOT NULL OR p_purchase IS NOT NULL THEN
    INSERT INTO payment_allocations(store_id, payment_id, sale_id, purchase_id, allocated_amount)
    VALUES (p_store, v_id, p_sale, p_purchase, p_amount);
  END IF;

  IF p_method = 'CASH' THEN
    INSERT INTO cash_movements(store_id, cash_session_id, payment_id, movement_type, direction, amount)
    VALUES (p_store, p_cash_session, v_id,
            CASE WHEN p_sale IS NOT NULL THEN 'SALE'
                 WHEN p_customer IS NOT NULL THEN 'CUSTOMER_PAYMENT'
                 WHEN p_supplier IS NOT NULL THEN 'SUPPLIER_PAYMENT'
                 WHEN p_direction = 'IN' THEN 'DEPOSIT' ELSE 'WITHDRAWAL' END,
            p_direction, p_amount);
  END IF;
  RETURN v_id;
END $$;

-- Encaissement au comptoir : valide la vente puis enregistre les reglements (plusieurs moyens possibles).
-- p_payments = '[{"method":"CASH","amount":10000},{"method":"ORANGE_MONEY","amount":5000,"reference":"OM123"}]'
-- Renvoie le reste a payer (credit client).
CREATE FUNCTION fn_checkout_sale(p_sale UUID, p_user UUID, p_payments JSONB DEFAULT '[]'::jsonb,
                                 p_cash_session UUID DEFAULT NULL)
RETURNS NUMERIC LANGUAGE plpgsql AS $$
DECLARE s sales%ROWTYPE; p JSONB;
BEGIN
  PERFORM fn_validate_sale(p_sale, p_user);
  SELECT * INTO s FROM sales WHERE id = p_sale;
  FOR p IN SELECT * FROM jsonb_array_elements(p_payments) LOOP
    PERFORM fn_record_payment(s.store_id, p_user, 'IN', p->>'method', (p->>'amount')::numeric,
              p_customer => s.customer_id, p_sale => s.id,
              p_cash_session => CASE WHEN p->>'method' = 'CASH' THEN p_cash_session END,
              p_reference => p->>'reference');
  END LOOP;
  RETURN (SELECT total_amount - amount_paid FROM sales WHERE id = p_sale);
END $$;

-- Vues de lecture
CREATE VIEW v_sales_balance AS
SELECT s.store_id, s.id AS sale_id, s.sale_number, s.customer_id, s.status, s.total_amount,
       s.amount_paid, s.total_amount - s.amount_paid AS remaining_due
  FROM sales s;

CREATE VIEW v_sale_payments_by_method AS
SELECT a.store_id, a.sale_id, p.payment_method, sum(a.allocated_amount) AS amount
  FROM payment_allocations a JOIN payments p ON p.id = a.payment_id
 WHERE a.sale_id IS NOT NULL AND p.status = 'CONFIRMED'
 GROUP BY a.store_id, a.sale_id, p.payment_method;

CREATE VIEW v_cash_session_totals AS
SELECT cs.store_id, cs.id AS cash_session_id, cs.status, cs.opening_amount,
       COALESCE(sum(m.amount) FILTER (WHERE m.direction = 'IN'), 0)  AS cash_in,
       COALESCE(sum(m.amount) FILTER (WHERE m.direction = 'OUT'), 0) AS cash_out,
       cs.opening_amount + COALESCE(sum(CASE m.direction WHEN 'IN' THEN m.amount ELSE -m.amount END), 0)
         AS expected_cash
  FROM cash_sessions cs LEFT JOIN cash_movements m ON m.cash_session_id = cs.id
 GROUP BY cs.id;

-- FasoGestion - V5 : regles metier complementaires et droits d'acces
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
--
--   1. Annulation d'une vente validee (mouvements REVERSAL)           [C22]
--   2. Plafond de credit client (controle au COMMIT, sur concurrence) [C23]
--   3. Limites d'utilisateurs et de boutiques selon l'abonnement     [C24]
--   4. Detection des cycles dans les categories                       [C25]
--   5. Gel des lignes de transferts / inventaires valides             [C26]
--   6. Fonctions de cycle de vie manquantes (achat, brouillons, stock initial, perte) [C27]
--   7. Index de performance                                            [C29]
--   8. Role applicatif fasogestion_app et droits minimaux              [C28]
--
-- Nouveaux codes d'erreur : FG008 plafond de credit depasse, FG009 limite d'abonnement atteinte,
--                           FG010 cycle dans les categories.
--
-- Prerequis : l'utilisateur Flyway doit pouvoir creer un role (CREATEROLE) ou le role
-- fasogestion_app doit deja exister. L'utilisateur de connexion de Spring Boot doit en etre membre :
--     CREATE ROLE fasogestion_api LOGIN PASSWORD '...' IN ROLE fasogestion_app;
-- et ne doit PAS etre proprietaire des tables (sinon les droits ci-dessous ne s'appliquent pas).

-- ---------------------------------------------------------------------------
-- 1. Annulation d'une vente [C22]
-- ---------------------------------------------------------------------------
ALTER TABLE sales
  ADD COLUMN cancelled_by UUID,
  ADD COLUMN cancellation_reason TEXT,
  ADD FOREIGN KEY (store_id, cancelled_by) REFERENCES users(store_id, id),
  ADD CHECK (status <> 'CANCELLED' OR validated_at IS NULL
             OR (cancelled_by IS NOT NULL AND cancellation_reason IS NOT NULL));

-- Annule une vente :
--   * DRAFT      : simple passage a CANCELLED ;
--   * VALIDATED  : remise en stock de chaque ligne au cout fige de la vente (mouvement REVERSAL),
--                  le CUMP est recalcule comme pour un retour.
--   * PARTIALLY_RETURNED / RETURNED : refuse (les retours deja faits rendent l'annulation ambigue).
-- Les paiements alloues doivent etre annules d'abord, ou p_cancel_payments => TRUE les annule
-- (les especes sont contre-passees dans la session de caisse, qui doit etre ouverte).
CREATE FUNCTION fn_cancel_sale(p_sale UUID, p_user UUID, p_reason TEXT,
                               p_cancel_payments BOOLEAN DEFAULT FALSE)
RETURNS void LANGUAGE plpgsql AS $$
DECLARE s sales%ROWTYPE; it RECORD; v_pay UUID;
BEGIN
  IF COALESCE(trim(p_reason), '') = '' THEN
    RAISE EXCEPTION 'Motif d''annulation obligatoire' USING ERRCODE = 'FG005';
  END IF;
  SELECT * INTO s FROM sales WHERE id = p_sale FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Vente introuvable' USING ERRCODE = 'FG005'; END IF;
  IF s.status NOT IN ('DRAFT','VALIDATED') THEN
    RAISE EXCEPTION 'Vente % : annulation impossible (statut %), passer par un retour', s.sale_number, s.status
      USING ERRCODE = 'FG002';
  END IF;
  PERFORM fn_check_user_location(s.store_id, p_user, s.store_location_id);

  -- paiements alloues a la vente
  FOR v_pay IN SELECT DISTINCT a.payment_id FROM payment_allocations a JOIN payments p ON p.id = a.payment_id
                WHERE a.sale_id = p_sale AND p.status <> 'CANCELLED' LOOP
    IF NOT p_cancel_payments THEN
      RAISE EXCEPTION 'Vente % : des paiements y sont alloues, les annuler d''abord', s.sale_number
        USING ERRCODE = 'FG002';
    END IF;
    IF EXISTS (SELECT 1 FROM payment_allocations WHERE payment_id = v_pay AND sale_id IS DISTINCT FROM p_sale) THEN
      RAISE EXCEPTION 'Un paiement de la vente couvre aussi d''autres documents : l''annuler manuellement'
        USING ERRCODE = 'FG002';
    END IF;
    UPDATE payments SET status = 'CANCELLED',
           notes = concat_ws(' | ', notes, 'Annule avec la vente ' || s.sale_number)
     WHERE id = v_pay;
  END LOOP;

  IF s.status = 'VALIDATED' THEN
    PERFORM fn_stock_lock_balances(s.store_id, array_agg(s.stock_location_id), array_agg(si.product_id))
       FROM sale_items si JOIN products p ON p.id = si.product_id
      WHERE si.sale_id = p_sale AND p.track_stock
     HAVING count(*) > 0;
    FOR it IN SELECT si.id, si.product_id, si.base_quantity, si.cost_unit_price_snapshot
                FROM sale_items si JOIN products p ON p.id = si.product_id
               WHERE si.sale_id = p_sale AND p.track_stock
               ORDER BY si.product_id, si.id LOOP
      PERFORM fn_stock_apply(s.store_id, s.stock_location_id, it.product_id, 'REVERSAL',
                             it.base_quantity, it.cost_unit_price_snapshot, p_user,
                             p_sale_item => it.id, p_note => 'Annulation vente ' || s.sale_number);
    END LOOP;
  END IF;

  UPDATE sales SET status = 'CANCELLED', cancelled_at = now(), cancelled_by = p_user,
                   cancellation_reason = p_reason
   WHERE id = p_sale;
END $$;

-- ---------------------------------------------------------------------------
-- 2. Plafond de credit client [C23]
--   Encours = solde d'ouverture + reste a payer des ventes validees (VALIDATED, PARTIALLY_RETURNED, RETURNED).
--   Controle en fin de transaction, pour qu'un encaissement fait juste apres la validation soit pris en compte.
--   Le verrou sur la fiche client serialise deux ventes a credit simultanees du meme client.
--   credit_limit NULL = pas de plafond ; 0 = aucun credit autorise.
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_customer_outstanding(p_customer UUID) RETURNS NUMERIC LANGUAGE sql STABLE AS $$
  SELECT c.opening_balance + COALESCE((
           SELECT sum(s.total_amount - s.amount_paid) FROM sales s
            WHERE s.customer_id = c.id AND s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')), 0)
    FROM customers c WHERE c.id = p_customer $$;

CREATE FUNCTION trg_sales_credit_limit_check() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE s sales%ROWTYPE; v_limit NUMERIC; v_out NUMERIC;
BEGIN
  SELECT * INTO s FROM sales WHERE id = NEW.id;
  IF s.customer_id IS NULL OR s.status NOT IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
     OR s.amount_paid >= s.total_amount THEN
    RETURN NULL;
  END IF;
  SELECT credit_limit INTO v_limit FROM customers WHERE id = s.customer_id FOR UPDATE;
  IF v_limit IS NULL THEN RETURN NULL; END IF;
  v_out := fn_customer_outstanding(s.customer_id);   -- nouvelle photo apres l'attente du verrou
  IF v_out > v_limit THEN
    RAISE EXCEPTION 'Plafond de credit depasse : encours % pour un plafond de % (vente %)',
      v_out, v_limit, s.sale_number USING ERRCODE = 'FG008';
  END IF;
  RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER sales_credit_limit_check AFTER UPDATE OF status ON sales
  DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
  WHEN (OLD.status = 'DRAFT' AND NEW.status = 'VALIDATED')
  EXECUTE FUNCTION trg_sales_credit_limit_check();

-- Vue ensembliste (une seule agregation des ventes) : 6x plus rapide qu'un appel par client sur 5 000 clients
CREATE VIEW v_customer_balance AS
SELECT c.store_id, c.id AS customer_id, c.name, c.credit_limit,
       c.opening_balance + COALESCE(x.due, 0) AS outstanding,
       c.credit_limit - (c.opening_balance + COALESCE(x.due, 0)) AS available_credit
  FROM customers c
  LEFT JOIN (SELECT customer_id, sum(total_amount - amount_paid) AS due FROM sales
              WHERE customer_id IS NOT NULL AND status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
              GROUP BY customer_id) x ON x.customer_id = c.id;

-- ---------------------------------------------------------------------------
-- 3. Limites d'abonnement [C24]
--   Appliquees seulement s'il existe un abonnement en cours (TRIAL, ACTIVE, GRACE) ;
--   sans abonnement en cours, c'est le module de licence de l'application qui decide.
--   Le verrou sur la ligne stores serialise les creations simultanees.
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_check_subscription_limits(p_store UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_max_users INT; v_max_loc INT; v_plan TEXT; v_users INT; v_locs INT;
BEGIN
  PERFORM 1 FROM stores WHERE id = p_store FOR UPDATE;
  SELECT sp.max_users, sp.max_locations, sp.code INTO v_max_users, v_max_loc, v_plan
    FROM subscriptions su JOIN subscription_plans sp ON sp.id = su.plan_id
   WHERE su.store_id = p_store AND su.status IN ('TRIAL','ACTIVE','GRACE');
  IF NOT FOUND THEN RETURN; END IF;
  SELECT count(*) INTO v_users FROM users WHERE store_id = p_store AND active;
  SELECT count(*) INTO v_locs FROM store_locations WHERE store_id = p_store AND active;
  IF v_max_users IS NOT NULL AND v_users > v_max_users THEN
    RAISE EXCEPTION 'Formule % : % utilisateurs actifs maximum (% demandes)', v_plan, v_max_users, v_users
      USING ERRCODE = 'FG009';
  END IF;
  IF v_max_loc IS NOT NULL AND v_locs > v_max_loc THEN
    RAISE EXCEPTION 'Formule % : % boutiques actives maximum (% demandees)', v_plan, v_max_loc, v_locs
      USING ERRCODE = 'FG009';
  END IF;
END $$;

CREATE FUNCTION trg_subscription_limits() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  PERFORM fn_check_subscription_limits(NEW.store_id);
  RETURN NULL;
END $$;
CREATE TRIGGER users_subscription_limits AFTER INSERT OR UPDATE OF active, store_id ON users
  FOR EACH ROW WHEN (NEW.active) EXECUTE FUNCTION trg_subscription_limits();
CREATE TRIGGER store_locations_subscription_limits AFTER INSERT OR UPDATE OF active, store_id ON store_locations
  FOR EACH ROW WHEN (NEW.active) EXECUTE FUNCTION trg_subscription_limits();
CREATE TRIGGER subscriptions_limits AFTER INSERT OR UPDATE OF status, plan_id ON subscriptions
  FOR EACH ROW WHEN (NEW.status IN ('TRIAL','ACTIVE','GRACE')) EXECUTE FUNCTION trg_subscription_limits();

-- ---------------------------------------------------------------------------
-- 4. Cycles dans les categories [C25]
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_categories_no_cycle() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  IF NEW.parent_id IS NULL THEN RETURN NEW; END IF;
  -- serialise les modifications d'arborescence d'une entreprise (A->B et B->A simultanes)
  PERFORM pg_advisory_xact_lock(hashtextextended('fasogestion.categories:' || NEW.store_id::text, 0));
  IF EXISTS (
       WITH RECURSIVE up(id, parent_id, depth) AS (
         SELECT c.id, c.parent_id, 1 FROM categories c WHERE c.id = NEW.parent_id
         UNION ALL
         SELECT c.id, c.parent_id, up.depth + 1 FROM categories c JOIN up ON c.id = up.parent_id
          WHERE up.depth < 100)
       SELECT 1 FROM up WHERE up.id = NEW.id) THEN
    RAISE EXCEPTION 'La categorie ne peut pas etre rangee sous l''une de ses sous-categories'
      USING ERRCODE = 'FG010';
  END IF;
  RETURN NEW;
END $$;
CREATE TRIGGER categories_no_cycle BEFORE INSERT OR UPDATE OF parent_id ON categories
  FOR EACH ROW EXECUTE FUNCTION trg_categories_no_cycle();

-- ---------------------------------------------------------------------------
-- 5. Lignes de transferts et d'inventaires figees apres validation [C26]
-- ---------------------------------------------------------------------------
CREATE FUNCTION trg_draft_only_lines() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_status TEXT;
BEGIN
  IF TG_TABLE_NAME = 'stock_transfer_items' THEN
    SELECT status INTO v_status FROM stock_transfers WHERE id = COALESCE(NEW.transfer_id, OLD.transfer_id);
  ELSE
    SELECT status INTO v_status FROM inventory_counts WHERE id = COALESCE(NEW.inventory_count_id, OLD.inventory_count_id);
  END IF;
  -- les fonctions de validation ecrivent les couts figes juste AVANT de changer le statut
  IF v_status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Ligne d''un document % non modifiable', v_status USING ERRCODE = 'FG006';
  END IF;
  RETURN COALESCE(NEW, OLD);
END $$;
CREATE TRIGGER stock_transfer_items_draft_only BEFORE INSERT OR UPDATE OR DELETE ON stock_transfer_items
  FOR EACH ROW EXECUTE FUNCTION trg_draft_only_lines();
CREATE TRIGGER inventory_count_items_draft_only BEFORE INSERT OR UPDATE OR DELETE ON inventory_count_items
  FOR EACH ROW EXECUTE FUNCTION trg_draft_only_lines();

-- ---------------------------------------------------------------------------
-- 6. Fonctions de cycle de vie manquantes [C27]
--    (le role applicatif ne peut plus ecrire directement les colonnes de statut)
-- ---------------------------------------------------------------------------
CREATE FUNCTION fn_confirm_purchase(p_purchase UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE pu purchases%ROWTYPE; v_n INT; v_sum NUMERIC;
BEGIN
  SELECT * INTO pu FROM purchases WHERE id = p_purchase FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Achat introuvable' USING ERRCODE = 'FG005'; END IF;
  IF pu.status <> 'DRAFT' THEN
    RAISE EXCEPTION 'Achat % deja %', pu.purchase_number, pu.status USING ERRCODE = 'FG002';
  END IF;
  SELECT count(*), COALESCE(sum(line_total), 0) INTO v_n, v_sum FROM purchase_items WHERE purchase_id = p_purchase;
  IF v_n = 0 THEN RAISE EXCEPTION 'Achat sans ligne' USING ERRCODE = 'FG005'; END IF;
  IF v_sum <> pu.subtotal THEN
    RAISE EXCEPTION 'Sous-total % different de la somme des lignes %', pu.subtotal, v_sum USING ERRCODE = 'FG005';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM users WHERE id = p_user AND store_id = pu.store_id AND active) THEN
    RAISE EXCEPTION 'Utilisateur invalide' USING ERRCODE = 'FG004';
  END IF;
  UPDATE purchases SET status = 'CONFIRMED' WHERE id = p_purchase;
END $$;

CREATE FUNCTION fn_cancel_purchase(p_purchase UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE pu purchases%ROWTYPE;
BEGIN
  SELECT * INTO pu FROM purchases WHERE id = p_purchase FOR UPDATE;
  IF NOT FOUND THEN RAISE EXCEPTION 'Achat introuvable' USING ERRCODE = 'FG005'; END IF;
  IF pu.status NOT IN ('DRAFT','CONFIRMED')
     OR EXISTS (SELECT 1 FROM goods_receipts WHERE purchase_id = p_purchase AND status = 'VALIDATED') THEN
    RAISE EXCEPTION 'Achat % : des receptions sont validees, annulation impossible', pu.purchase_number
      USING ERRCODE = 'FG002';
  END IF;
  IF EXISTS (SELECT 1 FROM payment_allocations a JOIN payments p ON p.id = a.payment_id
              WHERE a.purchase_id = p_purchase AND p.status <> 'CANCELLED') THEN
    RAISE EXCEPTION 'Achat % : des paiements y sont alloues', pu.purchase_number USING ERRCODE = 'FG002';
  END IF;
  UPDATE goods_receipts SET status = 'CANCELLED' WHERE purchase_id = p_purchase AND status = 'DRAFT';
  UPDATE purchases SET status = 'CANCELLED' WHERE id = p_purchase;
END $$;

-- Annule un brouillon : GOODS_RECEIPT, SALES_RETURN, STOCK_TRANSFER, INVENTORY_COUNT
CREATE FUNCTION fn_cancel_draft_document(p_type TEXT, p_id UUID, p_user UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_table TEXT; v_status TEXT;
BEGIN
  v_table := CASE p_type WHEN 'GOODS_RECEIPT' THEN 'goods_receipts' WHEN 'SALES_RETURN' THEN 'sales_returns'
                         WHEN 'STOCK_TRANSFER' THEN 'stock_transfers' WHEN 'INVENTORY_COUNT' THEN 'inventory_counts' END;
  IF v_table IS NULL THEN RAISE EXCEPTION 'Type de document inconnu %', p_type USING ERRCODE = 'FG005'; END IF;
  EXECUTE format('SELECT status FROM %I WHERE id = $1 FOR UPDATE', v_table) INTO v_status USING p_id;
  IF v_status IS DISTINCT FROM 'DRAFT' THEN
    RAISE EXCEPTION 'Seul un brouillon peut etre annule (statut %)', v_status USING ERRCODE = 'FG002';
  END IF;
  EXECUTE format('UPDATE %I SET status = ''CANCELLED'' WHERE id = $1', v_table) USING p_id;
END $$;

-- Stock initial : une seule fois par (depot, produit), avant tout autre mouvement
CREATE FUNCTION fn_stock_initial(p_store UUID, p_location UUID, p_product UUID,
                                 p_quantity NUMERIC, p_unit_cost NUMERIC, p_user UUID)
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  IF p_quantity <= 0 OR p_unit_cost IS NULL OR p_unit_cost < 0 THEN
    RAISE EXCEPTION 'Quantite et cout initial obligatoires' USING ERRCODE = 'FG005';
  END IF;
  IF NOT EXISTS (SELECT 1 FROM products WHERE id = p_product AND store_id = p_store AND track_stock) THEN
    RAISE EXCEPTION 'Produit inconnu ou non suivi en stock' USING ERRCODE = 'FG004';
  END IF;
  PERFORM fn_stock_lock_balances(p_store, ARRAY[p_location], ARRAY[p_product]);
  IF EXISTS (SELECT 1 FROM stock_movements WHERE stock_location_id = p_location AND product_id = p_product) THEN
    RAISE EXCEPTION 'Ce produit a deja des mouvements dans ce depot : utiliser un inventaire'
      USING ERRCODE = 'FG002';
  END IF;
  PERFORM fn_stock_apply(p_store, p_location, p_product, 'INITIAL_STOCK', p_quantity, p_unit_cost, p_user,
                         p_note => 'Stock initial');
END $$;

-- Perte / casse / peremption (sortie au CUMP)
CREATE FUNCTION fn_record_loss(p_store UUID, p_location UUID, p_product UUID,
                               p_quantity NUMERIC, p_user UUID, p_note TEXT)
RETURNS void LANGUAGE plpgsql AS $$
BEGIN
  IF p_quantity <= 0 OR COALESCE(trim(p_note), '') = '' THEN
    RAISE EXCEPTION 'Quantite et motif obligatoires' USING ERRCODE = 'FG005';
  END IF;
  PERFORM fn_stock_apply(p_store, p_location, p_product, 'LOSS', -p_quantity, NULL, p_user, p_note => p_note);
END $$;

-- ---------------------------------------------------------------------------
-- 7. Performance (mesures sur 300 000 ventes / 1,1 million de mouvements, voir tests/30_perf.sh) [C29]
-- ---------------------------------------------------------------------------
-- Encours client (plafond de credit) : uniquement les ventes validees non annulees
CREATE INDEX ix_sales_customer_open ON sales(customer_id)
  INCLUDE (total_amount, amount_paid)
  WHERE customer_id IS NOT NULL AND status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED');

-- ---------------------------------------------------------------------------
-- 8. Droits d'acces [C28]
-- ---------------------------------------------------------------------------
DO $$ BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = 'fasogestion_app') THEN
    CREATE ROLE fasogestion_app NOLOGIN;
  END IF;
END $$;

-- Fonctions d'entree (API SQL de l'application) : SECURITY DEFINER, chemin de recherche fige.
ALTER FUNCTION fn_validate_sale(UUID, UUID)                SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_validate_sales_return(UUID, UUID)        SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_validate_goods_receipt(UUID, UUID)       SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_validate_stock_transfer(UUID, UUID)      SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_validate_inventory_count(UUID, UUID)     SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_checkout_sale(UUID, UUID, JSONB, UUID)   SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_record_payment(UUID, UUID, TEXT, TEXT, NUMERIC, UUID, UUID, UUID, UUID, UUID, TEXT)
                                                           SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_next_document_number(UUID, TEXT, TEXT, DATE) SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_cancel_sale(UUID, UUID, TEXT, BOOLEAN)   SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_confirm_purchase(UUID, UUID)             SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_cancel_purchase(UUID, UUID)              SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_cancel_draft_document(TEXT, UUID, UUID)  SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_stock_initial(UUID, UUID, UUID, NUMERIC, NUMERIC, UUID) SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION fn_record_loss(UUID, UUID, UUID, NUMERIC, UUID, TEXT)      SECURITY DEFINER SET search_path = public, pg_temp;
-- Triggers qui ecrivent des colonnes protegees (cache amount_paid, contre-passation de caisse)
ALTER FUNCTION trg_payment_allocations_sync()  SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION trg_payments_after_update()     SECURITY DEFINER SET search_path = public, pg_temp;

REVOKE EXECUTE ON ALL FUNCTIONS IN SCHEMA public FROM PUBLIC;
ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;
REVOKE ALL ON ALL TABLES IN SCHEMA public FROM PUBLIC;

GRANT USAGE ON SCHEMA public TO fasogestion_app;
GRANT SELECT ON ALL TABLES IN SCHEMA public TO fasogestion_app;
GRANT USAGE ON ALL SEQUENCES IN SCHEMA public TO fasogestion_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT ON TABLES TO fasogestion_app;

GRANT EXECUTE ON FUNCTION
  fn_validate_sale(UUID, UUID), fn_validate_sales_return(UUID, UUID), fn_validate_goods_receipt(UUID, UUID),
  fn_validate_stock_transfer(UUID, UUID), fn_validate_inventory_count(UUID, UUID),
  fn_checkout_sale(UUID, UUID, JSONB, UUID),
  fn_record_payment(UUID, UUID, TEXT, TEXT, NUMERIC, UUID, UUID, UUID, UUID, UUID, TEXT),
  fn_next_document_number(UUID, TEXT, TEXT, DATE), fn_cancel_sale(UUID, UUID, TEXT, BOOLEAN),
  fn_confirm_purchase(UUID, UUID), fn_cancel_purchase(UUID, UUID), fn_cancel_draft_document(TEXT, UUID, UUID),
  fn_stock_initial(UUID, UUID, UUID, NUMERIC, NUMERIC, UUID), fn_record_loss(UUID, UUID, UUID, NUMERIC, UUID, TEXT),
  fn_customer_outstanding(UUID)
TO fasogestion_app;
-- NON accordees (internes) : fn_stock_apply, fn_stock_lock_balances, fn_sync_amount_paid,
-- fn_check_user_location, fn_check_subscription_limits.

-- Donnees de reference et operations sans colonne protegee : lecture/ecriture complete
GRANT INSERT, UPDATE ON
  stores, store_locations, stock_locations, users, roles, categories, products, product_units,
  suppliers, customers, expense_categories, expenses, cash_registers, cash_sessions, cash_movements,
  payments, payment_allocations, subscriptions, licenses, backups
TO fasogestion_app;
GRANT INSERT, UPDATE, DELETE ON
  store_location_stock_locations, user_store_locations, user_roles, role_permissions
TO fasogestion_app;
GRANT INSERT ON product_price_history, audit_logs TO fasogestion_app;     -- historiques : ajout seul
GRANT DELETE ON payment_allocations TO fasogestion_app;
-- stock_balances, stock_movements, document_sequences, permissions, units, subscription_plans : lecture seule

-- Documents : colonnes de statut, de validation, de cout fige et caches exclues des droits d'ecriture.
DO $$
DECLARE r RECORD; v_cols TEXT;
BEGIN
  FOR r IN SELECT * FROM (VALUES
      ('sales',            ARRAY['id','status','amount_paid','validated_at','validated_by','cancelled_at','cancelled_by','cancellation_reason'], FALSE),
      ('sale_items',       ARRAY['id','cost_unit_price_snapshot','returned_quantity'], TRUE),
      ('purchases',        ARRAY['id','status','amount_paid','validated_at'], FALSE),
      ('purchase_items',   ARRAY['id','received_quantity'], TRUE),
      ('goods_receipts',   ARRAY['id','status','validated_at'], FALSE),
      ('goods_receipt_items', ARRAY['id'], TRUE),
      ('sales_returns',    ARRAY['id','status','validated_at','validated_by'], FALSE),
      ('sales_return_items', ARRAY['id'], TRUE),
      ('stock_transfers',  ARRAY['id','status','validated_at','validated_by'], FALSE),
      ('stock_transfer_items', ARRAY['id','unit_cost_snapshot'], TRUE),
      ('inventory_counts', ARRAY['id','status','validated_at','validated_by'], FALSE),
      ('inventory_count_items', ARRAY['id'], TRUE)
    ) AS t(tbl, excluded, can_delete) LOOP
    SELECT string_agg(quote_ident(column_name), ', ' ORDER BY ordinal_position) INTO v_cols
      FROM information_schema.columns
     WHERE table_schema = 'public' AND table_name = r.tbl AND column_name <> ALL (r.excluded);
    -- l'id peut etre fourni a l'insertion (UUID genere par l'application) mais jamais modifie
    EXECUTE format('GRANT INSERT (id, %s), UPDATE (%s) ON %I TO fasogestion_app', v_cols, v_cols, r.tbl);
    IF r.can_delete THEN
      EXECUTE format('GRANT DELETE ON %I TO fasogestion_app', r.tbl);   -- lignes : gardees par trigger (DRAFT)
    END IF;
  END LOOP;
END $$;
-- FasoGestion - V6 : politique de licence (active / periode de grace / expiree)   [C30]
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
--
-- Politique validee par NBS le 15/12/2026 :
--   Operation                         Licence active   Grace (apres echeance)   Expiree (apres la grace)
--   Consulter / exporter / sauvegarder   oui             oui                      oui
--   Creer ou reactiver un utilisateur    selon quota     non                      non
--   Creer ou reactiver une boutique      selon quota     non                      non
--   Enregistrer une vente                oui             oui                      non
--   Modifier le catalogue                oui             oui                      non
--   Autres operations commerciales       oui             oui                      non
--     (confirmation d'achat, reception, transfert entre depots)
--   Toujours autorises : encaissements et paiements, retours, annulations, inventaires, caisse.
--
-- Etat de licence d'une entreprise = abonnement le plus recent (hors CANCELLED) :
--   ACTIVE  : maintenant <= ends_at
--   GRACE   : ends_at < maintenant <= ends_at + grace_days (configurable par formule, 7 jours par defaut)
--   EXPIRED : au-dela, ou statut EXPIRED force (revocation)
--   NONE    : aucun abonnement (installation) : seuls le 1er utilisateur et la 1re boutique sont permis.
--
-- Rappel : la base applique la politique ; l'authenticite de la licence (signature de la table licenses)
-- reste verifiee par l'application, qui met a jour subscriptions.
-- Nouveau code d'erreur : FG011 licence expiree ou absente.

ALTER TABLE subscription_plans
  ADD COLUMN grace_days INTEGER NOT NULL DEFAULT 7 CHECK (grace_days BETWEEN 0 AND 90);

CREATE FUNCTION fn_license_state(p_store UUID) RETURNS TEXT LANGUAGE sql STABLE
SET search_path = public, pg_temp AS $$
  SELECT COALESCE((
    SELECT CASE
             WHEN su.status = 'EXPIRED' THEN 'EXPIRED'
             WHEN now() <= su.ends_at THEN 'ACTIVE'
             WHEN now() <= su.ends_at + make_interval(days => sp.grace_days) THEN 'GRACE'
             ELSE 'EXPIRED' END
      FROM subscriptions su JOIN subscription_plans sp ON sp.id = su.plan_id
     WHERE su.store_id = p_store AND su.status <> 'CANCELLED'
     ORDER BY su.ends_at DESC LIMIT 1), 'NONE') $$;

-- Vue pour l'ecran "Ma licence" de l'application
CREATE VIEW v_license_status AS
SELECT s.id AS store_id, fn_license_state(s.id) AS license_state,
       su.ends_at, sp.grace_days, su.ends_at + make_interval(days => sp.grace_days) AS restricted_from,
       sp.code AS plan_code, sp.max_users, sp.max_locations
  FROM stores s
  LEFT JOIN LATERAL (SELECT * FROM subscriptions x WHERE x.store_id = s.id AND x.status <> 'CANCELLED'
                      ORDER BY x.ends_at DESC LIMIT 1) su ON TRUE
  LEFT JOIN subscription_plans sp ON sp.id = su.plan_id;

-- Exige un etat de licence. p_level : 'ADMIN' (ACTIVE seulement) ou 'COMMERCIAL' (ACTIVE ou GRACE).
CREATE FUNCTION fn_require_license(p_store UUID, p_level TEXT, p_operation TEXT) RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_state TEXT := fn_license_state(p_store);
BEGIN
  IF v_state = 'ACTIVE' OR (p_level = 'COMMERCIAL' AND v_state = 'GRACE') THEN RETURN; END IF;
  RAISE EXCEPTION 'Licence % : operation "%" non autorisee', lower(v_state), p_operation
    USING ERRCODE = 'FG011',
          HINT = CASE p_level WHEN 'ADMIN' THEN 'Renouveler la licence pour creer des utilisateurs ou des boutiques'
                              ELSE 'Periode de grace depassee : renouveler la licence' END;
END $$;

-- ---- Utilisateurs et boutiques : licence ACTIVE + quota (remplace le controle V5) ----
-- Le controle de quota V5 est conserve tel quel ; il prend maintenant l'abonnement le plus recent.
CREATE OR REPLACE FUNCTION fn_check_subscription_limits(p_store UUID) RETURNS void LANGUAGE plpgsql AS $$
DECLARE v_max_users INT; v_max_loc INT; v_plan TEXT; v_users INT; v_locs INT;
BEGIN
  PERFORM 1 FROM stores WHERE id = p_store FOR UPDATE;
  SELECT sp.max_users, sp.max_locations, sp.code INTO v_max_users, v_max_loc, v_plan
    FROM subscriptions su JOIN subscription_plans sp ON sp.id = su.plan_id
   WHERE su.store_id = p_store AND su.status <> 'CANCELLED'
   ORDER BY su.ends_at DESC LIMIT 1;
  IF NOT FOUND THEN RETURN; END IF;
  SELECT count(*) INTO v_users FROM users WHERE store_id = p_store AND active;
  SELECT count(*) INTO v_locs FROM store_locations WHERE store_id = p_store AND active;
  IF v_max_users IS NOT NULL AND v_users > v_max_users THEN
    RAISE EXCEPTION 'Formule % : % utilisateurs actifs maximum (% demandes)', v_plan, v_max_users, v_users
      USING ERRCODE = 'FG009';
  END IF;
  IF v_max_loc IS NOT NULL AND v_locs > v_max_loc THEN
    RAISE EXCEPTION 'Formule % : % boutiques actives maximum (% demandees)', v_plan, v_max_loc, v_locs
      USING ERRCODE = 'FG009';
  END IF;
END $$;

CREATE FUNCTION trg_license_admin() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE v_count INT;
BEGIN
  -- une ligne deja active qu'on met a jour (ex. changement de telephone) n'est pas une creation
  IF TG_OP = 'UPDATE' AND OLD.active AND OLD.store_id = NEW.store_id THEN RETURN NULL; END IF;
  IF fn_license_state(NEW.store_id) = 'NONE' THEN
    -- installation : premier utilisateur et premiere boutique autorises avant l'activation de la licence
    EXECUTE format('SELECT count(*) FROM %I WHERE store_id = $1 AND active', TG_TABLE_NAME)
      INTO v_count USING NEW.store_id;
    IF v_count <= 1 THEN RETURN NULL; END IF;
  END IF;
  PERFORM fn_require_license(NEW.store_id, 'ADMIN',
    CASE TG_TABLE_NAME WHEN 'users' THEN 'creer ou reactiver un utilisateur' ELSE 'creer ou reactiver une boutique' END);
  RETURN NULL;
END $$;
CREATE TRIGGER users_license AFTER INSERT OR UPDATE OF active, store_id ON users
  FOR EACH ROW WHEN (NEW.active) EXECUTE FUNCTION trg_license_admin();
CREATE TRIGGER store_locations_license AFTER INSERT OR UPDATE OF active, store_id ON store_locations
  FOR EACH ROW WHEN (NEW.active) EXECUTE FUNCTION trg_license_admin();

-- ---- Operations commerciales : licence ACTIVE ou en periode de grace ----
CREATE FUNCTION trg_license_commercial() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  PERFORM fn_require_license(NEW.store_id, 'COMMERCIAL', TG_ARGV[0]);
  RETURN NEW;
END $$;

-- ventes : au passage DRAFT -> VALIDATED (fn_validate_sale et fn_checkout_sale)
CREATE TRIGGER sales_license BEFORE UPDATE OF status ON sales
  FOR EACH ROW WHEN (OLD.status = 'DRAFT' AND NEW.status = 'VALIDATED')
  EXECUTE FUNCTION trg_license_commercial('enregistrer une vente');
CREATE TRIGGER purchases_license BEFORE UPDATE OF status ON purchases
  FOR EACH ROW WHEN (OLD.status = 'DRAFT' AND NEW.status = 'CONFIRMED')
  EXECUTE FUNCTION trg_license_commercial('confirmer un achat');
CREATE TRIGGER goods_receipts_license BEFORE UPDATE OF status ON goods_receipts
  FOR EACH ROW WHEN (OLD.status = 'DRAFT' AND NEW.status = 'VALIDATED')
  EXECUTE FUNCTION trg_license_commercial('receptionner un achat');
CREATE TRIGGER stock_transfers_license BEFORE UPDATE OF status ON stock_transfers
  FOR EACH ROW WHEN (OLD.status = 'DRAFT' AND NEW.status = 'VALIDATED')
  EXECUTE FUNCTION trg_license_commercial('transferer du stock');
-- catalogue
CREATE TRIGGER products_license BEFORE INSERT OR UPDATE ON products
  FOR EACH ROW EXECUTE FUNCTION trg_license_commercial('modifier le catalogue');
CREATE TRIGGER product_units_license BEFORE INSERT OR UPDATE ON product_units
  FOR EACH ROW EXECUTE FUNCTION trg_license_commercial('modifier le catalogue');
CREATE TRIGGER categories_license BEFORE INSERT OR UPDATE ON categories
  FOR EACH ROW EXECUTE FUNCTION trg_license_commercial('modifier le catalogue');
CREATE TRIGGER product_price_history_license BEFORE INSERT ON product_price_history
  FOR EACH ROW EXECUTE FUNCTION trg_license_commercial('modifier le catalogue');

-- ---- Droits ----
-- Les triggers s'executent avec les droits de l'appelant (fasogestion_app) : ceux qui appellent des
-- fonctions internes sont SECURITY DEFINER.
ALTER FUNCTION trg_license_admin()      SECURITY DEFINER SET search_path = public, pg_temp;
ALTER FUNCTION trg_license_commercial() SECURITY DEFINER SET search_path = public, pg_temp;
-- Correctif V5 : trg_subscription_limits appelait fn_check_subscription_limits, dont le droit
-- d'execution a ete retire a PUBLIC ; la creation d'un utilisateur par le role applicatif echouait.
ALTER FUNCTION trg_subscription_limits() SECURITY DEFINER SET search_path = public, pg_temp;
REVOKE EXECUTE ON FUNCTION fn_require_license(UUID, TEXT, TEXT) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION fn_license_state(UUID) TO fasogestion_app;
GRANT SELECT ON v_license_status TO fasogestion_app;

-- FasoGestion - V7 : en-tetes des documents figes apres le brouillon   [C31]
-- (pas de BEGIN/COMMIT : Flyway execute chaque migration dans sa propre transaction)
--
-- Constat (etape 5) : V4 fige les LIGNES d'un document valide (FG006), mais le role applicatif garde le
-- droit UPDATE sur les colonnes non protegees de l'EN-TETE (V5). Une vente validee pouvait donc voir son
-- total, son client (donc la dette), son depot ou son numero modifies apres coup, sans mouvement de stock
-- ni de paiement correspondant.
--
-- Regle : hors brouillon, seules les colonnes de suivi restent modifiables (statut, validation,
-- annulation, montant paye, notes, motif). Toute autre colonne listee ci-dessous -> FG006.
-- Les fonctions SQL (V4 a V6) ne modifient que des colonnes autorisees : elles ne sont pas concernees.

CREATE FUNCTION trg_header_frozen_after_draft() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE c TEXT; v_new JSONB := to_jsonb(NEW); v_old JSONB := to_jsonb(OLD);
BEGIN
  FOREACH c IN ARRAY TG_ARGV LOOP
    IF v_new -> c IS DISTINCT FROM v_old -> c THEN
      RAISE EXCEPTION '% % : colonne % non modifiable hors brouillon', TG_TABLE_NAME, OLD.status, c
        USING ERRCODE = 'FG006';
    END IF;
  END LOOP;
  RETURN NEW;
END $$;

CREATE TRIGGER sales_header_frozen BEFORE UPDATE ON sales
  FOR EACH ROW WHEN (OLD.status <> 'DRAFT')
  EXECUTE FUNCTION trg_header_frozen_after_draft('store_id', 'store_location_id', 'stock_location_id', 'customer_id',
    'sale_number', 'sale_date', 'subtotal', 'discount_amount', 'total_amount', 'created_by');

CREATE TRIGGER purchases_header_frozen BEFORE UPDATE ON purchases
  FOR EACH ROW WHEN (OLD.status <> 'DRAFT')
  EXECUTE FUNCTION trg_header_frozen_after_draft('store_id', 'supplier_id', 'purchase_number', 'purchase_date',
    'subtotal', 'discount_amount', 'total_amount', 'created_by');

CREATE TRIGGER goods_receipts_header_frozen BEFORE UPDATE ON goods_receipts
  FOR EACH ROW WHEN (OLD.status <> 'DRAFT')
  EXECUTE FUNCTION trg_header_frozen_after_draft('store_id', 'purchase_id', 'stock_location_id', 'receipt_number',
    'received_at', 'received_by');

CREATE TRIGGER sales_returns_header_frozen BEFORE UPDATE ON sales_returns
  FOR EACH ROW WHEN (OLD.status <> 'DRAFT')
  EXECUTE FUNCTION trg_header_frozen_after_draft('store_id', 'sale_id', 'return_number', 'returned_at',
    'restock_stock_location_id', 'created_by');

CREATE TRIGGER stock_transfers_header_frozen BEFORE UPDATE ON stock_transfers
  FOR EACH ROW WHEN (OLD.status <> 'DRAFT')
  EXECUTE FUNCTION trg_header_frozen_after_draft('store_id', 'transfer_number', 'source_stock_location_id',
    'destination_stock_location_id', 'transferred_at', 'created_by');

CREATE TRIGGER inventory_counts_header_frozen BEFORE UPDATE ON inventory_counts
  FOR EACH ROW WHEN (OLD.status <> 'DRAFT')
  EXECUTE FUNCTION trg_header_frozen_after_draft('store_id', 'stock_location_id', 'count_number', 'counted_at',
    'created_by');

REVOKE EXECUTE ON FUNCTION trg_header_frozen_after_draft() FROM PUBLIC;
