package bf.fasogestion.sales;

import static bf.fasogestion.sales.SaleDtos.*;

import bf.fasogestion.common.DocumentLocks;
import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.common.Money;
import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.DocumentType;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.db.PaymentLine;
import bf.fasogestion.domain.catalog.ProductUnit;
import bf.fasogestion.domain.catalog.ProductUnitRepository;
import bf.fasogestion.domain.org.StoreLocationStockLocation;
import bf.fasogestion.domain.org.StoreLocationStockLocationRepository;
import bf.fasogestion.domain.partner.CustomerRepository;
import bf.fasogestion.domain.sales.Sale;
import bf.fasogestion.domain.sales.SaleItem;
import bf.fasogestion.domain.sales.SaleItemRepository;
import bf.fasogestion.domain.sales.SaleRepository;
import bf.fasogestion.domain.sales.SaleStatus;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.security.LocationAccess;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ventes : brouillon (JPA), encaissement (fn_checkout_sale : validation, sortie de stock au CUMP,
 * reglements, controle du credit au COMMIT), annulation (fn_cancel_sale).
 * <p>
 * Regles du contrat : une operation = une transaction courte (timeout 10 s), sans impression ni appel
 * reseau a l'interieur ; le ticket s'imprime APRES le retour du service, donc apres le COMMIT.
 * Avant chaque appel, le service verifie que la vente est de l'entreprise de l'utilisateur (404 sinon)
 * et que l'utilisateur a acces a sa boutique (403 sinon).
 */
@Service
public class SaleService {

    private final SaleRepository sales;
    private final SaleItemRepository items;
    private final ProductUnitRepository packagings;
    private final CustomerRepository customers;
    private final StoreLocationStockLocationRepository locationDepots;
    private final LocationAccess access;
    private final DocumentLocks locks;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    @PersistenceContext
    private EntityManager em;

