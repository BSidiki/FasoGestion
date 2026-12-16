package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SaleFlowIT extends AbstractIT {

    @Test
    void brouillon_modification_encaissementMixte() throws Exception {
        BigDecimal avant = stock(D1, RIZ);
        Http d = post("/api/sales", S1, ADMIN, js(obj("storeLocationId", PV1, "customerId", C1,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 2)))));
        assertThat(d.status()).isEqualTo(201);
        UUID sale = id(d);
        assertThat(d.body().get("number").asString()).startsWith("V-");
        assertThat(d.body().get("stockLocationId").asString()).isEqualTo(D1.toString()); // depot par defaut de PV1
        assertThat(dec(d.body().get("totalAmount"))).isEqualByComparingTo("2500");     // prix de vente par defaut

        Http u = put("/api/sales/" + sale, S1, ADMIN, js(obj("storeLocationId", PV1, "customerId", C1,
                "discountAmount", 500, "lines", List.of(
                        obj("productUnitId", RIZ_KG, "quantity", 4, "unitPrice", 1200),
                        obj("productUnitId", SUCRE_KG, "quantity", 1, "discountAmount", 100)))));
        assertThat(u.status()).isEqualTo(200);
        assertThat(dec(u.body().get("subtotal"))).isEqualByComparingTo("5500");
        assertThat(dec(u.body().get("totalAmount"))).isEqualByComparingTo("5000");

        Http c = post("/api/sales/" + sale + "/checkout", S1, ADMIN, js(obj("cashSessionId", SESS1, "payments", List.of(
                obj("method", "CASH", "amount", 3000), obj("method", "ORANGE_MONEY", "amount", 1000, "reference", "OM-77")))));
        assertThat(c.status()).isEqualTo(200);
        assertThat(c.body().get("status").asString()).isEqualTo("VALIDATED");
        assertThat(dec(c.body().get("remainingDue"))).isEqualByComparingTo("1000");
        assertThat(c.body().get("payments")).hasSize(2);
        assertThat(stock(D1, RIZ)).isEqualByComparingTo(avant.subtract(new BigDecimal("4")));

        // vente validee : plus modifiable (409), ni par l'API ni directement en base (V7)
        Http late = put("/api/sales/" + sale, S1, ADMIN, js(obj("storeLocationId", PV1,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1)))));
        assertThat(late.status()).isEqualTo(409);
        assertThat(late.body().get("code").asString()).isEqualTo("FG006");
    }

    @Test
    void venteAuComptoir_uneSeuleRequete() throws Exception {
        Http r = post("/api/sales/counter", S1, ADMIN, js(obj(
                "sale", obj("storeLocationId", PV1, "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1))),
                "cashSessionId", SESS1, "payments", List.of(obj("method", "CASH", "amount", 1250)))));
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().get("status").asString()).isEqualTo("VALIDATED");
        assertThat(dec(r.body().get("remainingDue"))).isEqualByComparingTo("0");
        assertThat(get("/api/sales/" + id(r), S1, ADMIN).body().get("lines")).hasSize(1);
    }

    @Test
    void venteAuComptoirACreditSansClient_FG007_rienNEstEcritNiNumeroConsomme() throws Exception {
        long ventesAvant = jdbc.sql("SELECT count(*) FROM sales WHERE store_id = ?").param(S1).query(Long.class).single();
        Http r = post("/api/sales/counter", S1, ADMIN, js(obj(
                "sale", obj("storeLocationId", PV1, "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 2))),
                "cashSessionId", SESS1, "payments", List.of(obj("method", "CASH", "amount", 1000)))));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("FG007");
        assertThat(jdbc.sql("SELECT count(*) FROM sales WHERE store_id = ?").param(S1).query(Long.class).single())
                .isEqualTo(ventesAvant);
    }

    @Test
    void vendeurLimiteASaBoutique() throws Exception {
        // PV1 interdit au vendeur de PV2 : 403 avant tout numero
        Http r = post("/api/sales", S1, VENDEUR_PV2, js(obj("storeLocationId", PV1,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1)))));
        assertThat(r.status()).isEqualTo(403);
        // dans sa boutique PV2 : brouillon accepte (depot D2), mais pas de stock -> FG001 a l'encaissement
        Http ok = post("/api/sales", S1, VENDEUR_PV2, js(obj("storeLocationId", PV2,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1)))));
        assertThat(ok.status()).isEqualTo(201);
        assertThat(ok.body().get("stockLocationId").asString()).isEqualTo(D2.toString());
        Http enc = post("/api/sales/" + id(ok) + "/checkout", S1, VENDEUR_PV2, "{\"payments\":[]}");
        assertThat(enc.status()).isEqualTo(409);
        assertThat(enc.body().get("code").asString()).isEqualTo("FG001");
        // la liste du vendeur ne montre que PV2
        Http list = get("/api/sales", S1, VENDEUR_PV2);
        for (var s : list.body().get("items")) assertThat(s.get("storeLocationId").asString()).isEqualTo(PV2.toString());
        // annulation : permission SALE_CANCEL absente
        assertThat(post("/api/sales/" + id(ok) + "/cancel", S1, VENDEUR_PV2, "{\"reason\":\"x\"}").status()).isEqualTo(403);
    }

    @Test
    void depotNonRattacheEtVenteDUneAutreEntreprise() throws Exception {
        Http r = post("/api/sales", S1, ADMIN, js(obj("storeLocationId", PV1, "stockLocationId", D2,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1)))));
        assertThat(r.status()).isEqualTo(422);
        UUID saleSx = draftSale(SX, SX_PV, SX_D, null, SX_ADMIN, new Line(SX_RIZ_KG, "1", "600"));
        assertThat(get("/api/sales/" + saleSx, S1, ADMIN).status()).isEqualTo(404);
        assertThat(post("/api/sales/" + saleSx + "/checkout", S1, ADMIN, "{}").status()).isEqualTo(404);
    }

    /** V7 : meme le role applicatif, en SQL direct, ne peut plus changer l'en-tete d'une vente validee. */
    @Test
    void v7_enteteDeVenteValideeFige_pourLeRoleApplicatif() throws Exception {
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(RIZ_KG, "1", "1250"));
        tx.executeWithoutResult(s -> sql.validateSale(sale, ADMIN));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.executeWithoutResult(s ->
                        jdbc.sql("UPDATE sales SET customer_id = ? WHERE id = ?").params(C2, sale).update()))
                .isInstanceOf(bf.fasogestion.db.BusinessRuleException.class)
                .hasMessageContaining("FG006");
        tx.executeWithoutResult(s -> jdbc.sql("UPDATE sales SET notes = 'livree' WHERE id = ?").param(sale).update());
    }
}
