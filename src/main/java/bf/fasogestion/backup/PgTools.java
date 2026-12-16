package bf.fasogestion.backup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.boot.system.ApplicationHome;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Outils PostgreSQL (pg_dump, pg_restore, psql) et compte utilise pour les lancer.
 *
 * <p>Les sauvegardes et restaurations se font avec le PROPRIETAIRE du schema (spring.flyway.user, en general
 * fasogestion_owner) : le compte de l'application (fasogestion_api) ne peut ni tout lire ni recreer le schema.
 * Le mot de passe est passe par la variable d'environnement PGPASSWORD du processus fils, jamais sur la ligne
 * de commande.
 */
@Component
public class PgTools {

    private static final Pattern JDBC = Pattern.compile("^jdbc:postgresql://([^/:?]+)(?::(\\d+))?/([^?]+)(?:\\?.*)?$");
    private static final Pattern VERSION = Pattern.compile("(\\d+)(?:\\.(\\d+))?");
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    private final BackupProperties props;
    private final Environment env;

    public PgTools(BackupProperties props, Environment env) {
        this.props = props;
        this.env = env;
    }

    /** Connexion du proprietaire : URL de Flyway si elle est donnee, sinon celle de l'application. */
    public record Connection(String jdbcUrl, String host, int port, String database, String user, String password) {}

    public Connection connection() {
        String url = env.getProperty("spring.flyway.url");
        if (url == null || url.isBlank()) url = env.getProperty("spring.datasource.url", "");
        String user = env.getProperty("spring.flyway.user");
        String password = env.getProperty("spring.flyway.password");
        if (user == null || user.isBlank()) {   // pas de compte proprietaire distinct : celui de l'application
            user = env.getProperty("spring.datasource.username");
            password = env.getProperty("spring.datasource.password");
        }
        Matcher m = JDBC.matcher(url);
        if (!m.matches()) {
            throw new BackupException("Adresse de base non reconnue pour la sauvegarde : " + url
                    + " (attendu jdbc:postgresql://hote:port/base).");
        }
        int port = m.group(2) == null ? 5432 : Integer.parseInt(m.group(2));
        return new Connection(url, m.group(1), port, m.group(3), user, password == null ? "" : password);
    }

    /** Chemin d'un outil (pg_dump, pg_restore, psql). */
    public Path tool(String name) {
        String exe = WINDOWS ? name + ".exe" : name;
        for (Path dir : candidateDirs()) {
            Path p = dir.resolve(exe);
            if (Files.isRegularFile(p)) return p;
        }
        if (props.pgBin() != null && !props.pgBin().isBlank()) {
            throw new BackupException(exe + " introuvable dans " + props.pgBin()
                    + " (reglage fasogestion.backup.pg-bin / FG_PG_BIN).");
        }
        throw new BackupException(exe + " introuvable. Indiquez le dossier bin de PostgreSQL dans le reglage "
                + "fasogestion.backup.pg-bin (variable FG_PG_BIN), par exemple C:\\Program Files\\PostgreSQL\\17\\bin.");
    }

    /** Dossiers essayes, dans l'ordre. */
    List<Path> candidateDirs() {
        List<Path> dirs = new ArrayList<>();
        if (props.pgBin() != null && !props.pgBin().isBlank()) {
            dirs.add(Path.of(props.pgBin()));
            return dirs;   // reglage explicite : on ne cherche pas ailleurs
        }
        // Installateur Windows : PostgreSQL embarque dans <programme>\pgsql\bin, a cote de fasogestion.jar
        try {
            Path home = new ApplicationHome(PgTools.class).getDir().toPath();
            dirs.add(home.resolve("pgsql").resolve("bin"));
        } catch (RuntimeException ignored) {
            // lancement depuis un IDE : pas de dossier de programme
        }
        String path = System.getenv("PATH");
        if (path != null) {
            for (String d : path.split(java.io.File.pathSeparator)) if (!d.isBlank()) dirs.add(Path.of(d.trim()));
        }
        if (WINDOWS) {
            Path pf = Path.of(Optional.ofNullable(System.getenv("ProgramFiles")).orElse("C:\\Program Files"), "PostgreSQL");
            try (var s = Files.list(pf)) {
                s.filter(Files::isDirectory)
                        .sorted(Comparator.comparingInt(PgTools::majorOf).reversed())
                        .forEach(d -> dirs.add(d.resolve("bin")));
            } catch (IOException ignored) {
                // PostgreSQL n'est pas installe a l'emplacement habituel
            }
        }
        return dirs;
    }

    private static int majorOf(Path dir) {
        Matcher m = VERSION.matcher(dir.getFileName().toString());
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** "pg_dump (PostgreSQL) 17.2" -> 17. */
    public static int major(String versionText) {
        Matcher m = VERSION.matcher(versionText == null ? "" : versionText);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    public String version(String tool) {
        Result r = run(List.of(tool(tool).toString(), "--version"), Map.of(), Duration.ofSeconds(30), null);
        if (r.exitCode() != 0) throw new BackupException(tool + " ne demarre pas : " + r.stderr());
        String v = r.stdout().trim();
        int i = v.lastIndexOf(") ");
        return i >= 0 ? v.substring(i + 2).trim() : v;
    }

    public record Result(int exitCode, String stdout, String stderr) {}

    /**
     * Lance un outil avec le mot de passe du proprietaire dans PGPASSWORD. La sortie standard est gardee
     * seulement si {@code stdoutFile} est nul (petites sorties : --version, --list).
     */
    public Result run(List<String> command, Map<String, String> extraEnv, Duration timeout, Path stdoutFile) {
        Path err = null;
        Path out = null;
        try {
            err = Files.createTempFile("fg-pg-", ".err");
            out = stdoutFile != null ? stdoutFile : Files.createTempFile("fg-pg-", ".out");
            ProcessBuilder pb = new ProcessBuilder(command).redirectError(err.toFile()).redirectOutput(out.toFile());
            Map<String, String> e = pb.environment();
            Connection c = connection();
            e.put("PGPASSWORD", c.password());
            e.put("PGCONNECT_TIMEOUT", "10");
            e.put("PGAPPNAME", "fasogestion-sauvegarde");
            e.put("PGCLIENTENCODING", "UTF8");
            e.remove("PGOPTIONS");
            e.putAll(extraEnv);
            Process p = pb.start();
            if (!p.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                throw new BackupException("Operation trop longue (plus de " + timeout.toMinutes() + " min) : arretee.");
            }
            String stdout = stdoutFile == null ? Files.readString(out, StandardCharsets.UTF_8) : "";
            return new Result(p.exitValue(), stdout, tail(Files.readString(err, StandardCharsets.UTF_8)));
        } catch (IOException ex) {
            throw new BackupException("Impossible de lancer " + command.getFirst() + " : " + ex.getMessage(), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new BackupException("Operation interrompue.", ex);
        } finally {
            deleteQuietly(err);
            if (stdoutFile == null) deleteQuietly(out);
        }
    }

    /** Arguments de connexion communs (jamais le mot de passe). */
    public List<String> connectionArgs() {
        Connection c = connection();
        return Arrays.asList("--host", c.host(), "--port", String.valueOf(c.port()), "--username", c.user(),
                "--dbname", c.database(), "--no-password");
    }

    /** Fin du message d'erreur (les longs scripts peuvent produire beaucoup de lignes). */
    private static String tail(String s) {
        String t = s.strip();
        return t.length() <= 2000 ? t : "..." + t.substring(t.length() - 2000);
    }

    static void deleteQuietly(Path p) {
        if (p == null) return;
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
            // fichier temporaire : sans importance
        }
    }
}
