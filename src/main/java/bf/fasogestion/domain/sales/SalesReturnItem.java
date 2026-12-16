package bf.fasogestion.domain.sales;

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
 * Table sales_return_items. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "sales_return_items")
public class SalesReturnItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "sales_return_id", nullable = false)
    private UUID salesReturnId;

    @Column(name = "sale_item_id", nullable = false)
    private UUID saleItemId;

    /** Laisser a NULL : le trigger le complete a l'INSERT (@DynamicInsert). Relire l'entite pour le voir. */
    @Column(name = "sale_id", nullable = false)
    private UUID saleId;

    @Column(name = "quantity", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantity;

    /** Calcule par trigger (jamais envoye) ; relu apres chaque INSERT/UPDATE. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "base_quantity", nullable = false, precision = 15, scale = 3, insertable = false, updatable = false)
    private BigDecimal baseQuantity;

    /** Meme valeur par defaut que la base (0). */
    @Column(name = "refund_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal refundAmount = BigDecimal.ZERO;

    /** Meme valeur par defaut que la base (true). */
    @Column(name = "restock", nullable = false)
    private Boolean restock = Boolean.TRUE;

    @Column(name = "condition_note")
    private String conditionNote;

    protected SalesReturnItem() {}

    public static SalesReturnItem create() { return new SalesReturnItem(); }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getSalesReturnId() { return salesReturnId; }
    public void setSalesReturnId(UUID salesReturnId) { this.salesReturnId = salesReturnId; }
    public UUID getSaleItemId() { return saleItemId; }
    public void setSaleItemId(UUID saleItemId) { this.saleItemId = saleItemId; }
    public UUID getSaleId() { return saleId; }
    public void setSaleId(UUID saleId) { this.saleId = saleId; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public BigDecimal getBaseQuantity() { return baseQuantity; }
    public BigDecimal getRefundAmount() { return refundAmount; }
    public void setRefundAmount(BigDecimal refundAmount) { this.refundAmount = refundAmount; }
    public Boolean getRestock() { return restock; }
    public void setRestock(Boolean restock) { this.restock = restock; }
    public String getConditionNote() { return conditionNote; }
    public void setConditionNote(String conditionNote) { this.conditionNote = conditionNote; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof SalesReturnItem x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return SalesReturnItem.class.hashCode(); }
}
