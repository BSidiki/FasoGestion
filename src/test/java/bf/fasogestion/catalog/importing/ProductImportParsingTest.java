package bf.fasogestion.catalog.importing;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Lecture des fichiers d'import, sans base de donnees. */
class ProductImportParsingTest {

    @Test
    void csv_guillemets_separateurs_et_bom() {
        String csv = "\uFEFFNom,Prix de vente\r\n\"Savon, gros\",\"1 250\"\r\n\"Dit \"\"spécial\"\"\",300\n";
        List<List<String>> rows = SpreadsheetReader.read("a.csv", csv.getBytes(StandardCharsets.UTF_8));
        assertThat(rows).containsExactly(List.of("Nom", "Prix de vente"), List.of("Savon, gros", "1 250"),
                List.of("Dit \"spécial\"", "300"));
        List<List<String>> tab = SpreadsheetReader.read("a.txt", "Nom\tPrix\nRiz\t10\n".getBytes(StandardCharsets.UTF_8));
        assertThat(tab.get(1)).containsExactly("Riz", "10");
    }

    @Test
    void trop_de_lignes_refuse() {
        StringBuilder sb = new StringBuilder("Nom;Prix de vente\n");
        for (int i = 0; i < SpreadsheetReader.MAX_ROWS; i++) sb.append("P").append(i).append(";1\n");
        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> SpreadsheetReader.read("a.csv", sb.toString().getBytes(StandardCharsets.UTF_8)))
                .hasMessageContaining("Trop de lignes");
    }

    @Test
    void nombres_ecrits_a_la_main() {
        assertThat(ProductImportService.parseNumber("1250")).isEqualByComparingTo("1250");
        assertThat(ProductImportService.parseNumber("1 250")).isEqualByComparingTo("1250");
        assertThat(ProductImportService.parseNumber("1\u00A0250 FCFA")).isEqualByComparingTo("1250");
        assertThat(ProductImportService.parseNumber("1.250")).isEqualByComparingTo("1250");
        assertThat(ProductImportService.parseNumber("12.500.000")).isEqualByComparingTo("12500000");
        assertThat(ProductImportService.parseNumber("0.250")).isEqualByComparingTo("0.25");
        assertThat(ProductImportService.parseNumber("2,5")).isEqualByComparingTo("2.5");
        assertThat(ProductImportService.parseNumber("1.5")).isEqualByComparingTo("1.5");
        assertThat(ProductImportService.parseNumber("1 250,75")).isEqualByComparingTo("1250.75");
        assertThat(ProductImportService.parseNumber("1,250.75")).isEqualByComparingTo("1250.75");
        assertThat(ProductImportService.parseNumber("1.250,75")).isEqualByComparingTo("1250.75");
        assertThat(ProductImportService.parseNumber("1500 F")).isEqualByComparingTo("1500");
        assertThat(ProductImportService.parseNumber("abc")).isNull();
    }

    @Test
    void entetes_reconnus_sans_accents_ni_majuscules() {
        assertThat(ProductImportService.fieldFor("PRIX D'ACHAT")).isEqualTo("purchasePrice");
        assertThat(ProductImportService.fieldFor("Prix de vente")).isEqualTo("sellingPrice");
        assertThat(ProductImportService.fieldFor("Désignation")).isEqualTo("name");
        assertThat(ProductImportService.fieldFor("Code barre")).isEqualTo("barcode");
        assertThat(ProductImportService.fieldFor("Stock minimum")).isEqualTo("minimumStock");
        assertThat(ProductImportService.fieldFor("Qté")).isEqualTo("initialStock");
        assertThat(ProductImportService.fieldFor("Couleur")).isNull();
    }
}
