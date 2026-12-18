package bf.fasogestion.catalog.importing;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** Options et compte rendu de l'import de produits depuis un fichier. */
public final class ImportDtos {
    private ImportDtos() {}

    /** Ce que l'import fera d'une ligne. */
    public enum Action { CREATE, UPDATE, SKIP, ERROR }

    /**
     * @param updateExisting  vrai : un produit deja present (meme reference, code-barres ou nom) est mis a
     *                        jour ; faux : il est laisse tel quel
     * @param createCategories vrai : une categorie inconnue est creee ; faux : la ligne est en erreur
     * @param stockLocationId depot qui recoit la colonne « Stock initial » (obligatoire si elle est remplie)
     */
    public record ImportOptions(boolean updateExisting, boolean createCategories, UUID stockLocationId) {}

    public record ImportLine(int line, Action action, UUID productId, String name, String reference,
                             String barcode, String category, String unit, BigDecimal purchasePrice,
                             BigDecimal sellingPrice, BigDecimal minimumStock, BigDecimal initialStock,
                             List<String> errors, List<String> warnings) {}

    /**
     * Compte rendu. {@code applied} faux = apercu (rien n'a ete enregistre).
     * {@code problems} = raisons qui empechent tout import (colonne obligatoire absente, depot manquant...).
     */
    public record ImportReport(String fileName, boolean applied, int rows, int toCreate, int toUpdate, int skipped,
                               int errors, int withStock, List<String> recognizedColumns,
                               List<String> ignoredColumns, List<String> newCategories, List<String> problems,
                               List<ImportLine> lines) {}
}
