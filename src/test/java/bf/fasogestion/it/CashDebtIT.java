package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CashDebtIT extends AbstractIT {

    private UUID newRegister(String code) throws Exception {
        Http r = post("/api/cash-registers", S1, ADMIN, js(obj("storeLocationId", PV1, "code", code, "name", "Caisse " + code)));
        assertThat(r.status()).isEqualTo(201);
        return id(r);
    }

    private UUID newCustomer(String code) throws Exception {
        Http r = post("/api/customers", S1, ADMIN, js(obj("code", code, "name", "Client " + code)));
        assertThat(r.status()).isEqualTo(201);
        return id(r);
    }

    private UUID creditSale(UUID customer, int kg) throws Exception {
        Http s = post("/api/sales/counter", S1, ADMIN, js(obj("sale", obj("storeLocationId", PV1, "customerId", customer,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", kg))), "payments", List.of())));
        assertThat(s.status()).isEqualTo(201);
        return id(s);
    }

    @Test
    void sessionDeCaisse_ouvertureMouvementsReglementCloture() throws Exception {
        UUID register = newRegister("IT-A");
        Http open = post("/api/cash-sessions", S1, ADMIN, js(obj("cashRegisterId", register, "openingAmount", 10000)));
        assertThat(open.status()).isEqualTo(201);
        UUID session = id(open);
        assertThat(open.body().get("status").asString()).isEqualTo("OPEN");
        Http again = post("/api/cash-sessions", S1, ADMIN, js(obj("cashRegisterId", register, "openingAmount", 0)));
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.body().get("code").asString()).isEqualTo("FG002");
        assertThat(get("/api/cash-registers", S1, ADMIN).body().toString()).contains(session.toString());

        // client a credit : deux ventes (2 500 puis 1 250), reglement especes de 3 000 -> les plus anciennes d'abord
        UUID client = newCustomer("IT-CA");
        UUID v1 = creditSale(client, 2), v2 = creditSale(client, 1);
        Http st = get("/api/customers/" + client + "/statement", S1, ADMIN);
        assertThat(dec(st.body().get("outstanding"))).isEqualByComparingTo("3750");
        assertThat(st.body().get("openDocuments")).hasSize(2);
        Http pay = post("/api/customers/" + client + "/payments", S1, ADMIN, js(obj("amount", 3000, "method", "CASH",
                "cashSessionId", session)));
        assertThat(pay.status()).isEqualTo(201);
        assertThat(pay.body().get("number").asString()).startsWith("P-");
        assertThat(pay.body().get("allocations")).hasSize(2);
        assertThat(dec(pay.body().get("partyOutstanding"))).isEqualByComparingTo("750");
        assertThat(saleRemaining(v1)).isEqualByComparingTo("0");
        assertThat(saleRemaining(v2)).isEqualByComparingTo("750");

        // reglement de 1 000 en Orange Money : 750 sur la vente, 250 d'avance (encours -250)
        Http om = post("/api/customers/" + client + "/payments", S1, ADMIN, js(obj("amount", 1000, "method", "ORANGE_MONEY",
                "reference", "OM-1")));
        assertThat(dec(om.body().get("unallocated"))).isEqualByComparingTo("250");
        assertThat(dec(om.body().get("partyOutstanding"))).isEqualByComparingTo("-250");
        // annulation : la dette revient
        Http ann = post("/api/payments/" + id(om) + "/cancel", S1, ADMIN, js(obj("reason", "Erreur de saisie")));
        assertThat(ann.status()).isEqualTo(200);
        assertThat(ann.body().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(dec(ann.body().get("partyOutstanding"))).isEqualByComparingTo("750");

        // retrait manuel puis cloture : attendu 10 000 + 3 000 - 2 000 = 11 000, compte 10 900
        Http w = post("/api/cash-sessions/" + session + "/movements", S1, ADMIN, js(obj("direction", "OUT", "amount", 2000,
                "description", "Depot en banque")));
        assertThat(w.status()).isEqualTo(200);
        assertThat(dec(w.body().get("expectedCash"))).isEqualByComparingTo("11000");
        Http close = post("/api/cash-sessions/" + session + "/close", S1, ADMIN, js(obj("actualAmount", 10900)));
        assertThat(close.status()).isEqualTo(200);
        assertThat(close.body().get("status").asString()).isEqualTo("CLOSED");
        assertThat(dec(close.body().get("expectedCash"))).isEqualByComparingTo("11000");
        assertThat(dec(close.body().get("differenceAmount"))).isEqualByComparingTo("-100");
        assertThat(close.body().get("movements")).hasSize(2);

        // session cloturee : plus d'encaissement, plus de mouvement, pas de seconde cloture
        assertThat(post("/api/customers/" + client + "/payments", S1, ADMIN, js(obj("amount", 100, "method", "CASH",
                "cashSessionId", session))).status()).isEqualTo(422);
        assertThat(post("/api/cash-sessions/" + session + "/movements", S1, ADMIN, js(obj("direction", "IN",
                "amount", 10, "description", "x"))).status()).isEqualTo(422);
        assertThat(post("/api/cash-sessions/" + session + "/close", S1, ADMIN, js(obj("actualAmount", 0))).status())
                .isEqualTo(409);
        // annuler un paiement especes d'une session cloturee : FG002
        Http late = post("/api/payments/" + id(pay) + "/cancel", S1, ADMIN, js(obj("reason", "trop tard")));
        assertThat(late.status()).isEqualTo(409);
        assertThat(late.body().get("code").asString()).isEqualTo("FG002");
        // la session apparait dans l'historique
        assertThat(get("/api/cash-sessions?cashRegisterId=" + register, S1, ADMIN).body().get("total").asLong()).isEqualTo(1);
    }

    @Test
    void reglementCibleEtDettesFournisseur() throws Exception {
        UUID client = newCustomer("IT-CB");
        UUID v1 = creditSale(client, 2), v2 = creditSale(client, 2);
        // la vente demandee d'abord, meme si elle est plus recente
        Http pay = post("/api/customers/" + client + "/payments", S1, ADMIN, js(obj("amount", 2500, "method", "MOOV_MONEY",
                "documentIds", List.of(v2))));
        assertThat(pay.status()).isEqualTo(201);
        assertThat(saleRemaining(v2)).isEqualByComparingTo("0");
        assertThat(saleRemaining(v1)).isEqualByComparingTo("2500");
        // vente d'un autre client : 422 ; especes sans session : 422 ; vendeur sans PAYMENT_MANAGE : 403
        UUID autre = creditSale(C1, 1);
        assertThat(post("/api/customers/" + client + "/payments", S1, ADMIN, js(obj("amount", 100, "method", "MOOV_MONEY",
                "documentIds", List.of(autre)))).status()).isEqualTo(422);
        assertThat(post("/api/customers/" + client + "/payments", S1, ADMIN, js(obj("amount", 100, "method", "CASH")))
                .status()).isEqualTo(422);
        assertThat(post("/api/customers/" + client + "/payments", S1, VENDEUR_PV2, js(obj("amount", 100,
                "method", "MOOV_MONEY"))).status()).isEqualTo(403);
        Http bal = get("/api/customers/balances?q=IT-CB", S1, ADMIN);
        assertThat(bal.body().get("items")).hasSize(1);
        assertThat(dec(bal.body().get("items").get(0).get("outstanding"))).isEqualByComparingTo("2500");

        // fournisseur : achat confirme de 10 000, reglement partiel 6 000 puis avance
        Http f = post("/api/suppliers", S1, ADMIN, js(obj("code", "IT-F", "name", "Fournisseur IT")));
        UUID fournisseur = id(f);
        Http achat = post("/api/purchases", S1, ADMIN, js(obj("supplierId", fournisseur,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 20, "unitCost", 500)))));
        assertThat(post("/api/purchases/" + id(achat) + "/confirm", S1, ADMIN, "{}").status()).isEqualTo(200);
        Http s1 = get("/api/suppliers/" + fournisseur + "/statement", S1, ADMIN);
        assertThat(dec(s1.body().get("outstanding"))).isEqualByComparingTo("10000");
        Http p1 = post("/api/suppliers/" + fournisseur + "/payments", S1, ADMIN, js(obj("amount", 6000,
                "method", "BANK_TRANSFER", "reference", "VIR-1")));
        assertThat(p1.status()).isEqualTo(201);
        assertThat(p1.body().get("direction").asString()).isEqualTo("OUT");
        assertThat(dec(p1.body().get("partyOutstanding"))).isEqualByComparingTo("4000");
        Http p2 = post("/api/suppliers/" + fournisseur + "/payments", S1, ADMIN, js(obj("amount", 5000,
                "method", "ORANGE_MONEY")));
        assertThat(dec(p2.body().get("allocated"))).isEqualByComparingTo("4000");
        assertThat(dec(p2.body().get("partyOutstanding"))).isEqualByComparingTo("-1000");
        assertThat(jdbc.sql("SELECT amount_paid FROM purchases WHERE id = ?").param(id(achat)).query(BigDecimal.class).single())
                .isEqualByComparingTo("10000");
        assertThat(get("/api/payments?supplierId=" + fournisseur, S1, ADMIN).body().get("total").asLong()).isEqualTo(2);
    }

    @Test
    void caisse_droitsEtIsolement() throws Exception {
        UUID register = newRegister("IT-B");
        // le vendeur de PV2 n'a ni CASH_OPEN_CLOSE ni acces a PV1
        assertThat(post("/api/cash-sessions", S1, VENDEUR_PV2, js(obj("cashRegisterId", register, "openingAmount", 0)))
                .status()).isEqualTo(403);
        // la liste des caisses du vendeur est limitee a sa boutique
        for (var r : get("/api/cash-registers", S1, VENDEUR_PV2).body()) {
            assertThat(r.get("storeLocationId").asString()).isEqualTo(PV2.toString());
        }
        // caisse d'une autre entreprise, montant negatif
        assertThat(post("/api/cash-sessions", S1, ADMIN, js(obj("cashRegisterId", Ids.of("CAISSE1_SX"), "openingAmount", 0)))
                .status()).isEqualTo(422);
        assertThat(post("/api/cash-sessions", S1, ADMIN, js(obj("cashRegisterId", register, "openingAmount", -5)))
                .status()).isEqualTo(400);
        // l'application ne peut plus ecrire une session directement (V8)
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> tx.executeWithoutResult(s ->
                        jdbc.sql("UPDATE cash_sessions SET status = 'CLOSED' WHERE id = ?").param(SESS1).update()))
                .rootCause().hasMessageContaining("permission denied");
    }

    private BigDecimal saleRemaining(UUID sale) {
        return jdbc.sql("SELECT remaining_due FROM v_sales_balance WHERE sale_id = ?").param(sale).query(BigDecimal.class).single();
    }
}
