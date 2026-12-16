package bf.fasogestion.domain.system;

import bf.fasogestion.domain.common.AppendOnlyStoreScopedRepository;
import java.util.List;
import java.util.UUID;

public interface AuditLogRepository extends AppendOnlyStoreScopedRepository<AuditLog, Long> {
    List<AuditLog> findByStoreIdAndEntityNameAndEntityIdOrderByOccurredAtAsc(UUID storeId, String entityName, String entityId);
}
