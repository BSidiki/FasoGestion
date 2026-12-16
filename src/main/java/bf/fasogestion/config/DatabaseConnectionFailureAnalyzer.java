package bf.fasogestion.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.sql.SQLException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.core.env.Environment;

/**
 * Remplace la pile d'erreurs illisible d'un echec de connexion a PostgreSQL au demarrage par un message
 * en francais qui dit quel compte a echoue, ou l'application a cherche application-local.yml et quoi faire.
 *
 * <p>Ne change aucun comportement : il n'intervient que lorsque le demarrage a deja echoue.
 */
public class DatabaseConnectionFailureAnalyzer extends AbstractFailureAnalyzer<SQLException> {

    static final String LOCAL_FILE = "application-local.yml";

    private final Environment env;

    public DatabaseConnectionFailureAnalyzer(Environment env) {
        this.env = env;
    }

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, SQLException cause) {
        String msg = String.valueOf(cause.getMessage());
        String lower = msg.toLowerCase(Locale.ROOT);
        boolean flyway = viaFlyway(rootFailure);
        String userProp = flyway ? "spring.flyway.user" : "spring.datasource.username";
        String pwProp = flyway ? "spring.flyway.password" : "spring.datasource.password";
        String pwEnv = flyway ? "FG_DB_OWNER_PASSWORD" : "FG_DB_PASSWORD";
        String user = prop(flyway ? "spring.flyway.user" : "spring.datasource.username");
        String url = prop("spring.datasource.url");

        String description;
        String action;
        if (lower.contains("password is an empty string") || lower.contains("no password was provided")) {
            description = "Connexion a PostgreSQL impossible : aucun mot de passe pour le compte '" + user + "' ("
                    + (flyway ? "Flyway, proprietaire du schema" : "application") + ").\n"
                    + "La propriete " + pwProp + " est vide : le fichier " + LOCAL_FILE
                    + " n'a pas ete lu, ou il ne contient pas ce mot de passe.\n" + localFileReport();
            action = "1. Creer les comptes une seule fois : psql -U postgres -v owner_pw=\"'...'\" -v api_pw=\"'...'\" "
                    + "-f docs/install_roles.sql\n"
                    + "2. Copier docs/application-local.example.yml en " + LOCAL_FILE + " DANS LE DOSSIER INDIQUE "
                    + "CI-DESSUS (celui qui contient pom.xml), puis remplir spring.datasource.password (fasogestion_api) "
                    + "ET spring.flyway.password (fasogestion_owner).\n"
                    + "   Variante sans fichier : variables d'environnement FG_DB_PASSWORD et FG_DB_OWNER_PASSWORD.\n"
                    + "3. Relancer depuis ce dossier : mvn spring-boot:run";
        } else if (lower.contains("password authentication failed")) {
            description = "PostgreSQL refuse le mot de passe du compte '" + user + "' (" + pwProp + " ou " + pwEnv
                    + ").\n" + localFileReport();
            action = "Verifier que le mot de passe de " + LOCAL_FILE + " est celui choisi dans docs/install_roles.sql. "
                    + "Pour le changer, en tant que postgres : ALTER ROLE " + user + " PASSWORD '...';\n"
                    + "Si le compte n'existe pas encore, executer docs/install_roles.sql.";
        } else if (lower.contains("does not exist") && lower.contains("database")) {
            description = "La base de donnees de " + url + " n'existe pas.";
            action = "Executer une fois docs/install_roles.sql en tant que postgres : il cree les comptes et la base "
                    + "fasogestion (proprietaire fasogestion_owner).";
        } else if (lower.contains("role") && lower.contains("does not exist")) {
            description = "Le compte PostgreSQL '" + user + "' n'existe pas.";
            action = "Executer une fois docs/install_roles.sql en tant que postgres (comptes fasogestion_owner, "
                    + "fasogestion_app et fasogestion_api).";
        } else if (lower.contains("connection") && (lower.contains("refused") || lower.contains("attempt failed"))) {
            description = "PostgreSQL ne repond pas a l'adresse " + url + ".";
            action = "Demarrer le service PostgreSQL 16 (Windows : services.msc, service postgresql-x64-16) "
                    + "ou corriger spring.datasource.url / FG_DB_URL.";
        } else {
            return null; // autre erreur PostgreSQL : laisser l'analyse par defaut
        }
        return new FailureAnalysis(description, action, cause);
    }

    private static boolean viaFlyway(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c.getClass().getName().startsWith("org.flywaydb.")) return true;
            if (c.getCause() == c) break;
        }
        return false;
    }

    private String prop(String key) {
        try {
            String v = env.getProperty(key);
            return v == null || v.isBlank() ? "(non defini)" : v;
        } catch (RuntimeException e) {
            return "(illisible)";
        }
    }

    /** Dossier de lancement et presence du fichier local : la cause la plus frequente au premier demarrage. */
    static String localFileReport() {
        Path dir = Path.of("").toAbsolutePath();
        Path file = dir.resolve(LOCAL_FILE);
        boolean found = Files.isRegularFile(file);
        StringBuilder sb = new StringBuilder();
        sb.append("Dossier de lancement : ").append(dir).append('\n');
        sb.append("Fichier ").append(file).append(found ? " : TROUVE" : " : ABSENT");
        if (!found && Files.isRegularFile(dir.resolve(LOCAL_FILE + ".txt"))) {
            sb.append(" (un fichier ").append(LOCAL_FILE).append(".txt existe : retirer l'extension .txt ajoutee "
                    + "par le Bloc-notes)");
        }
        if (!Files.isRegularFile(dir.resolve("pom.xml"))) {
            sb.append("\nAttention : ce dossier ne contient pas pom.xml ; l'application n'est pas lancee depuis la "
                    + "racine du projet.");
        }
        return sb.toString();
    }
}
