package bf.fasogestion.domain.finance;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.Immutable;

/**
 * Table cash_sessions : lecture seule pour l'application depuis V8 (@Immutable). Ecrite uniquement par les
 * fonctions SQL (fn_open_cash_session, fn_close_cash_session).
 */
@Entity
@Immutable
@Table(name = "cash_sessions")
public class CashSession {

    @Id
    @Column(name = "id", nullable = false, insertable = false, updatable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, insertable = false, updatable = false)
    private UUID storeId;

    @Column(name = "cash_register_id", nullable = false, insertable = false, updatable = false)
    private UUID cashRegisterId;

    @Column(name = "opened_by", nullable = false, insertable = false, updatable = false)
    private UUID openedBy;

    @Column(name = "opened_at", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime openedAt;

    @Column(name = "opening_amount", nullable = false, precision = 15, scale = 2, insertable = false, updatable = false)
    private BigDecimal openingAmount;

    @Column(name = "expected_closing_amount", precision = 15, scale = 2, insertable = false, updatable = false)
    private BigDecimal expectedClosingAmount;

    @Column(name = "actual_closing_amount", precision = 15, scale = 2, insertable = false, updatable = false)
    private BigDecimal actualClosingAmount;

    @Column(name = "difference_amount", precision = 15, scale = 2, insertable = false, updatable = false)
    private BigDecimal differenceAmount;

    @Column(name = "closed_by", insertable = false, updatable = false)
    private UUID closedBy;

    @Column(name = "closed_at", insertable = false, updatable = false)
    private OffsetDateTime closedAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15, insertable = false, updatable = false)
    private CashSessionStatus status;

    protected CashSession() {}

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public UUID getCashRegisterId() { return cashRegisterId; }
    public UUID getOpenedBy() { return openedBy; }
    public OffsetDateTime getOpenedAt() { return openedAt; }
    public BigDecimal getOpeningAmount() { return openingAmount; }
    public BigDecimal getExpectedClosingAmount() { return expectedClosingAmount; }
    public BigDecimal getActualClosingAmount() { return actualClosingAmount; }
    public BigDecimal getDifferenceAmount() { return differenceAmount; }
    public UUID getClosedBy() { return closedBy; }
    public OffsetDateTime getClosedAt() { return closedAt; }
    public CashSessionStatus getStatus() { return status; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof CashSession x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return CashSession.class.hashCode(); }
}
