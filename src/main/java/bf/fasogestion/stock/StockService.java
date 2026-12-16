package bf.fasogestion.stock;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.domain.catalog.ProductRepository;
import bf.fasogestion.domain.org.StockLocation;
import bf.fasogestion.domain.org.StockLocationRepository;
import bf.fasogestion.domain.stock.StockMovementType;
import bf.fasogestion.security.CurrentUser;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Stock : consultation (soldes et mouvements, en unite de base) et operations hors document :
 * stock initial (fn_stock_initial) et pertes/casse (fn_record_loss). L'application n'ecrit jamais
 * dans stock_balances ni stock_movements (la base le refuse).
 */
@Service
public class StockService {

    private final StockLocationRepository stockLocations;
    private final ProductRepository products;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    public StockService(StockLocationRepository stockLocations, ProductRepository products, FasoGestionSql sql,
                        JdbcClient jdbc) {
        this.stockLocations = stockLocations;
        this.products = products;
        this.sql = sql;
        this.jdbc = jdbc;
    }

    public record BalanceView(UUID productId, String productName, String reference, String baseUnitSymbol,
                              UUID stockLocationId, String stockLocationName, BigDecimal quantityOnHand,
                              BigDecimal averageUnitCost, BigDecimal stockValue, BigDecimal minimumStock,
                              boolean belowMinimum) {}

    public record MovementView(UUID id, OffsetDateTime occurredAt, UUID stockLocationId, UUID productId,
                               StockMovementType type, BigDecimal quantityDelta, BigDecimal unitCost,
                               BigDecimal totalCost, BigDecimal quantityAfter, BigDecimal averageCostAfter,
                               String note, UUID createdBy) {}

    public record LocationView(UUID id, String code, String name, String type, boolean active) {}

    /**
     * Boutique (point de vente) accessible a l'utilisateur, avec son depot par defaut et les depots qui
     * lui sont rattaches : l'ecran de vente en a besoin pour choisir la boutique et le depot.
     */
    public record StoreLocationView(UUID id, String code, String name, String address, String phone,
                                    boolean active, boolean isDefault, UUID defaultStockLocationId,
                                    List<UUID> stockLocationIds) {}

    /** Quantite en unite de base du produit (kg, piece...). */
    public record InitialStock(@NotNull UUID stockLocationId, @NotNull UUID productId,
                               @NotNull @Positive BigDecimal quantity, @NotNull @PositiveOrZero BigDecimal unitCost) {}

    public record Loss(@NotNull UUID stockLocationId, @NotNull UUID productId, @NotNull @Positive BigDecimal quantity,
                       @NotBlank @Size(max = 500) String reason) {}

    @Transactional(readOnly = true)
    public List<LocationView> locations(CurrentUser user) {
        return stockLocations.findByStoreId(user.storeId(), Sort.by("code")).stream()
                .map(l -> new LocationView(l.getId(), l.getCode(), l.getName(), l.getLocationType().name(), l.getActive()))
                .toList();
    }

    /** Boutiques de l'entreprise, limitees a celles de l'utilisateur (user_store_locations, vide = toutes). */
    @Transactional(readOnly = true)
    public List<StoreLocationView> storeLocations(CurrentUser user) {
        return jdbc.sql("\n" + """
                SELECT sl.id, sl.code, sl.name, sl.address, sl.phone, sl.active, sl.is_default,
                       (SELECT l.stock_location_id FROM store_location_stock_locations l
                         WHERE l.store_location_id = sl.id AND l.is_default LIMIT 1) AS default_stock,
                       ARRAY(SELECT l.stock_location_id FROM store_location_stock_locations l
                              WHERE l.store_location_id = sl.id ORDER BY l.is_default DESC) AS stocks
                  FROM store_locations sl
                 WHERE sl.store_id = :store
                   AND (NOT EXISTS (SELECT 1 FROM user_store_locations u WHERE u.store_id = :store AND u.user_id = :user)
                        OR sl.id IN (SELECT u.store_location_id FROM user_store_locations u
                                      WHERE u.store_id = :store AND u.user_id = :user))
                 ORDER BY sl.is_default DESC, sl.code""")
                .param("store", user.storeId()).param("user", user.userId())
                .query((rs, i) -> {
                    java.sql.Array arr = rs.getArray("stocks");
                    List<UUID> stocks = arr == null ? List.of() : List.of((UUID[]) arr.getArray());
                    return new StoreLocationView(rs.getObject("id", UUID.class), rs.getString("code"),
                            rs.getString("name"), rs.getString("address"), rs.getString("phone"),
                            rs.getBoolean("active"), rs.getBoolean("is_default"),
                            rs.getObject("default_stock", UUID.class), stocks);
                })
                .list();
    }

