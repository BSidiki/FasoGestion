package bf.fasogestion.domain.system;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.List;
import java.util.UUID;

public interface BackupRepository extends StoreScopedRepository<Backup, UUID> {
    List<Backup> findByStoreIdOrderByStartedAtDesc(UUID storeId);
}
