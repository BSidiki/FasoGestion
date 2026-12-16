package bf.fasogestion.domain.catalog;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Table units : lecture seule pour l'application (@Immutable). Ecrite uniquement par les fonctions SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@Immutable
@Table(name = "units")
public class Unit {

    @Id
    @Column(name = "id", nullable = false, insertable = false, updatable = false)
    private UUID id;

    @Column(name = "code", nullable = false, length = 20, insertable = false, updatable = false)
    private String code;

    @Column(name = "name", nullable = false, length = 60, insertable = false, updatable = false)
    private String name;

    @Column(name = "symbol", nullable = false, length = 15, insertable = false, updatable = false)
    private String symbol;

    @Column(name = "active", nullable = false, insertable = false, updatable = false)
    private Boolean active;

    protected Unit() {}

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public String getSymbol() { return symbol; }
    public Boolean getActive() { return active; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof Unit x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return Unit.class.hashCode(); }
}
