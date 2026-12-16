package bf.fasogestion.domain.org;

import bf.fasogestion.domain.common.AssociationRepository;
import java.util.List;
import java.util.UUID;

public interface UserRoleRepository extends AssociationRepository<UserRole, UserRole.Key> {
    List<UserRole> findByStoreIdAndUserId(UUID storeId, UUID userId);
}
