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
 * Table expenses : lecture seule pour l'application depuis V8 (@Immutable). Ecrite uniquement par les
 * fonctions SQL (fn_record_expense, fn_cancel_expense).
 */
@Entity
@Immutable
@Table(name = "expenses")
public class Expense {

    @Id
    @Column(name = "id", nullable = false, insertable = false, updatable = false)
    private UUID id;

    @Column(name = "store_id", nullable = false, insertable = false, updatable = false)
    private UUID storeId;

    @Column(name = "store_location_id", insertable = false, updatable = false)
    private UUID storeLocationId;

    @Column(name = "expense_category_id", nullable = false, insertable = false, updatable = false)
    private UUID expenseCategoryId;

    @Column(name = "expense_number", nullable = false, length = 50, insertable = false, updatable = false)
    private String expenseNumber;

    @Column(name = "expense_date", nullable = false, insertable = false, updatable = false)
    private OffsetDateTime expenseDate;

    @Column(name = "description", nullable = false, insertable = false, updatable = false)
    private String description;

    @Column(name = "amount", nullable = false, precision = 15, scale = 2, insertable = false, updatable = false)
    private BigDecimal amount;

    @Column(name = "payment_id", insertable = false, updatable = false)
    private UUID paymentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20, insertable = false, updatable = false)
    private ExpenseStatus status;

    @Column(name = "created_by", nullable = false, insertable = false, updatable = false)
    private UUID createdBy;

    protected Expense() {}

    public UUID getId() { return id; }
    public UUID getStoreId() { return storeId; }
    public UUID getStoreLocationId() { return storeLocationId; }
    public UUID getExpenseCategoryId() { return expenseCategoryId; }
    public String getExpenseNumber() { return expenseNumber; }
    public OffsetDateTime getExpenseDate() { return expenseDate; }
    public String getDescription() { return description; }
    public BigDecimal getAmount() { return amount; }
    public UUID getPaymentId() { return paymentId; }
    public ExpenseStatus getStatus() { return status; }
    public UUID getCreatedBy() { return createdBy; }

    @Override public boolean equals(Object o) {
        return this == o || (o instanceof Expense x && id != null && id.equals(x.id));
    }

    @Override public int hashCode() { return Expense.class.hashCode(); }
}
