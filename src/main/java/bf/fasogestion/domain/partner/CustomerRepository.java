package bf.fasogestion.domain.partner;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface CustomerRepository extends StoreScopedRepository<Customer, UUID> {
    Optional<Customer> findByStoreIdAndCode(UUID storeId, String code);
}
