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
 * Table sale_items. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "sale_items")
public class SaleItem {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "sale_id", nullable = false)
    private UUID saleId;

    @Column(name = "product_id", nullable = false)
    private UUID productId;

    @Column(name = "product_unit_id", nullable = false)
    private UUID productUnitId;

    @Column(name = "quantity", nullable = false, precision = 15, scale = 3)
    private BigDecimal quantity;

    /** Calcule par trigger (jamais envoye) ; relu apres chaque INSERT/UPDATE. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "conversion_factor_snapshot", nullable = false, precision = 15, scale = 6, insertable = false, updatable = false)
    private BigDecimal conversionFactorSnapshot;

    /** Calcule par trigger (jamais envoye) ; relu apres chaque INSERT/UPDATE. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "base_quantity", nullable = false, precision = 15, scale = 3, insertable = false, updatable = false)
    private BigDecimal baseQuantity;

    @Column(name = "unit_price", nullable = false, precision = 15, scale = 2)
    private BigDecimal unitPrice;

    /** Meme valeur par defaut que la base (0). */
    @Column(name = "discount_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal discountAmount = BigDecimal.ZERO;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "cost_unit_price_snapshot", nullable = false, precision = 18, scale = 6, insertable = false, updatable = false)
    private BigDecimal costUnitPriceSnapshot;

    @Column(name = "line_total", nullable = false, precision = 15, scale = 2)
    private BigDecimal lineTotal;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "returned_quantity", nullable = false, precision = 15, scale = 3, insertable = false, updatable = false)
    private BigDecimal returnedQuantity;

    protected SaleItem() {}

    public static SaleItem create() { return new SaleItem(); }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getSaleId() { return saleId; }
    public void setSaleId(UUID saleId) { this.saleId = saleId; }
    public UUID getProductId() { return productId; }
    public void setProductId(UUID productId) { this.productId = productId; }
    public UUID getProductUnitId() { return productUnitId; }
    public void setProductUnitId(UUID productUnitId) { this.productUnitId = productUnitId; }
    public BigDecimal getQuantity() { return quantity; }
    public void setQuantity(BigDecimal quantity) { this.quantity = quantity; }
    public BigDecimal getConversionFactorSnapshot() { return conversionFactorSnapshot; }
    public BigDecimal getBaseQuantity() { return baseQuantity; }
    public BigDecimal getUnitPrice() { return unitPrice; }
    public void setUnitPrice(BigDecimal unitPrice) { this.unitPrice = unitPrice; }
    public BigDecimal getDiscountAmount() { return discountAmount; }
    public void setDiscountAmount(BigDecimal discountAmount) { this.discountAmount = discountAmount; }
    public BigDecimal getCostUnitPriceSnapshot() { return costUnitPriceSnapshot; }
    public BigDecimal getLineTotal() { return lineTotal; }
    public void setLineTotal(BigDecimal lineTotal) { this.lineTotal = lineTotal; }
    public BigDecimal getReturnedQuantity() { return returnedQuantity; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof SaleItem x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return SaleItem.class.hashCode(); }
}