    @Transactional(readOnly = true)
    public PageResult<BalanceView> balances(CurrentUser user, UUID stockLocationId, UUID productId, String q,
                                            boolean belowMinimumOnly, int page, int size) {
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase() + "%";
        String where = "\n" + """
                  FROM stock_balances sb
                  JOIN products p ON p.id = sb.product_id
                  JOIN units u ON u.id = p.base_unit_id
                  JOIN stock_locations sl ON sl.id = sb.stock_location_id
                 WHERE sb.store_id = :store
                   AND (CAST(:loc AS uuid) IS NULL OR sb.stock_location_id = :loc)
                   AND (CAST(:product AS uuid) IS NULL OR sb.product_id = :product)
                   AND (CAST(:like AS text) IS NULL OR lower(p.name) LIKE :like OR lower(p.reference) LIKE :like)
                   AND (NOT :below OR sb.quantity_on_hand <= p.minimum_stock)""";
        long total = jdbc.sql("SELECT count(*)" + where)
                .param("store", user.storeId()).param("loc", stockLocationId).param("product", productId)
                .param("like", like).param("below", belowMinimumOnly).query(Long.class).single();
        List<BalanceView> rows = jdbc.sql("""
                SELECT p.id, p.name, p.reference, u.symbol, sl.id, sl.name, sb.quantity_on_hand, sb.average_unit_cost,
                       round(sb.quantity_on_hand * sb.average_unit_cost, 2), p.minimum_stock,
                       sb.quantity_on_hand <= p.minimum_stock""" + where
                + " ORDER BY lower(p.name), sl.code LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("loc", stockLocationId).param("product", productId)
                .param("like", like).param("below", belowMinimumOnly)
                .param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> new BalanceView(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getObject(5, UUID.class), rs.getString(6), rs.getBigDecimal(7),
                        rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getBigDecimal(10), rs.getBoolean(11)))
                .list();
        return PageResult.of(rows, page, size, total);
    }

    @Transactional(readOnly = true)
    public PageResult<MovementView> movements(CurrentUser user, UUID productId, UUID stockLocationId,
                                              OffsetDateTime from, OffsetDateTime to, int page, int size) {
        String where = "\n" + """
                  FROM stock_movements m
                 WHERE m.store_id = :store
                   AND (CAST(:product AS uuid) IS NULL OR m.product_id = :product)
                   AND (CAST(:loc AS uuid) IS NULL OR m.stock_location_id = :loc)
                   AND (CAST(:from AS timestamptz) IS NULL OR m.occurred_at >= :from)
                   AND (CAST(:to AS timestamptz) IS NULL OR m.occurred_at < :to)""";
        long total = jdbc.sql("SELECT count(*)" + where)
                .param("store", user.storeId()).param("product", productId).param("loc", stockLocationId)
                .param("from", from).param("to", to).query(Long.class).single();
        List<MovementView> rows = jdbc.sql("""
                SELECT m.id, m.occurred_at, m.stock_location_id, m.product_id, m.movement_type, m.quantity_delta,
                       m.unit_cost, m.total_cost, m.quantity_after, m.average_cost_after, m.reference_note, m.created_by"""
                + where + " ORDER BY m.occurred_at DESC, m.id LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("product", productId).param("loc", stockLocationId)
                .param("from", from).param("to", to).param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> new MovementView(rs.getObject(1, UUID.class), rs.getObject(2, OffsetDateTime.class),
                        rs.getObject(3, UUID.class), rs.getObject(4, UUID.class),
                        StockMovementType.valueOf(rs.getString(5)), rs.getBigDecimal(6), rs.getBigDecimal(7),
                        rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getBigDecimal(10), rs.getString(11),
                        rs.getObject(12, UUID.class)))
                .list();
        return PageResult.of(rows, page, size, total);
    }

    @Transactional(timeout = 10)
    public BalanceView initialStock(CurrentUser user, InitialStock r) {
        check(user, r.stockLocationId(), r.productId());
        sql.stockInitial(user.storeId(), r.stockLocationId(), r.productId(), r.quantity(), r.unitCost(), user.userId());
        return balance(user, r.stockLocationId(), r.productId());
    }

    @Transactional(timeout = 10)
    public BalanceView recordLoss(CurrentUser user, Loss r) {
        check(user, r.stockLocationId(), r.productId());
        sql.recordLoss(user.storeId(), r.stockLocationId(), r.productId(), r.quantity(), user.userId(), r.reason().trim());
        return balance(user, r.stockLocationId(), r.productId());
    }

    private void check(CurrentUser user, UUID stockLocationId, UUID productId) {
        if (stockLocations.findByStoreIdAndId(user.storeId(), stockLocationId).filter(StockLocation::getActive).isEmpty()) {
            throw new InvalidRequestException("Depot inconnu ou inactif");
        }
        if (!products.existsByStoreIdAndId(user.storeId(), productId)) {
            throw new InvalidRequestException("Produit inconnu");
        }
    }

    private BalanceView balance(CurrentUser user, UUID stockLocationId, UUID productId) {
        return balances(user, stockLocationId, productId, null, false, 0, 1).items().stream().findFirst()
                .orElseThrow(() -> new IllegalStateException("Solde introuvable apres mouvement"));
    }
}
