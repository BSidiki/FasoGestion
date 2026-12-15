package bf.fasogestion.domain.stock;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Table stock_balances : lecture seule pour l'application (@Immutable). Ecrite uniquement par les fonctions SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@Immutable
@Table(name = "stock_balances")
public class StockBalance {

    @Id
    @Column(name = "id", nullable = false, insertable = false, updatable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, insertable = false, updatable = false)
    private UUID storeId;

    @Column(name = "stock_location_id", nullable = false, insertable = false, updatable = false)
    private UUID stockLocationId;

    @Column(name = "product_id", nullable = false, insertable = false, updatable = false)
    private UUID productId;

    @Column(name = "quantity_on_hand", nullable = false, precision = 15, scale = 3, insertable = false, updatable = false)
    private BigDecimal quantityOnHand;

    @Column(name = "average_unit_cost", nullable = false, precision = 18, scale = 6, insertable = false, updatable = false)
    private BigDecimal averageUnitCost;

    @Column(name = "version", nullable = false, insertable = false, updatable = false)
    private Long version;

    @Column(name = "updated_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime updatedAt;

    protected StockBalance() {}

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public UUID getStockLocationId() { return stockLocationId; }
    public UUID getProductId() { return productId; }
    public BigDecimal getQuantityOnHand() { return quantityOnHand; }
    public BigDecimal getAverageUnitCost() { return averageUnitCost; }
    public Long getVersion() { return version; }
    public OffsetDateTime getUpdatedAt() { return updatedAt; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof StockBalance x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return StockBalance.class.hashCode(); }
}
