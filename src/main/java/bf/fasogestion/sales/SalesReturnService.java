package bf.fasogestion.sales;

import static bf.fasogestion.sales.ReturnDtos.*;

import bf.fasogestion.common.DocumentLocks;
import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.DocumentType;
import bf.fasogestion.db.DraftDocumentType;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.db.PaymentDirection;
import bf.fasogestion.db.PaymentMethod;
import bf.fasogestion.db.PaymentRequest;
import bf.fasogestion.domain.common.DocumentStatus;
import bf.fasogestion.domain.sales.Sale;
import bf.fasogestion.domain.sales.SaleRepository;
import bf.fasogestion.domain.sales.SalesReturn;
import bf.fasogestion.domain.sales.SalesReturnItem;
import bf.fasogestion.domain.sales.SalesReturnItemRepository;
import bf.fasogestion.domain.sales.SalesReturnRepository;
import bf.fasogestion.finance.CashChecks;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.security.LocationAccess;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Retours clients : brouillon (JPA), validation (fn_validate_sales_return : remise en stock au cout fige
 * de la vente, quantites retournables, plafond de l'avoir), remboursement eventuel (fn_record_payment,
 * paiement sortant). Depuis V8, l'avoir d'un retour valide diminue la dette du client.
 */
@Service
public class SalesReturnService {

    /** Marqueur des remboursements dans payments.notes (relie le paiement au retour). */
    static final String REFUND_NOTE = "Remboursement retour ";

    private final SaleRepository sales;
    private final SalesReturnRepository returns;
    private final SalesReturnItemRepository items;
    private final LocationAccess access;
    private final DocumentLocks locks;
    private final CashChecks cash;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    @PersistenceContext
    private EntityManager em;

