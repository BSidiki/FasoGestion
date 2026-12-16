package bf.fasogestion.finance;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.db.PaymentDirection;
import bf.fasogestion.db.PaymentMethod;
import bf.fasogestion.db.PaymentRequest;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Dettes clients et fournisseurs, reglements et paiements.
 * <ul>
 *   <li>Encours : fn_customer_outstanding / v_customer_balance et v_supplier_balance (V8 : avoirs des
 *       retours, acomptes et remboursements compris).</li>
 *   <li>Reglement d'une dette : un seul paiement (fn_record_payment, sans document), puis allocations
 *       aux ventes ou achats ouverts, les documents demandes d'abord puis les plus anciens. Le reste
 *       eventuel n'est pas alloue : il regle le solde d'ouverture ou devient un acompte.</li>
 *   <li>La fiche du tiers est verrouillee pendant le reglement : deux reglements simultanes du meme
 *       client s'enchainent au lieu de se disputer les memes ventes.</li>
 * </ul>
 */
@Service
public class PaymentService {

    private final CashChecks cash;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    public PaymentService(CashChecks cash, FasoGestionSql sql, JdbcClient jdbc) {
        this.cash = cash;
        this.sql = sql;
        this.jdbc = jdbc;
    }

    /** documentIds : ventes (client) ou achats (fournisseur) a regler en priorite, dans cet ordre. */
    public record Settlement(@NotNull @Positive BigDecimal amount, @NotNull PaymentMethod method, UUID cashSessionId,
                             @Size(max = 120) String reference, @Size(max = 50) List<UUID> documentIds,
                             @Size(max = 500) String notes) {}

    public record CancelPayment(@NotBlank @Size(max = 500) String reason) {}

    public record AllocationView(UUID documentId, String documentNumber, BigDecimal amount) {}

    public record PaymentView(UUID id, String number, OffsetDateTime date, String direction, String method,
                              BigDecimal amount, UUID customerId, String customerName, UUID supplierId,
                              String supplierName, String status, String reference, String notes,
                              BigDecimal allocated, BigDecimal unallocated, List<AllocationView> allocations,
                              BigDecimal partyOutstanding) {}

    public record BalanceRow(UUID id, String code, String name, String phone, BigDecimal creditLimit,
                             BigDecimal outstanding) {}

    public record OpenDocument(UUID id, String number, OffsetDateTime date, BigDecimal total, BigDecimal paid,
                               BigDecimal returnedCredit, BigDecimal due) {}

    public record Statement(UUID id, String name, BigDecimal openingBalance, BigDecimal creditLimit,
                            BigDecimal outstanding, List<OpenDocument> openDocuments, List<PaymentView> lastPayments) {}

    // ------------------------------------------------------------------ encours

    @Transactional(readOnly = true)
    public PageResult<BalanceRow> customerBalances(CurrentUser user, String q, boolean debtorsOnly, int page, int size) {
        return balances(user, "v_customer_balance b JOIN customers c ON c.id = b.customer_id", "c.credit_limit",
                q, debtorsOnly, page, size);
    }

    @Transactional(readOnly = true)
    public PageResult<BalanceRow> supplierBalances(CurrentUser user, String q, boolean creditorsOnly, int page, int size) {
        return balances(user, "v_supplier_balance b JOIN suppliers c ON c.id = b.supplier_id", "NULL::numeric",
                q, creditorsOnly, page, size);
    }

    @Transactional(readOnly = true)
    public Statement customerStatement(CurrentUser user, UUID customerId) {
        Object[] head = jdbc.sql("""
                SELECT c.name, c.opening_balance, c.credit_limit, b.outstanding
                  FROM customers c JOIN v_customer_balance b ON b.customer_id = c.id
                 WHERE c.id = ? AND c.store_id = ?""")
                .params(customerId, user.storeId())
                .query((rs, i) -> new Object[] {rs.getString(1), rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getBigDecimal(4)})
                .optional().orElseThrow(() -> new DocumentNotFoundException("Client"));
        return new Statement(customerId, (String) head[0], (BigDecimal) head[1], (BigDecimal) head[2],
                (BigDecimal) head[3], openSales(user, customerId), lastPayments(user, customerId, null));
    }

