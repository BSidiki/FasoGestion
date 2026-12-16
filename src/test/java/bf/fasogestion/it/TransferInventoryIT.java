package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TransferInventoryIT extends AbstractIT {

    private BigDecimal stockOrZero(UUID depot, UUID product) {
        return jdbc.sql("SELECT COALESCE(sum(quantity_on_hand), 0) FROM stock_balances WHERE stock_location_id = ? AND product_id = ?")
                .params(depot, product).query(BigDecimal.class).single();
    }

    @Test
    void transfert_brouillonModificationValidation() throws Exception {
        BigDecimal d1 = stockOrZero(D1, RIZ), d2 = stockOrZero(D2, RIZ);
        Http t = post("/api/stock-transfers", S1, ADMIN, js(obj("sourceStockLocationId", D1, "destinationStockLocationId", D2,
                "lines", List.of(obj("productId", RIZ, "quantity", 5)))));
        assertThat(t.status()).isEqualTo(201);
        assertThat(t.body().get("number").asString()).startsWith("TR-");
        assertThat(t.body().get("status").asString()).isEqualTo("DRAFT");
        Http u = put("/api/stock-transfers/" + id(t), S1, ADMIN, js(obj("sourceStockLocationId", D1,
                "destinationStockLocationId", D2, "lines", List.of(obj("productId", RIZ, "quantity", 12)))));
        assertThat(u.status()).isEqualTo(200);
        assertThat(stockOrZero(D1, RIZ)).isEqualByComparingTo(d1);            // brouillon : stock inchange

        Http v = post("/api/stock-transfers/" + id(t) + "/validate", S1, ADMIN, "{}");
        assertThat(v.status()).isEqualTo(200);
        assertThat(v.body().get("status").asString()).isEqualTo("VALIDATED");
        assertThat(dec(v.body().get("lines").get(0).get("unitCostSnapshot"))).isPositive();
        assertThat(stockOrZero(D1, RIZ)).isEqualByComparingTo(d1.subtract(new BigDecimal("12")));
        assertThat(stockOrZero(D2, RIZ)).isEqualByComparingTo(d2.add(new BigDecimal("12")));

        // valide : plus modifiable (FG006), plus annulable (FG002)
        assertThat(put("/api/stock-transfers/" + id(t), S1, ADMIN, js(obj("sourceStockLocationId", D1,
                "destinationStockLocationId", D2, "lines", List.of(obj("productId", RIZ, "quantity", 1))))).status())
                .isEqualTo(409);
        assertThat(post("/api/stock-transfers/" + id(t) + "/cancel", S1, ADMIN, "{}").status()).isEqualTo(409);
        assertThat(get("/api/stock-transfers/" + id(t), S1, VENDEUR_PV2).status()).isEqualTo(200); // STOCK_READ

        // retour au depot d'origine, valide a la creation (D2 retrouve son stock initial)
        Http back = post("/api/stock-transfers", S1, ADMIN, js(obj("sourceStockLocationId", D2,
                "destinationStockLocationId", D1, "validate", true, "lines", List.of(obj("productId", RIZ, "quantity", 12)))));
        assertThat(back.status()).isEqualTo(201);
        assertThat(back.body().get("status").asString()).isEqualTo("VALIDATED");
        assertThat(stockOrZero(D2, RIZ)).isEqualByComparingTo(d2);
        assertThat(stockOrZero(D1, RIZ)).isEqualByComparingTo(d1);
        Http list = get("/api/stock-transfers?stockLocationId=" + D2 + "&status=VALIDATED", S1, ADMIN);
        assertThat(list.body().get("total").asLong()).isGreaterThanOrEqualTo(2);
    }

    @Test
    void transfert_refus() throws Exception {
        // stock insuffisant a la validation immediate : FG001, rien n'est ecrit
        long avant = jdbc.sql("SELECT count(*) FROM stock_transfers").query(Long.class).single();
        Http trop = post("/api/stock-transfers", S1, ADMIN, js(obj("sourceStockLocationId", D2, "destinationStockLocationId", D1,
                "validate", true, "lines", List.of(obj("productId", SUCRE, "quantity", 100000)))));
        assertThat(trop.status()).isEqualTo(409);
        assertThat(trop.body().get("code").asString()).isEqualTo("FG001");
        assertThat(jdbc.sql("SELECT count(*) FROM stock_transfers").query(Long.class).single()).isEqualTo(avant);
        // meme depot, produit en double, depot d'une autre entreprise : 422
        assertThat(post("/api/stock-transfers", S1, ADMIN, js(obj("sourceStockLocationId", D1, "destinationStockLocationId", D1,
                "lines", List.of(obj("productId", RIZ, "quantity", 1))))).status()).isEqualTo(422);
        assertThat(post("/api/stock-transfers", S1, ADMIN, js(obj("sourceStockLocationId", D1, "destinationStockLocationId", D2,
                "lines", List.of(obj("productId", RIZ, "quantity", 1), obj("productId", RIZ, "quantity", 2))))).status())
                .isEqualTo(422);
        assertThat(post("/api/stock-transfers", S1, ADMIN, js(obj("sourceStockLocationId", D1, "destinationStockLocationId", SX_D,
                "lines", List.of(obj("productId", RIZ, "quantity", 1))))).status()).isEqualTo(422);
        // vendeur sans STOCK_TRANSFER
        assertThat(post("/api/stock-transfers", S1, VENDEUR_PV2, js(obj("sourceStockLocationId", D1, "destinationStockLocationId", D2,
                "lines", List.of(obj("productId", RIZ, "quantity", 1))))).status()).isEqualTo(403);
        // brouillon annule
        Http d = post("/api/stock-transfers", S1, ADMIN, js(obj("sourceStockLocationId", D1, "destinationStockLocationId", D2,
                "lines", List.of(obj("productId", RIZ, "quantity", 1)))));
        assertThat(post("/api/stock-transfers/" + id(d) + "/cancel", S1, ADMIN, "{}").body().get("status").asString())
                .isEqualTo("CANCELLED");
    }

    @Test
    void inventaire_ajusteAuStockCompte() throws Exception {
        // produit dans un depot ou il n'a jamais ete stocke + produit deja en stock
        Http prod = post("/api/products", S1, ADMIN, js(obj("name", "Savon inventaire", "baseUnitId", unit("UNIT"),
                "purchasePrice", 150, "sellingPrice", 250)));
        assertThat(prod.status()).isEqualTo(201);
        UUID savon = id(prod);
        BigDecimal rizD1 = stockOrZero(D1, RIZ);

        Http c = post("/api/inventory-counts", S1, ADMIN, js(obj("stockLocationId", D1, "lines", List.of(
                obj("productId", RIZ, "countedQuantity", rizD1.subtract(BigDecimal.ONE)),
                obj("productId", savon, "countedQuantity", 0)))));
        assertThat(c.status()).isEqualTo(201);
        assertThat(c.body().get("number").asString()).startsWith("INV-");
        assertThat(c.body().get("lines")).hasSize(2);

        Http u = put("/api/inventory-counts/" + id(c), S1, ADMIN, js(obj("stockLocationId", D1, "lines", List.of(
                obj("productId", RIZ, "countedQuantity", rizD1.subtract(BigDecimal.ONE)),
                obj("productId", savon, "countedQuantity", 7)))));
        assertThat(u.status()).isEqualTo(200);
        Http v = post("/api/inventory-counts/" + id(c) + "/validate", S1, ADMIN, "{}");
        assertThat(v.status()).isEqualTo(200);
        assertThat(v.body().get("status").asString()).isEqualTo("VALIDATED");
        assertThat(stockOrZero(D1, RIZ)).isEqualByComparingTo(rizD1.subtract(BigDecimal.ONE));
        assertThat(stockOrZero(D1, savon)).isEqualByComparingTo("7");
        // ecart en valeur : -1 kg de riz au CUMP fige a la validation ; le savon (0 -> 7) n'avait pas de cout
        BigDecimal cump = jdbc.sql("SELECT unit_cost_snapshot FROM inventory_count_items WHERE inventory_count_id = ? AND product_id = ?")
                .params(id(c), RIZ).query(BigDecimal.class).single();
        assertThat(cump).isPositive();
        assertThat(dec(v.body().get("totalDifferenceValue"))).isEqualByComparingTo(cump.negate().setScale(2, java.math.RoundingMode.HALF_UP));
        assertThat(jdbc.sql("""
                SELECT count(*) FROM stock_movements m JOIN inventory_count_items i ON i.id = m.inventory_count_item_id
                 WHERE i.inventory_count_id = ? AND m.movement_type = 'INVENTORY_ADJUSTMENT'""")
                .param(id(c)).query(Long.class).single()).isEqualTo(2);

        // le depot d'un inventaire ne change pas ; vendeur sans INVENTORY_MANAGE ; quantite negative 400
        Http c2 = post("/api/inventory-counts", S1, ADMIN, js(obj("stockLocationId", D1,
                "lines", List.of(obj("productId", RIZ, "countedQuantity", 1)))));
        assertThat(put("/api/inventory-counts/" + id(c2), S1, ADMIN, js(obj("stockLocationId", D2,
                "lines", List.of(obj("productId", RIZ, "countedQuantity", 1))))).status()).isEqualTo(422);
        assertThat(post("/api/inventory-counts/" + id(c2) + "/cancel", S1, ADMIN, "{}").status()).isEqualTo(200);
        assertThat(post("/api/inventory-counts", S1, VENDEUR_PV2, js(obj("stockLocationId", D2,
                "lines", List.of(obj("productId", RIZ, "countedQuantity", 1))))).status()).isEqualTo(403);
        assertThat(post("/api/inventory-counts", S1, ADMIN, js(obj("stockLocationId", D1,
                "lines", List.of(obj("productId", RIZ, "countedQuantity", -1))))).status()).isEqualTo(400);
    }
}