    public SalesReturnService(SaleRepository sales, SalesReturnRepository returns, SalesReturnItemRepository items,
                              LocationAccess access, DocumentLocks locks, CashChecks cash, FasoGestionSql sql,
                              JdbcClient jdbc) {
        this.sales = sales;
        this.returns = returns;
        this.items = items;
        this.access = access;
        this.locks = locks;
        this.cash = cash;
        this.sql = sql;
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ brouillon et validation

    @Transactional(timeout = 10)
    public ReturnView create(CurrentUser user, UUID saleId, ReturnDraft d) {
        Sale s = sale(user, saleId);
        access.require(user, s.getStoreLocationId());
        SalesReturn r = SalesReturn.create();
        r.setStoreId(user.storeId());
        r.setSaleId(saleId);
        r.setCreatedBy(user.userId());
        applyHeader(user, s, r, d);
        List<SalesReturnItem> lines = prepareLines(user, s, d.lines());
        r.setReturnNumber(sql.nextDocumentNumber(user.storeId(), DocumentType.SALES_RETURN));
        returns.saveAndFlush(r);
        saveLines(r, lines);
        if (Boolean.TRUE.equals(d.validate())) validateAndRefund(user, s, r, d.refund());
        return view(user, r.getId());
    }

    @Transactional(timeout = 10)
    public ReturnView update(CurrentUser user, UUID returnId, ReturnDraft d) {
        locks.lockDraft("sales_returns", user.storeId(), returnId, "Retour");
        SalesReturn r = find(user, returnId);
        Sale s = sale(user, r.getSaleId());
        access.require(user, s.getStoreLocationId());
        items.deleteAll(items.findByStoreIdAndSalesReturnId(user.storeId(), returnId));
        items.flush();
        applyHeader(user, s, r, d);
        saveLines(r, prepareLines(user, s, d.lines()));
        if (Boolean.TRUE.equals(d.validate())) validateAndRefund(user, s, r, d.refund());
        return view(user, returnId);
    }

    @Transactional(timeout = 10)
    public ReturnView validate(CurrentUser user, UUID returnId, Refund refund) {
        SalesReturn r = find(user, returnId);
        Sale s = sale(user, r.getSaleId());
        access.require(user, s.getStoreLocationId());
        validateAndRefund(user, s, r, refund);
        return view(user, returnId);
    }

    @Transactional(timeout = 10)
    public ReturnView cancel(CurrentUser user, UUID returnId) {
        SalesReturn r = find(user, returnId);
        access.require(user, sale(user, r.getSaleId()).getStoreLocationId());
        sql.cancelDraftDocument(DraftDocumentType.SALES_RETURN, returnId, user.userId());
        return view(user, returnId);
    }

    // ------------------------------------------------------------------ lectures

    @Transactional(readOnly = true)
    public ReturnView get(CurrentUser user, UUID returnId) {
        SalesReturn r = find(user, returnId);
        access.require(user, sale(user, r.getSaleId()).getStoreLocationId());
        return view(user, returnId);
    }

    /** Retours des boutiques autorisees de l'utilisateur ; saleId pour ceux d'une vente. */
    @Transactional(readOnly = true)
    public PageResult<ReturnSummary> list(CurrentUser user, UUID saleId, DocumentStatus status, OffsetDateTime from,
                                          OffsetDateTime to, int page, int size) {
        List<UUID> allowed = access.allowedLocations(user);
        String allowedArr = "{" + allowed.stream().map(UUID::toString).collect(Collectors.joining(",")) + "}";
        String where = "\n" + """
                  FROM sales_returns r JOIN sales s ON s.id = r.sale_id LEFT JOIN customers c ON c.id = s.customer_id
                 WHERE r.store_id = :store
                   AND (CAST(:sale AS uuid) IS NULL OR r.sale_id = :sale)
                   AND (CAST(:status AS text) IS NULL OR r.status = :status)
                   AND (CAST(:from AS timestamptz) IS NULL OR r.returned_at >= :from)
                   AND (CAST(:to AS timestamptz) IS NULL OR r.returned_at < :to)
                   AND (:all OR s.store_location_id = ANY (CAST(:allowed AS uuid[])))""";
        String st = status == null ? null : status.name();
        long total = jdbc.sql("SELECT count(*)" + where)
                .param("store", user.storeId()).param("sale", saleId).param("status", st).param("from", from)
                .param("to", to).param("all", allowed.isEmpty()).param("allowed", allowedArr)
                .query(Long.class).single();
        List<ReturnSummary> rows = jdbc.sql("""
                SELECT r.id, r.return_number, r.sale_id, s.sale_number, c.name, r.returned_at, r.status,
                       (SELECT COALESCE(sum(refund_amount), 0) FROM sales_return_items WHERE sales_return_id = r.id)"""
                + where + " ORDER BY r.returned_at DESC, r.return_number DESC LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("sale", saleId).param("status", st).param("from", from)
                .param("to", to).param("all", allowed.isEmpty()).param("allowed", allowedArr)
                .param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> new ReturnSummary(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5),
                        rs.getObject(6, OffsetDateTime.class), DocumentStatus.valueOf(rs.getString(7)),
                        rs.getBigDecimal(8)))
                .list();
        return PageResult.of(rows, page, size, total);
    }

    // ------------------------------------------------------------------ interne

    private void applyHeader(CurrentUser user, Sale s, SalesReturn r, ReturnDraft d) {
        r.setReason(d.reason() == null || d.reason().isBlank() ? null : d.reason().trim());
        UUID loc = d.restockStockLocationId();
        if (loc != null) {
            Boolean linked = jdbc.sql("""
                    SELECT EXISTS (SELECT 1 FROM store_location_stock_locations
                                    WHERE store_id = ? AND store_location_id = ? AND stock_location_id = ?)""")
                    .params(user.storeId(), s.getStoreLocationId(), loc).query(Boolean.class).single();
            if (!linked) throw new InvalidRequestException("Ce depot n'est pas rattache a la boutique de la vente");
        }
        r.setRestockStockLocationId(loc);
    }

    private record SoldLine(BigDecimal quantity, BigDecimal returned, BigDecimal lineTotal, BigDecimal refunded) {}

