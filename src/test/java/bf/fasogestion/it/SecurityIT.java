package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Etape 5 : Spring Security remplace les en-tetes provisoires X-FG-User / X-FG-Store. */
class SecurityIT extends AbstractIT {

    @Test
    void connexion_renvoieUnJetonEtLesPermissions() throws Exception {
        Http r = login("S1", "vendeur2", ItDatabase.PASSWORD);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("token").asString()).isNotBlank();
        assertThat(r.body().get("storeId").asString()).isEqualTo(S1.toString());
        assertThat(r.body().get("permissions").toString())
                .contains("SALE_CREATE", "SALE_VALIDATE", "PRODUCT_READ", "STOCK_READ").doesNotContain("PRODUCT_MANAGE");
        assertThat(jdbc.sql("SELECT last_login_at IS NOT NULL FROM users WHERE id = ?").param(VENDEUR_PV2)
                .query(Boolean.class).single()).isTrue();

        Http me = raw("GET", "/api/auth/me", null, "Authorization", "Bearer " + r.body().get("token").asString());
        assertThat(me.status()).isEqualTo(200);
        assertThat(me.body().get("username").asString()).isEqualTo("vendeur2");
    }

    @Test
    void mauvaisMotDePasse_entrepriseInconnue_compteInactif_memeReponse401() throws Exception {
        for (Http r : new Http[] {login("S1", "admin", "faux"), login("ZZ", "admin", ItDatabase.PASSWORD),
                login("S1", "ancien", ItDatabase.PASSWORD), login("S1", "personne", ItDatabase.PASSWORD)}) {
            assertThat(r.status()).isEqualTo(401);
            assertThat(r.body().get("code").asString()).isEqualTo("UNAUTHENTICATED");
            assertThat(r.body().get("detail").asString()).isEqualTo("Identifiants incorrects");
        }
    }

    @Test
    void sansJeton_401_etLesAnciensEnTetesNeSuffisentPlus() throws Exception {
        Http r = raw("GET", "/api/license", null);
        assertThat(r.status()).isEqualTo(401);
        assertThat(r.raw().headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
        assertThat(r.body().get("code").asString()).isEqualTo("UNAUTHENTICATED");

        Http old = raw("GET", "/api/license", null, "X-FG-User", ADMIN.toString(), "X-FG-Store", S1.toString());
        assertThat(old.status()).isEqualTo(401);

        Http forged = raw("GET", "/api/license", null, "Authorization", "Bearer eyJhbGciOiJIUzI1NiJ9.e30.abc");
        assertThat(forged.status()).isEqualTo(401);
    }

    @Test
    void permissionAbsente_403() throws Exception {
        Http r = post("/api/products", S1, VENDEUR_PV2, "{\"name\":\"Interdit\",\"baseUnitId\":\"" + unit("UNIT")
                + "\",\"purchasePrice\":1,\"sellingPrice\":2}");
        assertThat(r.status()).isEqualTo(403);
        assertThat(r.body().get("code").asString()).isEqualTo("ACCESS_DENIED");

        Http sansRole = get("/api/products", S1, STAGIAIRE);
        assertThat(sansRole.status()).isEqualTo(403);
        // l'ecran licence reste ouvert a tout utilisateur connecte
        assertThat(get("/api/license", S1, STAGIAIRE).status()).isEqualTo(200);
    }

    @Test
    void compteDesactiveApresConnexion_jetonRefuseImmediatement() throws Exception {
        Http r = login("S1", "stagiaire", ItDatabase.PASSWORD);
        String token = r.body().get("token").asString();
        assertThat(raw("GET", "/api/license", null, "Authorization", "Bearer " + token).status()).isEqualTo(200);
        try (var c = ItDatabase.ownerConnection(); var s = c.createStatement()) {
            s.execute("UPDATE users SET active = false WHERE username = 'stagiaire'");
        }
        try {
            Http after = raw("GET", "/api/license", null, "Authorization", "Bearer " + token);
            assertThat(after.status()).isEqualTo(401);
        } finally {
            try (var c = ItDatabase.ownerConnection(); var s = c.createStatement()) {
                s.execute("UPDATE users SET active = true WHERE username = 'stagiaire'");
            }
        }
    }
}
