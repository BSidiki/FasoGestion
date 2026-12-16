package bf.fasogestion.stock;

import bf.fasogestion.common.DocumentLocks;
import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.DocumentType;
import bf.fasogestion.db.DraftDocumentType;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.domain.common.DocumentStatus;
import bf.fasogestion.domain.stock.InventoryCount;
import bf.fasogestion.domain.stock.InventoryCountItem;
import bf.fasogestion.domain.stock.InventoryCountItemRepository;
import bf.fasogestion.domain.stock.InventoryCountRepository;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.security.LocationAccess;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Inventaires : brouillon de comptage (quantites comptees en unite de base), validation
 * (fn_validate_inventory_count : l'ecart est recalcule sur le stock reel au moment de la validation,
 * pour tenir compte des ventes faites pendant le comptage, puis le stock est ajuste au CUMP courant).
 * Les quantites theoriques du brouillon ne sont qu'indicatives.
 */
@Service
public class InventoryService {

    private final InventoryCountRepository counts;
    private final InventoryCountItemRepository items;
    private final LocationAccess access;
    private final DocumentLocks locks;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    @PersistenceContext
    private EntityManager em;

    public InventoryService(InventoryCountRepository counts, InventoryCountItemRepository items, LocationAccess access,
                            DocumentLocks locks, FasoGestionSql sql, JdbcClient jdbc) {
        this.counts = counts;
        this.items = items;
        this.access = access;
        this.locks = locks;
        this.sql = sql;
        this.jdbc = jdbc;
    }

    public record CountLine(@NotNull UUID productId, @NotNull @PositiveOrZero BigDecimal countedQuantity) {}

    /** validate true : ajustement du stock immediat dans la meme transaction. */
    public record CountDraft(@NotNull UUID stockLocationId, @NotEmpty @Size(max = 5000) List<@Valid CountLine> lines,
                             Boolean validate) {}

    public record CountLineView(UUID id, UUID productId, String productName, String baseUnitSymbol,
                                BigDecimal theoreticalQuantity, BigDecimal countedQuantity,
                                BigDecimal differenceQuantity, BigDecimal unitCostSnapshot, BigDecimal differenceValue) {}

    public record CountView(UUID id, String number, UUID stockLocationId, String stockLocationName,
                            DocumentStatus status, OffsetDateTime countedAt, UUID createdBy, UUID validatedBy,
                            OffsetDateTime validatedAt, BigDecimal totalDifferenceValue, List<CountLineView> lines) {}

    public record CountSummary(UUID id, String number, String stockLocationName, DocumentStatus status,
                               OffsetDateTime countedAt, int lineCount) {}

    @Transactional(timeout = 10)
    public CountView create(CurrentUser user, CountDraft d) {
        access.requireDepot(user, d.stockLocationId());
        InventoryCount c = InventoryCount.create();
        c.setStoreId(user.storeId());
        c.setStockLocationId(d.stockLocationId());
        c.setCreatedBy(user.userId());
        List<InventoryCountItem> lines = prepareLines(user, d);
        c.setCountNumber(sql.nextDocumentNumber(user.storeId(), DocumentType.INVENTORY_COUNT));
        counts.saveAndFlush(c);
        saveLines(c, lines);
        if (Boolean.TRUE.equals(d.validate())) sql.validateInventoryCount(c.getId(), user.userId());
        return view(user, c.getId());
    }

    @Transactional(timeout = 10)
    public CountView update(CurrentUser user, UUID countId, CountDraft d) {
        locks.lockDraft("inventory_counts", user.storeId(), countId, "Inventaire");
        InventoryCount c = find(user, countId);
        access.requireDepot(user, c.getStockLocationId());
        if (!c.getStockLocationId().equals(d.stockLocationId())) {
            throw new InvalidRequestException("Le depot d'un inventaire ne change pas : en creer un autre");
        }
        items.deleteAll(items.findByStoreIdAndInventoryCountId(user.storeId(), countId));
        items.flush();
        saveLines(c, prepareLines(user, d));
        if (Boolean.TRUE.equals(d.validate())) sql.validateInventoryCount(countId, user.userId());
        return view(user, countId);
    }

    @Transactional(timeout = 10)
    public CountView validate(CurrentUser user, UUID countId) {
        access.requireDepot(user, find(user, countId).getStockLocationId());
        sql.validateInventoryCount(countId, user.userId());
        return view(user, countId);
    }

    @Transactional(timeout = 10)
    public CountView cancel(CurrentUser user, UUID countId) {
        access.requireDepot(user, find(user, countId).getStockLocationId());
        sql.cancelDraftDocument(DraftDocumentType.INVENTORY_COUNT, countId, user.userId());
        return view(user, countId);
    }

    @Transactional(readOnly = true)
    public CountView get(CurrentUser user, UUID countId) {
        find(user, countId);
        return view(user, countId);
    }

