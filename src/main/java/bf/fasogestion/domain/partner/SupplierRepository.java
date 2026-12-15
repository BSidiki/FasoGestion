package bf.fasogestion.domain.partner;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface SupplierRepository extends StoreScopedRepository<Supplier, UUID> {
    Optional<Supplier> findByStoreIdAndCode(UUID storeId, String code);
}
