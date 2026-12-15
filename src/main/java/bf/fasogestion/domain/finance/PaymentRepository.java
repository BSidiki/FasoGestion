package bf.fasogestion.domain.finance;

import bf.fasogestion.domain.common.StoreScopedRepository;
import java.util.UUID;

public interface PaymentRepository extends StoreScopedRepository<Payment, UUID> {
}
