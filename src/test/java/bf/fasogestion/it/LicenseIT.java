package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.LocalDate;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** Ecran "Licence" : v_license_status (V6) et activation par cle signee (V9). */
class LicenseIT extends AbstractIT {

    static final UUID SL = Ids.of("SL"), SL_ADMIN = Ids.of("SL_admin");
    static final Path TEST_PRIVATE_KEY = Path.of("tools/licence/test/cle-TEST-privee.txt");

    @Test
    void licenceActive() throws Exception {
        Http r = get("/api/license", S1, ADMIN);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("state").asString()).isEqualTo("ACTIVE");
        assertThat(r.body().get("planCode").asString()).isEqualTo("MULTI");
        assertThat(r.body().get("planName").asString()).isEqualTo("Multi-boutiques");
        assertThat(r.body().get("graceDays").asInt()).isEqualTo(7);
        assertThat(r.body().get("canSell").asBoolean()).isTrue();
        assertThat(r.body().get("canManageUsersAndLocations").asBoolean()).isTrue();
        assertThat(r.body().get("installationCode").asString()).isEqualTo(S1.toString());
        assertThat(r.body().get("storeCode").asString()).isEqualTo("S1");
        assertThat(r.body().get("testKey").asBoolean()).isTrue();
    }

    @Test
    void licenceExpireeToujoursConsultable() throws Exception {
        Http r = get("/api/license", SX, SX_ADMIN);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("state").asString()).isEqualTo("EXPIRED");
        assertThat(r.body().get("canSell").asBoolean()).isFalse();
        assertThat(r.body().get("canManageUsersAndLocations").asBoolean()).isFalse();
    }

    /** Parcours complet avec une cle fabriquee par l'outil de l'editeur (tools/licence/FasoLicence.java). */
    @Test
    void activationParCleDeLOutilEditeur() throws Exception {
        assertThat(get("/api/license", SL, SL_ADMIN).body().get("state").asString()).isEqualTo("NONE");
        Http blocked = post("/api/categories", SL, SL_ADMIN, "{\"name\":\"Boissons\"}");
        assertThat(blocked.status()).isEqualTo(403);
        assertThat(blocked.body().get("code").asString()).isEqualTo("FG011");

        LocalDate today = LocalDate.now(java.time.ZoneId.of("Africa/Ouagadougou"));
        String key = tool("signer", "--cle-privee", TEST_PRIVATE_KEY.toString(), "--entreprise", SL.toString(),
                "--code", "SL", "--formule", "PRO", "--periode", "ANNUEL", "--debut", today.toString(),
                "--serie", "IT-SL-001");
        // la cle peut arriver coupee en plusieurs lignes (courriel, WhatsApp) : les blancs sont ignores
        String pasted = key.substring(0, 40) + "\n  " + key.substring(40);
        Http r = post("/api/license/activate", SL, SL_ADMIN, json.writeValueAsString(Map.of("key", pasted)));
        assertThat(r.status()).as(r.raw().body()).isEqualTo(200);
        assertThat(r.body().get("state").asString()).isEqualTo("ACTIVE");
        assertThat(r.body().get("planCode").asString()).isEqualTo("PRO");
        assertThat(r.body().get("billingPeriod").asString()).isEqualTo("YEARLY");
        assertThat(r.body().get("licenseSerial").asString()).isEqualTo("IT-SL-001");
        assertThat(r.body().get("endsAt").asString()).startsWith(today.plusYears(1).toString());
        assertThat(post("/api/categories", SL, SL_ADMIN, "{\"name\":\"Boissons\"}").status()).isEqualTo(201);

        // la meme cle ne s'enregistre qu'une fois
        Http again = post("/api/license/activate", SL, SL_ADMIN, json.writeValueAsString(Map.of("key", key)));
        assertThat(again.status()).isEqualTo(422);
        assertThat(again.body().get("detail").asString()).contains("déjà enregistrée");

        // une cle plus courte que la licence en cours est refusee par la base (FG012)
        String shorter = sign(SL, "SL", "ESSENTIEL", "MONTHLY", today, today.plusMonths(1), "IT-SL-002", testPrivateKey());
        Http sh = post("/api/license/activate", SL, SL_ADMIN, json.writeValueAsString(Map.of("key", shorter)));
        assertThat(sh.status()).isEqualTo(422);
        assertThat(sh.body().get("code").asString()).isEqualTo("FG012");

        // renouvellement : une nouvelle cle plus longue remplace la precedente
        String renew = sign(SL, "SL", "MULTI", "YEARLY", today, today.plusYears(2), "IT-SL-003", testPrivateKey());
        Http rn = post("/api/license/activate", SL, SL_ADMIN, json.writeValueAsString(Map.of("key", renew)));
        assertThat(rn.status()).as(rn.raw().body()).isEqualTo(200);
        assertThat(rn.body().get("planCode").asString()).isEqualTo("MULTI");
        assertThat(rn.body().get("licenseSerial").asString()).isEqualTo("IT-SL-003");
    }

    @Test
    void cleFaitePourUneAutreEntrepriseRefusee() throws Exception {
        LocalDate today = LocalDate.now();
        String forSl = sign(SL, "SL", "MULTI", "YEARLY", today, today.plusYears(5), "IT-AUTRE-1", testPrivateKey());
        Http r = post("/api/license/activate", SX, SX_ADMIN, json.writeValueAsString(Map.of("key", forSl)));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("detail").asString()).contains("autre entreprise");
        assertThat(get("/api/license", SX, SX_ADMIN).body().get("state").asString()).isEqualTo("EXPIRED");
    }

    @Test
    void cleModifieeOuFabriqueeAilleursRefusee() throws Exception {
        LocalDate today = LocalDate.now();
        // un commercant change la date de fin dans le contenu : la signature ne correspond plus
        String key = sign(SX, "SX", "PRO", "MONTHLY", today, today.plusMonths(1), "IT-FRAUDE-1", testPrivateKey());
        String[] p = key.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(p[1]), StandardCharsets.UTF_8)
                .replace(today.plusMonths(1).toString(), today.plusYears(10).toString());
        String forged = p[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes(StandardCharsets.UTF_8))
                + "." + p[2];
        Http r = post("/api/license/activate", SX, SX_ADMIN, json.writeValueAsString(Map.of("key", forged)));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("detail").asString()).contains("invalide");

        // cle signee avec une autre cle privee que celle de l'editeur
        PrivateKey other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair().getPrivate();
        String foreign = sign(SX, "SX", "PRO", "MONTHLY", today, today.plusMonths(1), "IT-FRAUDE-2", other);
        assertThat(post("/api/license/activate", SX, SX_ADMIN, json.writeValueAsString(Map.of("key", foreign))).status())
                .isEqualTo(422);

        // texte quelconque
        Http junk = post("/api/license/activate", SX, SX_ADMIN, "{\"key\":\"bonjour\"}");
        assertThat(junk.status()).isEqualTo(422);
        assertThat(junk.body().get("detail").asString()).contains("FG1");
        assertThat(get("/api/license", SX, SX_ADMIN).body().get("state").asString()).isEqualTo("EXPIRED");
    }

    @Test
    void activationReserveeAuxAdministrateurs() throws Exception {
        LocalDate today = LocalDate.now();
        String key = sign(S1, "S1", "MULTI", "YEARLY", today, today.plusYears(3), "IT-VENDEUR-1", testPrivateKey());
        Http r = post("/api/license/activate", S1, VENDEUR_PV2, json.writeValueAsString(Map.of("key", key)));
        assertThat(r.status()).isEqualTo(403);
        // l'etat de la licence reste consultable par tous
        assertThat(get("/api/license", S1, VENDEUR_PV2).status()).isEqualTo(200);
    }

    // ------------------------------------------------------------------ outils

    /** Lance l'outil de l'editeur comme le ferait NBS (java tools/licence/FasoLicence.java ...). */
    private static String tool(String... args) throws Exception {
        var cmd = new java.util.ArrayList<String>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        cmd.add("tools/licence/FasoLicence.java");
        cmd.addAll(java.util.List.of(args));
        Process pr = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        String out = new String(pr.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(pr.waitFor(60, TimeUnit.SECONDS)).isTrue();
        assertThat(pr.exitValue()).as(out).isZero();
        return out.lines().filter(l -> l.startsWith("FG1.")).findFirst().orElseThrow();
    }

    static PrivateKey testPrivateKey() throws Exception {
        byte[] der = Base64.getMimeDecoder().decode(Files.readString(TEST_PRIVATE_KEY).trim());
        return KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    /** Meme format que l'outil de l'editeur. */
    static String sign(UUID store, String code, String plan, String period, LocalDate starts, LocalDate ends,
                       String serial, PrivateKey key) throws Exception {
        String json = "{\"v\":1,\"serial\":\"" + serial + "\",\"store\":\"" + store + "\",\"storeCode\":\"" + code
                + "\",\"plan\":\"" + plan + "\",\"period\":\"" + period + "\",\"starts\":\"" + starts
                + "\",\"ends\":\"" + ends + "\",\"issued\":\"" + LocalDate.now() + "\"}";
        byte[] payload = json.getBytes(StandardCharsets.UTF_8);
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(key);
        s.update(payload);
        Base64.Encoder b = Base64.getUrlEncoder().withoutPadding();
        return "FG1." + b.encodeToString(payload) + "." + b.encodeToString(s.sign());
    }
}
