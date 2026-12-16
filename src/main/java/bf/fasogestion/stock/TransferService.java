package bf.fasogestion.stock;

import bf.fasogestion.common.DocumentLocks;
import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.DocumentType;
import bf.fasogestion.db.DraftDocumentType;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.domain.common.DocumentStatus;
import bf.fasogestion.domain.stock.StockTransfer;
import bf.fasogestion.domain.stock.StockTransferItem;
import bf.fasogestion.domain.stock.StockTransferItemRepository;
import bf.fasogestion.domain.stock.StockTransferRepository;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.security.LocationAccess;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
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
 * Transferts entre depots : brouillon (JPA), validation (fn_validate_stock_transfer : sortie au CUMP du
 * depot source, entree au meme cout dans le depot destination, verrous dans un ordre global).
 * Quantites en unite de base du produit, comme le reste du stock.
 */
@Service
public class TransferService {

    private final StockTransferRepository transfers;
    private final StockTransferItemRepository items;
    private final LocationAccess access;
    private final DocumentLocks locks;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    @PersistenceContext
    private EntityManager em;

    public TransferService(StockTransferRepository transfers, StockTransferItemRepository items, LocationAccess access,
                           DocumentLocks locks, FasoGestionSql sql, JdbcClient jdbc) {
        this.transfers = transfers;
        this.items = items;
        this.access = access;
        this.locks = locks;
        this.sql = sql;
        this.jdbc = jdbc;
    }

    public record TransferLine(@NotNull UUID productId, @NotNull @Positive BigDecimal quantity) {}

    /** validate true : validation immediate dans la meme transaction. */
    public record TransferDraft(@NotNull UUID sourceStockLocationId, @NotNull UUID destinationStockLocationId,
                                @NotEmpty @Size(max = 500) List<@Valid TransferLine> lines, Boolean validate) {}

    public record TransferLineView(UUID id, UUID productId, String productName, String baseUnitSymbol,
                                   BigDecimal quantity, BigDecimal unitCostSnapshot) {}

    public record TransferView(UUID id, String number, UUID sourceStockLocationId, String sourceName,
                               UUID destinationStockLocationId, String destinationName, DocumentStatus status,
                               OffsetDateTime transferredAt, UUID createdBy, UUID validatedBy,
                               OffsetDateTime validatedAt, List<TransferLineView> lines) {}

    public record TransferSummary(UUID id, String number, String sourceName, String destinationName,
                                  DocumentStatus status, OffsetDateTime transferredAt, int lineCount) {}

    @Transactional(timeout = 10)
    public TransferView create(CurrentUser user, TransferDraft d) {
        StockTransfer t = StockTransfer.create();
        t.setStoreId(user.storeId());
        t.setCreatedBy(user.userId());
        applyHeader(user, t, d);
        List<StockTransferItem> lines = prepareLines(user, d.lines());
        t.setTransferNumber(sql.nextDocumentNumber(user.storeId(), DocumentType.STOCK_TRANSFER));
        transfers.saveAndFlush(t);
        saveLines(t, lines);
        if (Boolean.TRUE.equals(d.validate())) sql.validateStockTransfer(t.getId(), user.userId());
        return view(user, t.getId());
    }

    @Transactional(timeout = 10)
    public TransferView update(CurrentUser user, UUID transferId, TransferDraft d) {
        locks.lockDraft("stock_transfers", user.storeId(), transferId, "Transfert");
        StockTransfer t = find(user, transferId);
        checkAccess(user, t);
        items.deleteAll(items.findByStoreIdAndTransferId(user.storeId(), transferId));
        items.flush();
        applyHeader(user, t, d);
        saveLines(t, prepareLines(user, d.lines()));
        if (Boolean.TRUE.equals(d.validate())) sql.validateStockTransfer(transferId, user.userId());
        return view(user, transferId);
    }

    @Transactional(timeout = 10)
    public TransferView validate(CurrentUser user, UUID transferId) {
        checkAccess(user, find(user, transferId));
        sql.validateStockTransfer(transferId, user.userId());
        return view(user, transferId);
    }

    @Transactional(timeout = 10)
    public TransferView cancel(CurrentUser user, UUID transferId) {
        checkAccess(user, find(user, transferId));
        sql.cancelDraftDocument(DraftDocumentType.STOCK_TRANSFER, transferId, user.userId());
        return view(user, transferId);
    }

    @Transactional(readOnly = true)
    public TransferView get(CurrentUser user, UUID transferId) {
        find(user, transferId);
        return view(user, transferId);
    }

