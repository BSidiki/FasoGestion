package bf.fasogestion.domain.org;

import bf.fasogestion.domain.common.AssociationRepository;
import java.util.List;
import java.util.UUID;

public interface StoreLocationStockLocationRepository extends AssociationRepository<StoreLocationStockLocation, StoreLocationStockLocation.Key> {
    List<StoreLocationStockLocation> findByStoreIdAndStoreLocationId(UUID storeId, UUID storeLocationId);
}
