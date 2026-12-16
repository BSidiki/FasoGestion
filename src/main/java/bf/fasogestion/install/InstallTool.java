package bf.fasogestion.install;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.flywaydb.core.Flyway;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Outil d'installation appele par l'installateur Windows (installateur/configurer.ps1), sans demarrer Spring :
 * <pre>
 *   java -jar fasogestion.jar installer preparer --dossier C:\ProgramData\FasoGestion [--port-base 55432] [--port 8080]
 *   java -jar fasogestion.jar installer base     --dossier C:\ProgramData\FasoGestion [--parametres fichier.txt]
 * </pre>
 * <ul>
 *   <li><b>preparer</b> : cree, s'il n'existe pas encore, {@code application-local.yml} avec des mots de passe
 *       aleatoires (comptes fasogestion_owner et fasogestion_api, cle des jetons) et le mot de passe du
 *       superutilisateur PostgreSQL embarque ({@code postgres-superutilisateur.txt}, lu par initdb). Ne remplace
 *       jamais un fichier existant : une mise a jour garde les memes mots de passe.</li>
 *   <li><b>base</b> : avec le superutilisateur, execute docs/install_roles.sql (comptes et base), puis applique
 *       les migrations Flyway avec le proprietaire, puis, si aucune entreprise n'existe et qu'un fichier de
 *       parametres est fourni, execute docs/premier_administrateur.sql. Peut etre relance sans risque.</li>
 * </ul>
 * Aucun mot de passe n'est affiche. Le fichier de parametres (code, nom, login, motdepasse) est efface apres lecture.
 */
public final class InstallTool {

    static final String CONFIG = "application-local.yml";
    static final String SUPERUSER_FILE = "postgres-superutilisateur.txt";
    /** Present des que l'entreprise existe : l'installateur ne redemande alors plus nom, code et administrateur. */
    static final String COMPANY_MARKER = "entreprise-creee.txt";
    static final int DEFAULT_DB_PORT = 55432;
    static final int DEFAULT_HTTP_PORT = 8080;

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Pattern CODE = Pattern.compile("[A-Z0-9]{2,30}");
    private static final Pattern LOGIN = Pattern.compile("[A-Za-z0-9._-]{1,80}");

    private InstallTool() {}

    public static void main(String[] args) {
        try {
            run(args);
        } catch (InstallException e) {
            System.err.println("ERREUR : " + e.getMessage());
            System.exit(2);
        } catch (Exception e) {
            System.err.println("ERREUR inattendue : " + e);
            e.printStackTrace();
            System.exit(1);
        }
    }

    static void run(String[] args) throws Exception {
        if (args.length == 0) {
            throw new InstallException("commande attendue : preparer ou base");
        }
        Map<String, String> opts = options(args);
        Path dir = Path.of(required(opts, "dossier"));
        switch (args[0]) {
            case "preparer" -> prepare(dir, intOpt(opts, "port-base", DEFAULT_DB_PORT), intOpt(opts, "port", DEFAULT_HTTP_PORT));
            case "base" -> database(dir, opts.containsKey("parametres") ? Path.of(opts.get("parametres")) : null);
            default -> throw new InstallException("commande inconnue : " + args[0]);
        }
    }

    // ------------------------------------------------------------------ preparer

    static void prepare(Path dir, int dbPort, int httpPort) throws IOException {
        Files.createDirectories(dir);
        Path superuser = dir.resolve(SUPERUSER_FILE);
        if (!Files.exists(superuser)) {
            Files.writeString(superuser, secret(24), StandardCharsets.UTF_8);
            System.out.println("Mot de passe du superutilisateur PostgreSQL cree : " + superuser);
        }
        Path config = dir.resolve(CONFIG);
        if (Files.exists(config)) {
            System.out.println("Configuration existante gardee : " + config);
            return;
        }
        String yml = """
                # FasoGestion : configuration de CE poste, creee par l'installateur. Ne pas partager ce fichier.
                # Mots de passe tires au hasard a l'installation ; ils ne servent qu'entre le serveur et sa base.
                server:
                  port: %d
                spring:
                  datasource:
                    url: jdbc:postgresql://localhost:%d/fasogestion
                    username: fasogestion_api
                    password: %s
                  flyway:
                    user: fasogestion_owner
                    password: %s
                fasogestion:
                  security:
                    jwt-secret: %s
                """.formatted(httpPort, dbPort, secret(24), secret(24), jwtSecret());
        Files.writeString(config, yml, StandardCharsets.UTF_8);
        System.out.println("Configuration creee : " + config);
    }