    @Transactional(readOnly = true)
    public Statement supplierStatement(CurrentUser user, UUID supplierId) {
        Object[] head = jdbc.sql("""
                SELECT f.name, f.opening_balance, b.outstanding
                  FROM suppliers f JOIN v_supplier_balance b ON b.supplier_id = f.id
                 WHERE f.id = ? AND f.store_id = ?""")
                .params(supplierId, user.storeId())
                .query((rs, i) -> new Object[] {rs.getString(1), rs.getBigDecimal(2), rs.getBigDecimal(3)})
                .optional().orElseThrow(() -> new DocumentNotFoundException("Fournisseur"));
        return new Statement(supplierId, (String) head[0], (BigDecimal) head[1], null, (BigDecimal) head[2],
                openPurchases(user, supplierId), lastPayments(user, null, supplierId));
    }

    // ------------------------------------------------------------------ reglements

    /** Encaissement d'un client : reglement de ses ventes a credit, de son solde d'ouverture, ou acompte. */
    @Transactional(timeout = 10)
    public PaymentView settleCustomer(CurrentUser user, UUID customerId, Settlement s) {
        lockParty(user, "customers", customerId, "Client");
        if (s.method() == PaymentMethod.CASH) cash.requireOpenSession(user, s.cashSessionId());
        UUID pay = sql.recordPayment(new PaymentRequest(user.storeId(), user.userId(), PaymentDirection.IN, s.method(),
                s.amount(), customerId, null, null, null, sessionFor(s), blankToNull(s.reference())));
        if (s.notes() != null && !s.notes().isBlank()) sql.notePayment(user.storeId(), pay, s.notes().trim());
        allocate(user, pay, s.amount(), openSales(user, customerId), s.documentIds(), true);
        return view(user, pay);
    }

    /** Paiement d'un fournisseur : reglement de ses achats, de son solde d'ouverture, ou avance. */
    @Transactional(timeout = 10)
    public PaymentView settleSupplier(CurrentUser user, UUID supplierId, Settlement s) {
        lockParty(user, "suppliers", supplierId, "Fournisseur");
        if (s.method() == PaymentMethod.CASH) cash.requireOpenSession(user, s.cashSessionId());
        UUID pay = sql.recordPayment(new PaymentRequest(user.storeId(), user.userId(), PaymentDirection.OUT, s.method(),
                s.amount(), null, supplierId, null, null, sessionFor(s), blankToNull(s.reference())));
        if (s.notes() != null && !s.notes().isBlank()) sql.notePayment(user.storeId(), pay, s.notes().trim());
        allocate(user, pay, s.amount(), openPurchases(user, supplierId), s.documentIds(), false);
        return view(user, pay);
    }

    /**
     * Annulation : amount_paid des documents est recalcule et les especes sont contre-passees dans leur
     * session (refuse si elle est cloturee, FG002). Un paiement de depense s'annule avec la depense.
     */
    @Transactional(timeout = 10)
    public PaymentView cancel(CurrentUser user, UUID paymentId, CancelPayment c) {
        view(user, paymentId);
        Boolean expense = jdbc.sql("SELECT EXISTS (SELECT 1 FROM expenses WHERE payment_id = ? AND store_id = ?)")
                .params(paymentId, user.storeId()).query(Boolean.class).single();
        if (expense) throw new InvalidRequestException("Paiement d'une depense : annuler la depense");
        sql.cancelPayment(user.storeId(), paymentId, "Annulation : " + c.reason().trim());
        return view(user, paymentId);
    }

    // ------------------------------------------------------------------ lectures

    @Transactional(readOnly = true)
    public PaymentView get(CurrentUser user, UUID paymentId) {
        return view(user, paymentId);
    }

