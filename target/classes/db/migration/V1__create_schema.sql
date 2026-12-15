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

