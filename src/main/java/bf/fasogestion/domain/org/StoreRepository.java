package bf.fasogestion.domain.org;

import bf.fasogestion.domain.common.TenantRepository;
import java.util.UUID;

public interface StoreRepository extends TenantRepository<Store, UUID> {
    java.util.Optional<Store> findByCode(String code);
}
