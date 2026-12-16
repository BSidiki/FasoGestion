package bf.fasogestion.domain.org;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Table permissions : lecture seule pour l'application (@Immutable). Ecrite uniquement par les fonctions SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@Immutable
@Table(name = "permissions")
public class Permission {

    @Id
    @Column(name = "id", nullable = false, insertable = false, updatable = false)
    private UUID id;

    @Column(name = "code", nullable = false, length = 80, insertable = false, updatable = false)
    private String code;

    @Column(name = "name", nullable = false, length = 120, insertable = false, updatable = false)
    private String name;

    @Column(name = "description", insertable = false, updatable = false)
    private String description;

    protected Permission() {}

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof Permission x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return Permission.class.hashCode(); }
}
