package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bf.fasogestion.db.BusinessRuleException;
import bf.fasogestion.db.FgError;
import bf.fasogestion.db.PaymentDirection;
import bf.fasogestion.db.PaymentMethod;
import bf.fasogestion.db.PaymentRequest;
import java.math.BigDecimal;
import java.util.UUID;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;

/** Section 3 du contrat : chaque SQLSTATE FG001..FG011 devient une BusinessRuleException et un statut HTTP. */
class ErrorTranslationIT extends AbstractIT {

    private void assertFg(FgError expected, ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).error()).isEqualTo(expected));
    }

    private String checkoutBody(String payments) {
        return "{\"cashSessionId\":\"" + SESS1 + "\",\"payments\":" + payments + "}";
    }

    @Test
    void fg001_stockInsuffisant_409() throws Exception {
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(SUCRE_KG, "50", "800"));
        Http r = post("/api/sales/" + sale + "/checkout", S1, ADMIN, checkoutBody("[]"));
        assertThat(r.status()).isEqualTo(409);
        assertThat(r.raw().headers().firstValue("Content-Type")).hasValueSatisfying(v -> assertThat(v).contains("application/problem+json"));
        assertThat(r.body().get("code").asString()).isEqualTo("FG001");
        assertThat(r.body().get("title").asString()).isEqualTo("Stock insuffisant");
        assertThat(r.body().get("retryable").asBoolean()).isFalse();
        assertThat(r.body().get("dbMessage").asString()).startsWith("Stock insuffisant pour le produit");
        assertThat(saleStatus(sale)).isEqualTo("DRAFT");
    }

    @Test
    void fg002_venteDejaValidee_409() throws Exception {
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(RIZ_KG, "1", "1250"));
        assertThat(post("/api/sales/" + sale + "/checkout", S1, ADMIN, checkoutBody("[]")).status()).isEqualTo(200);
        Http again = post("/api/sales/" + sale + "/checkout", S1, ADMIN, checkoutBody("[]"));
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.body().get("code").asString()).isEqualTo("FG002");
    }

    @Test
    void fg003_paiementSuperieurAuTotal() {
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(RIZ_KG, "2", "1250"));
        tx.executeWithoutResult(s -> sql.validateSale(sale, ADMIN));
        assertFg(FgError.FG003, () -> tx.executeWithoutResult(s -> sql.recordPayment(new PaymentRequest(
                S1, ADMIN, PaymentDirection.IN, PaymentMethod.ORANGE_MONEY, new BigDecimal("9999"),
                C1, null, sale, null, null, "OM-1"))));
    }

    @Test
    void fg004_especesSansSessionDeCaisse_422() throws Exception {
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(RIZ_KG, "1", "1250"));
        Http r = post("/api/sales/" + sale + "/checkout", S1, ADMIN,
                "{\"payments\":[{\"method\":\"CASH\",\"amount\":1250}]}");
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("FG004");
        assertThat(saleStatus(sale)).isEqualTo("DRAFT");
    }

    /** Etape 5 : la boutique est verifiee par l'application AVANT la base (403) ; FG004 reste le dernier rempart. */
    @Test
    void vendeurHorsDeSaBoutique_403AvantLaBase_etFg004SiOnContourneLApplication() throws Exception {
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(RIZ_KG, "1", "1250"));
        Http r = post("/api/sales/" + sale + "/checkout", S1, VENDEUR_PV2, checkoutBody("[]"));
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.body().get("code").asString()).isEqualTo("ACCESS_DENIED");
        assertFg(FgError.FG004, () -> tx.executeWithoutResult(s -> sql.validateSale(sale, VENDEUR_PV2)));
    }

    @Test
    void fg005_venteSansLigne_422() throws Exception {
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN);
        Http r = post("/api/sales/" + sale + "/checkout", S1, ADMIN, checkoutBody("[]"));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("FG005");
    }

    @Test
    void fg006_ligneDeVenteValideeNonModifiable() {
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(RIZ_KG, "1", "1250"));
        tx.executeWithoutResult(s -> sql.validateSale(sale, ADMIN));
        assertFg(FgError.FG006, () -> tx.executeWithoutResult(s ->
                jdbc.sql("UPDATE sale_items SET unit_price = 1 WHERE sale_id = ?").param(sale).update()));
    }

    @Test
    void fg007_creditSansClient_detecteAvantLeCommit_422() throws Exception {
        BigDecimal stockAvant = stock(D1, RIZ);
        UUID sale = draftSale(S1, PV1, D1, null, ADMIN, new Line(RIZ_KG, "4", "1250"));
        Http r = post("/api/sales/" + sale + "/checkout", S1, ADMIN,
                checkoutBody("[{\"method\":\"CASH\",\"amount\":2000}]"));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("FG007");
        // tout est annule : vente en brouillon, stock et caisse intacts
        assertThat(saleStatus(sale)).isEqualTo("DRAFT");
        assertThat(stock(D1, RIZ)).isEqualByComparingTo(stockAvant);
        assertThat(jdbc.sql("SELECT count(*) FROM payment_allocations WHERE sale_id = ?").param(sale)
                .query(Integer.class).single()).isZero();
    }

    @Test
    void fg008_plafondDeCreditDepasse_422() throws Exception {
        UUID sale = draftSale(S1, PV1, D1, C2, ADMIN, new Line(RIZ_KG, "32", "1250")); // 40 000 > 30 000
        Http r = post("/api/sales/" + sale + "/checkout", S1, ADMIN,
                checkoutBody("[{\"method\":\"CASH\",\"amount\":5000}]"));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("FG008");
        // avec un acompte suffisant (encours 25 000 <= 30 000), la meme vente passe
        Http ok = post("/api/sales/" + sale + "/checkout", S1, ADMIN,
                checkoutBody("[{\"method\":\"CASH\",\"amount\":15000}]"));
        assertThat(ok.status()).isEqualTo(200);
        assertThat(new BigDecimal(ok.body().get("remainingDue").asString())).isEqualByComparingTo("25000");
    }

    @Test
    void fg009_limiteUtilisateursDeLaFormulePro() {
        assertFg(FgError.FG009, () -> tx.executeWithoutResult(s ->
                jdbc.sql("INSERT INTO users(store_id, username, password_hash) VALUES (?, 'u6', 'x')")
                        .param(SP).update()));
    }

    @Test
    void fg010_cycleDeCategories() {
        assertFg(FgError.FG010, () -> tx.executeWithoutResult(s ->
                jdbc.sql("UPDATE categories SET parent_id = ? WHERE id = ?").params(Ids.of("CAT_B"), Ids.of("CAT_A")).update()));
    }

    @Test
    void fg011_licenceExpiree_403_avecIndication() throws Exception {
        UUID sale = draftSale(SX, SX_PV, SX_D, null, SX_ADMIN, new Line(SX_RIZ_KG, "1", "600"));
        Http r = post("/api/sales/" + sale + "/checkout", SX, SX_ADMIN,
                "{\"payments\":[{\"method\":\"ORANGE_MONEY\",\"amount\":600,\"reference\":\"OM-9\"}]}");
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.body().get("code").asString()).isEqualTo("FG011");
        assertThat(r.body().get("hint").asString()).contains("renouveler la licence");
    }

    @Test
    void venteDUneAutreEntreprise_404() throws Exception {
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(RIZ_KG, "1", "1250"));
        Http r = post("/api/sales/" + sale + "/checkout", SX, SX_ADMIN, checkoutBody("[]"));
        assertThat(r.status()).isEqualTo(404);
    }
}
