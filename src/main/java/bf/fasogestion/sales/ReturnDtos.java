package bf.fasogestion.sales;

import bf.fasogestion.db.PaymentMethod;
import bf.fasogestion.domain.common.DocumentStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class ReturnDtos {
    private ReturnDtos() {}

    /**
     * Ligne retournee : quantite dans le conditionnement de la ligne vendue. Avoir par defaut = part
     * du montant net de la ligne (remise globale de la vente deduite) au prorata de la quantite.
     * restock false : article abime, pas de remise en stock.
     */
    public record ReturnLine(@NotNull UUID saleItemId, @NotNull @Positive BigDecimal quantity,
                             @PositiveOrZero BigDecimal refundAmount, Boolean restock,
                             @Size(max = 500) String conditionNote) {}

    /**
     * Remboursement au client a la validation. Montant par defaut : l'avoir du retour, limite a ce que
     * le client a reellement paye en trop (un retour sur une vente a credit diminue d'abord la dette).
     */
    public record Refund(@NotNull PaymentMethod method, UUID cashSessionId, @Size(max = 120) String reference,
                         @Positive BigDecimal amount) {}

    /** Brouillon de retour ; validate true = validation immediate (stock, avoir et remboursement). */
    public record ReturnDraft(@Size(max = 500) String reason, UUID restockStockLocationId,
                              @NotEmpty @Size(max = 500) List<@Valid ReturnLine> lines, Boolean validate,
                              @Valid Refund refund) {}

    public record Validate(@Valid Refund refund) {}

    public record ReturnLineView(UUID id, UUID saleItemId, UUID productId, String productName, String unitSymbol,
                                 BigDecimal quantity, BigDecimal baseQuantity, BigDecimal refundAmount,
                                 boolean restock, String conditionNote) {}

    public record RefundView(UUID paymentId, String paymentNumber, String method, BigDecimal amount) {}

    public record ReturnView(UUID id, String number, UUID saleId, String saleNumber, UUID customerId,
                             String customerName, OffsetDateTime returnedAt, String reason, DocumentStatus status,
                             UUID restockStockLocationId, BigDecimal totalCredit, UUID createdBy, UUID validatedBy,
                             OffsetDateTime validatedAt, BigDecimal saleRemainingDue, List<ReturnLineView> lines,
                             List<RefundView> refunds) {}

    public record ReturnSummary(UUID id, String number, UUID saleId, String saleNumber, String customerName,
                                OffsetDateTime returnedAt, DocumentStatus status, BigDecimal totalCredit) {}
}
