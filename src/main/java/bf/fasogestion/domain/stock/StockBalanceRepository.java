package bf.fasogestion.domain.stock;

import bf.fasogestion.domain.common.ReadOnlyStoreScopedRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface StockBalanceRepository extends ReadOnlyStoreScopedRepository<StockBalance, UUID> {
    Optional<StockBalance> findByStoreIdAndStockLocationIdAndProductId(UUID storeId, UUID stockLocationId, UUID productId);
    List<StockBalance> findByStoreIdAndProductId(UUID storeId, UUID productId);
}
