package bf.fasogestion.domain.system;

import bf.fasogestion.domain.common.GlobalReferenceRepository;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionPlanRepository extends GlobalReferenceRepository<SubscriptionPlan, UUID> {
    Optional<SubscriptionPlan> findByCode(String code);
}
