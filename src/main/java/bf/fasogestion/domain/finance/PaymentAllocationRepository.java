package bf.fasogestion.domain.finance;

import bf.fasogestion.domain.common.DraftLineRepository;
import java.util.List;
import java.util.UUID;

public interface PaymentAllocationRepository extends DraftLineRepository<PaymentAllocation, UUID> {
    List<PaymentAllocation> findByStoreIdAndPaymentId(UUID storeId, UUID paymentId);
    List<PaymentAllocation> findByStoreIdAndSaleId(UUID storeId, UUID saleId);
    List<PaymentAllocation> findByStoreIdAndPurchaseId(UUID storeId, UUID purchaseId);
}