    /**
     * Lignes calculees. Avoir par defaut : montant net de la ligne (remise globale repartie) au prorata
     * des quantites retournees cumulees, moins ce qui a deja ete credite : la somme des avoirs ne depasse
     * jamais le montant de la ligne, quel que soit le nombre de retours partiels.
     */
    private List<SalesReturnItem> prepareLines(CurrentUser user, Sale s, List<ReturnLine> lines) {
        Map<UUID, SoldLine> sold = new java.util.HashMap<>();
        jdbc.sql("""
                SELECT si.id, si.quantity, si.returned_quantity, si.line_total,
                       (SELECT COALESCE(sum(x.refund_amount), 0) FROM sales_return_items x
                          JOIN sales_returns y ON y.id = x.sales_return_id
                         WHERE x.sale_item_id = si.id AND y.status = 'VALIDATED')
                  FROM sale_items si WHERE si.sale_id = ? AND si.store_id = ?""")
                .params(s.getId(), user.storeId())
                .query((rs, i) -> sold.put(rs.getObject(1, UUID.class), new SoldLine(rs.getBigDecimal(2),
                        rs.getBigDecimal(3), rs.getBigDecimal(4), rs.getBigDecimal(5))))
                .list();
        BigDecimal ratio = s.getSubtotal().signum() == 0 ? BigDecimal.ONE
                : s.getTotalAmount().divide(s.getSubtotal(), 12, RoundingMode.HALF_UP);
        Set<UUID> seen = new HashSet<>();
        List<SalesReturnItem> out = new ArrayList<>();
        for (ReturnLine l : lines) {
            SoldLine sl = sold.get(l.saleItemId());
            if (sl == null) throw new InvalidRequestException("Cette ligne n'appartient pas a la vente : " + l.saleItemId());
            if (!seen.add(l.saleItemId())) throw new InvalidRequestException("Ligne de vente en double dans le retour");
            BigDecimal refund = l.refundAmount();
            if (refund == null) {
                BigDecimal net = sl.lineTotal().multiply(ratio);
                BigDecimal cumul = net.multiply(sl.returned().add(l.quantity()))
                        .divide(sl.quantity(), 2, RoundingMode.HALF_UP);
                refund = cumul.subtract(sl.refunded()).min(sl.lineTotal().subtract(sl.refunded())).max(BigDecimal.ZERO);
            }
            SalesReturnItem it = SalesReturnItem.create();
            it.setStoreId(user.storeId());
            it.setSaleItemId(l.saleItemId());
            it.setQuantity(l.quantity());
            it.setRefundAmount(refund);
            it.setRestock(l.restock() == null ? Boolean.TRUE : l.restock());
            it.setConditionNote(l.conditionNote());
            out.add(it);
        }
        return out;
    }

    private void saveLines(SalesReturn r, List<SalesReturnItem> lines) {
        for (SalesReturnItem it : lines) it.setSalesReturnId(r.getId());
        items.saveAll(lines);
        em.flush();
    }

    /**
     * Validation puis remboursement facultatif, dans la meme transaction. Plafond du remboursement :
     * l'avoir du retour, et pour un client en compte ce qu'il a paye en trop apres l'avoir (son encours
     * devenu negatif) ; un retour sur une vente a credit non payee diminue la dette sans sortie d'argent.
     */
    private void validateAndRefund(CurrentUser user, Sale s, SalesReturn r, Refund refund) {
        sql.validateSalesReturn(r.getId(), user.userId());
        if (refund == null) return;
        BigDecimal credit = jdbc.sql("SELECT COALESCE(sum(refund_amount), 0) FROM sales_return_items WHERE sales_return_id = ?")
                .param(r.getId()).query(BigDecimal.class).single();
        BigDecimal cap = credit;
        if (s.getCustomerId() != null) {
            BigDecimal outstanding = sql.customerOutstanding(s.getCustomerId());
            cap = cap.min(outstanding.negate().max(BigDecimal.ZERO));
        }
        BigDecimal amount = refund.amount() != null ? refund.amount() : cap;
        if (amount.compareTo(cap) > 0) {
            throw new InvalidRequestException("Remboursement de " + amount.toPlainString() + " superieur au montant remboursable "
                    + cap.toPlainString() + " (l'avoir diminue d'abord la dette du client)");
        }
        if (amount.signum() == 0) return;
        if (refund.method() == PaymentMethod.CASH) cash.requireSessionForLocation(user, refund.cashSessionId(), s.getStoreLocationId());
        String number = jdbc.sql("SELECT return_number FROM sales_returns WHERE id = ?").param(r.getId())
                .query(String.class).single();
        UUID pay = sql.recordPayment(new PaymentRequest(user.storeId(), user.userId(), PaymentDirection.OUT,
                refund.method(), amount, s.getCustomerId(), null, null, null,
                refund.method() == PaymentMethod.CASH ? refund.cashSessionId() : null, refund.reference()));
        sql.notePayment(user.storeId(), pay, REFUND_NOTE + number);
    }

