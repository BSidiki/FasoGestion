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
 * Table inventory_counts. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "inventory_counts")
public class InventoryCount {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "stock_location_id", nullable = false)
    private UUID stockLocationId;

    @Column(name = "count_number", nullable = false, length = 50)
    private String countNumber;

    /** Protege : ecrit uniquement par les fonctions SQL ou les triggers. Relire apres un appel de fonction. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, insertable = false, updatable = false)
    private DocumentStatus status;

    /** Laisse a NULL : la base pose now() a l'INSERT (@DynamicInsert). Relire l'entite pour la voir. */
    @Column(name = "counted_at", nullable = false)
    private OffsetDateTime countedAt;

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

    protected InventoryCount() {}

    public static InventoryCount create() { return new InventoryCount(); }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getStockLocationId() { return stockLocationId; }
    public void setStockLocationId(UUID stockLocationId) { this.stockLocationId = stockLocationId; }
    public String getCountNumber() { return countNumber; }
    public void setCountNumber(String countNumber) { this.countNumber = countNumber; }
    public DocumentStatus getStatus() { return status; }
    public OffsetDateTime getCountedAt() { return countedAt; }
    public void setCountedAt(OffsetDateTime countedAt) { this.countedAt = countedAt; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }
    public UUID getValidatedBy() { return validatedBy; }
    public OffsetDateTime getValidatedAt() { return validatedAt; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof InventoryCount x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return InventoryCount.class.hashCode(); }
}
