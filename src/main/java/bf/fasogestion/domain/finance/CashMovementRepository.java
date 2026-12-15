package bf.fasogestion.domain.finance;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.List;
import java.util.UUID;

public interface CashMovementRepository extends StoreScopedRepository<CashMovement, UUID> {
    List<CashMovement> findByStoreIdAndCashSessionIdOrderByOccurredAtAsc(UUID storeId, UUID cashSessionId);
}
