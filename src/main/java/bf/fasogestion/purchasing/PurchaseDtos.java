package bf.fasogestion.purchasing;

import bf.fasogestion.domain.common.DocumentStatus;
import bf.fasogestion.domain.purchasing.PurchaseStatus;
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

public final class PurchaseDtos {
    private PurchaseDtos() {}

    /** Ligne d'achat : quantite en conditionnements ; cout d'un conditionnement (defaut : prix d'achat du conditionnement). */
    public record PurchaseLine(@NotNull UUID productUnitId, @NotNull @Positive BigDecimal quantity,
                               @PositiveOrZero BigDecimal unitCost, @PositiveOrZero BigDecimal discountAmount) {}

    public record PurchaseDraft(@NotNull UUID supplierId, OffsetDateTime purchaseDate,
                                @PositiveOrZero BigDecimal discountAmount, String notes,
                                @NotEmpty @Size(max = 500) List<@Valid PurchaseLine> lines) {}

    public record PurchaseLineView(UUID id, UUID productId, String productName, UUID productUnitId, String unitSymbol,
                                   BigDecimal quantity, BigDecimal unitCost, BigDecimal discountAmount,
                                   BigDecimal lineTotal, BigDecimal receivedQuantity, BigDecimal remainingQuantity) {}

    public record PurchaseView(UUID id, String number, UUID supplierId, String supplierName, OffsetDateTime purchaseDate,
                               PurchaseStatus status, BigDecimal subtotal, BigDecimal discountAmount,
                               BigDecimal totalAmount, BigDecimal amountPaid, String notes, UUID createdBy,
                               OffsetDateTime validatedAt, List<PurchaseLineView> lines,
                               List<ReceiptSummary> receipts) {}

    public record PurchaseSummary(UUID id, String number, UUID supplierId, String supplierName,
                                  OffsetDateTime purchaseDate, PurchaseStatus status, BigDecimal totalAmount,
                                  BigDecimal amountPaid) {}

    public record ReceiptSummary(UUID id, String number, DocumentStatus status, OffsetDateTime receivedAt) {}

    /** Ligne de reception : quantite en conditionnements de la ligne d'achat ; cout par defaut = cout net de la ligne. */
    public record ReceiptLine(@NotNull UUID purchaseItemId, @NotNull @Positive BigDecimal quantityReceived,
                              @PositiveOrZero BigDecimal unitCost) {}

    /**
     * Bon de reception. Sans ligne : tout le reste a recevoir de l'achat. validate=true : le bon est
     * valide dans la meme transaction (entree en stock immediate).
     */
    public record ReceiptDraft(@NotNull UUID stockLocationId, OffsetDateTime receivedAt, String notes,
                               @Size(max = 500) List<@Valid ReceiptLine> lines, Boolean validate) {}

    public record ReceiptLineView(UUID id, UUID purchaseItemId, UUID productId, String productName,
                                  BigDecimal quantityReceived, BigDecimal baseQuantity, BigDecimal unitCost) {}

    public record ReceiptView(UUID id, String number, UUID purchaseId, String purchaseNumber, UUID stockLocationId,
                              OffsetDateTime receivedAt, DocumentStatus status, UUID receivedBy, String notes,
                              OffsetDateTime validatedAt, List<ReceiptLineView> lines) {}
}
