package bf.fasogestion.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Corps de requete et reponses de l'API catalogue. Montants et quantites en BigDecimal. */
public final class CatalogDtos {
    private CatalogDtos() {}

    /** Nouveau produit : son conditionnement de base (unite de base, facteur 1) est cree avec lui. */
    public record CreateProduct(
            @NotBlank @Size(max = 180) String name,
            @Size(max = 60) String reference,
            @Size(max = 80) String barcode,
            String description,
            UUID categoryId,
            @NotNull UUID baseUnitId,
            @PositiveOrZero BigDecimal minimumStock,
            Boolean trackStock,
            @NotNull @PositiveOrZero BigDecimal purchasePrice,
            @NotNull @PositiveOrZero BigDecimal sellingPrice,
            List<@Valid NewPackaging> packagings) {}

    /** Modification de la fiche (l'unite de base ne change pas ici : V4 l'interdit si des conditionnements existent). */
    public record UpdateProduct(
            @NotBlank @Size(max = 180) String name,
            @Size(max = 60) String reference,
            @Size(max = 80) String barcode,
            String description,
            UUID categoryId,
            @NotNull @PositiveOrZero BigDecimal minimumStock,
            @NotNull Boolean trackStock,
            @NotNull Boolean active) {}

    /** Conditionnement supplementaire : sac de 25 kg = unite BAG, facteur 25. */
    public record NewPackaging(
            @NotNull UUID unitId,
            @NotNull @Positive @DecimalMin("0.000001") BigDecimal conversionFactor,
            @NotNull @PositiveOrZero BigDecimal purchasePrice,
            @NotNull @PositiveOrZero BigDecimal sellingPrice) {}

    /** Changement de prix (historise dans product_price_history) ou desactivation. */
    public record UpdatePackaging(
            @NotNull @PositiveOrZero BigDecimal purchasePrice,
            @NotNull @PositiveOrZero BigDecimal sellingPrice,
            @NotNull Boolean active) {}

    public record PackagingView(UUID id, UUID unitId, String unitCode, String unitSymbol,
                                BigDecimal conversionFactor, boolean baseUnit, BigDecimal purchasePrice,
                                BigDecimal sellingPrice, boolean active) {}

    public record ProductView(UUID id, String name, String reference, String barcode, String description,
                              UUID categoryId, UUID baseUnitId, BigDecimal minimumStock, boolean trackStock,
                              boolean active, BigDecimal quantityOnHand, List<PackagingView> packagings) {}

    /** Ligne de la liste des produits (prix du conditionnement de base, stock tous depots confondus). */
    public record ProductSummary(UUID id, String name, String reference, String barcode, UUID categoryId,
                                 String baseUnitSymbol, BigDecimal sellingPrice, BigDecimal quantityOnHand,
                                 BigDecimal minimumStock, boolean active) {}

    public record PriceChange(java.time.OffsetDateTime effectiveAt, BigDecimal purchasePrice,
                              BigDecimal sellingPrice, UUID changedBy) {}

    public record CreateCategory(@NotBlank @Size(max = 120) String name, @Size(max = 40) String code,
                                 UUID parentId, String description) {}

    public record CategoryView(UUID id, UUID parentId, String code, String name, boolean active) {}

    public record UnitView(UUID id, String code, String name, String symbol) {}
}
