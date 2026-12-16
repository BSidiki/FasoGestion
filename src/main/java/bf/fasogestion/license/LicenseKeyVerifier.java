package bf.fasogestion.license;

import bf.fasogestion.common.InvalidRequestException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Verifie hors ligne qu'une cle de licence a bien ete signee par l'editeur.
 * L'application ne connait que la cle PUBLIQUE (fasogestion.license.public-key) : elle peut verifier une cle,
 * jamais en fabriquer. La cle privee reste chez l'editeur (tools/licence/FasoLicence.java).
 *
 * Sans cle publique configuree, la cle de TEST du depot est utilisee (tools/licence/test) : sa cle privee est
 * publique, donc n'importe qui peut fabriquer des licences. A remplacer avant toute installation chez un client.
 */
@Component
public class LicenseKeyVerifier {

    private static final Logger log = LoggerFactory.getLogger(LicenseKeyVerifier.class);

    /** tools/licence/test/cle-TEST-publique.txt */
    public static final String TEST_PUBLIC_KEY = "MCowBQYDK2VwAyEAYZdtPhpIimOw7thG323oS7B2nMBwyQf4Ldfde5IZ3rw=";

    private static final String PREFIX = "FG1";

    private final PublicKey publicKey;
    private final boolean testKey;
    private final JsonMapper json;

    public LicenseKeyVerifier(@Value("${fasogestion.license.public-key:}") String configuredKey, JsonMapper json) {
        this.json = json;
        String k = configuredKey == null ? "" : configuredKey.replaceAll("\\s", "");
        this.testKey = k.isEmpty() || k.equals(TEST_PUBLIC_KEY);
        if (testKey) {
            log.warn("Licences : cle publique de TEST utilisee (fasogestion.license.public-key vide). N'importe qui peut "
                    + "fabriquer une licence. Configurer la cle publique de l'editeur avant une installation chez un client "
                    + "(voir docs/LICENCE.md).");
        }
        try {
            this.publicKey = KeyFactory.getInstance("Ed25519")
                    .generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(testKey ? TEST_PUBLIC_KEY : k)));
        } catch (GeneralSecurityException | IllegalArgumentException e) {
            throw new IllegalStateException("fasogestion.license.public-key n'est pas une cle publique Ed25519 en Base64 "
                    + "(contenu de editeur-cle-publique.txt)", e);
        }
    }

    /** Vrai si les licences sont verifiees avec la cle de test du depot (a signaler a l'ecran). */
    public boolean isTestKey() { return testKey; }

    /**
     * Decode et verifie une cle. Les erreurs sont des InvalidRequestException (422) au message lisible.
     * Ne verifie PAS l'entreprise ni les dates : c'est le role de LicenseService et de fn_activate_license.
     */
    public LicenseKey verify(String text) {
        String clean = text == null ? "" : text.replaceAll("\\s", "");
        String[] parts = clean.split("\\.", -1);
        if (parts.length != 3 || !parts[0].equals(PREFIX) || parts[1].isEmpty() || parts[2].isEmpty()) {
            throw new InvalidRequestException("Ce texte n'est pas une clé de licence FasoGestion. "
                    + "Copiez la clé complète, qui commence par FG1.");
        }
        byte[] payload;
        byte[] signature;
        try {
            payload = Base64.getUrlDecoder().decode(parts[1]);
            signature = Base64.getUrlDecoder().decode(parts[2]);
        } catch (IllegalArgumentException e) {
            throw invalidSignature();
        }
        try {
            Signature s = Signature.getInstance("Ed25519");
            s.initVerify(publicKey);
            s.update(payload);
            if (!s.verify(signature)) throw invalidSignature();
        } catch (GeneralSecurityException e) {
            throw invalidSignature();
        }
        // signature valide : le contenu vient de l'editeur
        String payloadText = new String(payload, StandardCharsets.UTF_8);
        try {
            JsonNode n = json.readTree(payloadText);
            if (n.path("v").asInt() != 1) {
                throw new InvalidRequestException("Cette clé a été faite pour une version plus récente de FasoGestion : "
                        + "mettez l'application à jour.");
            }
            return new LicenseKey(text(n, "serial"), UUID.fromString(text(n, "store")), n.path("storeCode").asString(""),
                    text(n, "plan"), text(n, "period"), LocalDate.parse(text(n, "starts")),
                    LocalDate.parse(text(n, "ends")), LocalDate.parse(text(n, "issued")),
                    clean, payloadText, parts[2]);
        } catch (InvalidRequestException e) {
            throw e;
        } catch (RuntimeException e) {
            throw new InvalidRequestException("Clé de licence illisible : demandez une nouvelle clé à votre fournisseur.");
        }
    }

    private static String text(JsonNode n, String field) {
        String v = n.path(field).asString("");
        if (v.isBlank()) throw new IllegalArgumentException(field);
        return v;
    }

    private static InvalidRequestException invalidSignature() {
        return new InvalidRequestException("Clé de licence invalide : elle a été mal copiée ou n'a pas été délivrée "
                + "par FasoGestion. Vérifiez que vous avez copié la clé en entier.");
    }
}
