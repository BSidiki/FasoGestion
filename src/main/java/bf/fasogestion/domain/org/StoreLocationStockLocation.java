package bf.fasogestion.domain.org;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

/**
 * Table store_location_stock_locations. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@IdClass(StoreLocationStockLocation.Key.class)
@Table(name = "store_location_stock_locations")
public class StoreLocationStockLocation {

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Id
    @Column(name = "store_location_id", nullable = false)
    private UUID storeLocationId;

    @Id
    @Column(name = "stock_location_id", nullable = false)
    private UUID stockLocationId;

    /** Meme valeur par defaut que la base (false). */
    @Column(name = "is_default", nullable = false)
    private Boolean isDefault = Boolean.FALSE;

    protected StoreLocationStockLocation() {}

    public static StoreLocationStockLocation create() { return new StoreLocationStockLocation(); }

    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getStoreLocationId() { return storeLocationId; }
    public void setStoreLocationId(UUID storeLocationId) { this.storeLocationId = storeLocationId; }
    public UUID getStockLocationId() { return stockLocationId; }
    public void setStockLocationId(UUID stockLocationId) { this.stockLocationId = stockLocationId; }
    public Boolean getIsDefault() { return isDefault; }
    public void setIsDefault(Boolean isDefault) { this.isDefault = isDefault; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof StoreLocationStockLocation x
            && storeLocationId != null && Objects.equals(storeLocationId, x.storeLocationId)
            && stockLocationId != null && Objects.equals(stockLocationId, x.stockLocationId));
    }

    @Override public int hashCode() { return Objects.hash(storeLocationId, stockLocationId); }

    /** Cle composite (store_location_id, stock_location_id). */
    public static class Key implements Serializable {
        private UUID storeLocationId;
        private UUID stockLocationId;

        public Key() {}

        public Key(UUID storeLocationId, UUID stockLocationId) {
            this.storeLocationId = storeLocationId;
            this.stockLocationId = stockLocationId;
        }

        @Override public boolean equals(Object o) {
            return this == o || (o instanceof Key k
                && Objects.equals(storeLocationId, k.storeLocationId)
                && Objects.equals(stockLocationId, k.stockLocationId));
        }

        @Override public int hashCode() { return Objects.hash(storeLocationId, stockLocationId); }
    }
}
