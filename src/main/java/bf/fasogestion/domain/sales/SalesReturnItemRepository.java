package bf.fasogestion.domain.sales;

import bf.fasogestion.domain.common.DraftLineRepository;
import java.util.List;
import java.util.UUID;

public interface SalesReturnItemRepository extends DraftLineRepository<SalesReturnItem, UUID> {
    List<SalesReturnItem> findByStoreIdAndSalesReturnId(UUID storeId, UUID salesReturnId);
}
