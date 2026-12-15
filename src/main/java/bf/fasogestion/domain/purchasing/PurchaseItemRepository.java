package bf.fasogestion.domain.purchasing;

import bf.fasogestion.domain.common.DraftLineRepository;
import java.util.List;
import java.util.UUID;

public interface PurchaseItemRepository extends DraftLineRepository<PurchaseItem, UUID> {
    List<PurchaseItem> findByStoreIdAndPurchaseId(UUID storeId, UUID purchaseId);
}
