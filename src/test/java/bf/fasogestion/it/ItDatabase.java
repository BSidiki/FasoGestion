package bf.fasogestion.it;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import org.springframework.core.io.ClassPathResource;

/**
 * Base PostgreSQL reelle des tests d'integration. Variables d'environnement :
 *   FG_IT_ADMIN_URL      (defaut jdbc:postgresql://localhost:5432/postgres)
 *   FG_IT_ADMIN_USER     (defaut postgres)      FG_IT_ADMIN_PASSWORD (defaut postgres)
 *   FG_IT_DB             (defaut fasogestion_it) : supprimee puis recreee a chaque campagne.
 * L'administrateur cree les 3 roles comme docs/install_roles.sql, puis Flyway applique V1..V6 avec
 * fasogestion_owner et l'application se connecte avec fasogestion_api.
 */
public final class ItDatabase {

    public static final String OWNER = "fasogestion_owner";
    public static final String OWNER_PW = "owner_it_pw";
    public static final String API = "fasogestion_api";
    public static final String API_PW = "api_it_pw";
    /** Mot de passe de tous les utilisateurs de test (hache en BCrypt apres le chargement du jeu de donnees). */
    public static final String PASSWORD = "Wend-Konta-2026";

    static final String ADMIN_URL = env("FG_IT_ADMIN_URL", "jdbc:postgresql://localhost:5432/postgres");
    static final String ADMIN_USER = env("FG_IT_ADMIN_USER", "postgres");
    static final String ADMIN_PW = env("FG_IT_ADMIN_PASSWORD", "postgres");
    static final String DB = env("FG_IT_DB", "fasogestion_it");

    private static boolean created;
    private static boolean fixtureLoaded;

    private ItDatabase() {}

    public static synchronized String jdbcUrl() {
        if (!created) {
            create();
            created = true;
        }
        return ADMIN_URL.substring(0, ADMIN_URL.lastIndexOf('/') + 1) + DB;
    }

    private static void create() {
        try (Connection c = DriverManager.getConnection(ADMIN_URL, ADMIN_USER, ADMIN_PW);
             Statement s = c.createStatement()) {
            s.execute("""
                DO $$ BEGIN
                  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='fasogestion_app')   THEN CREATE ROLE fasogestion_app NOLOGIN; END IF;
                  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='fasogestion_owner') THEN CREATE ROLE fasogestion_owner LOGIN; END IF;
                  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname='fasogestion_api')   THEN CREATE ROLE fasogestion_api LOGIN; END IF;
                END $$""");
            s.execute("ALTER ROLE " + OWNER + " NOSUPERUSER NOCREATEROLE NOCREATEDB PASSWORD '" + OWNER_PW + "'");
            s.execute("ALTER ROLE " + API + " NOSUPERUSER NOCREATEROLE NOCREATEDB PASSWORD '" + API_PW + "'");
            s.execute("GRANT fasogestion_app TO " + API);
            s.execute("DROP DATABASE IF EXISTS " + DB + " WITH (FORCE)");
            s.execute("CREATE DATABASE " + DB + " OWNER " + OWNER + " ENCODING 'UTF8' TEMPLATE template0");
        } catch (Exception e) {
            throw new IllegalStateException("PostgreSQL indisponible pour les tests d'integration (" + ADMIN_URL
                    + "). Voir README, section Tests.", e);
        }
    }

    /** Charge le jeu de donnees avec le proprietaire (apres Flyway). */
    public static synchronized void loadFixtureOnce() {
        if (fixtureLoaded) return;
        try (Connection c = ownerConnection(); Statement s = c.createStatement()) {
            String sql = new ClassPathResource("it_fixture.sql").getContentAsString(StandardCharsets.UTF_8);
            s.execute(sql);
            try (var ps = c.prepareStatement("UPDATE users SET password_hash = ?")) {
                ps.setString(1, "{bcrypt}" + new org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder().encode(PASSWORD));
                ps.executeUpdate();
            }
            fixtureLoaded = true;
        } catch (Exception e) {
            throw new IllegalStateException("Chargement du jeu de donnees impossible", e);
        }
    }

    public static Connection ownerConnection() throws java.sql.SQLException {
        return DriverManager.getConnection(jdbcUrl(), OWNER, OWNER_PW);
    }

    private static String env(String k, String def) {
        String v = System.getenv(k);
        return v == null || v.isBlank() ? def : v;
    }
}
