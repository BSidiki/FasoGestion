package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReturnIT extends AbstractIT {

    private BigDecimal outstanding(UUID customer) {
        return jdbc.sql("SELECT fn_customer_outstanding(?)").param(customer).query(BigDecimal.class).single();
    }

    private UUID firstLine(Http sale) {
        return UUID.fromString(sale.body().get("lines").get(0).get("id").asString());
    }

    /** Vente a credit : l'avoir du retour diminue la dette, sans sortie d'argent. */
    @Test
    void retourSurVenteACredit_diminueLaDette_sansRemboursement() throws Exception {
        BigDecimal avant = outstanding(C1);
        Http sale = post("/api/sales/counter", S1, ADMIN, js(obj("sale", obj("storeLocationId", PV1, "customerId", C1,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 4))), "payments", List.of())));
        assertThat(sale.status()).isEqualTo(201);
        assertThat(outstanding(C1)).isEqualByComparingTo(avant.add(new BigDecimal("5000")));
        BigDecimal stockAvant = stock(D1, RIZ);

        // remboursement demande alors que le client ne doit rien recevoir : 422, rien n'est ecrit
        Http trop = post("/api/sales/" + id(sale) + "/returns", S1, ADMIN, js(obj("reason", "Riz humide", "validate", true,
                "lines", List.of(obj("saleItemId", firstLine(sale), "quantity", 1)),
                "refund", obj("method", "ORANGE_MONEY", "amount", 1250))));
        assertThat(trop.status()).isEqualTo(422);
        assertThat(stock(D1, RIZ)).isEqualByComparingTo(stockAvant);

        Http r = post("/api/sales/" + id(sale) + "/returns", S1, ADMIN, js(obj("reason", "Riz humide", "validate", true,
                "lines", List.of(obj("saleItemId", firstLine(sale), "quantity", 1)),
                "refund", obj("method", "ORANGE_MONEY"))));
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().get("number").asString()).startsWith("RC-");
        assertThat(r.body().get("status").asString()).isEqualTo("VALIDATED");
        assertThat(dec(r.body().get("totalCredit"))).isEqualByComparingTo("1250");
        assertThat(r.body().get("refunds")).isEmpty();                       // montant remboursable 0 : pas de paiement
        assertThat(dec(r.body().get("saleRemainingDue"))).isEqualByComparingTo("3750");
        assertThat(stock(D1, RIZ)).isEqualByComparingTo(stockAvant.add(BigDecimal.ONE));
        assertThat(outstanding(C1)).isEqualByComparingTo(avant.add(new BigDecimal("3750")));
        assertThat(saleStatus(id(sale))).isEqualTo("PARTIALLY_RETURNED");

        // plus que le reste retournable : FG003
        Http over = post("/api/sales/" + id(sale) + "/returns", S1, ADMIN, js(obj("validate", true,
                "lines", List.of(obj("saleItemId", firstLine(sale), "quantity", 4)))));
        assertThat(over.status()).isEqualTo(422);
        assertThat(over.body().get("code").asString()).isEqualTo("FG003");
    }

    /** Client de passage, remise globale : avoir au prorata du net, rembourse en especes, cumul borne. */
    @Test
    void retoursPartielsAvecRemiseGlobale_rembourseEnEspeces() throws Exception {
        Http sale = post("/api/sales/counter", S1, ADMIN, js(obj("sale", obj("storeLocationId", PV1, "discountAmount", 500,
                        "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 3))),
                "cashSessionId", SESS1, "payments", List.of(obj("method", "CASH", "amount", 3250)))));
        assertThat(sale.status()).isEqualTo(201);
        BigDecimal caisse = expectedCash(SESS1);

        UUID line = firstLine(sale);
        Http r1 = post("/api/sales/" + id(sale) + "/returns", S1, ADMIN, js(obj("validate", true,
                "lines", List.of(obj("saleItemId", line, "quantity", 1)),
                "refund", obj("method", "CASH", "cashSessionId", SESS1))));
        assertThat(r1.status()).isEqualTo(201);
        // 3 750 - 500 = 3 250 net pour 3 kg : 1 083,33 par kg
        assertThat(dec(r1.body().get("totalCredit"))).isEqualByComparingTo("1083.33");
        assertThat(r1.body().get("refunds")).hasSize(1);
        assertThat(dec(r1.body().get("refunds").get(0).get("amount"))).isEqualByComparingTo("1083.33");
        assertThat(expectedCash(SESS1)).isEqualByComparingTo(caisse.subtract(new BigDecimal("1083.33")));

        // brouillon, modification, puis validation du reste : cumul des avoirs = net de la ligne, au centime
        Http d = post("/api/sales/" + id(sale) + "/returns", S1, ADMIN, js(obj(
                "lines", List.of(obj("saleItemId", line, "quantity", 1)))));
        assertThat(d.body().get("status").asString()).isEqualTo("DRAFT");
        Http u = put("/api/sales-returns/" + id(d), S1, ADMIN, js(obj("reason", "Fin de lot",
                "lines", List.of(obj("saleItemId", line, "quantity", 2, "restock", false)))));
        assertThat(u.status()).isEqualTo(200);
        assertThat(dec(u.body().get("totalCredit"))).isEqualByComparingTo("2166.67");
        BigDecimal stockAvant = stock(D1, RIZ);
        Http v = post("/api/sales-returns/" + id(d) + "/validate", S1, ADMIN,
                js(obj("refund", obj("method", "CASH", "cashSessionId", SESS1))));
        assertThat(v.status()).isEqualTo(200);
        assertThat(saleStatus(id(sale))).isEqualTo("RETURNED");
        assertThat(stock(D1, RIZ)).isEqualByComparingTo(stockAvant);       // abime : pas de remise en stock
        assertThat(dec(v.body().get("saleRemainingDue"))).isEqualByComparingTo("0");
        assertThat(expectedCash(SESS1)).isEqualByComparingTo(caisse.subtract(new BigDecimal("3250")));

        // retour valide : plus modifiable ni annulable
        assertThat(put("/api/sales-returns/" + id(d), S1, ADMIN, js(obj(
                "lines", List.of(obj("saleItemId", line, "quantity", 1))))).status()).isEqualTo(409);
        assertThat(post("/api/sales-returns/" + id(d) + "/cancel", S1, ADMIN, "{}").status()).isEqualTo(409);
        assertThat(get("/api/sales-returns?saleId=" + id(sale), S1, ADMIN).body().get("total").asLong()).isEqualTo(2);
    }

    @Test
    void droitsEtRattachements() throws Exception {
        Http sale = post("/api/sales/counter", S1, ADMIN, js(obj("sale", obj("storeLocationId", PV1, "customerId", C1,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1))), "payments", List.of())));
        UUID line = firstLine(sale);
        // vendeur sans RETURN_MANAGE
        assertThat(post("/api/sales/" + id(sale) + "/returns", S1, VENDEUR_PV2, js(obj(
                "lines", List.of(obj("saleItemId", line, "quantity", 1))))).status()).isEqualTo(403);
        // ligne d'une autre vente, depot non rattache a la boutique
        Http autre = post("/api/sales/counter", S1, ADMIN, js(obj("sale", obj("storeLocationId", PV1, "customerId", C1,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1))), "payments", List.of())));
        assertThat(post("/api/sales/" + id(sale) + "/returns", S1, ADMIN, js(obj(
                "lines", List.of(obj("saleItemId", firstLine(autre), "quantity", 1))))).status()).isEqualTo(422);
        assertThat(post("/api/sales/" + id(sale) + "/returns", S1, ADMIN, js(obj("restockStockLocationId", D2,
                "lines", List.of(obj("saleItemId", line, "quantity", 1))))).status()).isEqualTo(422);
        // vente d'une autre entreprise : 404
        UUID saleSx = draftSale(SX, SX_PV, SX_D, null, SX_ADMIN, new Line(SX_RIZ_KG, "1", "600"));
        assertThat(post("/api/sales/" + saleSx + "/returns", S1, ADMIN, js(obj(
                "lines", List.of(obj("saleItemId", line, "quantity", 1))))).status()).isEqualTo(404);
        // brouillon annule
        Http d = post("/api/sales/" + id(sale) + "/returns", S1, ADMIN, js(obj(
                "lines", List.of(obj("saleItemId", line, "quantity", 1)))));
        Http c = post("/api/sales-returns/" + id(d) + "/cancel", S1, ADMIN, "{}");
        assertThat(c.status()).isEqualTo(200);
        assertThat(c.body().get("status").asString()).isEqualTo("CANCELLED");
    }

    private BigDecimal expectedCash(UUID session) {
        return jdbc.sql("SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id = ?").param(session)
                .query(BigDecimal.class).single();
    }
}
