package bf.fasogestion.sales;

import bf.fasogestion.db.PaymentMethod;
import bf.fasogestion.domain.sales.SaleStatus;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class SaleDtos {
    private SaleDtos() {}

    /** Ligne de vente : quantite en conditionnements ; prix unitaire par defaut = prix de vente du conditionnement. */
    public record SaleLine(@NotNull UUID productUnitId, @NotNull @Positive BigDecimal quantity,
                           @PositiveOrZero BigDecimal unitPrice, @PositiveOrZero BigDecimal discountAmount) {}

    /** Brouillon de vente. Depot par defaut : celui de la boutique (store_location_stock_locations.is_default). */
    public record SaleDraft(@NotNull UUID storeLocationId, UUID stockLocationId, UUID customerId,
                            @PositiveOrZero BigDecimal discountAmount, String notes,
                            @NotEmpty @Size(max = 500) List<@Valid SaleLine> lines) {}

    public record Payment(@NotNull PaymentMethod method, @NotNull @Positive BigDecimal amount,
                          @Size(max = 120) String reference) {}

    /** Encaissement d'un brouillon existant. cashSessionId obligatoire pour les especes. */
    public record Checkout(UUID cashSessionId, @Size(max = 10) List<@Valid Payment> payments) {}

    /** Vente au comptoir en une seule requete et une seule transaction : brouillon + validation + reglements. */
    public record CounterSale(@NotNull @Valid SaleDraft sale, UUID cashSessionId,
                              @Size(max = 10) List<@Valid Payment> payments) {}

    public record Cancel(@NotBlank @Size(max = 500) String reason, Boolean cancelPayments) {}

    public record SaleLineView(UUID id, UUID productId, String productName, UUID productUnitId, String unitSymbol,
                               BigDecimal quantity, BigDecimal unitPrice, BigDecimal discountAmount,
                               BigDecimal lineTotal, BigDecimal returnedQuantity) {}

    public record PaymentView(String method, BigDecimal amount) {}

    public record SaleView(UUID id, String number, UUID storeLocationId, UUID stockLocationId, UUID customerId,
                           String customerName, OffsetDateTime saleDate, SaleStatus status, BigDecimal subtotal,
                           BigDecimal discountAmount, BigDecimal totalAmount, BigDecimal amountPaid,
                           BigDecimal remainingDue, String notes, UUID createdBy, UUID validatedBy,
                           OffsetDateTime validatedAt, List<SaleLineView> lines, List<PaymentView> payments) {}

    public record SaleSummary(UUID id, String number, UUID storeLocationId, UUID customerId, String customerName,
                              OffsetDateTime saleDate, SaleStatus status, BigDecimal totalAmount,
                              BigDecimal amountPaid) {}
}
