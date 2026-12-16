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
