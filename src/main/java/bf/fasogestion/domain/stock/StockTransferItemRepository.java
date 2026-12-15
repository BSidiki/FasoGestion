package bf.fasogestion.domain.stock;

import bf.fasogestion.domain.common.DraftLineRepository;
import java.util.List;
import java.util.UUID;

public interface StockTransferItemRepository extends DraftLineRepository<StockTransferItem, UUID> {
    List<StockTransferItem> findByStoreIdAndTransferId(UUID storeId, UUID transferId);
}
