package bf.fasogestion.domain.sales;

import bf.fasogestion.domain.common.DocumentStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.Generated;
import org.hibernate.generator.EventType;

/**
 * Table sales_returns. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "sales_returns")
public class SalesReturn {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "sale_id", nullable = false)
    private UUID saleId;

    @Column(name = "return_number", nullable = false, length = 50)
    private String returnNumber;

    /** Laisse a NULL : la base pose now() a l'INSERT (@DynamicInsert). Relire l'entite pour la voir. */
    @Column(name = "returned_at", nullable = false)
    private OffsetDateTime returnedAt;

    @Column(name = "reason")
    private String reason;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, insertable = false, updatable = false)
    private DocumentStatus status;

    @Column(name = "restock_stock_location_id")
    private UUID restockStockLocationId;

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

    protected SalesReturn() {}

    public static SalesReturn create() { return new SalesReturn(); }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getSaleId() { return saleId; }
    public void setSaleId(UUID saleId) { this.saleId = saleId; }
    public String getReturnNumber() { return returnNumber; }
    public void setReturnNumber(String returnNumber) { this.returnNumber = returnNumber; }
    public OffsetDateTime getReturnedAt() { return returnedAt; }
    public void setReturnedAt(OffsetDateTime returnedAt) { this.returnedAt = returnedAt; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public DocumentStatus getStatus() { return status; }
    public UUID getRestockStockLocationId() { return restockStockLocationId; }
    public void setRestockStockLocationId(UUID restockStockLocationId) { this.restockStockLocationId = restockStockLocationId; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public UUID getValidatedBy() { return validatedBy; }
    public OffsetDateTime getValidatedAt() { return validatedAt; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof SalesReturn x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return SalesReturn.class.hashCode(); }
}
