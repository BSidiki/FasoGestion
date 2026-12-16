package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CatalogIT extends AbstractIT {

    @Test
    void creerProduitAvecConditionnements_puisChangerUnPrix_historise() throws Exception {
        Http r = post("/api/products", S1, ADMIN, js(obj(
                "name", "Huile Dinor 1 L", "reference", "HUI-1L", "barcode", "6001234500011",
                "categoryId", Ids.of("CAT_B"), "baseUnitId", unit("UNIT"), "minimumStock", 12,
                "purchasePrice", 1000, "sellingPrice", 1250,
                "packagings", List.of(obj("unitId", unit("BOX"), "conversionFactor", 12,
                        "purchasePrice", 11500, "sellingPrice", 14500)))));
        assertThat(r.status()).isEqualTo(201);
        UUID product = id(r);
        assertThat(r.body().get("packagings")).hasSize(2);
        assertThat(r.body().get("packagings").get(0).get("baseUnit").asBoolean()).isTrue();
        UUID carton = UUID.fromString(r.body().get("packagings").get(1).get("id").asString());

        Http price = put("/api/products/" + product + "/packagings/" + carton, S1, ADMIN,
                js(obj("purchasePrice", 11800, "sellingPrice", 15000, "active", true)));
        assertThat(price.status()).isEqualTo(200);
        Http hist = get("/api/products/" + product + "/packagings/" + carton + "/prices", S1, ADMIN);
        assertThat(hist.body()).hasSize(2);
        assertThat(dec(hist.body().get(0).get("sellingPrice"))).isEqualByComparingTo("15000");

        Http scan = get("/api/products/barcode/6001234500011", S1, VENDEUR_PV2);
        assertThat(scan.status()).isEqualTo(200);
        assertThat(id(scan)).isEqualTo(product);

        Http list = get("/api/products?q=dinor", S1, VENDEUR_PV2);
        assertThat(list.body().get("total").asLong()).isEqualTo(1);
        assertThat(dec(list.body().get("items").get(0).get("sellingPrice"))).isEqualByComparingTo("1250");
    }

    @Test
    void doublonDeCodeBarres_409_etAutreEntreprise_404() throws Exception {
        String body = js(obj("name", "Savon", "barcode", "6009999000001", "baseUnitId", unit("UNIT"),
                "purchasePrice", 200, "sellingPrice", 250));
        assertThat(post("/api/products", S1, ADMIN, body).status()).isEqualTo(201);
        Http dup = post("/api/products", S1, ADMIN, body);
        assertThat(dup.status()).isEqualTo(409);
        assertThat(dup.body().get("code").asString()).isEqualTo("TECH_DUPLICATE");
        // le riz de SX n'existe pas pour S1
        assertThat(get("/api/products/" + Ids.of("SX_riz"), S1, ADMIN).status()).isEqualTo(404);
    }

    @Test
    void licenceExpiree_catalogueBloque_FG011() throws Exception {
        Http r = post("/api/products", SX, SX_ADMIN, js(obj("name", "Mil", "baseUnitId", unit("KG"),
                "purchasePrice", 300, "sellingPrice", 400)));
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.body().get("code").asString()).isEqualTo("FG011");
        // la consultation reste possible
        assertThat(get("/api/products", SX, SX_ADMIN).status()).isEqualTo(200);
    }

    @Test
    void validationDesEntrees_400_et422() throws Exception {
        Http vide = post("/api/products", S1, ADMIN, js(obj("name", "", "baseUnitId", unit("UNIT"),
                "purchasePrice", -1, "sellingPrice", 1)));
        assertThat(vide.status()).isEqualTo(400);
        Http categorieEtrangere = post("/api/products", S1, ADMIN, js(obj("name", "X", "baseUnitId", unit("UNIT"),
                "categoryId", UUID.randomUUID(), "purchasePrice", 1, "sellingPrice", 1)));
        assertThat(categorieEtrangere.status()).isEqualTo(422);
        assertThat(categorieEtrangere.body().get("code").asString()).isEqualTo("VALIDATION");
    }

    @Test
    void desactiverLeSuiviDUnProduitEnStock_409() throws Exception {
        Http r = put("/api/products/" + SUCRE, S1, ADMIN, js(obj("name", "Sucre", "minimumStock", 0,
                "trackStock", false, "active", true)));
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.body().get("code").asString()).isEqualTo("FG006");
    }
}
