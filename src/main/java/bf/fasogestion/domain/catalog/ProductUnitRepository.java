package bf.fasogestion.domain.catalog;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.List;
import java.util.UUID;

public interface ProductUnitRepository extends StoreScopedRepository<ProductUnit, UUID> {
    List<ProductUnit> findByStoreIdAndProductId(UUID storeId, UUID productId);
}
