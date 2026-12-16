package bf.fasogestion.domain.stock;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Table stock_movements : lecture seule pour l'application (@Immutable). Ecrite uniquement par les fonctions SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@Immutable
@Table(name = "stock_movements")
public class StockMovement {

    @Id
    @Column(name = "id", nullable = false, insertable = false, updatable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, insertable = false, updatable = false)
    private UUID storeId;

    @Column(name = "stock_location_id", nullable = false, insertable = false, updatable = false)
    private UUID stockLocationId;

    @Column(name = "product_id", nullable = false, insertable = false, updatable = false)
    private UUID productId;

    @Enumerated(EnumType.STRING)
    @Column(name = "movement_type", nullable = false, length = 30, insertable = false, updatable = false)
    private StockMovementType movementType;

    @Column(name = "quantity_delta", nullable = false, precision = 15, scale = 3, insertable = false, updatable = false)
    private BigDecimal quantityDelta;

    @Column(name = "unit_cost", nullable = false, precision = 18, scale = 6, insertable = false, updatable = false)
    private BigDecimal unitCost;

    @Column(name = "total_cost", nullable = false, precision = 15, scale = 2, insertable = false, updatable = false)
    private BigDecimal totalCost;

    @Column(name = "quantity_after", precision = 15, scale = 3, insertable = false, updatable = false)
    private BigDecimal quantityAfter;

    @Column(name = "average_cost_after", precision = 18, scale = 6, insertable = false, updatable = false)
    private BigDecimal averageCostAfter;

    @Column(name = "occurred_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime occurredAt;

    @Column(name = "goods_receipt_item_id", insertable = false, updatable = false)
    private UUID goodsReceiptItemId;

    @Column(name = "sale_item_id", insertable = false, updatable = false)
    private UUID saleItemId;

    @Column(name = "sales_return_item_id", insertable = false, updatable = false)
    private UUID salesReturnItemId;

    @Column(name = "inventory_count_item_id", insertable = false, updatable = false)
    private UUID inventoryCountItemId;

    @Column(name = "stock_transfer_item_id", insertable = false, updatable = false)
    private UUID stockTransferItemId;

    @Column(name = "reference_note", insertable = false, updatable = false)
    private String referenceNote;

    @Column(name = "created_by", insertable = false, updatable = false)
    private UUID createdBy;

    protected StockMovement() {}

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public UUID getStockLocationId() { return stockLocationId; }
    public UUID getProductId() { return productId; }
    public StockMovementType getMovementType() { return movementType; }
    public BigDecimal getQuantityDelta() { return quantityDelta; }
    public BigDecimal getUnitCost() { return unitCost; }
    public BigDecimal getTotalCost() { return totalCost; }
    public BigDecimal getQuantityAfter() { return quantityAfter; }
    public BigDecimal getAverageCostAfter() { return averageCostAfter; }
    public OffsetDateTime getOccurredAt() { return occurredAt; }
    public UUID getGoodsReceiptItemId() { return goodsReceiptItemId; }
    public UUID getSaleItemId() { return saleItemId; }
    public UUID getSalesReturnItemId() { return salesReturnItemId; }
    public UUID getInventoryCountItemId() { return inventoryCountItemId; }
    public UUID getStockTransferItemId() { return stockTransferItemId; }
    public String getReferenceNote() { return referenceNote; }
    public UUID getCreatedBy() { return createdBy; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof StockMovement x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return StockMovement.class.hashCode(); }
}
