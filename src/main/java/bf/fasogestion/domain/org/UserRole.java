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
 * Table user_roles. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@IdClass(UserRole.Key.class)
@Table(name = "user_roles")
public class UserRole {

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Id
    @Column(name = "role_id", nullable = false)
    private UUID roleId;

    protected UserRole() {}

    public static UserRole create() { return new UserRole(); }

    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getUserId() { return userId; }
    public void setUserId(UUID userId) { this.userId = userId; }
    public UUID getRoleId() { return roleId; }
    public void setRoleId(UUID roleId) { this.roleId = roleId; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof UserRole x
            && userId != null && Objects.equals(userId, x.userId)
            && roleId != null && Objects.equals(roleId, x.roleId));
    }

    @Override public int hashCode() { return Objects.hash(userId, roleId); }

    /** Cle composite (user_id, role_id). */
    public static class Key implements Serializable {
        private UUID userId;
        private UUID roleId;

        public Key() {}

        public Key(UUID userId, UUID roleId) {
            this.userId = userId;
            this.roleId = roleId;
        }

        @Override public boolean equals(Object o) {
            return this == o || (o instanceof Key k
                && Objects.equals(userId, k.userId)
                && Objects.equals(roleId, k.roleId));
        }

        @Override public int hashCode() { return Objects.hash(userId, roleId); }
    }
}
