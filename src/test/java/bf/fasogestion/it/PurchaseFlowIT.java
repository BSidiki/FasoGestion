package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Achat -> confirmation -> receptions partielles -> stock et CUMP, par l'API. */
class PurchaseFlowIT extends AbstractIT {

    private UUID newProduct(String name) throws Exception {
        Http r = post("/api/products", S1, ADMIN, js(obj("name", name, "baseUnitId", unit("KG"),
                "purchasePrice", 400, "sellingPrice", 600,
                "packagings", List.of(obj("unitId", unit("BAG"), "conversionFactor", 50,
                        "purchasePrice", 20000, "sellingPrice", 28000)))));
        assertThat(r.status()).isEqualTo(201);
        return id(r);
    }

    private UUID bag(UUID product) throws Exception {
        for (var p : get("/api/products/" + product, S1, ADMIN).body().get("packagings")) {
            if (!p.get("baseUnit").asBoolean()) return UUID.fromString(p.get("id").asString());
        }
        throw new AssertionError();
    }

    @Test
    void achatReceptionsPartielles_stockEtCump() throws Exception {
        UUID mais = newProduct("Mais blanc");
        UUID sac = bag(mais);
        Http draft = post("/api/purchases", S1, ADMIN, js(obj("supplierId", F1, "discountAmount", 1000,
                "lines", List.of(obj("productUnitId", sac, "quantity", 10, "unitCost", 20000)))));
        assertThat(draft.status()).isEqualTo(201);
        UUID purchase = id(draft);
        assertThat(draft.body().get("number").asString()).startsWith("A-");
        assertThat(draft.body().get("status").asString()).isEqualTo("DRAFT");
        assertThat(dec(draft.body().get("totalAmount"))).isEqualByComparingTo("199000");

        // modification du brouillon : 8 sacs a 21 000
        Http upd = put("/api/purchases/" + purchase, S1, ADMIN, js(obj("supplierId", F1,
                "lines", List.of(obj("productUnitId", sac, "quantity", 8, "unitCost", 21000)))));
        assertThat(upd.status()).isEqualTo(200);
        assertThat(dec(upd.body().get("totalAmount"))).isEqualByComparingTo("168000");
        UUID line = UUID.fromString(upd.body().get("lines").get(0).get("id").asString());

        // reception avant confirmation : refusee
        Http tot = post("/api/purchases/" + purchase + "/receipts", S1, ADMIN, js(obj("stockLocationId", D1, "validate", true)));
        assertThat(tot.status()).isEqualTo(409);
        assertThat(tot.body().get("code").asString()).isEqualTo("FG002");

        Http conf = post("/api/purchases/" + purchase + "/confirm", S1, ADMIN, "{}");
        assertThat(conf.body().get("status").asString()).isEqualTo("CONFIRMED");
        // une fois confirme, le brouillon n'est plus modifiable
        Http late = put("/api/purchases/" + purchase, S1, ADMIN, js(obj("supplierId", F1,
                "lines", List.of(obj("productUnitId", sac, "quantity", 1)))));
        assertThat(late.status()).isEqualTo(409);
        assertThat(late.body().get("code").asString()).isEqualTo("FG006");

        // 3 sacs recus, valides tout de suite
        Http r1 = post("/api/purchases/" + purchase + "/receipts", S1, ADMIN, js(obj("stockLocationId", D1,
                "validate", true, "lines", List.of(obj("purchaseItemId", line, "quantityReceived", 3)))));
        assertThat(r1.status()).isEqualTo(201);
        assertThat(r1.body().get("status").asString()).isEqualTo("VALIDATED");
        assertThat(dec(r1.body().get("lines").get(0).get("baseQuantity"))).isEqualByComparingTo("150");
        assertThat(stock(D1, mais)).isEqualByComparingTo("150");

        // plus que le reste a recevoir : FG003, rien n'est ecrit
        Http trop = post("/api/purchases/" + purchase + "/receipts", S1, ADMIN, js(obj("stockLocationId", D1,
                "validate", true, "lines", List.of(obj("purchaseItemId", line, "quantityReceived", 6)))));
        assertThat(trop.status()).isEqualTo(422);
        assertThat(trop.body().get("code").asString()).isEqualTo("FG003");

        // brouillon de reception pour le reste, puis validation separee
        Http r2 = post("/api/purchases/" + purchase + "/receipts", S1, ADMIN, js(obj("stockLocationId", D1)));
        assertThat(r2.body().get("status").asString()).isEqualTo("DRAFT");
        assertThat(dec(r2.body().get("lines").get(0).get("quantityReceived"))).isEqualByComparingTo("5");
        Http v2 = post("/api/goods-receipts/" + id(r2) + "/validate", S1, ADMIN, "{}");
        assertThat(v2.body().get("status").asString()).isEqualTo("VALIDATED");

        Http fin = get("/api/purchases/" + purchase, S1, ADMIN);
        assertThat(fin.body().get("status").asString()).isEqualTo("RECEIVED");
        assertThat(fin.body().get("receipts")).hasSize(2);
        assertThat(dec(fin.body().get("lines").get(0).get("remainingQuantity"))).isEqualByComparingTo("0");
        assertThat(stock(D1, mais)).isEqualByComparingTo("400");
        // CUMP = 21 000 / 50 kg = 420
        BigDecimal cump = jdbc.sql("SELECT average_unit_cost FROM stock_balances WHERE stock_location_id = ? AND product_id = ?")
                .params(D1, mais).query(BigDecimal.class).single();
        assertThat(cump).isEqualByComparingTo("420");

        // achat recu : annulation refusee
        Http cancel = post("/api/purchases/" + purchase + "/cancel", S1, ADMIN, "{}");
        assertThat(cancel.status()).isEqualTo(409);
        assertThat(cancel.body().get("code").asString()).isEqualTo("FG002");
    }

    @Test
    void annulerUnBrouillonDeReception_puisLAchat() throws Exception {
        UUID p = newProduct("Arachide");
        Http draft = post("/api/purchases", S1, ADMIN, js(obj("supplierId", F1,
                "lines", List.of(obj("productUnitId", bag(p), "quantity", 2)))));
        UUID purchase = id(draft);
        assertThat(dec(draft.body().get("totalAmount"))).isEqualByComparingTo("40000"); // prix d'achat par defaut
        post("/api/purchases/" + purchase + "/confirm", S1, ADMIN, "{}");
        Http r = post("/api/purchases/" + purchase + "/receipts", S1, ADMIN, js(obj("stockLocationId", D1)));
        Http c = post("/api/goods-receipts/" + id(r) + "/cancel", S1, ADMIN, "{}");
        assertThat(c.body().get("status").asString()).isEqualTo("CANCELLED");
        Http cp = post("/api/purchases/" + purchase + "/cancel", S1, ADMIN, "{}");
        assertThat(cp.status()).isEqualTo(200);
        assertThat(cp.body().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(get("/api/purchases?status=CANCELLED", S1, ADMIN).body().get("total").asLong()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void fournisseurDUneAutreEntreprise_422_etVendeurSansDroitAchat_403() throws Exception {
        Http r = post("/api/purchases", S1, ADMIN, js(obj("supplierId", UUID.randomUUID(),
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1)))));
        assertThat(r.status()).isEqualTo(422);
        assertThat(post("/api/purchases", S1, VENDEUR_PV2, js(obj("supplierId", F1,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1))))).status()).isEqualTo(403);
    }
}
