package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ExpenseAdminIT extends AbstractIT {

    private BigDecimal expectedCash(UUID session) {
        return jdbc.sql("SELECT expected_cash FROM v_cash_session_totals WHERE cash_session_id = ?").param(session)
                .query(BigDecimal.class).single();
    }

    private Http as(String token, String method, String path, String body) throws Exception {
        return body == null ? raw(method, path, null, "Authorization", "Bearer " + token)
                : raw(method, path, body, "Authorization", "Bearer " + token, "Content-Type", "application/json");
    }

    @Test
    void depenses_especesEtMobileMoney_annulation() throws Exception {
        Http cat = post("/api/expense-categories", S1, ADMIN, js(obj("code", "transport", "name", "Transport")));
        assertThat(cat.status()).isEqualTo(201);
        assertThat(cat.body().get("code").asString()).isEqualTo("TRANSPORT");
        UUID category = id(cat);

        BigDecimal caisse = expectedCash(SESS1);
        Http e = post("/api/expenses", S1, ADMIN, js(obj("expenseCategoryId", category, "description", "Taxi livraison",
                "amount", 1500, "method", "CASH", "cashSessionId", SESS1)));
        assertThat(e.status()).isEqualTo(201);
        assertThat(e.body().get("number").asString()).startsWith("DEP-");
        assertThat(e.body().get("storeLocationId").asString()).isEqualTo(PV1.toString());   // boutique de la caisse
        assertThat(e.body().get("status").asString()).isEqualTo("CONFIRMED");
        assertThat(expectedCash(SESS1)).isEqualByComparingTo(caisse.subtract(new BigDecimal("1500")));
        assertThat(jdbc.sql("SELECT movement_type FROM cash_movements WHERE payment_id = ?")
                .param(UUID.fromString(e.body().get("paymentId").asString())).query(String.class).single()).isEqualTo("EXPENSE");

        // le paiement d'une depense ne s'annule que par la depense
        assertThat(post("/api/payments/" + e.body().get("paymentId").asString() + "/cancel", S1, ADMIN,
                js(obj("reason", "x"))).status()).isEqualTo(422);
        Http c = post("/api/expenses/" + id(e) + "/cancel", S1, ADMIN, js(obj("reason", "Double saisie")));
        assertThat(c.status()).isEqualTo(200);
        assertThat(c.body().get("status").asString()).isEqualTo("CANCELLED");
        assertThat(expectedCash(SESS1)).isEqualByComparingTo(caisse);
        assertThat(post("/api/expenses/" + id(e) + "/cancel", S1, ADMIN, js(obj("reason", "encore"))).status()).isEqualTo(409);

        // Orange Money sans caisse, depense generale sans boutique
        Http om = post("/api/expenses", S1, ADMIN, js(obj("expenseCategoryId", category, "description", "Credit telephone",
                "amount", 2000, "method", "ORANGE_MONEY", "reference", "OM-9")));
        assertThat(om.status()).isEqualTo(201);
        assertThat(om.body().get("storeLocationId").isNull()).isTrue();
        assertThat(om.body().get("method").asString()).isEqualTo("ORANGE_MONEY");
        assertThat(get("/api/expenses?categoryId=" + category, S1, ADMIN).body().get("total").asLong()).isEqualTo(2);

        // refus : especes sans session, caisse d'une autre boutique, categorie inconnue, vendeur sans droit
        assertThat(post("/api/expenses", S1, ADMIN, js(obj("expenseCategoryId", category, "description", "x",
                "amount", 10, "method", "CASH"))).status()).isEqualTo(422);
        assertThat(post("/api/expenses", S1, ADMIN, js(obj("expenseCategoryId", category, "description", "x",
                "amount", 10, "method", "CASH", "cashSessionId", SESS1, "storeLocationId", PV2))).status()).isEqualTo(422);
        assertThat(post("/api/expenses", S1, ADMIN, js(obj("expenseCategoryId", UUID.randomUUID(), "description", "x",
                "amount", 10, "method", "OTHER"))).status()).isEqualTo(422);
        assertThat(post("/api/expenses", S1, VENDEUR_PV2, js(obj("expenseCategoryId", category, "description", "x",
                "amount", 10, "method", "OTHER"))).status()).isEqualTo(403);
    }

    @Test
    void utilisateurs_creationRolesBoutiquesEtMotDePasse() throws Exception {
        Http role = post("/api/roles", S1, ADMIN, js(obj("code", "caissier", "name", "Caissier",
                "permissions", List.of("SALE_CREATE", "SALE_VALIDATE", "CASH_OPEN_CLOSE", "PRODUCT_READ"))));
        assertThat(role.status()).isEqualTo(201);
        assertThat(role.body().get("code").asString()).isEqualTo("CAISSIER");
        assertThat(role.body().get("permissions")).hasSize(4);

        Http u = post("/api/users", S1, ADMIN, js(obj("username", "awa", "password", "Caisse-PV1-2026",
                "firstName", "Awa", "lastName", "Traore", "roleIds", List.of(id(role)), "storeLocationIds", List.of(PV1))));
        assertThat(u.status()).isEqualTo(201);
        assertThat(u.body().has("passwordHash")).isFalse();
        UUID awa = id(u);
        Http dup = post("/api/users", S1, ADMIN, js(obj("username", "awa", "password", "Autre-mot-de-passe")));
        assertThat(dup.status()).isEqualTo(409);

        // connexion du nouveau compte, permissions du role, boutique limitee
        Http login = login("S1", "awa", "Caisse-PV1-2026");
        assertThat(login.status()).isEqualTo(200);
        String tok = login.body().get("token").asString();
        assertThat(login.body().get("permissions").toString()).contains("CASH_OPEN_CLOSE").doesNotContain("USER_MANAGE");
        assertThat(as(tok, "GET", "/api/users", null).status()).isEqualTo(403);
        assertThat(as(tok, "POST", "/api/sales", js(obj("storeLocationId", PV2,
                "lines", List.of(obj("productUnitId", RIZ_KG, "quantity", 1))))).status()).isEqualTo(403);

        // changement de son mot de passe : l'ancien est exige
        assertThat(as(tok, "POST", "/api/auth/password", js(obj("currentPassword", "faux-mot-de-passe",
                "newPassword", "Nouveau-2026-ok"))).status()).isEqualTo(422);
        assertThat(as(tok, "POST", "/api/auth/password", js(obj("currentPassword", "Caisse-PV1-2026",
                "newPassword", "Nouveau-2026-ok"))).status()).isEqualTo(204);
        assertThat(login("S1", "awa", "Caisse-PV1-2026").status()).isEqualTo(401);
        assertThat(login("S1", "awa", "Nouveau-2026-ok").status()).isEqualTo(200);

        // retrait du role : effet immediat ; desactivation : jeton refuse
        Http upd = put("/api/users/" + awa, S1, ADMIN, js(obj("firstName", "Awa", "active", true, "roleIds", List.of(),
                "storeLocationIds", List.of())));
        assertThat(upd.status()).isEqualTo(200);
        assertThat(upd.body().get("roles")).isEmpty();
        assertThat(as(tok, "GET", "/api/cash-registers", null).status()).isEqualTo(200);
        assertThat(as(tok, "GET", "/api/cash-sessions", null).status()).isEqualTo(403);
        assertThat(put("/api/users/" + awa, S1, ADMIN, js(obj("active", false, "roleIds", List.of(),
                "storeLocationIds", List.of()))).status()).isEqualTo(200);
        assertThat(as(tok, "GET", "/api/auth/me", null).status()).isEqualTo(401);

        // reinitialisation par l'administrateur, puis reactivation
        assertThat(post("/api/users/" + awa + "/password", S1, ADMIN, js(obj("newPassword", "Reinit-2026-ok"))).status())
                .isEqualTo(204);
        assertThat(put("/api/users/" + awa, S1, ADMIN, js(obj("active", true, "roleIds", List.of(id(role)),
                "storeLocationIds", List.of(PV1)))).status()).isEqualTo(200);
        assertThat(login("S1", "awa", "Reinit-2026-ok").status()).isEqualTo(200);
    }

    @Test
    void gardeFous_dernierAdministrateurRolesSystemeLicence() throws Exception {
        // l'administrateur ne peut ni se desactiver ni retirer le dernier USER_MANAGE actif
        assertThat(put("/api/users/" + ADMIN, S1, ADMIN, js(obj("active", false, "roleIds", List.of(Ids.of("R_ADMIN")),
                "storeLocationIds", List.of()))).status()).isEqualTo(422);
        Http sansRole = put("/api/users/" + ADMIN, S1, ADMIN, js(obj("active", true, "roleIds", List.of(),
                "storeLocationIds", List.of())));
        assertThat(sansRole.status()).isEqualTo(422);
        Http admin = get("/api/roles", S1, ADMIN);
        for (var r : admin.body()) {
            if (r.get("code").asString().equals("ADMIN")) {
                assertThat(r.get("systemRole").asBoolean()).isTrue();
                assertThat(r.get("permissions").size()).isEqualTo(21);
            }
        }
        assertThat(put("/api/roles/" + Ids.of("R_ADMIN"), S1, ADMIN, js(obj("code", "ADMIN", "name", "Admin",
                "permissions", List.of("SALE_CREATE")))).status()).isEqualTo(422);
        assertThat(put("/api/roles/" + Ids.of("R_VENDEUR"), S1, ADMIN, js(obj("code", "VENTE", "name", "Vendeur",
                "permissions", List.of("SALE_CREATE")))).status()).isEqualTo(422);
        assertThat(post("/api/roles", S1, ADMIN, js(obj("code", "X", "name", "X", "permissions", List.of("INCONNUE"))))
                .status()).isEqualTo(422);
        // rien n'a change : l'administrateur garde ses droits
        assertThat(get("/api/users/" + ADMIN, S1, ADMIN).body().get("roles")).hasSize(1);
        assertThat(get("/api/permissions", S1, ADMIN).body()).hasSize(21);
        // role et boutique d'une autre entreprise
        assertThat(post("/api/users", S1, ADMIN, js(obj("username", "intrus", "password", "Mot-de-passe-1",
                "roleIds", List.of(Ids.of("RX_ADMIN"))))).status()).isEqualTo(422);
        assertThat(post("/api/users", S1, ADMIN, js(obj("username", "intrus", "password", "Mot-de-passe-1",
                "storeLocationIds", List.of(SX_PV)))).status()).isEqualTo(422);
        // licence expiree : creation d'utilisateur refusee par la base (FG011)
        Http sx = post("/api/users", SX, SX_ADMIN, js(obj("username", "nouveau", "password", "Mot-de-passe-1")));
        assertThat(sx.status()).isEqualTo(403);
        assertThat(sx.body().get("code").asString()).isEqualTo("FG011");
        // mot de passe trop court, identifiant invalide
        assertThat(post("/api/users", S1, ADMIN, js(obj("username", "court", "password", "abc"))).status()).isEqualTo(400);
        assertThat(post("/api/users", S1, ADMIN, js(obj("username", "avec espace", "password", "Mot-de-passe-1")))
                .status()).isEqualTo(400);
    }
}
