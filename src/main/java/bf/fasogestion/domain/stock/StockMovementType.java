package bf.fasogestion.domain.stock;

/** Type de mouvement du journal de stock (stock_movements.movement_type). */
public enum StockMovementType { INITIAL_STOCK, PURCHASE_ENTRY, SALE_EXIT, CUSTOMER_RETURN, INVENTORY_ADJUSTMENT, LOSS, TRANSFER_IN, TRANSFER_OUT, REVERSAL }