    @Transactional(readOnly = true)
    public PageResult<PaymentView> list(CurrentUser user, UUID customerId, UUID supplierId, PaymentDirection direction,
                                        OffsetDateTime from, OffsetDateTime to, int page, int size) {
        String where = "\n" + """
                  FROM payments p
                 WHERE p.store_id = :store
                   AND (CAST(:customer AS uuid) IS NULL OR p.customer_id = :customer)
                   AND (CAST(:supplier AS uuid) IS NULL OR p.supplier_id = :supplier)
                   AND (CAST(:dir AS text) IS NULL OR p.direction = :dir)
                   AND (CAST(:from AS timestamptz) IS NULL OR p.payment_date >= :from)
                   AND (CAST(:to AS timestamptz) IS NULL OR p.payment_date < :to)""";
        String dir = direction == null ? null : direction.name();
        long total = jdbc.sql("SELECT count(*)" + where)
                .param("store", user.storeId()).param("customer", customerId).param("supplier", supplierId)
                .param("dir", dir).param("from", from).param("to", to).query(Long.class).single();
        List<UUID> ids = jdbc.sql("SELECT p.id" + where + " ORDER BY p.payment_date DESC, p.payment_number DESC LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("customer", customerId).param("supplier", supplierId)
                .param("dir", dir).param("from", from).param("to", to)
                .param("limit", size).param("offset", (long) page * size).query(UUID.class).list();
        return PageResult.of(ids.stream().map(id -> view(user, id, false)).toList(), page, size, total);
    }

    // ------------------------------------------------------------------ interne

    private PageResult<BalanceRow> balances(CurrentUser user, String from, String creditLimit, String q,
                                            boolean positiveOnly, int page, int size) {
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase() + "%";
        String where = "\n  FROM " + from + "\n" + """
                 WHERE b.store_id = :store
                   AND (CAST(:like AS text) IS NULL OR lower(c.name) LIKE :like OR lower(c.code) LIKE :like
                        OR c.phone LIKE :like)
                   AND (NOT :positive OR b.outstanding > 0)""";
        long total = jdbc.sql("SELECT count(*)" + where).param("store", user.storeId()).param("like", like)
                .param("positive", positiveOnly).query(Long.class).single();
        List<BalanceRow> rows = jdbc.sql("SELECT c.id, c.code, c.name, c.phone, " + creditLimit + ", b.outstanding" + where
                        + " ORDER BY b.outstanding DESC, lower(c.name) LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("like", like).param("positive", positiveOnly)
                .param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> new BalanceRow(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(6)))
                .list();
        return PageResult.of(rows, page, size, total);
    }

    /** Ventes validees du client avec un reste a payer apres avoirs, des plus anciennes aux plus recentes. */
    private List<OpenDocument> openSales(CurrentUser user, UUID customerId) {
        return jdbc.sql("""
                SELECT s.id, s.sale_number, s.sale_date, s.total_amount, s.amount_paid, b.returned_credit, b.remaining_due
                  FROM sales s JOIN v_sales_balance b ON b.sale_id = s.id
                 WHERE s.store_id = ? AND s.customer_id = ? AND s.status IN ('VALIDATED','PARTIALLY_RETURNED','RETURNED')
                   AND b.remaining_due > 0
                 ORDER BY s.sale_date, s.sale_number""")
                .params(user.storeId(), customerId)
                .query((rs, i) -> new OpenDocument(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, OffsetDateTime.class), rs.getBigDecimal(4), rs.getBigDecimal(5),
                        rs.getBigDecimal(6), rs.getBigDecimal(7)))
                .list();
    }

