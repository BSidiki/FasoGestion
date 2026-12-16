package bf.fasogestion.domain.finance;

import bf.fasogestion.domain.common.ReadOnlyStoreScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface CashSessionRepository extends ReadOnlyStoreScopedRepository<CashSession, UUID> {
    Optional<CashSession> findByStoreIdAndCashRegisterIdAndStatus(UUID storeId, UUID cashRegisterId, CashSessionStatus status);
}