    /** Lettres et chiffres seulement : aucun caractere a echapper en YAML, SQL ou ligne de commande. */
    static String secret(int length) {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
        StringBuilder sb = new StringBuilder(length);
        for (int i = 0; i < length; i++) {
            sb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    static String jwtSecret() {
        byte[] key = new byte[48];
        RANDOM.nextBytes(key);
        return Base64.getEncoder().encodeToString(key);
    }

    // ------------------------------------------------------------------ base

    record LocalConfig(String url, String apiPassword, String ownerPassword) {
        String adminUrl() {
            return url.replaceFirst("/fasogestion$", "/postgres");
        }
    }

    static LocalConfig readConfig(Path dir) throws IOException {
        Path config = dir.resolve(CONFIG);
        if (!Files.exists(config)) {
            throw new InstallException("configuration absente (" + config + ") : lancer d'abord la commande preparer");
        }
        String text = Files.readString(config, StandardCharsets.UTF_8);
        String url = yamlValue(text, "url");
        List<String> passwords = Pattern.compile("(?m)^\\s+password:\\s*(\\S+)\\s*$").matcher(text).results()
                .map(m -> m.group(1)).toList();
        if (url == null || passwords.size() != 2) {
            throw new InstallException("configuration illisible : " + config);
        }
        return new LocalConfig(url, passwords.get(0), passwords.get(1));
    }

    private static String yamlValue(String text, String key) {
        Matcher m = Pattern.compile("(?m)^\\s+" + key + ":\\s*(\\S+)\\s*$").matcher(text);
        return m.find() ? m.group(1) : null;
    }

    static void database(Path dir, Path parametersFile) throws Exception {
        LocalConfig cfg = readConfig(dir);
        String superPassword = Files.readString(dir.resolve(SUPERUSER_FILE), StandardCharsets.UTF_8).strip();
        Map<String, String> firstAdmin = parametersFile == null ? null : readParameters(parametersFile);

        // 1. comptes et base (superutilisateur postgres)
        try (Connection c = DriverManager.getConnection(cfg.adminUrl(), "postgres", superPassword)) {
            c.setAutoCommit(true);
            boolean dbExists;
            try (Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT 1 FROM pg_database WHERE datname = 'fasogestion'")) {
                dbExists = rs.next();
            }
            String sql = psqlScript("install_roles.sql", Map.of(
                    "owner_pw", cfg.ownerPassword(), "api_pw", cfg.apiPassword()));
            for (String statement : splitStatements(sql)) {
                if (dbExists && statement.startsWith("CREATE DATABASE")) {
                    continue;
                }
                try (Statement st = c.createStatement()) {
                    st.execute(statement);
                }
            }
            System.out.println(dbExists ? "Comptes PostgreSQL verifies, base existante gardee."
                    : "Comptes PostgreSQL et base fasogestion crees.");
        }

        // 2. schema (proprietaire, comme au demarrage du serveur)
        var result = Flyway.configure()
                .dataSource(cfg.url(), "fasogestion_owner", cfg.ownerPassword())
                .locations("classpath:db/migration")
                .validateOnMigrate(true)
                .cleanDisabled(true)
                .load()
                .migrate();
        System.out.println("Schema a jour (" + result.migrationsExecuted + " migration(s) appliquee(s)).");

        // 3. premiere entreprise et premier administrateur
        try (Connection c = DriverManager.getConnection(cfg.url(), "fasogestion_owner", cfg.ownerPassword())) {
            int stores;
            try (Statement st = c.createStatement(); ResultSet rs = st.executeQuery("SELECT count(*) FROM stores")) {
                rs.next();
                stores = rs.getInt(1);
            }
            if (stores > 0) {
                Files.writeString(dir.resolve(COMPANY_MARKER), "oui\n", StandardCharsets.UTF_8);
                System.out.println("Entreprise deja enregistree : premier administrateur non recree.");
                return;
            }
            if (firstAdmin == null) {
                throw new InstallException("aucune entreprise enregistree et aucun fichier de parametres "
                        + "(code, nom, login, motdepasse) : relancer avec --parametres");
            }
            String hash = new BCryptPasswordEncoder(10).encode(firstAdmin.get("motdepasse"));
            String sql = psqlScript("premier_administrateur.sql", Map.of(
                    "code", firstAdmin.get("code"), "nom", firstAdmin.get("nom"),
                    "login", firstAdmin.get("login"), "hash", hash));
            c.setAutoCommit(true);   // le script contient lui-meme BEGIN ... COMMIT
            try (Statement st = c.createStatement()) {
                st.execute(sql);
            }
            Files.writeString(dir.resolve(COMPANY_MARKER), "oui\n", StandardCharsets.UTF_8);
            System.out.println("Entreprise " + firstAdmin.get("code") + " et administrateur '"
                    + firstAdmin.get("login") + "' crees.");
        }
    }

    /** Fichier texte UTF-8 (avec ou sans BOM), une ligne cle=valeur ; efface apres lecture. */
    static Map<String, String> readParameters(Path file) throws IOException {
        Map<String, String> p = new LinkedHashMap<>();
        try {
            String text = Files.readString(file, StandardCharsets.UTF_8).replace("\uFEFF", "");
            for (String line : text.split("\r?\n")) {
                int eq = line.indexOf('=');
                if (eq > 0) {
                    p.put(line.substring(0, eq).strip(), line.substring(eq + 1));
                }
            }
        } finally {
            Files.deleteIfExists(file);
        }
        String code = p.getOrDefault("code", "").strip().toUpperCase();
        String nom = p.getOrDefault("nom", "").strip();
        String login = p.getOrDefault("login", "").strip();
        String password = p.getOrDefault("motdepasse", "");
        if (!CODE.matcher(code).matches()) {
            throw new InstallException("code entreprise invalide : 2 a 30 lettres ou chiffres, sans espace (ex. WK)");
        }
        if (nom.isEmpty() || nom.length() > 160) {
            throw new InstallException("nom de l'entreprise obligatoire (160 caracteres au plus)");
        }
        if (!LOGIN.matcher(login).matches()) {
            throw new InstallException("identifiant invalide : lettres, chiffres, point, tiret ou souligne");
        }
        if (password.length() < 8 || password.length() > 72) {
            throw new InstallException("mot de passe de l'administrateur : 8 caracteres au moins");
        }
        return Map.of("code", code, "nom", nom, "login", login, "motdepasse", password);
    }

    /**
     * Lit un script psql embarque (classpath:/install/) et remplace ses variables {@code :nom} par des litteraux
     * SQL correctement echappes. Les meta-commandes psql (lignes commencant par \) sont ignorees.
     */
    static String psqlScript(String name, Map<String, String> vars) throws IOException {
        String text;
        try (InputStream in = InstallTool.class.getResourceAsStream("/install/" + name)) {
            if (in == null) {
                throw new InstallException("script absent du programme : install/" + name);
            }
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\r?\n")) {
            String trimmed = line.strip();
            if (trimmed.startsWith("--") || trimmed.startsWith("\\")) {
                continue;
            }
            out.append(line).append('\n');
        }
        Matcher m = Pattern.compile("(?<!:):([a-z_]+)\\b").matcher(out);
        StringBuilder sql = new StringBuilder();
        while (m.find()) {
            String value = vars.get(m.group(1));
            if (value == null) {
                throw new InstallException("variable :" + m.group(1) + " sans valeur dans " + name);
            }
            m.appendReplacement(sql, Matcher.quoteReplacement(literal(value)));
        }
        m.appendTail(sql);
        return sql.toString();
    }

    static String literal(String value) {
        if (value.indexOf('\0') >= 0) {
            throw new InstallException("caractere nul interdit");
        }
        return "'" + value.replace("'", "''") + "'";
    }

    /** Decoupe sur les ; de fin de ligne, en gardant entiers les blocs DO $$ ... $$. */
    static List<String> splitStatements(String sql) {
        List<String> out = new java.util.ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inDollar = false;
        for (String line : sql.split("\n")) {
            if (line.contains("$$") && (line.indexOf("$$") == line.lastIndexOf("$$"))) {
                inDollar = !inDollar;
            }
            current.append(line).append('\n');
            if (!inDollar && line.strip().endsWith(";")) {
                String s = current.toString().strip();
                if (!s.isEmpty()) {
                    out.add(s);
                }
                current.setLength(0);
            }
        }
        if (!current.toString().isBlank()) {
            out.add(current.toString().strip());
        }
        return out;
    }

    // ------------------------------------------------------------------ options

    private static Map<String, String> options(String[] args) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 1; i < args.length; i++) {
            if (!args[i].startsWith("--") || i + 1 >= args.length) {
                throw new InstallException("option invalide : " + args[i]);
            }
            m.put(args[i].substring(2), args[++i]);
        }
        return m;
    }

    private static String required(Map<String, String> opts, String key) {
        String v = opts.get(key);
        if (v == null || v.isBlank()) {
            throw new InstallException("option --" + key + " obligatoire");
        }
        return v;
    }

    private static int intOpt(Map<String, String> opts, String key, int def) {
        return opts.containsKey(key) ? Integer.parseInt(opts.get(key)) : def;
    }

    static final class InstallException extends RuntimeException {
        InstallException(String message) {
            super(message);
        }
    }
}
