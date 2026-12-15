package bf.fasogestion.domain.stock;

import bf.fasogestion.domain.common.DraftLineRepository;
import java.util.List;
import java.util.UUID;

public interface InventoryCountItemRepository extends DraftLineRepository<InventoryCountItem, UUID> {
    List<InventoryCountItem> findByStoreIdAndInventoryCountId(UUID storeId, UUID inventoryCountId);
}
