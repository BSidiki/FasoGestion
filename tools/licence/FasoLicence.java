// FasoGestion - outil de l'EDITEUR pour fabriquer les cles de licence (ne pas livrer aux commercants).
//
// Programme Java en un seul fichier, sans dependance : il se lance directement avec Java 21,
// depuis le dossier du depot (PowerShell ou invite de commandes) :
//
//   java tools\licence\FasoLicence.java cles D:\FasoGestion-editeur
//       -> cree la paire de cles de l'editeur : editeur-cle-privee.txt (SECRETE) et editeur-cle-publique.txt
//
//   java tools\licence\FasoLicence.java signer --cle-privee D:\FasoGestion-editeur\editeur-cle-privee.txt `
//        --entreprise 0f6c...-....-uuid --code WK --formule PRO --periode ANNUEL --debut 2026-12-16
//       -> affiche la cle a envoyer au commercant (--fin AAAA-MM-JJ facultatif : sinon debut + 1 mois ou 1 an - 1 jour)
//
//   java tools\licence\FasoLicence.java lire --cle-publique D:\FasoGestion-editeur\editeur-cle-publique.txt FG1.xxxx.yyyy
//       -> verifie la signature et affiche le contenu d'une cle
//
// Format d'une cle : FG1.<contenu>.<signature>
//   contenu   = JSON en UTF-8, encode en Base64 URL sans "=" (entreprise, formule, dates, numero de serie) ;
//   signature = signature Ed25519 de ces octets par la cle privee de l'editeur, en Base64 URL sans "=".
// L'application ne contient que la cle PUBLIQUE : elle peut verifier une cle, jamais en fabriquer une.
// Voir docs/LICENCE.md.

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDate;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class FasoLicence {

    static final Base64.Encoder B64URL = Base64.getUrlEncoder().withoutPadding();
    static final Base64.Decoder B64URL_DEC = Base64.getUrlDecoder();

    public static void main(String[] args) throws Exception {
        if (args.length == 0) { usage(); return; }
        switch (args[0]) {
            case "cles" -> keys(args);
            case "signer" -> sign(options(args));
            case "lire" -> read(args);
            default -> usage();
        }
    }

    static void usage() {
        System.out.println("""
            Usage :
              java tools\\licence\\FasoLicence.java cles <dossier>
              java tools\\licence\\FasoLicence.java signer --cle-privee <fichier> --entreprise <code d'installation>
                   --code <code entreprise> --formule ESSENTIEL|PRO|MULTI --periode MENSUEL|ANNUEL
                   --debut AAAA-MM-JJ [--fin AAAA-MM-JJ] [--serie <numero>]
              java tools\\licence\\FasoLicence.java lire --cle-publique <fichier> <cle>""");
    }

    static void keys(String[] args) throws Exception {
        if (args.length < 2) { usage(); return; }
        Path dir = Path.of(args[1]);
        Files.createDirectories(dir);
        Path priv = dir.resolve("editeur-cle-privee.txt"), pub = dir.resolve("editeur-cle-publique.txt");
        if (Files.exists(priv)) {
            System.err.println("ERREUR : " + priv + " existe deja. Une nouvelle paire rendrait invalides toutes les cles deja vendues.");
            System.exit(1);
        }
        KeyPair kp = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Files.writeString(priv, Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded()) + System.lineSeparator());
        Files.writeString(pub, Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()) + System.lineSeparator());
        System.out.println("Cle privee (A GARDER SECRETE, a sauvegarder hors de l'ordinateur) : " + priv);
        System.out.println("Cle publique (a mettre dans application.yml, fasogestion.license.public-key) : " + pub);
        System.out.println();
        System.out.println(Files.readString(pub).trim());
    }

    static void sign(Map<String, String> o) throws Exception {
        String privFile = need(o, "cle-privee");
        UUID store = UUID.fromString(need(o, "entreprise").trim());
        String code = need(o, "code").trim().toUpperCase();
        String plan = need(o, "formule").trim().toUpperCase();
        String period = switch (need(o, "periode").trim().toUpperCase()) {
            case "MENSUEL", "MONTHLY", "MOIS" -> "MONTHLY";
            case "ANNUEL", "YEARLY", "AN" -> "YEARLY";
            default -> throw new IllegalArgumentException("--periode : MENSUEL ou ANNUEL");
        };
        LocalDate starts = LocalDate.parse(need(o, "debut").trim());
        LocalDate ends = o.containsKey("fin") ? LocalDate.parse(o.get("fin").trim())
                : (period.equals("MONTHLY") ? starts.plusMonths(1) : starts.plusYears(1)).minusDays(1);
        if (ends.isBefore(starts)) throw new IllegalArgumentException("--fin avant --debut");
        if (!code.matches("[A-Z0-9_-]{1,30}") || !plan.matches("[A-Z0-9_]{1,30}")) {
            throw new IllegalArgumentException("--code et --formule : lettres, chiffres, - et _ seulement");
        }
        String serial = o.getOrDefault("serie", "FG-" + LocalDate.now().toString().replace("-", "") + "-" + randomSuffix());
        if (!serial.matches("[A-Za-z0-9_-]{4,60}")) throw new IllegalArgumentException("--serie : 4 a 60 caracteres A-Z 0-9 - _");

        // ordre des champs fixe ; les valeurs sont deja controlees (pas de caractere a echapper)
        String json = "{\"v\":1,\"serial\":\"" + serial + "\",\"store\":\"" + store + "\",\"storeCode\":\"" + code
                + "\",\"plan\":\"" + plan + "\",\"period\":\"" + period + "\",\"starts\":\"" + starts
                + "\",\"ends\":\"" + ends + "\",\"issued\":\"" + LocalDate.now() + "\"}";
        byte[] payload = json.getBytes(StandardCharsets.UTF_8);

        PrivateKey key = KeyFactory.getInstance("Ed25519")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getMimeDecoder().decode(Files.readString(Path.of(privFile)).trim())));
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(key);
        s.update(payload);
        String licence = "FG1." + B64URL.encodeToString(payload) + "." + B64URL.encodeToString(s.sign());

        System.err.println("Entreprise " + code + " (" + store + ") : formule " + plan + " " + period
                + ", du " + starts + " au " + ends + " inclus, numero " + serial);
        System.out.println(licence);
    }

    static void read(String[] args) throws Exception {
        Map<String, String> o = options(args);
        String licence = o.get("_");
        if (licence == null) { usage(); return; }
        String[] parts = licence.replaceAll("\\s", "").split("\\.");
        if (parts.length != 3 || !parts[0].equals("FG1")) throw new IllegalArgumentException("Ce n'est pas une cle FasoGestion (FG1.xxx.yyy)");
        byte[] payload = B64URL_DEC.decode(parts[1]);
        System.out.println(new String(payload, StandardCharsets.UTF_8));
        if (o.containsKey("cle-publique")) {
            PublicKey pub = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(
                    Base64.getMimeDecoder().decode(Files.readString(Path.of(o.get("cle-publique"))).trim())));
            Signature s = Signature.getInstance("Ed25519");
            s.initVerify(pub);
            s.update(payload);
            System.out.println(s.verify(B64URL_DEC.decode(parts[2])) ? "Signature VALIDE" : "Signature INVALIDE");
        }
    }

    static Map<String, String> options(String[] args) {
        Map<String, String> o = new HashMap<>();
        for (int i = 1; i < args.length; i++) {
            if (args[i].startsWith("--") && i + 1 < args.length) o.put(args[i].substring(2), args[++i]);
            else o.put("_", args[i]);
        }
        return o;
    }

    static String need(Map<String, String> o, String name) {
        String v = o.get(name);
        if (v == null || v.isBlank()) throw new IllegalArgumentException("option --" + name + " obligatoire");
        return v;
    }

    static String randomSuffix() {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 6; i++) sb.append(alphabet.charAt(r.nextInt(alphabet.length())));
        return sb.toString();
    }
}
