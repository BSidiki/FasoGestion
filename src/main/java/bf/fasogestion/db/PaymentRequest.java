package bf.fasogestion.db;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Parametres de fn_record_payment. Un seul de customer/supplier ; sale ou purchase pour allouer ;
 * cashSession obligatoire pour CASH et interdite sinon (FG004).
 */
public record PaymentRequest(UUID storeId, UUID userId, PaymentDirection direction, PaymentMethod method,
                             BigDecimal amount, UUID customerId, UUID supplierId, UUID saleId,
                             UUID purchaseId, UUID cashSessionId, String reference) {
}
