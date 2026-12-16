package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bf.fasogestion.db.BusinessRuleException;
import bf.fasogestion.db.DocumentType;
import bf.fasogestion.db.FgError;
import bf.fasogestion.db.PaymentLine;
import bf.fasogestion.db.PaymentMethod;
import bf.fasogestion.db.SqlErrors;
import bf.fasogestion.db.TransientDatabaseException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.beans.factory.annotation.Autowired;

/** Sections 4 et 5 du contrat : transactions Spring, verrou de numerotation, atomicite, concurrence. */
class TransactionContractIT extends AbstractIT {

    @Autowired PlatformTransactionManager txManager;

    @Test
    void leGestionnaireDeTransactionsEstCeluiDeJpa() {
        assertThat(txManager.getClass().getSimpleName()).isEqualTo("JpaTransactionManager");
    }

    @Test
    void lAppelHorsTransactionEstRefuse() {
        assertThatThrownBy(() -> sql.validateSale(UUID.randomUUID(), ADMIN))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void echecAuDeuxiemeReglement_toutEstAnnule() {
        BigDecimal stockAvant = stock(D1, RIZ);
        BigDecimal caisseAvant = expectedCash();
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(RIZ_KG, "2", "1250"));
        // 1er reglement valide (especes), 2e refuse : CASH sans session est interdit (FG004)
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            sql.checkoutSale(sale, ADMIN, List.of(new PaymentLine(PaymentMethod.CASH, new BigDecimal("1000"), null),
                    new PaymentLine(PaymentMethod.ORANGE_MONEY, new BigDecimal("500"), "OM-X")), SESS1);
            sql.recordPayment(new bf.fasogestion.db.PaymentRequest(S1, ADMIN, bf.fasogestion.db.PaymentDirection.IN,
                    PaymentMethod.CASH, new BigDecimal("100"), C1, null, sale, null, null, null));
        })).isInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).error()).isEqualTo(FgError.FG004));
        assertThat(saleStatus(sale)).isEqualTo("DRAFT");
        assertThat(stock(D1, RIZ)).isEqualByComparingTo(stockAvant);
        assertThat(expectedCash()).isEqualByComparingTo(caisseAvant);
        assertThat(jdbc.sql("SELECT count(*) FROM payments WHERE external_reference = 'OM-X'").query(Integer.class).single()).isZero();
    }

    @Test
    void exempleDuRapport_25000_10000Especes_5000OrangeMoney() throws Exception {
        BigDecimal caisseAvant = expectedCash();
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(RIZ_KG, "20", "1250"));
        Http r = post("/api/sales/" + sale + "/checkout", S1, ADMIN, "{\"cashSessionId\":\"" + SESS1 + "\",\"payments\":["
                + "{\"method\":\"CASH\",\"amount\":10000},{\"method\":\"ORANGE_MONEY\",\"amount\":5000,\"reference\":\"OM-778899\"}]}");
        assertThat(r.status()).isEqualTo(200);
        assertThat(new BigDecimal(r.body().get("remainingDue").asString())).isEqualByComparingTo("10000");
        assertThat(expectedCash().subtract(caisseAvant)).isEqualByComparingTo("10000");
        assertThat(saleStatus(sale)).isEqualTo("VALIDATED");
    }

    @Test
    void annulationAvecPaiements_200_puisStockRestitue() throws Exception {
        BigDecimal stockAvant = stock(D1, RIZ);
        UUID sale = draftSale(S1, PV1, D1, C1, ADMIN, new Line(RIZ_KG, "3", "1250"));
        assertThat(post("/api/sales/" + sale + "/checkout", S1, ADMIN, "{\"cashSessionId\":\"" + SESS1
                + "\",\"payments\":[{\"method\":\"CASH\",\"amount\":3750}]}").status()).isEqualTo(200);
        Http refus = post("/api/sales/" + sale + "/cancel", S1, ADMIN, "{\"reason\":\"Erreur de saisie\",\"cancelPayments\":false}");
        assertThat(refus.status()).isEqualTo(409);
        assertThat(refus.body().get("code").asString()).isEqualTo("FG002");
        Http ok = post("/api/sales/" + sale + "/cancel", S1, ADMIN, "{\"reason\":\"Erreur de saisie\",\"cancelPayments\":true}");
        assertThat(ok.status()).isEqualTo(200);
        assertThat(ok.body().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(saleStatus(sale)).isEqualTo("CANCELLED");
        assertThat(stock(D1, RIZ)).isEqualByComparingTo(stockAvant);
    }

    /** Avec la passerelle, FG007 (contrainte differee) remonte comme une BusinessRuleException ordinaire. */
    @Test
    void avecLaPasserelle_FG007_remonteAvantLeCommit() {
        UUID sale = draftSale(S1, PV1, D1, null, ADMIN, new Line(RIZ_KG, "1", "1250"));
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> sql.checkoutSale(sale, ADMIN,
                List.of(new PaymentLine(PaymentMethod.CASH, new BigDecimal("250"), null)), SESS1)))
                .isExactlyInstanceOf(BusinessRuleException.class)
                .satisfies(e -> assertThat(((BusinessRuleException) e).error()).isEqualTo(FgError.FG007));
        assertThat(saleStatus(sale)).isEqualTo("DRAFT");
    }

    /** Filet de securite : sans la passerelle, FG007 n'apparait qu'au COMMIT, enveloppee par Spring. */
    @Test
    void sansLaPasserelle_FG007_remonteAuCommit_etResteReconnaissable() {
        UUID sale = draftSale(S1, PV1, D1, null, ADMIN, new Line(RIZ_KG, "1", "1250"));
        Throwable thrown = null;
        try {
            tx.executeWithoutResult(s -> jdbc.sql("SELECT fn_validate_sale(?, ?)").params(sale, ADMIN)
                    .query(String.class).list());
        } catch (RuntimeException e) {
            thrown = e;
        }
        assertThat(thrown).as("le COMMIT doit echouer").isNotNull();
        System.out.println("[contrat] exception au COMMIT sous JpaTransactionManager : " + thrown.getClass().getName());
        DataAccessException translated = SqlErrors.translateChain(thrown).orElseThrow();
        assertThat(translated).isInstanceOf(BusinessRuleException.class);
        assertThat(((BusinessRuleException) translated).error()).isEqualTo(FgError.FG007);
        assertThat(saleStatus(sale)).isEqualTo("DRAFT");
    }

    @Test
    void numerotation_verrouTenuJusquAuCommit_sansTrou() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch aHasNumber = new CountDownLatch(1);
            Future<String> a = pool.submit(() -> tx.execute(s -> {
                String n = sql.nextDocumentNumber(S1, DocumentType.PURCHASE);
                aHasNumber.countDown();
                sleep(1500);                     // la transaction A garde le verrou
                return n;
            }));
            assertThat(aHasNumber.await(5, TimeUnit.SECONDS)).isTrue();
            long t0 = System.nanoTime();
            Future<String> b = pool.submit(() -> tx.execute(s -> sql.nextDocumentNumber(S1, DocumentType.PURCHASE)));
            String na = a.get(10, TimeUnit.SECONDS), nb = b.get(10, TimeUnit.SECONDS);
            long waitedMs = (System.nanoTime() - t0) / 1_000_000;
            assertThat(waitedMs).as("B attend le COMMIT de A").isGreaterThanOrEqualTo(1000);
            assertThat(seq(nb)).isEqualTo(seq(na) + 1);

            // un ROLLBACK rend le numero : pas de trou
            String lost = null;
            try {
                tx.executeWithoutResult(s -> {
                    sql.nextDocumentNumber(S1, DocumentType.PURCHASE);
                    throw new IllegalStateException("abandon");
                });
            } catch (IllegalStateException expected) { /* rollback */ }
            String next = tx.execute(s -> sql.nextDocumentNumber(S1, DocumentType.PURCHASE));
            assertThat(seq(next)).isEqualTo(seq(nb) + 1);
            assertThat(next).matches("A-\\d{4}-\\d{6}");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void attenteDeVerrouTropLongue_TransientDatabaseException_503() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(1);
        try {
            CountDownLatch held = new CountDownLatch(1);
            Future<?> a = pool.submit(() -> tx.executeWithoutResult(s -> {
                sql.nextDocumentNumber(S1, DocumentType.INVENTORY_COUNT);
                held.countDown();
                sleep(2000);
            }));
            assertThat(held.await(5, TimeUnit.SECONDS)).isTrue();
            assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
                jdbc.sql("SET LOCAL lock_timeout = '300ms'").update();
                sql.nextDocumentNumber(S1, DocumentType.INVENTORY_COUNT);
            })).isInstanceOf(TransientDatabaseException.class)
                    .satisfies(e -> assertThat(((TransientDatabaseException) e).sqlState()).isEqualTo("55P03"));
            a.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void deuxCaissesSimultanees_uneSeulePasse_lAutreRecoitFG001() throws Exception {
        BigDecimal dispo = stock(D1, SUCRE);                      // 10 kg au depart
        String qty = dispo.multiply(new BigDecimal("0.6")).setScale(0, java.math.RoundingMode.DOWN).toPlainString();
        UUID s1 = draftSale(S1, PV1, D1, C1, ADMIN, new Line(SUCRE_KG, qty, "800"));
        UUID s2 = draftSale(S1, PV1, D1, C1, ADMIN, new Line(SUCRE_KG, qty, "800"));
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> c1 = () -> { go.await(); return post("/api/sales/" + s1 + "/checkout", S1, ADMIN, "{\"payments\":[]}").status(); };
            Callable<Integer> c2 = () -> { go.await(); return post("/api/sales/" + s2 + "/checkout", S1, ADMIN, "{\"payments\":[]}").status(); };
            Future<Integer> f1 = pool.submit(c1), f2 = pool.submit(c2);
            go.countDown();
            assertThat(List.of(f1.get(15, TimeUnit.SECONDS), f2.get(15, TimeUnit.SECONDS))).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }
        assertThat(stock(D1, SUCRE)).isEqualByComparingTo(dispo.subtract(new BigDecimal(qty)));
    }

    private BigDecimal expectedCash() {
        return jdbc.sql("SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id = ?").param(SESS1)
                .query(BigDecimal.class).single();
    }

    private static int seq(String number) {
        return Integer.parseInt(number.substring(number.lastIndexOf('-') + 1));
    }

    private static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
