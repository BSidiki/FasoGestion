package bf.fasogestion.domain.catalog;

import bf.fasogestion.domain.common.AppendOnlyStoreScopedRepository;
import java.util.UUID;

public interface ProductPriceHistoryRepository extends AppendOnlyStoreScopedRepository<ProductPriceHistory, UUID> {
}
