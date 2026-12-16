package bf.fasogestion.domain.system;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Table subscriptions : lecture seule pour l'application depuis V9 (@Immutable). Ecrite uniquement par
 * fn_activate_license, apres verification de la signature de la cle (LicenseService), ou par l'editeur.
 */
@Entity
@Immutable
@Table(name = "subscriptions")
public class Subscription {

    @Id
    @Column(name = "id", nullable = false, insertable = false, updatable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, insertable = false, updatable = false)
    private UUID storeId;

    @Column(name = "plan_id", nullable = false, insertable = false, updatable = false)
    private UUID planId;

    @Column(name = "license_id", insertable = false, updatable = false)
    private UUID licenseId;

    @Enumerated(EnumType.STRING)
    @Column(name = "billing_period", nullable = false, length = 10, insertable = false, updatable = false)
    private BillingPeriod billingPeriod;

    @Column(name = "starts_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime startsAt;

    @Column(name = "ends_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime endsAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, insertable = false, updatable = false)
    private SubscriptionStatus status;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    protected Subscription() {}

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public UUID getPlanId() { return planId; }
    public UUID getLicenseId() { return licenseId; }
    public BillingPeriod getBillingPeriod() { return billingPeriod; }
    public OffsetDateTime getStartsAt() { return startsAt; }
    public OffsetDateTime getEndsAt() { return endsAt; }
    public SubscriptionStatus getStatus() { return status; }
    public OffsetDateTime getCreatedAt() { return createdAt; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof Subscription x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return Subscription.class.hashCode(); }
}
