package bf.fasogestion.domain.finance;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.Optional;
import java.util.UUID;

public interface CashSessionRepository extends StoreScopedRepository<CashSession, UUID> {
    Optional<CashSession> findByStoreIdAndCashRegisterIdAndStatus(UUID storeId, UUID cashRegisterId, CashSessionStatus status);
}
