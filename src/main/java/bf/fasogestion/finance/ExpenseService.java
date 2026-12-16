package bf.fasogestion.finance;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.db.PaymentMethod;
import bf.fasogestion.domain.finance.ExpenseCategory;
import bf.fasogestion.domain.finance.ExpenseCategoryRepository;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.security.LocationAccess;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Depenses (loyer, electricite, transport...) : creation et annulation par fn_record_expense /
 * fn_cancel_expense (V8), qui ecrivent ensemble la depense, son paiement sortant et, pour les especes,
 * le mouvement de caisse EXPENSE. Categories de depenses gerees ici.
 */
@Service
public class ExpenseService {

    private final ExpenseCategoryRepository categories;
    private final LocationAccess access;
    private final CashChecks cash;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    public ExpenseService(ExpenseCategoryRepository categories, LocationAccess access, CashChecks cash,
                          FasoGestionSql sql, JdbcClient jdbc) {
        this.categories = categories;
        this.access = access;
        this.cash = cash;
        this.sql = sql;
        this.jdbc = jdbc;
    }

    public record CategoryRequest(@NotBlank @Size(max = 40) String code, @NotBlank @Size(max = 120) String name,
                                  Boolean active) {}

    public record CategoryView(UUID id, String code, String name, boolean active) {}

    /** Boutique facultative (depense generale) ; pour les especes, celle de la caisse par defaut. */
    public record ExpenseRequest(@NotNull UUID expenseCategoryId, UUID storeLocationId,
                                 @NotBlank @Size(max = 500) String description, @NotNull @Positive BigDecimal amount,
                                 @NotNull PaymentMethod method, UUID cashSessionId, @Size(max = 120) String reference,
                                 OffsetDateTime expenseDate) {}

    public record CancelExpense(@NotBlank @Size(max = 500) String reason) {}

    public record ExpenseView(UUID id, String number, OffsetDateTime expenseDate, UUID expenseCategoryId,
                              String categoryName, UUID storeLocationId, String description, BigDecimal amount,
                              String method, UUID paymentId, String paymentNumber, String status, UUID createdBy) {}

    // ------------------------------------------------------------------ categories

    @Transactional(readOnly = true)
    public List<CategoryView> categories(CurrentUser user) {
        return categories.findByStoreId(user.storeId(), Sort.by("name")).stream().map(ExpenseService::view).toList();
    }

    @Transactional(timeout = 10)
    public CategoryView createCategory(CurrentUser user, CategoryRequest r) {
        ExpenseCategory c = ExpenseCategory.create();
        c.setStoreId(user.storeId());
        apply(c, r);
        return view(categories.saveAndFlush(c));
    }

    @Transactional(timeout = 10)
    public CategoryView updateCategory(CurrentUser user, UUID id, CategoryRequest r) {
        ExpenseCategory c = categories.findByStoreIdAndId(user.storeId(), id)
                .orElseThrow(() -> new DocumentNotFoundException("Categorie de depense"));
        apply(c, r);
        return view(categories.saveAndFlush(c));
    }

    // ------------------------------------------------------------------ depenses

    @Transactional(timeout = 10)
    public ExpenseView create(CurrentUser user, ExpenseRequest r) {
        if (!categories.existsByStoreIdAndId(user.storeId(), r.expenseCategoryId())) {
            throw new InvalidRequestException("Categorie de depense inconnue");
        }
        if (r.storeLocationId() != null) access.require(user, r.storeLocationId());
        if (r.method() == PaymentMethod.CASH) {
            cash.requireSessionForLocation(user, r.cashSessionId(), r.storeLocationId());
        } else if (r.cashSessionId() != null) {
            throw new InvalidRequestException("Seules les depenses en especes passent par la caisse");
        }
        UUID id = sql.recordExpense(user.storeId(), user.userId(), r.expenseCategoryId(), r.storeLocationId(),
                r.description().trim(), r.amount(), r.method(), r.cashSessionId(),
                r.reference() == null || r.reference().isBlank() ? null : r.reference().trim(), r.expenseDate());
        return get(user, id);
    }