    @Transactional(readOnly = true)
    public PageResult<CountSummary> list(CurrentUser user, DocumentStatus status, UUID stockLocationId, int page, int size) {
        String where = "\n" + """
                  FROM inventory_counts c JOIN stock_locations l ON l.id = c.stock_location_id
                 WHERE c.store_id = :store
                   AND (CAST(:status AS text) IS NULL OR c.status = :status)
                   AND (CAST(:loc AS uuid) IS NULL OR c.stock_location_id = :loc)""";
        String st = status == null ? null : status.name();
        long total = jdbc.sql("SELECT count(*)" + where)
                .param("store", user.storeId()).param("status", st).param("loc", stockLocationId)
                .query(Long.class).single();
        List<CountSummary> rows = jdbc.sql("""
                SELECT c.id, c.count_number, l.name, c.status, c.counted_at,
                       (SELECT count(*) FROM inventory_count_items WHERE inventory_count_id = c.id)""" + where
                + " ORDER BY c.counted_at DESC, c.count_number DESC LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("status", st).param("loc", stockLocationId)
                .param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> new CountSummary(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        DocumentStatus.valueOf(rs.getString(4)), rs.getObject(5, OffsetDateTime.class), rs.getInt(6)))
                .list();
        return PageResult.of(rows, page, size, total);
    }

    // ------------------------------------------------------------------ interne

    /** Quantite theorique = stock actuel du depot (0 si le produit n'y a jamais ete stocke). */
    private List<InventoryCountItem> prepareLines(CurrentUser user, CountDraft d) {
        Set<UUID> seen = new HashSet<>();
        List<InventoryCountItem> out = new ArrayList<>();
        for (CountLine l : d.lines()) {
            if (!seen.add(l.productId())) throw new InvalidRequestException("Produit en double dans l'inventaire");
            Boolean tracked = jdbc.sql("SELECT track_stock FROM products WHERE id = ? AND store_id = ?")
                    .params(l.productId(), user.storeId()).query(Boolean.class).optional()
                    .orElseThrow(() -> new InvalidRequestException("Produit inconnu : " + l.productId()));
            if (!tracked) throw new InvalidRequestException("Produit non suivi en stock : " + l.productId());
            BigDecimal theoretical = jdbc.sql("""
                    SELECT quantity_on_hand FROM stock_balances WHERE store_id = ? AND stock_location_id = ? AND product_id = ?""")
                    .params(user.storeId(), d.stockLocationId(), l.productId()).query(BigDecimal.class).optional()
                    .orElse(BigDecimal.ZERO);
            InventoryCountItem it = InventoryCountItem.create();
            it.setStoreId(user.storeId());
            it.setProductId(l.productId());
            it.setTheoreticalQuantity(theoretical);
            it.setCountedQuantity(l.countedQuantity());
            it.setDifferenceQuantity(l.countedQuantity().subtract(theoretical));
            out.add(it);
        }
        return out;
    }

    private void saveLines(InventoryCount c, List<InventoryCountItem> lines) {
        for (InventoryCountItem it : lines) it.setInventoryCountId(c.getId());
        items.saveAll(lines);
        em.flush();
    }

    private InventoryCount find(CurrentUser user, UUID countId) {
        return counts.findByStoreIdAndId(user.storeId(), countId)
                .orElseThrow(() -> new DocumentNotFoundException("Inventaire"));
    }

    private CountView view(CurrentUser user, UUID countId) {
        em.flush();
        List<CountLineView> lines = jdbc.sql("""
                SELECT ci.id, ci.product_id, p.name, u.symbol, ci.theoretical_quantity, ci.counted_quantity,
                       ci.difference_quantity, ci.unit_cost_snapshot, round(ci.difference_quantity * ci.unit_cost_snapshot, 2)
                  FROM inventory_count_items ci JOIN products p ON p.id = ci.product_id JOIN units u ON u.id = p.base_unit_id
                 WHERE ci.inventory_count_id = ? AND ci.store_id = ? ORDER BY p.name""")
                .params(countId, user.storeId())
                .query((rs, i) -> new CountLineView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(6), rs.getBigDecimal(7),
                        rs.getBigDecimal(8), rs.getBigDecimal(9)))
                .list();
        BigDecimal totalValue = lines.stream().map(CountLineView::differenceValue).reduce(BigDecimal.ZERO, BigDecimal::add);
        return jdbc.sql("""
                SELECT c.id, c.count_number, c.stock_location_id, l.name, c.status, c.counted_at, c.created_by,
                       c.validated_by, c.validated_at
                  FROM inventory_counts c JOIN stock_locations l ON l.id = c.stock_location_id
                 WHERE c.id = ? AND c.store_id = ?""")
                .params(countId, user.storeId())
                .query((rs, i) -> new CountView(rs.getObject(1, UUID.class), rs.getString(2), rs.getObject(3, UUID.class),
                        rs.getString(4), DocumentStatus.valueOf(rs.getString(5)), rs.getObject(6, OffsetDateTime.class),
                        rs.getObject(7, UUID.class), rs.getObject(8, UUID.class), rs.getObject(9, OffsetDateTime.class),
                        totalValue, lines))
                .optional().orElseThrow(() -> new DocumentNotFoundException("Inventaire"));
    }
}
