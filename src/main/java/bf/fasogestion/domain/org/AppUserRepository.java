package bf.fasogestion.domain.org;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends StoreScopedRepository<AppUser, UUID> {
    Optional<AppUser> findByStoreIdAndUsername(UUID storeId, String username);
}
