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
 * Table role_permissions. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@IdClass(RolePermission.Key.class)
@Table(name = "role_permissions")
public class RolePermission {

    @Id
    @Column(name = "role_id", nullable = false)
    private UUID roleId;

    @Id
    @Column(name = "permission_id", nullable = false)
    private UUID permissionId;

    protected RolePermission() {}

    public static RolePermission create() { return new RolePermission(); }

    public UUID getRoleId() { return roleId; }
    public void setRoleId(UUID roleId) { this.roleId = roleId; }
    public UUID getPermissionId() { return permissionId; }
    public void setPermissionId(UUID permissionId) { this.permissionId = permissionId; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof RolePermission x
            && roleId != null && Objects.equals(roleId, x.roleId)
            && permissionId != null && Objects.equals(permissionId, x.permissionId));
    }

    @Override public int hashCode() { return Objects.hash(roleId, permissionId); }

    /** Cle composite (role_id, permission_id). */
    public static class Key implements Serializable {
        private UUID roleId;
        private UUID permissionId;

        public Key() {}

        public Key(UUID roleId, UUID permissionId) {
            this.roleId = roleId;
            this.permissionId = permissionId;
        }

        @Override public boolean equals(Object o) {
            return this == o || (o instanceof Key k
                && Objects.equals(roleId, k.roleId)
                && Objects.equals(permissionId, k.permissionId));
        }

        @Override public int hashCode() { return Objects.hash(roleId, permissionId); }
    }
}
