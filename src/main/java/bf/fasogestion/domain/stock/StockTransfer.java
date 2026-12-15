package bf.fasogestion.domain.stock;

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
 * Table stock_transfers. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "stock_transfers")
public class StockTransfer {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "transfer_number", nullable = false, length = 50)
    private String transferNumber;

    @Column(name = "source_stock_location_id", nullable = false)
    private UUID sourceStockLocationId;

    @Column(name = "destination_stock_location_id", nullable = false)
    private UUID destinationStockLocationId;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, insertable = false, updatable = false)
    private DocumentStatus status;

    /** Laisse a NULL : la base pose now() a l'INSERT (@DynamicInsert). Relire l'entite pour la voir. */
    @Column(name = "transferred_at", nullable = false)
    private OffsetDateTime transferredAt;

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

    protected StockTransfer() {}

    public static StockTransfer create() { return new StockTransfer(); }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public String getTransferNumber() { return transferNumber; }
    public void setTransferNumber(String transferNumber) { this.transferNumber = transferNumber; }
    public UUID getSourceStockLocationId() { return sourceStockLocationId; }
    public void setSourceStockLocationId(UUID sourceStockLocationId) { this.sourceStockLocationId = sourceStockLocationId; }
    public UUID getDestinationStockLocationId() { return destinationStockLocationId; }
    public void setDestinationStockLocationId(UUID destinationStockLocationId) { this.destinationStockLocationId = destinationStockLocationId; }
    public DocumentStatus getStatus() { return status; }
    public OffsetDateTime getTransferredAt() { return transferredAt; }
    public void setTransferredAt(OffsetDateTime transferredAt) { this.transferredAt = transferredAt; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public UUID getValidatedBy() { return validatedBy; }
    public OffsetDateTime getValidatedAt() { return validatedAt; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof StockTransfer x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return StockTransfer.class.hashCode(); }
}
