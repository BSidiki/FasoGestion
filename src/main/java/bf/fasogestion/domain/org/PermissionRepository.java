package bf.fasogestion.domain.org;

import bf.fasogestion.domain.common.GlobalReferenceRepository;
import java.util.Optional;
import java.util.UUID;

public interface PermissionRepository extends GlobalReferenceRepository<Permission, UUID> {
    Optional<Permission> findByCode(String code);
}
