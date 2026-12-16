package bf.fasogestion.domain.catalog;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface ProductRepository extends StoreScopedRepository<Product, UUID> {
    Optional<Product> findByStoreIdAndBarcode(UUID storeId, String barcode);
}
