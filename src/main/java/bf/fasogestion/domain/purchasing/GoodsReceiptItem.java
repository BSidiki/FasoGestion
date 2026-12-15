package bf.fasogestion.domain.purchasing;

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
 * Table goods_receipt_items. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "goods_receipt_items")
public class GoodsReceiptItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "goods_receipt_id", nullable = false)
    private UUID goodsReceiptId;

    @Column(name = "purchase_item_id", nullable = false)
    private UUID purchaseItemId;

    /** Laisser a NULL : le trigger le complete a l'INSERT (@DynamicInsert). Relire l'entite pour le voir. */
    @Column(name = "purchase_id", nullable = false)
    private UUID purchaseId;

    @Column(name = "quantity_received", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantityReceived;

    /** Calcule par trigger (jamais envoye) ; relu apres chaque INSERT/UPDATE. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "base_quantity", nullable = false, precision = 15, scale = 3, insertable = false, updatable = false)
    private BigDecimal baseQuantity;

    /** Laisser a NULL : le trigger le complete a l'INSERT (@DynamicInsert). Relire l'entite pour le voir. */
    @Column(name = "unit_cost", nullable = false, precision = 15, scale = 2)
    private BigDecimal unitCost;

    protected GoodsReceiptItem() {}

    public static GoodsReceiptItem create() { return new GoodsReceiptItem(); }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getGoodsReceiptId() { return goodsReceiptId; }
    public void setGoodsReceiptId(UUID goodsReceiptId) { this.goodsReceiptId = goodsReceiptId; }
    public UUID getPurchaseItemId() { return purchaseItemId; }
    public void setPurchaseItemId(UUID purchaseItemId) { this.purchaseItemId = purchaseItemId; }
    public UUID getPurchaseId() { return purchaseId; }
    public void setPurchaseId(UUID purchaseId) { this.purchaseId = purchaseId; }
    public BigDecimal getQuantityReceived() { return quantityReceived; }
    public void setQuantityReceived(BigDecimal quantityReceived) { this.quantityReceived = quantityReceived; }
    public BigDecimal getBaseQuantity() { return baseQuantity; }
    public BigDecimal getUnitCost() { return unitCost; }
    public void setUnitCost(BigDecimal unitCost) { this.unitCost = unitCost; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof GoodsReceiptItem x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return GoodsReceiptItem.class.hashCode(); }
}
