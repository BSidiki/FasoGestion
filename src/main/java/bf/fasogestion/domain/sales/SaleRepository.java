package bf.fasogestion.domain.sales;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface SaleRepository extends StoreScopedRepository<Sale, UUID> {
    Optional<Sale> findByStoreIdAndSaleNumber(UUID storeId, String saleNumber);
}
