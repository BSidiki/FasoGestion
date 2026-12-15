package bf.fasogestion.domain.org;

import bf.fasogestion.domain.common.AssociationRepository;
import java.util.List;
import java.util.UUID;

public interface UserStoreLocationRepository extends AssociationRepository<UserStoreLocation, UserStoreLocation.Key> {
    List<UserStoreLocation> findByStoreIdAndUserId(UUID storeId, UUID userId);
}
