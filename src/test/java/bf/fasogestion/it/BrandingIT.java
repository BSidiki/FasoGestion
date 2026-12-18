package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** Personnalisation de l'apparence (V11) : couleurs, logo, nom affiche, slogan, message des tickets. */
class BrandingIT extends AbstractIT {

    static final String PNG = "data:image/png;base64,"
            + "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNk+M9QDwADhgGAWjR9awAAAABJRU5ErkJggg==";

    @AfterEach
    void defaut() {
        tx.executeWithoutResult(s -> jdbc.sql("DELETE FROM store_branding").update());
    }

    @Test
    void parDefautRienNestPersonnalise() throws Exception {
        Http r = get("/api/branding", S1, VENDEUR_PV2);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("customized").asBoolean()).isFalse();
        assertThat(r.body().get("primaryColor").isNull()).isTrue();
        assertThat(r.body().get("logo").isNull()).isTrue();
        assertThat(r.body().get("storeName").asString()).isNotBlank();
    }

    @Test
    void lAdministrateurPersonnaliseEtToutLeMondeVoit() throws Exception {
        Map<String, Object> b = new HashMap<>();
        b.put("displayName", "  Alimentation   Wend-Konta ");
        b.put("slogan", "La qualité au juste prix");
        b.put("primaryColor", "#1D4ED8");
        b.put("accentColor", "#fbbf24");
        b.put("ticketMessage", "Merci de votre visite !");
        b.put("logo", PNG);
        Http r = put("/api/branding", S1, ADMIN, json.writeValueAsString(b));
        assertThat(r.status()).as(r.raw().body()).isEqualTo(200);
        assertThat(r.body().get("displayName").asString()).isEqualTo("Alimentation Wend-Konta");
        assertThat(r.body().get("primaryColor").asString()).isEqualTo("#1d4ed8");
        assertThat(r.body().get("customized").asBoolean()).isTrue();

        Http seen = get("/api/branding", S1, VENDEUR_PV2);
        assertThat(seen.body().get("slogan").asString()).isEqualTo("La qualité au juste prix");
        assertThat(seen.body().get("ticketMessage").asString()).isEqualTo("Merci de votre visite !");
        assertThat(seen.body().get("logo").asString()).isEqualTo(PNG);

        // une autre entreprise garde l'apparence par defaut
        assertThat(get("/api/branding", SX, SX_ADMIN).body().get("customized").asBoolean()).isFalse();

        // journal d'audit, sans les octets du logo
        String audit = jdbc.sql("SELECT new_values::text FROM audit_logs WHERE entity_name = 'store_branding' ORDER BY id DESC LIMIT 1")
                .query(String.class).single();
        assertThat(audit).contains("#1d4ed8").contains("image/png").doesNotContain("iVBOR");

        // retour a l'apparence FasoGestion
        Http reset = delete("/api/branding", S1, ADMIN);
        assertThat(reset.status()).isEqualTo(200);
        assertThat(reset.body().get("customized").asBoolean()).isFalse();
    }

    @Test
    void unVendeurNePeutPasModifier() throws Exception {
        Http r = put("/api/branding", S1, VENDEUR_PV2, "{\"slogan\":\"Pirate\"}");
        assertThat(r.status()).isEqualTo(403);
        assertThat(delete("/api/branding", S1, VENDEUR_PV2).status()).isEqualTo(403);
    }

    /** V12 : licence expiree ou absente, la personnalisation ne peut plus etre modifiee (FG011). */
    @Test
    void licenceExpireeInterditLaPersonnalisation() throws Exception {
        java.util.UUID reglages = Ids.of("SX_reglages");
        assertThat(get("/api/branding", SX, reglages).status()).isEqualTo(200);   // lecture permise
        Http r = put("/api/branding", SX, reglages, "{\"slogan\":\"Nouveau slogan\"}");
        assertThat(r.status()).as(r.raw().body()).isEqualTo(403);
        assertThat(r.body().get("code").asString()).isEqualTo("FG011");
        // la base refuse aussi l'ecriture directe (trigger V12), meme sans passer par l'application
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> jdbc.sql(
                "INSERT INTO store_branding(store_id, slogan) VALUES (?, 'x')").param(SX).update()))
                .satisfies(e -> assertThat(bf.fasogestion.db.SqlErrors.findSqlException(e).orElseThrow().getSQLState())
                        .isEqualTo("FG011"));
        assertThat(jdbc.sql("SELECT count(*) FROM store_branding WHERE store_id = ?").param(SX).query(Integer.class).single()).isZero();
    }

    @Test
    void valeursRefusees() throws Exception {
        assertThat(err("{\"primaryColor\":\"vert\"}")).contains("#RRGGBB");
        assertThat(err("{\"primaryColor\":\"#a7f3d0\"}")).contains("trop claire");
        assertThat(err("{\"accentColor\":\"#1e293b\"}")).contains("trop foncée");
        assertThat(err("{\"slogan\":\"" + "x".repeat(121) + "\"}")).contains("120");
        assertThat(err("{\"logo\":\"data:image/svg+xml;base64,PHN2Zz48L3N2Zz4=\"}")).contains("PNG, JPEG ou WebP");
        // un fichier texte deguise en PNG
        String fake = "data:image/png;base64," + Base64.getEncoder().encodeToString("pas une image".getBytes());
        assertThat(err("{\"logo\":\"" + fake + "\"}")).contains("ne correspond pas");
        String big = "data:image/png;base64," + Base64.getEncoder().encodeToString(new byte[400 * 1024]);
        assertThat(err("{\"logo\":\"" + big + "\"}")).contains("trop lourd");
        assertThat(jdbc.sql("SELECT count(*) FROM store_branding").query(Integer.class).single()).isZero();
    }

    @Test
    void toutVideRevientAuDefaut() throws Exception {
        put("/api/branding", S1, ADMIN, "{\"slogan\":\"Un slogan\"}");
        Http r = put("/api/branding", S1, ADMIN, "{\"slogan\":\"   \",\"primaryColor\":\"\"}");
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("customized").asBoolean()).isFalse();
        assertThat(jdbc.sql("SELECT count(*) FROM store_branding").query(Integer.class).single()).isZero();
    }

    private String err(String body) throws Exception {
        Http r = put("/api/branding", S1, ADMIN, body);
        assertThat(r.status()).as(r.raw().body()).isEqualTo(422);
        return r.body().get("detail").asString();
    }
}
