package bf.fasogestion.domain.system;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Table subscription_plans : lecture seule pour l'application (@Immutable). Ecrite uniquement par les fonctions SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@Immutable
@Table(name = "subscription_plans")
public class SubscriptionPlan {

    @Id
    @Column(name = "id", nullable = false, insertable = false, updatable = false)
    private UUID id;

    @Column(name = "code", nullable = false, length = 30, insertable = false, updatable = false)
    private String code;

    @Column(name = "name", nullable = false, length = 100, insertable = false, updatable = false)
    private String name;

    @Column(name = "price_monthly", nullable = false, precision = 15, scale = 2, insertable = false, updatable = false)
    private BigDecimal priceMonthly;

    @Column(name = "price_yearly", nullable = false, precision = 15, scale = 2, insertable = false, updatable = false)
    private BigDecimal priceYearly;

    @Column(name = "max_users", insertable = false, updatable = false)
    private Integer maxUsers;

    @Column(name = "max_locations", insertable = false, updatable = false)
    private Integer maxLocations;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "features", nullable = false, insertable = false, updatable = false)
    private String features;

    @Column(name = "active", nullable = false, insertable = false, updatable = false)
    private Boolean active;

    @Column(name = "grace_days", nullable = false, insertable = false, updatable = false)
    private Integer graceDays;

    protected SubscriptionPlan() {}

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public BigDecimal getPriceMonthly() { return priceMonthly; }
    public BigDecimal getPriceYearly() { return priceYearly; }
    public Integer getMaxUsers() { return maxUsers; }
    public Integer getMaxLocations() { return maxLocations; }
    public String getFeatures() { return features; }
    public Boolean getActive() { return active; }
    public Integer getGraceDays() { return graceDays; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof SubscriptionPlan x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return SubscriptionPlan.class.hashCode(); }
}
