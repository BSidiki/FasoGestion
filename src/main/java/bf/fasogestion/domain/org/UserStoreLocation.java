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
 * Table user_store_locations. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@IdClass(UserStoreLocation.Key.class)
@Table(name = "user_store_locations")
public class UserStoreLocation {

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Id
    @Column(name = "store_location_id", nullable = false)
    private UUID storeLocationId;

    protected UserStoreLocation() {}

    public static UserStoreLocation create() { return new UserStoreLocation(); }

    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getStoreLocationId() { return storeLocationId; }
    public void setStoreLocationId(UUID storeLocationId) { this.storeLocationId = storeLocationId; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof UserStoreLocation x
            && userId != null && Objects.equals(userId, x.userId)
            && storeLocationId != null && Objects.equals(storeLocationId, x.storeLocationId));
    }

    @Override public int hashCode() { return Objects.hash(userId, storeLocationId); }

    /** Cle composite (user_id, store_location_id). */
    public static class Key implements Serializable {
        private UUID userId;
        private UUID storeLocationId;

        public Key() {}

        public Key(UUID userId, UUID storeLocationId) {
            this.userId = userId;
            this.storeLocationId = storeLocationId;
        }

        @Override public boolean equals(Object o) {
            return this == o || (o instanceof Key k
                && Objects.equals(userId, k.userId)
                && Objects.equals(storeLocationId, k.storeLocationId));
        }

        @Override public int hashCode() { return Objects.hash(userId, storeLocationId); }
    }
}
