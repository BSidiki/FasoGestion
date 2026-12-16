package bf.fasogestion.domain.sales;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * Table sales. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "sales")
public class Sale {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "store_location_id", nullable = false)
    private UUID storeLocationId;

    @Column(name = "stock_location_id", nullable = false)
    private UUID stockLocationId;

    @Column(name = "customer_id")
    private UUID customerId;

    @Column(name = "sale_number", nullable = false, length = 50)
    private String saleNumber;

    /** Laisse a NULL : la base pose now() a l'INSERT (@DynamicInsert). Relire l'entite pour la voir. */
    @Column(name = "sale_date", nullable = false)
    private OffsetDateTime saleDate;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, insertable = false, updatable = false)
    private SaleStatus status;

    /** Meme valeur par defaut que la base (0). */
    @Column(name = "subtotal", nullable = false, precision = 15, scale = 2)
    private BigDecimal subtotal = BigDecimal.ZERO;

    /** Meme valeur par defaut que la base (0). */
    @Column(name = "discount_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal discountAmount = BigDecimal.ZERO;

    /** Meme valeur par defaut que la base (0). */
    @Column(name = "total_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal totalAmount = BigDecimal.ZERO;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "amount_paid", nullable = false, precision = 15, scale = 2, insertable = false, updatable = false)
    private BigDecimal amountPaid;

    @Column(name = "notes")
    private String notes;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "validated_by", insertable = false, updatable = false)
    private UUID validatedBy;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "validated_at", insertable = false, updatable = false)
    private OffsetDateTime validatedAt;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "cancelled_at", insertable = false, updatable = false)
    private OffsetDateTime cancelledAt;

    /** Laisse a NULL : la base pose now() a l'INSERT (@DynamicInsert). Relire l'entite pour la voir. */
    @Column(name = "created_at", nullable = false)
    private OffsetDateTime createdAt;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "cancelled_by", insertable = false, updatable = false)
    private UUID cancelledBy;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Column(name = "cancellation_reason", insertable = false, updatable = false)
    private String cancellationReason;

    protected Sale() {}

    public static Sale create() { return new Sale(); }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getStoreLocationId() { return storeLocationId; }
    public void setStoreLocationId(UUID storeLocationId) { this.storeLocationId = storeLocationId; }
    public UUID getStockLocationId() { return stockLocationId; }
    public void setStockLocationId(UUID stockLocationId) { this.stockLocationId = stockLocationId; }
    public UUID getCustomerId() { return customerId; }
    public void setCustomerId(UUID customerId) { this.customerId = customerId; }
    public String getSaleNumber() { return saleNumber; }
    public void setSaleNumber(String saleNumber) { this.saleNumber = saleNumber; }
    public OffsetDateTime getSaleDate() { return saleDate; }
    public void setSaleDate(OffsetDateTime saleDate) { this.saleDate = saleDate; }
    public SaleStatus getStatus() { return status; }
    public BigDecimal getSubtotal() { return subtotal; }
    public void setSubtotal(BigDecimal subtotal) { this.subtotal = subtotal; }
    public BigDecimal getDiscountAmount() { return discountAmount; }
    public void setDiscountAmount(BigDecimal discountAmount) { this.discountAmount = discountAmount; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public BigDecimal getAmountPaid() { return amountPaid; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public UUID getValidatedBy() { return validatedBy; }
    public OffsetDateTime getValidatedAt() { return validatedAt; }
    public OffsetDateTime getCancelledAt() { return cancelledAt; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public UUID getCancelledBy() { return cancelledBy; }
    public String getCancellationReason() { return cancellationReason; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof Sale x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return Sale.class.hashCode(); }
}
