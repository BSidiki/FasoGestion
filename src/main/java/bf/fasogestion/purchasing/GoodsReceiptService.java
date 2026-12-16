package bf.fasogestion.purchasing;

import static bf.fasogestion.purchasing.PurchaseDtos.*;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.db.BusinessRuleException;
import bf.fasogestion.db.DocumentType;
import bf.fasogestion.db.DraftDocumentType;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.db.FgError;
import bf.fasogestion.domain.common.DocumentStatus;
import bf.fasogestion.domain.org.StockLocation;
import bf.fasogestion.domain.org.StockLocationRepository;
import bf.fasogestion.domain.purchasing.GoodsReceipt;
import bf.fasogestion.domain.purchasing.GoodsReceiptItem;
import bf.fasogestion.domain.purchasing.GoodsReceiptItemRepository;
import bf.fasogestion.domain.purchasing.GoodsReceiptRepository;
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
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Receptions d'achat (bons de reception). Le brouillon est ecrit par JPA ; l'entree en stock, le CUMP,
 * le cumul recu et le statut de l'achat sont faits par fn_validate_goods_receipt (FG003 si on recoit
 * plus que le reste a recevoir, FG011 si la licence est expiree).
 */
@Service
public class GoodsReceiptService {

    private static final EnumSet<PurchaseStatus> RECEIVABLE = EnumSet.of(PurchaseStatus.CONFIRMED,
            PurchaseStatus.PARTIALLY_RECEIVED);

    private final GoodsReceiptRepository receipts;
    private final GoodsReceiptItemRepository receiptItems;
    private final PurchaseRepository purchases;
    private final PurchaseItemRepository purchaseItems;
    private final StockLocationRepository stockLocations;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    @PersistenceContext
    private EntityManager em;

    public GoodsReceiptService(GoodsReceiptRepository receipts, GoodsReceiptItemRepository receiptItems,
                               PurchaseRepository purchases, PurchaseItemRepository purchaseItems,
                               StockLocationRepository stockLocations, FasoGestionSql sql, JdbcClient jdbc) {
        this.receipts = receipts;
        this.receiptItems = receiptItems;
        this.purchases = purchases;
        this.purchaseItems = purchaseItems;
        this.stockLocations = stockLocations;
        this.sql = sql;
        this.jdbc = jdbc;
    }

    @Transactional(timeout = 10)
    public ReceiptView create(CurrentUser user, UUID purchaseId, ReceiptDraft d) {
        Purchase p = purchases.findByStoreIdAndId(user.storeId(), purchaseId)
                .orElseThrow(() -> new DocumentNotFoundException("Achat"));
        if (!RECEIVABLE.contains(p.getStatus())) {
            throw new BusinessRuleException(FgError.FG002,
                    "Achat " + p.getPurchaseNumber() + " " + p.getStatus() + " : reception impossible", null, null);
        }
        StockLocation loc = stockLocations.findByStoreIdAndId(user.storeId(), d.stockLocationId())
                .filter(StockLocation::getActive)
                .orElseThrow(() -> new InvalidRequestException("Depot inconnu ou inactif"));

        Map<UUID, PurchaseItem> lines = purchaseItems.findByStoreIdAndPurchaseId(user.storeId(), purchaseId).stream()
                .collect(Collectors.toMap(PurchaseItem::getId, Function.identity()));
        List<ReceiptLine> wanted = d.lines() == null || d.lines().isEmpty() ? remaining(lines.values()) : d.lines();
        if (wanted.isEmpty()) throw new InvalidRequestException("Rien a recevoir : l'achat est entierement recu");

        GoodsReceipt g = GoodsReceipt.create();
        g.setStoreId(user.storeId());
        g.setPurchaseId(purchaseId);
        g.setStockLocationId(loc.getId());
        g.setReceiptNumber(sql.nextDocumentNumber(user.storeId(), DocumentType.GOODS_RECEIPT));
        if (d.receivedAt() != null) g.setReceivedAt(d.receivedAt());
        g.setReceivedBy(user.userId());
        g.setNotes(d.notes());
        receipts.saveAndFlush(g);

        for (ReceiptLine l : wanted) {
            if (!lines.containsKey(l.purchaseItemId())) {
                throw new InvalidRequestException("La ligne " + l.purchaseItemId() + " n'appartient pas a cet achat");
            }
            GoodsReceiptItem it = GoodsReceiptItem.create();
            it.setStoreId(user.storeId());
            it.setGoodsReceiptId(g.getId());
            it.setPurchaseId(purchaseId);
            it.setPurchaseItemId(l.purchaseItemId());
            it.setQuantityReceived(l.quantityReceived());
            it.setUnitCost(l.unitCost());   // NULL : le trigger prend le cout net de la ligne d'achat
            receiptItems.save(it);
        }
        em.flush();
        if (Boolean.TRUE.equals(d.validate())) sql.validateGoodsReceipt(g.getId(), user.userId());
        return view(user, g.getId());
    }

