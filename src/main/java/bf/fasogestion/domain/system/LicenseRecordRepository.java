package bf.fasogestion.domain.system;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.List;
import java.util.UUID;

public interface LicenseRecordRepository extends StoreScopedRepository<LicenseRecord, UUID> {
    List<LicenseRecord> findByStoreIdOrderByIssuedAtDesc(UUID storeId);
}
