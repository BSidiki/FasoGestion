package bf.fasogestion.purchasing;

import static bf.fasogestion.purchasing.PurchaseDtos.*;

import bf.fasogestion.common.DocumentLocks;
import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.common.Money;
import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.DocumentType;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.domain.catalog.ProductUnit;
import bf.fasogestion.domain.catalog.ProductUnitRepository;
import bf.fasogestion.domain.common.DocumentStatus;
import bf.fasogestion.domain.partner.SupplierRepository;
import bf.fasogestion.domain.purchasing.Purchase;
import bf.fasogestion.domain.purchasing.PurchaseItem;
import bf.fasogestion.domain.purchasing.PurchaseItemRepository;
import bf.fasogestion.domain.purchasing.PurchaseRepository;
import bf.fasogestion.domain.purchasing.PurchaseStatus;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Achats fournisseurs : brouillon (JPA) -> confirmation (fn_confirm_purchase) -> receptions
 * (GoodsReceiptService) ; annulation par fn_cancel_purchase. Une operation = une transaction courte.
 */
@Service
public class PurchaseService {

    private final PurchaseRepository purchases;
    private final PurchaseItemRepository items;
    private final ProductUnitRepository packagings;
    private final SupplierRepository suppliers;
    private final DocumentLocks locks;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    @PersistenceContext
    private EntityManager em;

    public PurchaseService(PurchaseRepository purchases, PurchaseItemRepository items, ProductUnitRepository packagings,
                           SupplierRepository suppliers, DocumentLocks locks, FasoGestionSql sql, JdbcClient jdbc) {
        this.purchases = purchases;
        this.items = items;
        this.packagings = packagings;
        this.suppliers = suppliers;
        this.locks = locks;
        this.sql = sql;
        this.jdbc = jdbc;
    }

    @Transactional(timeout = 10)
    public PurchaseView create(CurrentUser user, PurchaseDraft d) {
        requireSupplier(user, d.supplierId());
        Purchase p = Purchase.create();
        p.setStoreId(user.storeId());
        p.setPurchaseNumber(sql.nextDocumentNumber(user.storeId(), DocumentType.PURCHASE));
        p.setCreatedBy(user.userId());
        applyHeader(p, d);
        List<PurchaseItem> lines = prepareLines(user, p, d);
        purchases.saveAndFlush(p);
        saveLines(p, lines);
        return view(user, p.getId());
    }

    @Transactional(timeout = 10)
    public PurchaseView update(CurrentUser user, UUID purchaseId, PurchaseDraft d) {
        locks.lockDraft("purchases", user.storeId(), purchaseId, "Achat");
        requireSupplier(user, d.supplierId());
        Purchase p = find(user, purchaseId);
        items.deleteAll(items.findByStoreIdAndPurchaseId(user.storeId(), purchaseId));
        items.flush();
        applyHeader(p, d);
        saveLines(p, prepareLines(user, p, d));
        return view(user, purchaseId);
    }

    @Transactional(timeout = 10)
    public PurchaseView confirm(CurrentUser user, UUID purchaseId) {
        find(user, purchaseId);
        sql.confirmPurchase(purchaseId, user.userId());
        return view(user, purchaseId);
    }

    @Transactional(timeout = 10)
    public PurchaseView cancel(CurrentUser user, UUID purchaseId) {
        find(user, purchaseId);
        sql.cancelPurchase(purchaseId, user.userId());
        return view(user, purchaseId);
    }

    @Transactional(readOnly = true)
    public PurchaseView get(CurrentUser user, UUID purchaseId) {
        return view(user, purchaseId);
    }

