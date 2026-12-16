package bf.fasogestion.domain.stock;

import bf.fasogestion.domain.common.ReadOnlyStoreScopedRepository;
import java.util.List;
import java.util.UUID;

public interface StockMovementRepository extends ReadOnlyStoreScopedRepository<StockMovement, UUID> {
    List<StockMovement> findByStoreIdAndStockLocationIdAndProductIdOrderByOccurredAtAsc(UUID storeId, UUID stockLocationId, UUID productId);
    List<StockMovement> findByStoreIdAndSaleItemId(UUID storeId, UUID saleItemId);
}