    @Transactional(timeout = 10)
    public ExpenseView cancel(CurrentUser user, UUID expenseId, CancelExpense c) {
        ExpenseView e = get(user, expenseId);
        if (e.storeLocationId() != null) access.require(user, e.storeLocationId());
        sql.cancelExpense(expenseId, user.userId(), c.reason().trim());
        return get(user, expenseId);
    }

    @Transactional(readOnly = true)
    public ExpenseView get(CurrentUser user, UUID expenseId) {
        return jdbc.sql(SELECT + " WHERE e.id = ? AND e.store_id = ?").params(expenseId, user.storeId())
                .query((rs, i) -> row(rs)).optional().orElseThrow(() -> new DocumentNotFoundException("Depense"));
    }

    /** Depenses des boutiques autorisees (et depenses generales sans boutique). */
    @Transactional(readOnly = true)
    public PageResult<ExpenseView> list(CurrentUser user, UUID categoryId, UUID storeLocationId, String status,
                                        OffsetDateTime from, OffsetDateTime to, int page, int size) {
        List<UUID> allowed = access.allowedLocations(user);
        String allowedArr = "{" + allowed.stream().map(UUID::toString).collect(Collectors.joining(",")) + "}";
        String where = "\n" + """
                 WHERE e.store_id = :store
                   AND (CAST(:cat AS uuid) IS NULL OR e.expense_category_id = :cat)
                   AND (CAST(:loc AS uuid) IS NULL OR e.store_location_id = :loc)
                   AND (CAST(:status AS text) IS NULL OR e.status = :status)
                   AND (CAST(:from AS timestamptz) IS NULL OR e.expense_date >= :from)
                   AND (CAST(:to AS timestamptz) IS NULL OR e.expense_date < :to)
                   AND (:all OR e.store_location_id IS NULL OR e.store_location_id = ANY (CAST(:allowed AS uuid[])))""";
        long total = jdbc.sql("SELECT count(*) FROM expenses e" + where)
                .param("store", user.storeId()).param("cat", categoryId).param("loc", storeLocationId)
                .param("status", status).param("from", from).param("to", to)
                .param("all", allowed.isEmpty()).param("allowed", allowedArr).query(Long.class).single();
        List<ExpenseView> rows = jdbc.sql(SELECT + where + " ORDER BY e.expense_date DESC, e.expense_number DESC LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("cat", categoryId).param("loc", storeLocationId)
                .param("status", status).param("from", from).param("to", to)
                .param("all", allowed.isEmpty()).param("allowed", allowedArr)
                .param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> row(rs)).list();
        return PageResult.of(rows, page, size, total);
    }

    // ------------------------------------------------------------------ interne

    private static final String SELECT = """
            SELECT e.id, e.expense_number, e.expense_date, e.expense_category_id, c.name, e.store_location_id,
                   e.description, e.amount, p.payment_method, e.payment_id, p.payment_number, e.status, e.created_by
              FROM expenses e JOIN expense_categories c ON c.id = e.expense_category_id
              LEFT JOIN payments p ON p.id = e.payment_id
            """;

    private static ExpenseView row(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new ExpenseView(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, OffsetDateTime.class),
                rs.getObject(4, UUID.class), rs.getString(5), rs.getObject(6, UUID.class), rs.getString(7),
                rs.getBigDecimal(8), rs.getString(9), rs.getObject(10, UUID.class), rs.getString(11), rs.getString(12),
                rs.getObject(13, UUID.class));
    }

    private static void apply(ExpenseCategory c, CategoryRequest r) {
        c.setCode(r.code().trim().toUpperCase());
        c.setName(r.name().trim());
        c.setActive(r.active() == null || r.active());
    }

    private static CategoryView view(ExpenseCategory c) {
        return new CategoryView(c.getId(), c.getCode(), c.getName(), c.getActive());
    }
}
