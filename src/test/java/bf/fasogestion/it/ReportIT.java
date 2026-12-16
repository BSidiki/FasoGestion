package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Rapports et tableau de bord (V10) : chiffres d'une vente, marge au CUMP, permissions, perimetre des
 * boutiques, isolement entre entreprises, export CSV, licence expiree. La base est partagee par tous les
 * tests : les verifications portent sur l'ecart avant / apres une vente.
 */
class ReportIT extends AbstractIT {

    private static final UUID GERANT_PV2 = Ids.of("gerant_pv2");

    private JsonNode todaySales(UUID user) throws Exception {
        Http r = get("/api/reports/sales?groupBy=all&from=" + today() + "&to=" + today(), S1, user);
        assertThat(r.status()).isEqualTo(200);
        return r.body().get("total");
    }

    private String today() {
        return java.time.LocalDate.now(java.time.ZoneId.of("Africa/Ouagadougou")).toString();
    }

    private BigDecimal cump(UUID depot, UUID product) {
        return jdbc.sql("SELECT average_unit_cost FROM stock_balances WHERE stock_location_id = ? AND product_id = ?")
                .params(depot, product).query(BigDecimal.class).single();
    }

    @Test
    void uneVenteAugmenteCaEtMargeAuCump_etLeTableauDeBord() throws Exception {
        JsonNode before = todaySales(ADMIN);
        JsonNode dashBefore = get("/api/reports/dashboard", S1, ADMIN).body();
        BigDecimal cost = cump(D1, RIZ).multiply(new BigDecimal("2")).setScale(2, RoundingMode.HALF_UP);

        Http sale = post("/api/sales/counter", S1, ADMIN, js(obj(
                "sale", obj("storeLocationId", PV1, "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 2))),
                "cashSessionId", SESS1, "payments", List.of(obj("method", "CASH", "amount", 2500)))));
        assertThat(sale.status()).isEqualTo(201);

        JsonNode after = todaySales(ADMIN);
        assertThat(after.get("salesCount").asLong()).isEqualTo(before.get("salesCount").asLong() + 1);
        assertThat(dec(after.get("revenue")).subtract(dec(before.get("revenue")))).isEqualByComparingTo("2500");
        assertThat(dec(after.get("netCost")).subtract(dec(before.get("netCost")))).isEqualByComparingTo(cost);
        assertThat(dec(after.get("margin")).subtract(dec(before.get("margin"))))
                .isEqualByComparingTo(new BigDecimal("2500").subtract(cost));
        assertThat(dec(after.get("amountPaid")).subtract(dec(before.get("amountPaid")))).isEqualByComparingTo("2500");

        JsonNode dash = get("/api/reports/dashboard", S1, ADMIN).body();
        assertThat(dec(dash.get("todaySales").get("revenue")).subtract(dec(dashBefore.get("todaySales").get("revenue"))))
                .isEqualByComparingTo("2500");
        assertThat(dec(dash.get("monthSales").get("revenue")).subtract(dec(dashBefore.get("monthSales").get("revenue"))))
                .isEqualByComparingTo("2500");
        assertThat(dash.get("last30Days")).hasSize(30);
        assertThat(dash.get("topProducts").size()).isBetween(1, 5);
        assertThat(dash.get("registers").size()).isGreaterThanOrEqualTo(1);
        JsonNode cash = null;
        for (JsonNode m : dash.get("todayPayments")) {
            if (m.get("method").asString().equals("CASH") && m.get("direction").asString().equals("IN")) cash = m;
        }
        assertThat(cash).isNotNull();

        // le produit vendu figure dans les ventes par produit du jour
        Http prod = get("/api/reports/products?from=" + today() + "&to=" + today() + "&sort=quantity", S1, ADMIN);
        assertThat(prod.status()).isEqualTo(200);
        boolean riz = false;
        for (JsonNode p : prod.body().get("rows")) riz |= p.get("productId").asString().equals(RIZ.toString());
        assertThat(riz).isTrue();
    }

    @Test
    void sansPermissionRapports_403() throws Exception {
        assertThat(get("/api/reports/dashboard", S1, VENDEUR_PV2).status()).isEqualTo(403);
        assertThat(get("/api/reports/sales", S1, VENDEUR_PV2).status()).isEqualTo(403);
        assertThat(get("/api/reports/ventes/csv", S1, VENDEUR_PV2).status()).isEqualTo(403);
        assertThat(raw("GET", "/api/reports/dashboard", null).status()).isEqualTo(401);
    }

    @Test
    void gerantLimiteASaBoutique_neVoitPasLesAutres() throws Exception {
        JsonNode before = todaySales(GERANT_PV2);
        Http sale = post("/api/sales/counter", S1, ADMIN, js(obj(
                "sale", obj("storeLocationId", PV1, "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1))),
                "cashSessionId", SESS1, "payments", List.of(obj("method", "CASH", "amount", 1250)))));
        assertThat(sale.status()).isEqualTo(201);
        JsonNode after = todaySales(GERANT_PV2);
        assertThat(after.get("salesCount").asLong()).isEqualTo(before.get("salesCount").asLong());
        assertThat(get("/api/reports/sales", S1, GERANT_PV2).body().get("scope").asString()).isEqualTo("Vos boutiques");

        assertThat(get("/api/reports/sales?storeLocationId=" + PV1, S1, GERANT_PV2).status()).isEqualTo(403);
        assertThat(get("/api/reports/stock-alerts?stockLocationId=" + D1, S1, GERANT_PV2).status()).isEqualTo(403);
        assertThat(get("/api/reports/sales?storeLocationId=" + PV2, S1, GERANT_PV2).status()).isEqualTo(200);
        Http dash = get("/api/reports/dashboard", S1, GERANT_PV2);
        assertThat(dash.status()).isEqualTo(200);
        for (JsonNode r : dash.body().get("registers")) {
            assertThat(r.get("storeLocationId").asString()).isEqualTo(PV2.toString());
        }
        // le stock du gerant ne montre que les depots de sa boutique
        for (JsonNode a : get("/api/reports/stock-alerts", S1, GERANT_PV2).body().get("rows")) {
            if (!a.get("stockLocationId").isNull()) assertThat(a.get("stockLocationId").asString()).isEqualTo(D2.toString());
        }
    }

    @Test
    void isolementEntreprises_etLicenceExpireeToujoursConsultable() throws Exception {
        // SX : licence expiree, administrateur avec toutes les permissions
        Http dash = get("/api/reports/dashboard", SX, SX_ADMIN);
        assertThat(dash.status()).isEqualTo(200);
        assertThat(dash.body().get("monthSales").get("salesCount").asLong()).isZero();
        assertThat(dash.body().get("topProducts")).isEmpty();
        assertThat(get("/api/reports/ventes/csv", SX, SX_ADMIN).status()).isEqualTo(200);
        assertThat(get("/api/reports/stock/csv", SX, SX_ADMIN).status()).isEqualTo(200);
        // une boutique ou un depot d'une autre entreprise : inconnus
        assertThat(get("/api/reports/sales?storeLocationId=" + PV1, SX, SX_ADMIN).status()).isEqualTo(422);
        assertThat(get("/api/reports/stock-alerts?stockLocationId=" + D1, SX, SX_ADMIN).status()).isEqualTo(422);
        // aucun client de S1 dans les dettes de SX
        for (JsonNode d : get("/api/reports/debts", SX, SX_ADMIN).body().get("rows")) {
            assertThat(d.get("id").asString()).isNotIn(C1.toString(), C2.toString());
        }
    }

    @Test
    void exportCsvPourExcel() throws Exception {
        Http r = get("/api/reports/ventes/csv?groupBy=day", S1, ADMIN);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.raw().headers().firstValue("Content-Type").orElse("")).startsWith("text/csv");
        assertThat(r.raw().headers().firstValue("Content-Disposition").orElse("")).contains("rapport-ventes-");
        byte[] bytes = r.raw().body().getBytes(StandardCharsets.UTF_8);
        assertThat(r.raw().body()).startsWith("﻿Ventes");
        assertThat(r.raw().body()).contains("Periode;Nombre de ventes;CA brut").contains("TOTAL;");
        assertThat(bytes.length).isGreaterThan(100);
        for (String name : List.of("produits", "stock", "dettes-clients", "dettes-fournisseurs", "caisse", "depenses")) {
            assertThat(get("/api/reports/" + name + "/csv", S1, ADMIN).status()).as(name).isEqualTo(200);
        }
        assertThat(get("/api/reports/inconnu/csv", S1, ADMIN).status()).isEqualTo(422);
    }

    @Test
    void parametresInvalides_422() throws Exception {
        assertThat(get("/api/reports/sales?from=2026-12-10&to=2026-12-01", S1, ADMIN).status()).isEqualTo(422);
        assertThat(get("/api/reports/sales?groupBy=heure", S1, ADMIN).status()).isEqualTo(422);
        assertThat(get("/api/reports/sales?groupBy=day&from=2020-01-01&to=2026-12-01", S1, ADMIN).status()).isEqualTo(422);
        assertThat(get("/api/reports/sales?groupBy=month&from=2020-01-01&to=2026-12-01", S1, ADMIN).status()).isEqualTo(200);
        assertThat(get("/api/reports/products?sort=prix", S1, ADMIN).status()).isEqualTo(422);
        assertThat(get("/api/reports/debts?kind=autres", S1, ADMIN).status()).isEqualTo(422);
    }
}