    private Sale sale(CurrentUser user, UUID saleId) {
        return sales.findByStoreIdAndId(user.storeId(), saleId).orElseThrow(() -> new DocumentNotFoundException("Vente"));
    }

    private SalesReturn find(CurrentUser user, UUID returnId) {
        return returns.findByStoreIdAndId(user.storeId(), returnId).orElseThrow(() -> new DocumentNotFoundException("Retour"));
    }

    private ReturnView view(CurrentUser user, UUID returnId) {
        em.flush();
        List<ReturnLineView> lines = jdbc.sql("""
                SELECT ri.id, ri.sale_item_id, si.product_id, p.name, u.symbol, ri.quantity, ri.base_quantity,
                       ri.refund_amount, ri.restock, ri.condition_note
                  FROM sales_return_items ri
                  JOIN sale_items si ON si.id = ri.sale_item_id
                  JOIN products p ON p.id = si.product_id
                  JOIN product_units pu ON pu.id = si.product_unit_id
                  JOIN units u ON u.id = pu.unit_id
                 WHERE ri.sales_return_id = ? AND ri.store_id = ? ORDER BY p.name, ri.id""")
                .params(returnId, user.storeId())
                .query((rs, i) -> new ReturnLineView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getString(5), rs.getBigDecimal(6),
                        rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBoolean(9), rs.getString(10)))
                .list();
        List<RefundView> refunds = jdbc.sql("""
                SELECT p.id, p.payment_number, p.payment_method, p.amount
                  FROM payments p JOIN sales_returns r ON r.id = ?
                 WHERE p.store_id = ? AND p.direction = 'OUT' AND p.status = 'CONFIRMED'
                   AND p.notes LIKE '%' || ? || r.return_number || '%' ORDER BY p.payment_date""")
                .params(returnId, user.storeId(), REFUND_NOTE)
                .query((rs, i) -> new RefundView(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getBigDecimal(4)))
                .list();
        return jdbc.sql("""
                SELECT r.id, r.return_number, r.sale_id, s.sale_number, s.customer_id, c.name, r.returned_at, r.reason,
                       r.status, r.restock_stock_location_id,
                       (SELECT COALESCE(sum(refund_amount), 0) FROM sales_return_items WHERE sales_return_id = r.id),
                       r.created_by, r.validated_by, r.validated_at, b.remaining_due
                  FROM sales_returns r
                  JOIN sales s ON s.id = r.sale_id
                  JOIN v_sales_balance b ON b.sale_id = s.id
                  LEFT JOIN customers c ON c.id = s.customer_id
                 WHERE r.id = ? AND r.store_id = ?""")
                .params(returnId, user.storeId())
                .query((rs, i) -> new ReturnView(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, UUID.class), rs.getString(6),
                        rs.getObject(7, OffsetDateTime.class), rs.getString(8), DocumentStatus.valueOf(rs.getString(9)),
                        rs.getObject(10, UUID.class), rs.getBigDecimal(11), rs.getObject(12, UUID.class),
                        rs.getObject(13, UUID.class), rs.getObject(14, OffsetDateTime.class), rs.getBigDecimal(15),
                        lines, refunds))
                .optional().orElseThrow(() -> new DocumentNotFoundException("Retour"));
    }
}
