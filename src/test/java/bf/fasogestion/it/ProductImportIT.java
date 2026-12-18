package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import bf.fasogestion.catalog.importing.SpreadsheetReader;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class ProductImportIT extends AbstractIT {

    @Test
    void modeleExcel_telecharge_etRelu() throws Exception {
        HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(URI.create(url("/api/products/import/template")))
                .header("Authorization", "Bearer " + token(ADMIN)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(r.statusCode()).isEqualTo(200);
        assertThat(r.headers().firstValue("Content-Disposition").orElse("")).contains("modele-produits-fasogestion.xlsx");
        List<List<String>> rows = SpreadsheetReader.read("modele.xlsx", r.body());
        assertThat(rows.getFirst()).startsWith("Nom", "Référence", "Code-barres", "Catégorie", "Unité");
        assertThat(rows.get(1)).startsWith("Riz parfumé 25 kg", "RIZ-25", "6001234567890");

        // le modele tel quel, renvoye : 2 produits a creer, avec stock initial -> depot demande
        Http preview = upload("/api/products/import/preview", ADMIN, "modele.xlsx", r.body(), "");
        assertThat(preview.status()).isEqualTo(200);
        // (« Huile Dinor 1 L » / HUI-1L peut deja exister : CatalogIT partage la base)
        assertThat(preview.body().get("toCreate").asInt() + preview.body().get("skipped").asInt()).isEqualTo(2);
        assertThat(preview.body().get("errors").asInt()).isZero();
        assertThat(preview.body().get("problems").get(0).asString()).contains("dépôt");
        assertThat(preview.body().get("applied").asBoolean()).isFalse();
    }

    @Test
    void csvExcelFrancais_apercuPuisImport_avecCategorieEtStockInitial() throws Exception {
        String csv = """
                Désignation;Référence;Code-barres;Famille;Unité;Prix d'achat;Prix de vente;Stock minimum;Stock initial;Couleur
                Lait Bonnet Rouge 400 g;IMP-LAIT;6001111000017;Imp Laitiers;Unité;1 900;2 250;6;24;blanc
                Savon Imp;IMP-SAV;;Imp Hygiène;pièce;200;250,00;;;
                Farine Imp;;;Cereales;kg;"1.250";1 500 F;;;
                Ligne sans prix;IMP-X;;;;;;;;
                Doublon;IMP-LAIT;;;;;100;;;
                Unité inconnue;IMP-U;;;bidon;10;20;;;
                Code abîmé;IMP-B;6,00111E+12;;;10;20;;;
                """;
        // Excel francais enregistre le CSV en Windows-1252
        byte[] data = csv.getBytes(Charset.forName("windows-1252"));
        Http p = upload("/api/products/import/preview", ADMIN, "produits.csv", data, "&stockLocationId=" + D2);
        assertThat(p.status()).isEqualTo(200);
        JsonNode b = p.body();
        assertThat(b.get("rows").asInt()).isEqualTo(7);
        assertThat(b.get("toCreate").asInt()).isEqualTo(3);
        assertThat(b.get("errors").asInt()).isEqualTo(4);
        assertThat(b.get("ignoredColumns").get(0).asString()).isEqualTo("Couleur");
        assertThat(b.get("newCategories").toString()).contains("Imp Laitiers", "Imp Hygiène").doesNotContain("Cereales");
        JsonNode lines = b.get("lines");
        assertThat(lines.get(0).get("line").asInt()).isEqualTo(2);
        assertThat(dec(lines.get(0).get("sellingPrice"))).isEqualByComparingTo("2250");
        assertThat(dec(lines.get(2).get("purchasePrice"))).isEqualByComparingTo("1250");
        assertThat(lines.get(2).get("unit").asString()).isEqualTo("Kilogramme");
        assertThat(lines.get(3).get("errors").toString()).contains("Prix de vente manquant");
        assertThat(lines.get(4).get("errors").toString()).contains("ligne 2");
        assertThat(lines.get(5).get("errors").toString()).contains("Unité inconnue");
        assertThat(lines.get(6).get("errors").toString()).contains("format Texte");
        // rien n'est enregistre par l'apercu
        assertThat(get("/api/products?q=IMP-LAIT", S1, ADMIN).body().get("total").asLong()).isZero();

        Http done = upload("/api/products/import", ADMIN, "produits.csv", data, "&stockLocationId=" + D2);
        assertThat(done.status()).isEqualTo(200);
        assertThat(done.body().get("applied").asBoolean()).isTrue();
        UUID lait = UUID.fromString(done.body().get("lines").get(0).get("productId").asString());
        Http fiche = get("/api/products/" + lait, S1, ADMIN);
        assertThat(fiche.body().get("barcode").asString()).isEqualTo("6001111000017");
        assertThat(dec(fiche.body().get("minimumStock"))).isEqualByComparingTo("6");
        assertThat(stock(D2, lait)).isEqualByComparingTo("24");
        BigDecimal cump = jdbc.sql("SELECT average_unit_cost FROM stock_balances WHERE stock_location_id = ? AND product_id = ?")
                .params(D2, lait).query(BigDecimal.class).single();
        assertThat(cump).isEqualByComparingTo("1900");
        UUID cat = jdbc.sql("SELECT category_id FROM products WHERE id = ?").param(lait).query(UUID.class).single();
        assertThat(jdbc.sql("SELECT name FROM categories WHERE id = ?").param(cat).query(String.class).single())
                .isEqualTo("Imp Laitiers");
        // categorie existante reprise (insensible aux accents : « Cereales » = « Cereales » du jeu d'essai)
        UUID farine = UUID.fromString(done.body().get("lines").get(2).get("productId").asString());
        assertThat(jdbc.sql("SELECT category_id FROM products WHERE id = ?").param(farine).query(UUID.class).single())
                .isEqualTo(Ids.of("CAT_B"));

        // reimporter le meme fichier ne cree pas de doublons
        Http again = upload("/api/products/import/preview", ADMIN, "produits.csv", data, "&stockLocationId=" + D2);
        assertThat(again.body().get("toCreate").asInt()).isZero();
        assertThat(again.body().get("skipped").asInt()).isEqualTo(3);
    }

    @Test
    void miseAJourDesPrix_existantsReconnus_etHistorises() throws Exception {
        Http c = post("/api/products", S1, ADMIN, js(obj("name", "Imp Thé vert", "reference", "IMP-THE",
                "baseUnitId", unit("UNIT"), "purchasePrice", 400, "sellingPrice", 500)));
        UUID the = id(c);
        String csv = "Nom,Référence,Prix de vente,Prix d'achat\nThé vert (nouveau nom),IMP-THE,600,450\n";
        Http skip = upload("/api/products/import/preview", ADMIN, "maj.csv", csv.getBytes(StandardCharsets.UTF_8), "");
        assertThat(skip.body().get("skipped").asInt()).isEqualTo(1);

        Http upd = upload("/api/products/import", ADMIN, "maj.csv", csv.getBytes(StandardCharsets.UTF_8),
                "&updateExisting=true");
        assertThat(upd.status()).isEqualTo(200);
        assertThat(upd.body().get("toUpdate").asInt()).isEqualTo(1);
        Http fiche = get("/api/products/" + the, S1, ADMIN);
        assertThat(fiche.body().get("name").asString()).isEqualTo("Thé vert (nouveau nom)");
        JsonNode base = fiche.body().get("packagings").get(0);
        assertThat(dec(base.get("sellingPrice"))).isEqualByComparingTo("600");
        Http hist = get("/api/products/" + the + "/packagings/" + base.get("id").asString() + "/prices", S1, ADMIN);
        assertThat(hist.body()).hasSize(2);
    }

    @Test
    void droitsEtLicence() throws Exception {
        byte[] csv = "Nom;Prix de vente;Stock initial\nImp Mil;400;10\n".getBytes(StandardCharsets.UTF_8);
        // vendeur : pas PRODUCT_MANAGE
        assertThat(upload("/api/products/import/preview", VENDEUR_PV2, "a.csv", csv, "").status()).isEqualTo(403);
        // licence expiree : l'import est refuse par la base (FG011), rien n'est cree
        byte[] sansStock = "Nom;Prix de vente\nImp Mil;400\n".getBytes(StandardCharsets.UTF_8);
        Http x = upload("/api/products/import", SX_ADMIN, "a.csv", sansStock, "");
        assertThat(x.status()).isEqualTo(403);
        assertThat(x.body().get("code").asString()).isEqualTo("FG011");
        // stock initial sans depot : import refuse avec un message clair
        Http noDepot = upload("/api/products/import", ADMIN, "a.csv", csv, "");
        assertThat(noDepot.status()).isEqualTo(422);
        assertThat(noDepot.body().get("detail").asString()).contains("dépôt");
        assertThat(get("/api/products?q=Imp Mil".replace(" ", "%20"), S1, ADMIN).body().get("total").asLong()).isZero();
    }

    @Test
    void fichiersRefuses() throws Exception {
        Http xls = upload("/api/products/import/preview", ADMIN, "vieux.xls", new byte[] {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, 0, 0, 0, 0, 0}, "");
        assertThat(xls.status()).isEqualTo(422);
        assertThat(xls.body().get("detail").asString()).contains(".xlsx");
        Http sansColonnes = upload("/api/products/import/preview", ADMIN, "a.csv",
                "Article;Montant\nRiz;100\n".getBytes(StandardCharsets.UTF_8), "");
        assertThat(sansColonnes.status()).isEqualTo(422);
        assertThat(sansColonnes.body().get("detail").asString()).contains("Prix de vente");
    }

    // ------------------------------------------------------------------ envoi multipart

    private String url(String path) {
        return "http://localhost:" + port + path;
    }

    private Http upload(String path, UUID user, String filename, byte[] content, String query) throws Exception {
        String boundary = "----fg" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + filename
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(content);
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        String q = query.isEmpty() ? "" : "?" + query.substring(1);
        HttpRequest req = HttpRequest.newBuilder(URI.create(url(path + q)))
                .header("Authorization", "Bearer " + token(user))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build();
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() >= 400) System.out.println("HTTP " + r.statusCode() + " " + path + " -> " + r.body());
        String b = r.body() == null ? "" : r.body().strip();
        return new Http(r.statusCode(), b.startsWith("{") ? json.readTree(b) : null, r);
    }
}