    private List<OpenDocument> openPurchases(CurrentUser user, UUID supplierId) {
        return jdbc.sql("""
                SELECT id, purchase_number, purchase_date, total_amount, amount_paid, 0, total_amount - amount_paid
                  FROM purchases
                 WHERE store_id = ? AND supplier_id = ? AND status IN ('CONFIRMED','PARTIALLY_RECEIVED','RECEIVED')
                   AND total_amount > amount_paid
                 ORDER BY purchase_date, purchase_number""")
                .params(user.storeId(), supplierId)
                .query((rs, i) -> new OpenDocument(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, OffsetDateTime.class), rs.getBigDecimal(4), rs.getBigDecimal(5),
                        rs.getBigDecimal(6), rs.getBigDecimal(7)))
                .list();
    }

    private void allocate(CurrentUser user, UUID paymentId, BigDecimal amount, List<OpenDocument> open,
                          List<UUID> priority, boolean sales) {
        Map<UUID, OpenDocument> byId = new LinkedHashMap<>();
        open.forEach(d -> byId.put(d.id(), d));
        List<OpenDocument> order = new ArrayList<>();
        if (priority != null) {
            for (UUID id : priority) {
                OpenDocument d = byId.remove(id);
                if (d == null) throw new InvalidRequestException((sales ? "Vente" : "Achat")
                        + " sans reste a payer ou d'un autre tiers : " + id);
                order.add(d);
            }
        }
        order.addAll(byId.values());
        BigDecimal left = amount;
        for (OpenDocument d : order) {
            if (left.signum() <= 0) break;
            // plafond du trigger : allocations <= total du document
            BigDecimal part = left.min(d.due()).min(d.total().subtract(d.paid()));
            if (part.signum() <= 0) continue;
            sql.allocatePayment(user.storeId(), paymentId, sales ? d.id() : null, sales ? null : d.id(), part);
            left = left.subtract(part);
        }
    }

    private void lockParty(CurrentUser user, String table, UUID id, String what) {
        if (!Set.of("customers", "suppliers").contains(table)) throw new IllegalArgumentException(table);
        jdbc.sql("SELECT id FROM " + table + " WHERE id = ? AND store_id = ? FOR UPDATE")
                .params(id, user.storeId()).query(UUID.class).optional()
                .orElseThrow(() -> new DocumentNotFoundException(what));
    }

    private static UUID sessionFor(Settlement s) {
        return s.method() == PaymentMethod.CASH ? s.cashSessionId() : null;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private List<PaymentView> lastPayments(CurrentUser user, UUID customerId, UUID supplierId) {
        return list(user, customerId, supplierId, null, null, null, 0, 10).items();
    }

    private PaymentView view(CurrentUser user, UUID paymentId) {
        return view(user, paymentId, true);
    }

    private PaymentView view(CurrentUser user, UUID paymentId, boolean withOutstanding) {
        List<AllocationView> allocations = jdbc.sql("""
                SELECT COALESCE(a.sale_id, a.purchase_id), COALESCE(s.sale_number, pu.purchase_number), a.allocated_amount
                  FROM payment_allocations a
                  LEFT JOIN sales s ON s.id = a.sale_id LEFT JOIN purchases pu ON pu.id = a.purchase_id
                 WHERE a.payment_id = ? AND a.store_id = ? ORDER BY 2""")
                .params(paymentId, user.storeId())
                .query((rs, i) -> new AllocationView(rs.getObject(1, UUID.class), rs.getString(2), rs.getBigDecimal(3)))
                .list();
        BigDecimal allocated = allocations.stream().map(AllocationView::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return jdbc.sql("""
                SELECT p.id, p.payment_number, p.payment_date, p.direction, p.payment_method, p.amount, p.customer_id,
                       c.name, p.supplier_id, f.name, p.status, p.external_reference, p.notes,
                       CASE WHEN :full AND p.customer_id IS NOT NULL THEN fn_customer_outstanding(p.customer_id)
                            WHEN :full AND p.supplier_id IS NOT NULL
                            THEN (SELECT outstanding FROM v_supplier_balance WHERE supplier_id = p.supplier_id) END
                  FROM payments p
                  LEFT JOIN customers c ON c.id = p.customer_id LEFT JOIN suppliers f ON f.id = p.supplier_id
                 WHERE p.id = :id AND p.store_id = :store""")
                .param("full", withOutstanding).param("id", paymentId).param("store", user.storeId())
                .query((rs, i) -> new PaymentView(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, OffsetDateTime.class), rs.getString(4), rs.getString(5), rs.getBigDecimal(6),
                        rs.getObject(7, UUID.class), rs.getString(8), rs.getObject(9, UUID.class), rs.getString(10),
                        rs.getString(11), rs.getString(12), rs.getString(13), allocated,
                        rs.getBigDecimal(6).subtract(allocated), allocations, rs.getBigDecimal(14)))
                .optional().orElseThrow(() -> new DocumentNotFoundException("Paiement"));
    }
}