    @Transactional(readOnly = true)
    public PageResult<TransferSummary> list(CurrentUser user, DocumentStatus status, UUID stockLocationId,
                                            OffsetDateTime from, OffsetDateTime to, int page, int size) {
        String where = "\n" + """
                  FROM stock_transfers t
                  JOIN stock_locations s ON s.id = t.source_stock_location_id
                  JOIN stock_locations d ON d.id = t.destination_stock_location_id
                 WHERE t.store_id = :store
                   AND (CAST(:status AS text) IS NULL OR t.status = :status)
                   AND (CAST(:loc AS uuid) IS NULL OR CAST(:loc AS uuid) IN (t.source_stock_location_id, t.destination_stock_location_id))
                   AND (CAST(:from AS timestamptz) IS NULL OR t.transferred_at >= :from)
                   AND (CAST(:to AS timestamptz) IS NULL OR t.transferred_at < :to)""";
        String st = status == null ? null : status.name();
        long total = jdbc.sql("SELECT count(*)" + where)
                .param("store", user.storeId()).param("status", st).param("loc", stockLocationId)
                .param("from", from).param("to", to).query(Long.class).single();
        List<TransferSummary> rows = jdbc.sql("""
                SELECT t.id, t.transfer_number, s.name, d.name, t.status, t.transferred_at,
                       (SELECT count(*) FROM stock_transfer_items WHERE transfer_id = t.id)""" + where
                + " ORDER BY t.transferred_at DESC, t.transfer_number DESC LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("status", st).param("loc", stockLocationId)
                .param("from", from).param("to", to).param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> new TransferSummary(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), DocumentStatus.valueOf(rs.getString(5)), rs.getObject(6, OffsetDateTime.class),
                        rs.getInt(7)))
                .list();
        return PageResult.of(rows, page, size, total);
    }

    // ------------------------------------------------------------------ interne

    private void applyHeader(CurrentUser user, StockTransfer t, TransferDraft d) {
        if (d.sourceStockLocationId().equals(d.destinationStockLocationId())) {
            throw new InvalidRequestException("Le depot source et le depot destination doivent etre differents");
        }
        access.requireDepot(user, d.sourceStockLocationId());
        access.requireDepot(user, d.destinationStockLocationId());
        t.setSourceStockLocationId(d.sourceStockLocationId());
        t.setDestinationStockLocationId(d.destinationStockLocationId());
    }

    private void checkAccess(CurrentUser user, StockTransfer t) {
        access.requireDepot(user, t.getSourceStockLocationId());
        access.requireDepot(user, t.getDestinationStockLocationId());
    }

    private List<StockTransferItem> prepareLines(CurrentUser user, List<TransferLine> lines) {
        Set<UUID> seen = new HashSet<>();
        List<StockTransferItem> out = new ArrayList<>();
        for (TransferLine l : lines) {
            if (!seen.add(l.productId())) throw new InvalidRequestException("Produit en double dans le transfert");
            Boolean tracked = jdbc.sql("SELECT track_stock FROM products WHERE id = ? AND store_id = ?")
                    .params(l.productId(), user.storeId()).query(Boolean.class).optional()
                    .orElseThrow(() -> new InvalidRequestException("Produit inconnu : " + l.productId()));
            if (!tracked) throw new InvalidRequestException("Produit non suivi en stock : " + l.productId());
            StockTransferItem it = StockTransferItem.create();
            it.setStoreId(user.storeId());
            it.setProductId(l.productId());
            it.setQuantity(l.quantity());
            out.add(it);
        }
        return out;
    }

    private void saveLines(StockTransfer t, List<StockTransferItem> lines) {
        for (StockTransferItem it : lines) it.setTransferId(t.getId());
        items.saveAll(lines);
        em.flush();
    }

    private StockTransfer find(CurrentUser user, UUID transferId) {
        return transfers.findByStoreIdAndId(user.storeId(), transferId)
                .orElseThrow(() -> new DocumentNotFoundException("Transfert"));
    }

    private TransferView view(CurrentUser user, UUID transferId) {
        em.flush();
        List<TransferLineView> lines = jdbc.sql("""
                SELECT ti.id, ti.product_id, p.name, u.symbol, ti.quantity, ti.unit_cost_snapshot
                  FROM stock_transfer_items ti JOIN products p ON p.id = ti.product_id JOIN units u ON u.id = p.base_unit_id
                 WHERE ti.transfer_id = ? AND ti.store_id = ? ORDER BY p.name""")
                .params(transferId, user.storeId())
                .query((rs, i) -> new TransferLineView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(6)))
                .list();
        return jdbc.sql("""
                SELECT t.id, t.transfer_number, t.source_stock_location_id, s.name, t.destination_stock_location_id, d.name,
                       t.status, t.transferred_at, t.created_by, t.validated_by, t.validated_at
                  FROM stock_transfers t
                  JOIN stock_locations s ON s.id = t.source_stock_location_id
                  JOIN stock_locations d ON d.id = t.destination_stock_location_id
                 WHERE t.id = ? AND t.store_id = ?""")
                .params(transferId, user.storeId())
                .query((rs, i) -> new TransferView(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, UUID.class), rs.getString(6),
                        DocumentStatus.valueOf(rs.getString(7)), rs.getObject(8, OffsetDateTime.class),
                        rs.getObject(9, UUID.class), rs.getObject(10, UUID.class),
                        rs.getObject(11, OffsetDateTime.class), lines))
                .optional().orElseThrow(() -> new DocumentNotFoundException("Transfert"));
    }
}
