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
 * Table expenses. Colonnes protegees en insertable=false/updatable=false ; @DynamicUpdate n'envoie que les
 * colonnes modifiees, pour ne jamais ecraser une valeur posee par une fonction SQL.
 * Fichier genere a partir du catalogue PostgreSQL V1..V6, puis maintenu a la main.
 */
@Entity
@DynamicInsert
@DynamicUpdate
@Table(name = "expenses")
public class Expense {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", nullable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "store_location_id")
    private UUID storeLocationId;

    @Column(name = "expense_category_id", nullable = false)
    private UUID expenseCategoryId;

    @Column(name = "expense_number", nullable = false, length = 50)
    private String expenseNumber;

    /** Laisse a NULL : la base pose now() a l'INSERT (@DynamicInsert). Relire l'entite pour la voir. */
    @Column(name = "expense_date", nullable = false)
    private OffsetDateTime expenseDate;

    @Column(name = "description", nullable = false)
    private String description;

    @Column(name = "amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(name = "payment_id")
    private UUID paymentId;

    /** Meme valeur par defaut que la base ('CONFIRMED'). */
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ExpenseStatus status = ExpenseStatus.CONFIRMED;

    @Column(name = "created_by", nullable = false)
    private UUID createdBy;

    protected Expense() {}

    public static Expense create() { return new Expense(); }

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public void setStoreId(UUID storeId) { this.storeId = storeId; }
    public UUID getStoreLocationId() { return storeLocationId; }
    public void setStoreLocationId(UUID storeLocationId) { this.storeLocationId = storeLocationId; }
    public UUID getExpenseCategoryId() { return expenseCategoryId; }
    public void setExpenseCategoryId(UUID expenseCategoryId) { this.expenseCategoryId = expenseCategoryId; }
    public String getExpenseNumber() { return expenseNumber; }
    public void setExpenseNumber(String expenseNumber) { this.expenseNumber = expenseNumber; }
    public OffsetDateTime getExpenseDate() { return expenseDate; }
    public void setExpenseDate(OffsetDateTime expenseDate) { this.expenseDate = expenseDate; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }
    public UUID getPaymentId() { return paymentId; }
    public void setPaymentId(UUID paymentId) { this.paymentId = paymentId; }
    public ExpenseStatus getStatus() { return status; }
    public void setStatus(ExpenseStatus status) { this.status = status; }
    public UUID getCreatedBy() { return createdBy; }
    public void setCreatedBy(UUID createdBy) { this.createdBy = createdBy; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof Expense x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return Expense.class.hashCode(); }
}
