package bf.fasogestion.domain.purchasing;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface PurchaseRepository extends StoreScopedRepository<Purchase, UUID> {
    Optional<Purchase> findByStoreIdAndPurchaseNumber(UUID storeId, String purchaseNumber);
}
