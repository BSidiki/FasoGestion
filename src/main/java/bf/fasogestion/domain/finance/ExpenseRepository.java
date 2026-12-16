package bf.fasogestion.domain.finance;

import bf.fasogestion.domain.common.ReadOnlyStoreScopedRepository;
import java.util.UUID;

public interface ExpenseRepository extends ReadOnlyStoreScopedRepository<Expense, UUID> {
}
