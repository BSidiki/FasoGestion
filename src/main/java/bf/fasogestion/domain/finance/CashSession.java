package bf.fasogestion.domain.finance;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.annotations.DynamicInsert;
import org.hibernate.annotations.DynamicUpdate;

/**
 * Table cash_sessions. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "cash_sessions")
public class CashSession {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "cash_register_id", nullable = false)
    private UUID cashRegisterId;

    @Column(name = "opened_by", nullable = false)
    private UUID openedBy;

    /** Laisse a NULL : la base pose now() a l'INSERT (@DynamicInsert). Relire l'entite pour la voir. */
    @Column(name = "opened_at", nullable = false)
    private OffsetDateTime openedAt;

    /** Meme valeur par defaut que la base (0). */
    @Column(name = "opening_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal openingAmount = BigDecimal.ZERO;

    @Column(name = "expected_closing_amount", precision = 15, scale = 2)
    private BigDecimal expectedClosingAmount;

    @Column(name = "actual_closing_amount", precision = 15, scale = 2)
    private BigDecimal actualClosingAmount;

    @Column(name = "difference_amount", precision = 15, scale = 2)
    private BigDecimal differenceAmount;

    @Column(name = "closed_by")
    private UUID closedBy;

    @Column(name = "closed_at")
    private OffsetDateTime closedAt;

    /** Meme valeur par defaut que la base ('OPEN'). */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private CashSessionStatus status = CashSessionStatus.OPEN;

    protected CashSession() {}

    public static CashSession create() { return new CashSession(); }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getCashRegisterId() { return cashRegisterId; }
    public void setCashRegisterId(UUID cashRegisterId) { this.cashRegisterId = cashRegisterId; }
    public UUID getOpenedBy() { return openedBy; }
    public void setOpenedBy(UUID openedBy) { this.openedBy = openedBy; }
    public OffsetDateTime getOpenedAt() { return openedAt; }
    public void setOpenedAt(OffsetDateTime openedAt) { this.openedAt = openedAt; }
    public BigDecimal getOpeningAmount() { return openingAmount; }
    public void setOpeningAmount(BigDecimal openingAmount) { this.openingAmount = openingAmount; }
    public BigDecimal getExpectedClosingAmount() { return expectedClosingAmount; }
    public void setExpectedClosingAmount(BigDecimal expectedClosingAmount) { this.expectedClosingAmount = expectedClosingAmount; }
    public BigDecimal getActualClosingAmount() { return actualClosingAmount; }
    public void setActualClosingAmount(BigDecimal actualClosingAmount) { this.actualClosingAmount = actualClosingAmount; }
    public BigDecimal getDifferenceAmount() { return differenceAmount; }
    public void setDifferenceAmount(BigDecimal differenceAmount) { this.differenceAmount = differenceAmount; }
    public UUID getClosedBy() { return closedBy; }
    public void setClosedBy(UUID closedBy) { this.closedBy = closedBy; }
    public OffsetDateTime getClosedAt() { return closedAt; }
    public void setClosedAt(OffsetDateTime closedAt) { this.closedAt = closedAt; }
    public CashSessionStatus getStatus() { return status; }
    public void setStatus(CashSessionStatus status) { this.status = status; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof CashSession x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return CashSession.class.hashCode(); }
}