    public SaleService(SaleRepository sales, SaleItemRepository items, ProductUnitRepository packagings,
                       CustomerRepository customers, StoreLocationStockLocationRepository locationDepots,
                       LocationAccess access, DocumentLocks locks, FasoGestionSql sql, JdbcClient jdbc) {
        this.sales = sales;
        this.items = items;
        this.packagings = packagings;
        this.customers = customers;
        this.locationDepots = locationDepots;
        this.access = access;
        this.locks = locks;
        this.sql = sql;
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ brouillons

    @Transactional(timeout = 10)
    public SaleView createDraft(CurrentUser user, SaleDraft d) {
        return view(user, newDraft(user, d).getId());
    }

    @Transactional(timeout = 10)
    public SaleView updateDraft(CurrentUser user, UUID saleId, SaleDraft d) {
        locks.lockDraft("sales", user.storeId(), saleId, "Vente");
        Sale s = find(user, saleId);
        access.require(user, s.getStoreLocationId());
        items.deleteAll(items.findByStoreIdAndSaleId(user.storeId(), saleId));
        items.flush();
        applyHeader(user, s, d);
        saveLines(s, prepareLines(user, s, d));
        return view(user, saleId);
    }

    // ------------------------------------------------------------------ encaissement et annulation

    @Transactional(timeout = 10)
    public SaleView checkout(CurrentUser user, UUID saleId, Checkout c) {
        Sale s = find(user, saleId);
        access.require(user, s.getStoreLocationId());
        sql.checkoutSale(saleId, user.userId(), payments(c.payments()), c.cashSessionId());
        return view(user, saleId);
    }

    /** Vente au comptoir : un seul aller-retour, une seule transaction (le numero n'est consomme que si tout passe). */
    @Transactional(timeout = 10)
    public SaleView counterSale(CurrentUser user, CounterSale c) {
        Sale s = newDraft(user, c.sale());
        sql.checkoutSale(s.getId(), user.userId(), payments(c.payments()), c.cashSessionId());
        return view(user, s.getId());
    }

    @Transactional(timeout = 10)
    public SaleView cancel(CurrentUser user, UUID saleId, Cancel c) {
        Sale s = find(user, saleId);
        access.require(user, s.getStoreLocationId());
        sql.cancelSale(saleId, user.userId(), c.reason().trim(), Boolean.TRUE.equals(c.cancelPayments()));
        return view(user, saleId);
    }

    // ------------------------------------------------------------------ lectures

    @Transactional(readOnly = true)
    public SaleView get(CurrentUser user, UUID saleId) {
        Sale s = find(user, saleId);
        access.require(user, s.getStoreLocationId());
        return view(user, saleId);
    }

    /** Liste limitee aux boutiques autorisees de l'utilisateur. */
    @Transactional(readOnly = true)
    public PageResult<SaleSummary> list(CurrentUser user, SaleStatus status, UUID storeLocationId, UUID customerId,
                                        OffsetDateTime from, OffsetDateTime to, int page, int size) {
        List<UUID> allowed = access.allowedLocations(user);
        String where = "\n" + """
                  FROM sales s LEFT JOIN customers c ON c.id = s.customer_id
                 WHERE s.store_id = :store
                   AND (CAST(:status AS text) IS NULL OR s.status = :status)
                   AND (CAST(:loc AS uuid) IS NULL OR s.store_location_id = :loc)
                   AND (CAST(:customer AS uuid) IS NULL OR s.customer_id = :customer)
                   AND (CAST(:from AS timestamptz) IS NULL OR s.sale_date >= :from)
                   AND (CAST(:to AS timestamptz) IS NULL OR s.sale_date < :to)
                   AND (:all OR s.store_location_id = ANY (CAST(:allowed AS uuid[])))""";
        String st = status == null ? null : status.name();
        // tableau PostgreSQL en texte ({id1,id2}) : evite toute expansion de liste par NamedParameterUtils
        String allowedArr = "{" + String.join(",", allowed.stream().map(UUID::toString).toList()) + "}";
        long total = jdbc.sql("SELECT count(*)" + where)
                .param("store", user.storeId()).param("status", st).param("loc", storeLocationId)
                .param("customer", customerId).param("from", from).param("to", to)
                .param("all", allowed.isEmpty()).param("allowed", allowedArr)
                .query(Long.class).single();
        List<SaleSummary> rows = jdbc.sql("""
                SELECT s.id, s.sale_number, s.store_location_id, s.customer_id, c.name, s.sale_date, s.status,
                       s.total_amount, s.amount_paid""" + where
                + " ORDER BY s.sale_date DESC, s.sale_number DESC LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("status", st).param("loc", storeLocationId)
                .param("customer", customerId).param("from", from).param("to", to)
                .param("all", allowed.isEmpty()).param("allowed", allowedArr)
                .param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> new SaleSummary(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getString(5),
                        rs.getObject(6, OffsetDateTime.class), SaleStatus.valueOf(rs.getString(7)),
                        rs.getBigDecimal(8), rs.getBigDecimal(9)))
                .list();
        return PageResult.of(rows, page, size, total);
    }

    // ------------------------------------------------------------------ interne

    private Sale newDraft(CurrentUser user, SaleDraft d) {
        Sale s = Sale.create();
        s.setStoreId(user.storeId());
        s.setCreatedBy(user.userId());
        applyHeader(user, s, d);
        // numero pris le plus tard possible : le verrou de numerotation est tenu jusqu'au COMMIT
        List<SaleItem> lines = prepareLines(user, s, d);
        s.setSaleNumber(sql.nextDocumentNumber(user.storeId(), DocumentType.SALE));
        sales.saveAndFlush(s);
        saveLines(s, lines);
        return s;
    }

    private void applyHeader(CurrentUser user, Sale s, SaleDraft d) {
        access.require(user, d.storeLocationId());
        s.setStoreLocationId(d.storeLocationId());
        s.setStockLocationId(depot(user, d.storeLocationId(), d.stockLocationId()));
        if (d.customerId() != null && !customers.existsByStoreIdAndId(user.storeId(), d.customerId())) {
            throw new InvalidRequestException("Client inconnu");
        }
        s.setCustomerId(d.customerId());
        s.setNotes(d.notes());
        s.setDiscountAmount(Money.orZero(d.discountAmount()));
    }

    /** Depot de sortie : celui demande s'il est rattache a la boutique, sinon le depot par defaut de la boutique. */
    private UUID depot(CurrentUser user, UUID storeLocationId, UUID requested) {
        List<StoreLocationStockLocation> links = locationDepots.findByStoreIdAndStoreLocationId(user.storeId(), storeLocationId);
        if (requested != null) {
            if (links.stream().noneMatch(l -> l.getStockLocationId().equals(requested))) {
                throw new InvalidRequestException("Ce depot n'est pas rattache a la boutique");
            }
            return requested;
        }
        return links.stream()
                .sorted(Comparator.comparing((StoreLocationStockLocation l) -> !l.getIsDefault()))
                .map(StoreLocationStockLocation::getStockLocationId).findFirst()
                .orElseThrow(() -> new InvalidRequestException("Aucun depot rattache a cette boutique"));
    }

    /** Lignes calculees (non enregistrees) ; sous-total et total poses sur l'en-tete (CHECK remise <= sous-total). */
    private List<SaleItem> prepareLines(CurrentUser user, Sale s, SaleDraft d) {
        List<SaleItem> out = new java.util.ArrayList<>();
        BigDecimal subtotal = BigDecimal.ZERO;
        for (SaleLine l : d.lines()) {
            ProductUnit pu = packagings.findByStoreIdAndId(user.storeId(), l.productUnitId())
                    .filter(ProductUnit::getActive)
                    .orElseThrow(() -> new InvalidRequestException("Conditionnement inconnu ou inactif : " + l.productUnitId()));
            BigDecimal price = l.unitPrice() != null ? l.unitPrice() : pu.getSellingPrice();
            BigDecimal disc = Money.orZero(l.discountAmount());
            BigDecimal total = Money.lineTotal(l.quantity(), price, disc);
            SaleItem it = SaleItem.create();
            it.setStoreId(user.storeId());
            it.setProductId(pu.getProductId());
            it.setProductUnitId(pu.getId());
            it.setQuantity(l.quantity());
            it.setUnitPrice(price);
            it.setDiscountAmount(disc);
            it.setLineTotal(total);
            out.add(it);
            subtotal = subtotal.add(total);
        }
        if (s.getDiscountAmount().compareTo(subtotal) > 0) {
            throw new InvalidRequestException("La remise globale depasse le sous-total");
        }
        s.setSubtotal(subtotal);
        s.setTotalAmount(subtotal.subtract(s.getDiscountAmount()));
        return out;
    }

    private void saveLines(Sale s, List<SaleItem> lines) {
        for (SaleItem it : lines) it.setSaleId(s.getId());
        items.saveAll(lines);
        em.flush();
    }

    private static List<PaymentLine> payments(List<Payment> payments) {
        return payments == null ? List.of()
                : payments.stream().map(p -> new PaymentLine(p.method(), p.amount(), p.reference())).toList();
    }

    /** Isolement des entreprises : une vente d'une autre entreprise est traitee comme inexistante. */
    private Sale find(CurrentUser user, UUID saleId) {
        return sales.findByStoreIdAndId(user.storeId(), saleId).orElseThrow(() -> new DocumentNotFoundException("Vente"));
    }

    private SaleView view(CurrentUser user, UUID saleId) {
        em.flush();
        List<SaleLineView> lines = jdbc.sql("""
                SELECT si.id, si.product_id, p.name, si.product_unit_id, u.symbol, si.quantity, si.unit_price,
                       si.discount_amount, si.line_total, si.returned_quantity
                  FROM sale_items si
                  JOIN products p ON p.id = si.product_id
                  JOIN product_units pu ON pu.id = si.product_unit_id
                  JOIN units u ON u.id = pu.unit_id
                 WHERE si.sale_id = ? AND si.store_id = ? ORDER BY p.name, si.id""")
                .params(saleId, user.storeId())
                .query((rs, i) -> new SaleLineView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getObject(4, UUID.class), rs.getString(5), rs.getBigDecimal(6),
                        rs.getBigDecimal(7), rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getBigDecimal(10)))
                .list();
        List<PaymentView> pays = jdbc.sql("""
                SELECT payment_method, amount FROM v_sale_payments_by_method
                 WHERE sale_id = ? AND store_id = ? ORDER BY payment_method""")
                .params(saleId, user.storeId())
                .query((rs, i) -> new PaymentView(rs.getString(1), rs.getBigDecimal(2))).list();
        return jdbc.sql("""
                SELECT s.id, s.sale_number, s.store_location_id, s.stock_location_id, s.customer_id, c.name, s.sale_date,
                       s.status, s.subtotal, s.discount_amount, s.total_amount, s.amount_paid,
                       s.total_amount - s.amount_paid, s.notes, s.created_by, s.validated_by, s.validated_at
                  FROM sales s LEFT JOIN customers c ON c.id = s.customer_id
                 WHERE s.id = ? AND s.store_id = ?""")
                .params(saleId, user.storeId())
                .query((rs, i) -> new SaleView(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getObject(5, UUID.class),
                        rs.getString(6), rs.getObject(7, OffsetDateTime.class), SaleStatus.valueOf(rs.getString(8)),
                        rs.getBigDecimal(9), rs.getBigDecimal(10), rs.getBigDecimal(11), rs.getBigDecimal(12),
                        rs.getBigDecimal(13), rs.getString(14), rs.getObject(15, UUID.class),
                        rs.getObject(16, UUID.class), rs.getObject(17, OffsetDateTime.class), lines, pays))
                .optional().orElseThrow(() -> new DocumentNotFoundException("Vente"));
    }
}
