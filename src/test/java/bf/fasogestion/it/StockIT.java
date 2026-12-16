package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class StockIT extends AbstractIT {

    private UUID newProduct(String name) throws Exception {
        return id(post("/api/products", S1, ADMIN, js(obj("name", name, "baseUnitId", unit("UNIT"),
                "minimumStock", 5, "purchasePrice", 100, "sellingPrice", 150))));
    }

    @Test
    void stockInitial_perte_mouvements_etAlerteDeStockMinimum() throws Exception {
        UUID savon = newProduct("Savon Kabakrou");
        Http init = post("/api/stock/initial", S1, ADMIN, js(obj("stockLocationId", D2, "productId", savon,
                "quantity", 20, "unitCost", 100)));
        assertThat(init.status()).isEqualTo(201);
        assertThat(dec(init.body().get("quantityOnHand"))).isEqualByComparingTo("20");
        assertThat(dec(init.body().get("stockValue"))).isEqualByComparingTo("2000");

        // deuxieme stock initial : refuse (passer par un inventaire)
        Http again = post("/api/stock/initial", S1, ADMIN, js(obj("stockLocationId", D2, "productId", savon,
                "quantity", 5, "unitCost", 100)));
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.body().get("code").asString()).isEqualTo("FG002");

        Http loss = post("/api/stock/losses", S1, ADMIN, js(obj("stockLocationId", D2, "productId", savon,
                "quantity", 16, "reason", "Carton mouille")));
        assertThat(loss.status()).isEqualTo(201);
        assertThat(dec(loss.body().get("quantityOnHand"))).isEqualByComparingTo("4");
        assertThat(loss.body().get("belowMinimum").asBoolean()).isTrue();

        Http trop = post("/api/stock/losses", S1, ADMIN, js(obj("stockLocationId", D2, "productId", savon,
                "quantity", 10, "reason", "Vol")));
        assertThat(trop.status()).isEqualTo(409);
        assertThat(trop.body().get("code").asString()).isEqualTo("FG001");

        Http alerts = get("/api/stock?belowMinimum=true&productId=" + savon, S1, VENDEUR_PV2);
        assertThat(alerts.status()).isEqualTo(200);
        assertThat(alerts.body().get("total").asLong()).isEqualTo(1);

        Http mv = get("/api/stock/movements?productId=" + savon, S1, ADMIN);
        assertThat(mv.body().get("total").asLong()).isEqualTo(2);
        assertThat(mv.body().get("items").get(0).get("type").asString()).isEqualTo("LOSS");
        assertThat(mv.body().get("items").get(1).get("type").asString()).isEqualTo("INITIAL_STOCK");
    }

    @Test
    void ajustementReserveAuxResponsables_403_etDepotEtranger_422() throws Exception {
        assertThat(post("/api/stock/losses", S1, VENDEUR_PV2, js(obj("stockLocationId", D1, "productId", RIZ,
                "quantity", 1, "reason", "x"))).status()).isEqualTo(403);
        Http r = post("/api/stock/losses", S1, ADMIN, js(obj("stockLocationId", SX_D, "productId", RIZ,
                "quantity", 1, "reason", "x")));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("VALIDATION");
        assertThat(get("/api/stock-locations", S1, VENDEUR_PV2).body()).hasSize(2);
    }

    @Test
    void boutiquesAccessibles_limiteesAuPerimetreDeLUtilisateur() throws Exception {
        Http all = get("/api/store-locations", S1, ADMIN);
        assertThat(all.status()).isEqualTo(200);
        assertThat(all.body()).hasSize(2);
        assertThat(all.body().get(0).get("code").asString()).isEqualTo("PV1");
        assertThat(all.body().get(0).get("isDefault").asBoolean()).isTrue();
        assertThat(all.body().get(0).get("defaultStockLocationId").asString()).isEqualTo(D1.toString());
        assertThat(all.body().get(0).get("stockLocationIds")).hasSize(1);
        Http mine = get("/api/store-locations", S1, VENDEUR_PV2);
        assertThat(mine.body()).hasSize(1);
        assertThat(mine.body().get(0).get("code").asString()).isEqualTo("PV2");
    }
}
