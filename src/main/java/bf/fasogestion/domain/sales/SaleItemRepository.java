package bf.fasogestion.domain.sales;

import bf.fasogestion.domain.common.DraftLineRepository;
import java.util.List;
import java.util.UUID;

public interface SaleItemRepository extends DraftLineRepository<SaleItem, UUID> {
    List<SaleItem> findByStoreIdAndSaleId(UUID storeId, UUID saleId);
}
