package bf.fasogestion.domain.stock;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * Table inventory_count_items. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "inventory_count_items")
public class InventoryCountItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "inventory_count_id", nullable = false)
    private UUID inventoryCountId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "theoretical_quantity", nullable = false, precision = 15, scale = 3)
    private BigDecimal theoreticalQuantity;

    @Column(name = "counted_quantity", nullable = false, precision = 15, scale = 3)
    private BigDecimal countedQuantity;

    @Column(name = "difference_quantity", nullable = false, precision = 15, scale = 3)
    private BigDecimal differenceQuantity;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "unit_cost_snapshot", nullable = false, precision = 18, scale = 6, insertable = false, updatable = false)
    private BigDecimal unitCostSnapshot;

    protected InventoryCountItem() {}

    public static InventoryCountItem create() { return new InventoryCountItem(); }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getInventoryCountId() { return inventoryCountId; }
    public void setInventoryCountId(UUID inventoryCountId) { this.inventoryCountId = inventoryCountId; }
    public UUID getProductId() { return productId; }
    public void setProductId(UUID productId) { this.productId = productId; }
    public BigDecimal getTheoreticalQuantity() { return theoreticalQuantity; }
    public void setTheoreticalQuantity(BigDecimal theoreticalQuantity) { this.theoreticalQuantity = theoreticalQuantity; }
    public BigDecimal getCountedQuantity() { return countedQuantity; }
    public void setCountedQuantity(BigDecimal countedQuantity) { this.countedQuantity = countedQuantity; }
    public BigDecimal getDifferenceQuantity() { return differenceQuantity; }
    public void setDifferenceQuantity(BigDecimal differenceQuantity) { this.differenceQuantity = differenceQuantity; }
    public BigDecimal getUnitCostSnapshot() { return unitCostSnapshot; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof InventoryCountItem x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return InventoryCountItem.class.hashCode(); }
}
