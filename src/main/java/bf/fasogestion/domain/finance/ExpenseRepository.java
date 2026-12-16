package bf.fasogestion.domain.finance;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.UUID;

public interface ExpenseRepository extends StoreScopedRepository<Expense, UUID> {
}
