package bf.fasogestion.domain.catalog;

import bf.fasogestion.domain.common.GlobalReferenceRepository;
import java.util.Optional;
import java.util.UUID;

public interface UnitRepository extends GlobalReferenceRepository<Unit, UUID> {
    Optional<Unit> findByCode(String code);
}