    @Transactional(readOnly = true)
    public PageResult<PurchaseSummary> list(CurrentUser user, PurchaseStatus status, UUID supplierId, int page, int size) {
        String where = "\n" + """
                 WHERE p.store_id = :store AND (CAST(:status AS text) IS NULL OR p.status = :status)
                   AND (CAST(:supplier AS uuid) IS NULL OR p.supplier_id = :supplier)""";
        String st = status == null ? null : status.name();
        long total = jdbc.sql("SELECT count(*) FROM purchases p" + where)
                .param("store", user.storeId()).param("status", st).param("supplier", supplierId)
                .query(Long.class).single();
        List<PurchaseSummary> rows = jdbc.sql("""
                SELECT p.id, p.purchase_number, p.supplier_id, s.name, p.purchase_date, p.status, p.total_amount, p.amount_paid
                  FROM purchases p JOIN suppliers s ON s.id = p.supplier_id""" + where
                + " ORDER BY p.purchase_date DESC, p.purchase_number DESC LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("status", st).param("supplier", supplierId)
                .param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> new PurchaseSummary(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, OffsetDateTime.class),
                        PurchaseStatus.valueOf(rs.getString(6)), rs.getBigDecimal(7), rs.getBigDecimal(8)))
                .list();
        return PageResult.of(rows, page, size, total);
    }

    // ------------------------------------------------------------------ interne

    private void applyHeader(Purchase p, PurchaseDraft d) {
        p.setSupplierId(d.supplierId());
        if (d.purchaseDate() != null) p.setPurchaseDate(d.purchaseDate());
        p.setNotes(d.notes());
        p.setDiscountAmount(Money.orZero(d.discountAmount()));
    }

    /** Lignes calculees (la base verifiera : somme des lignes = sous-total, FG005) ; totaux poses sur l'en-tete. */
    private List<PurchaseItem> prepareLines(CurrentUser user, Purchase p, PurchaseDraft d) {
        List<PurchaseItem> out = new java.util.ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (PurchaseLine l : d.lines()) {
            ProductUnit pu = packagings.findByStoreIdAndId(user.storeId(), l.productUnitId())
                    .filter(ProductUnit::getActive)
                    .orElseThrow(() -> new InvalidRequestException("Conditionnement inconnu ou inactif : " + l.productUnitId()));
            BigDecimal cost = l.unitCost() != null ? l.unitCost() : pu.getPurchasePrice();
            BigDecimal disc = Money.orZero(l.discountAmount());
            BigDecimal total = Money.lineTotal(l.quantity(), cost, disc);
            PurchaseItem it = PurchaseItem.create();
            it.setStoreId(user.storeId());
            it.setProductId(pu.getProductId());
            it.setProductUnitId(pu.getId());
            it.setQuantity(l.quantity());
            it.setUnitCost(cost);
            it.setDiscountAmount(disc);
            it.setLineTotal(total);
            out.add(it);
            subtotal = subtotal.add(total);
        }
        if (p.getDiscountAmount().compareTo(subtotal) > 0) {
            throw new InvalidRequestException("La remise globale depasse le sous-total");
        }
        p.setSubtotal(subtotal);
        p.setTotalAmount(subtotal.subtract(p.getDiscountAmount()));
        return out;
    }

    private void saveLines(Purchase p, List<PurchaseItem> lines) {
        for (PurchaseItem it : lines) it.setPurchaseId(p.getId());
        items.saveAll(lines);
        em.flush();
    }

    private Purchase find(CurrentUser user, UUID id) {
        return purchases.findByStoreIdAndId(user.storeId(), id).orElseThrow(() -> new DocumentNotFoundException("Achat"));
    }

    private void requireSupplier(CurrentUser user, UUID supplierId) {
        if (!suppliers.existsByStoreIdAndId(user.storeId(), supplierId)) {
            throw new InvalidRequestException("Fournisseur inconnu");
        }
    }

    /** Vue relue en SQL : refletee telle que la base l'a laissee (statut, recu, paye). */
    PurchaseView view(CurrentUser user, UUID purchaseId) {
        em.flush();
        List<PurchaseLineView> lines = jdbc.sql("""
                SELECT pi.id, pi.product_id, pr.name, pi.product_unit_id, u.symbol, pi.quantity, pi.unit_cost,
                       pi.discount_amount, pi.line_total, pi.received_quantity, pi.quantity - pi.received_quantity
                  FROM purchase_items pi
                  JOIN products pr ON pr.id = pi.product_id
                  JOIN product_units pu ON pu.id = pi.product_unit_id
                  JOIN units u ON u.id = pu.unit_id
                 WHERE pi.purchase_id = ? AND pi.store_id = ? ORDER BY pr.name, pi.id""")
                .params(purchaseId, user.storeId())
                .query((rs, i) -> new PurchaseLineView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getObject(4, UUID.class), rs.getString(5), rs.getBigDecimal(6),
                        rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getBigDecimal(10),
                        rs.getBigDecimal(11)))
                .list();
        List<ReceiptSummary> receipts = jdbc.sql("""
                SELECT id, receipt_number, status, received_at FROM goods_receipts
                 WHERE purchase_id = ? AND store_id = ? ORDER BY received_at, receipt_number""")
                .params(purchaseId, user.storeId())
                .query((rs, i) -> new ReceiptSummary(rs.getObject(1, UUID.class), rs.getString(2),
                        DocumentStatus.valueOf(rs.getString(3)), rs.getObject(4, OffsetDateTime.class)))
                .list();
        return jdbc.sql("""
                SELECT p.id, p.purchase_number, p.supplier_id, s.name, p.purchase_date, p.status, p.subtotal,
                       p.discount_amount, p.total_amount, p.amount_paid, p.notes, p.created_by, p.validated_at
                  FROM purchases p JOIN suppliers s ON s.id = p.supplier_id
                 WHERE p.id = ? AND p.store_id = ?""")
                .params(purchaseId, user.storeId())
                .query((rs, i) -> new PurchaseView(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, OffsetDateTime.class),
                        PurchaseStatus.valueOf(rs.getString(6)), rs.getBigDecimal(7), rs.getBigDecimal(8),
                        rs.getBigDecimal(9), rs.getBigDecimal(10), rs.getString(11), rs.getObject(12, UUID.class),
                        rs.getObject(13, OffsetDateTime.class), lines, receipts))
                .optional().orElseThrow(() -> new DocumentNotFoundException("Achat"));
    }
}