    @Transactional(timeout = 10)
    public ReceiptView validate(CurrentUser user, UUID receiptId) {
        find(user, receiptId);
        sql.validateGoodsReceipt(receiptId, user.userId());
        return view(user, receiptId);
    }

    @Transactional(timeout = 10)
    public ReceiptView cancel(CurrentUser user, UUID receiptId) {
        find(user, receiptId);
        sql.cancelDraftDocument(DraftDocumentType.GOODS_RECEIPT, receiptId, user.userId());
        return view(user, receiptId);
    }

    @Transactional(readOnly = true)
    public ReceiptView get(CurrentUser user, UUID receiptId) {
        return view(user, receiptId);
    }

    private static List<ReceiptLine> remaining(Iterable<PurchaseItem> items) {
        List<ReceiptLine> out = new ArrayList<>();
        for (PurchaseItem pi : items) {
            BigDecimal rest = pi.getQuantity().subtract(pi.getReceivedQuantity());
            if (rest.signum() > 0) out.add(new ReceiptLine(pi.getId(), rest, null));
        }
        return out;
    }

    private GoodsReceipt find(CurrentUser user, UUID id) {
        return receipts.findByStoreIdAndId(user.storeId(), id)
                .orElseThrow(() -> new DocumentNotFoundException("Reception"));
    }

    private ReceiptView view(CurrentUser user, UUID receiptId) {
        em.flush();
        List<ReceiptLineView> lines = jdbc.sql("""
                SELECT gi.id, gi.purchase_item_id, pi.product_id, pr.name, gi.quantity_received, gi.base_quantity, gi.unit_cost
                  FROM goods_receipt_items gi
                  JOIN purchase_items pi ON pi.id = gi.purchase_item_id
                  JOIN products pr ON pr.id = pi.product_id
                 WHERE gi.goods_receipt_id = ? AND gi.store_id = ? ORDER BY pr.name, gi.id""")
                .params(receiptId, user.storeId())
                .query((rs, i) -> new ReceiptLineView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getBigDecimal(5), rs.getBigDecimal(6),
                        rs.getBigDecimal(7)))
                .list();
        return jdbc.sql("""
                SELECT g.id, g.receipt_number, g.purchase_id, p.purchase_number, g.stock_location_id, g.received_at,
                       g.status, g.received_by, g.notes, g.validated_at
                  FROM goods_receipts g JOIN purchases p ON p.id = g.purchase_id
                 WHERE g.id = ? AND g.store_id = ?""")
                .params(receiptId, user.storeId())
                .query((rs, i) -> new ReceiptView(rs.getObject(1, UUID.class), rs.getString(2),
                        rs.getObject(3, UUID.class), rs.getString(4), rs.getObject(5, UUID.class),
                        rs.getObject(6, OffsetDateTime.class), DocumentStatus.valueOf(rs.getString(7)),
                        rs.getObject(8, UUID.class), rs.getString(9), rs.getObject(10, OffsetDateTime.class), lines))
                .optional().orElseThrow(() -> new DocumentNotFoundException("Reception"));
    }
}
