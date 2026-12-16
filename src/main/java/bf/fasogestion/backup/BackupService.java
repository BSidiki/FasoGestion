package bf.fasogestion.backup;

import bf.fasogestion.backup.BackupMeta.Company;
import bf.fasogestion.backup.BackupViews.BackupView;
import bf.fasogestion.backup.BackupViews.CopyResult;
import bf.fasogestion.backup.BackupViews.Drive;
import bf.fasogestion.backup.BackupViews.ExternalBackup;
import bf.fasogestion.backup.BackupViews.LastRun;
import bf.fasogestion.backup.BackupViews.Overview;
import bf.fasogestion.backup.BackupViews.RestoreResult;
import bf.fasogestion.backup.BackupViews.ToolsStatus;
import bf.fasogestion.backup.BackupViews.VerifyResult;
import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileStore;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Sauvegarde et restauration de TOUTE la base (pg_dump / psql), depuis l'ecran Administration > Sauvegardes.
 *
 * <ul>
 *   <li><b>Sauvegarde</b> : pg_dump au format personnalise, dans un instantane exporte (pg_export_snapshot) ou
 *       sont aussi comptees les lignes de chaque table ; le tout range dans une archive .fgbak.</li>
 *   <li><b>Restauration</b> : sauvegarde de securite, mode maintenance, puis UN SEUL script dans UNE SEULE
 *       transaction (psql --single-transaction) : DROP OWNED BY proprietaire, schema et donnees de la sauvegarde,
 *       controle des nombres de lignes. Au moindre ecart ou erreur, PostgreSQL annule tout : la base reste
 *       exactement comme avant.</li>
 *   <li><b>Verification</b> (essai a blanc) : le meme script, termine par une erreur volontaire qui annule la
 *       transaction. Prouve qu'une sauvegarde se restaure sans rien changer.</li>
 * </ul>
 * Une seule operation a la fois (verrou), et pas de licence exigee : sauvegarder est toujours permis (V6).
 */
@Service
public class BackupService {

    private static final Logger log = LoggerFactory.getLogger(BackupService.class);
    private static final ZoneId ZONE = ZoneId.of("Africa/Ouagadougou");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH'h'mm'm'ss", Locale.ROOT);
    private static final Pattern SAFE_NAME = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9_.-]{0,200}\\.fgbak$");
    public static final String COPY_FOLDER = "FasoGestion-sauvegardes";
    public static final String CONFIRMATION_WORD = "RESTAURER";
    static final String DRY_RUN_MARK = "FG_ESSAI_REUSSI";
    static final String MISMATCH_MARK = "FG_RESTAURATION_INCOMPLETE";

    private final BackupProperties props;
    private final PgTools tools;
    private final JsonMapper json;
    private final JdbcClient jdbc;
    private final DataSource dataSource;
    private final Flyway flyway;
    private final MaintenanceFilter maintenance;
    private final PasswordEncoder passwords;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile LastRun lastAutomatic;

    public BackupService(BackupProperties props, PgTools tools, JsonMapper json, JdbcClient jdbc,
                         DataSource dataSource, Flyway flyway, MaintenanceFilter maintenance,
                         PasswordEncoder passwords) {
        this.props = props;
        this.tools = tools;
        this.json = json;
        this.jdbc = jdbc;
        this.dataSource = dataSource;
        this.flyway = flyway;
        this.maintenance = maintenance;
        this.passwords = passwords;
    }

    // ------------------------------------------------------------------ consultation

    public Overview overview() {
        List<BackupView> list = list();
        return new Overview(directory().toString(), props.schedule(), scheduleText(props.schedule()),
                props.keepAutomatic(), props.keepSafety(), props.hasMirror() ? props.mirrorDirectory() : null,
                toolsStatus(), lastAutomatic, latestSchemaVersion().map(MigrationVersion::getVersion).orElse(null),
                list);
    }

    public List<BackupView> list() {
        Path dir = directory();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(BackupArchive.EXTENSION))
                    .map(this::view)
                    .sorted(Comparator.comparing((BackupView v) -> v.createdAt() == null ? "" : v.createdAt()).reversed())
                    .toList();
        } catch (IOException e) {
            throw new BackupException("Dossier des sauvegardes illisible (" + dir + ") : " + e.getMessage(), e);
        }
    }

    public Path file(String name) {
        if (name == null || !SAFE_NAME.matcher(name).matches() || name.contains("..")) {
            throw new DocumentNotFoundException("Sauvegarde");
        }
        Path p = directory().resolve(name);
        if (!Files.isRegularFile(p)) throw new DocumentNotFoundException("Sauvegarde");
        return p;
    }

    public ToolsStatus toolsStatus() {
        try {
            Path pgDump = tools.tool("pg_dump");
            String dumpVersion = tools.version("pg_dump");
            tools.tool("psql");
            tools.tool("pg_restore");
            String server = jdbc.sql("SELECT current_setting('server_version')").query(String.class).single();
            if (PgTools.major(dumpVersion) < PgTools.major(server)) {
                return new ToolsStatus(false, pgDump.toString(), dumpVersion, server, "pg_dump " + dumpVersion
                        + " est plus ancien que le serveur PostgreSQL " + server
                        + " : indiquez le dossier bin de PostgreSQL " + PgTools.major(server) + " (FG_PG_BIN).");
            }
            return new ToolsStatus(true, pgDump.toString(), dumpVersion, server, null);
        } catch (BackupException e) {
            return new ToolsStatus(false, null, null, null, e.getMessage());
        }
    }

    // ------------------------------------------------------------------ sauvegarde

    /** Sauvegarde manuelle depuis l'interface. */
    public BackupView createManual(CurrentUser user, String label) {
        checkSingleCompany();
        return withLock(() -> createLocked(BackupKind.MANUAL, clean(label), user.username()));
    }

    /** Sauvegarde planifiee : jamais d'exception, le resultat est garde pour l'ecran. */
    public void runAutomatic(String why) {
        if (!lock.tryLock()) {
            log.info("Sauvegarde automatique ({}) sautee : une autre operation est en cours", why);
            return;
        }
        try {
            BackupView v = createLocked(BackupKind.AUTO, null, "automatique");
            String mirrorMsg = null;
            if (props.hasMirror()) {
                try {
                    copyTo(file(v.name()), Path.of(props.mirrorDirectory()), false);
                    rotate(Path.of(props.mirrorDirectory()), BackupKind.AUTO, props.keepAutomatic());
                } catch (RuntimeException e) {
                    mirrorMsg = "Sauvegarde faite, mais copie vers " + props.mirrorDirectory() + " impossible : " + e.getMessage();
                    log.warn(mirrorMsg);
                }
            }
            lastAutomatic = new LastRun(now().toString(), mirrorMsg == null, v.name(), mirrorMsg);
            log.info("Sauvegarde automatique ({}) : {}", why, v.name());
        } catch (RuntimeException e) {
            lastAutomatic = new LastRun(now().toString(), false, null, e.getMessage());
            log.error("Sauvegarde automatique ({}) en echec : {}", why, e.getMessage());
        } finally {
            lock.unlock();
        }
    }

    /** Date de la plus recente sauvegarde automatique du dossier. */
    public Optional<OffsetDateTime> lastAutomaticDate() {
        return list().stream().filter(v -> v.kind() == BackupKind.AUTO && v.createdAt() != null)
                .map(v -> OffsetDateTime.parse(v.createdAt())).max(Comparator.naturalOrder());
    }

    private BackupView createLocked(BackupKind kind, String label, String createdBy) {
        Path work = workDirectory();
        Path dump = work.resolve(UUID.randomUUID() + ".dump");
        Path part = null;
        try {
            String dumpVersion = tools.version("pg_dump");
            PgTools.Connection c = tools.connection();
            BackupMeta meta;
            try (java.sql.Connection cx = DriverManager.getConnection(c.jdbcUrl(), c.user(), c.password())) {
                cx.setAutoCommit(false);
                cx.setTransactionIsolation(java.sql.Connection.TRANSACTION_REPEATABLE_READ);
                cx.setReadOnly(true);
                String snapshot;
                String serverVersion;
                try (Statement st = cx.createStatement();
                     ResultSet rs = st.executeQuery("SELECT pg_export_snapshot(), current_setting('server_version')")) {
                    rs.next();
                    snapshot = rs.getString(1);
                    serverVersion = rs.getString(2);
                }
                if (PgTools.major(dumpVersion) < PgTools.major(serverVersion)) {
                    throw new BackupException("pg_dump " + dumpVersion + " est plus ancien que le serveur PostgreSQL "
                            + serverVersion + " : indiquez le dossier bin de PostgreSQL " + PgTools.major(serverVersion)
                            + " dans le reglage fasogestion.backup.pg-bin (FG_PG_BIN).");
                }
                String schemaVersion = schemaVersion(cx);
                List<Company> companies = companies(cx);
                Map<String, Long> counts = tableCounts(cx);

                List<String> cmd = new ArrayList<>();
                cmd.add(tools.tool("pg_dump").toString());
                cmd.addAll(tools.connectionArgs());
                cmd.addAll(List.of("--format=custom", "--snapshot=" + snapshot, "--file=" + dump));
                PgTools.Result r = tools.run(cmd, Map.of(), props.toolTimeout(), null);
                if (r.exitCode() != 0) throw new BackupException("pg_dump a echoue : " + r.stderr());
                cx.commit();

                meta = new BackupMeta(BackupMeta.FORMAT, now().toString(), kind, label, createdBy, schemaVersion,
                        serverVersion, dumpVersion, BackupArchive.sha256(dump), Files.size(dump), companies, counts);
            }
            String name = newName(baseName(meta.companies()) + "_" + now().format(STAMP), kind);
            part = work.resolve(name + ".part");
            BackupArchive.write(part, meta, dump, json);
            Path target = directory().resolve(name);
            Files.move(part, target, StandardCopyOption.ATOMIC_MOVE);
            journal(name, BackupArchive.sha256(target), Files.size(target), null);
            if (kind == BackupKind.AUTO) rotate(directory(), kind, props.keepAutomatic());
            if (kind == BackupKind.SAFETY) rotate(directory(), kind, props.keepSafety());
            return view(target);
        } catch (java.sql.SQLException | IOException e) {
            BackupException be = new BackupException("Sauvegarde impossible : " + e.getMessage(), e);
            journal(null, null, null, be.getMessage());
            throw be;
        } catch (BackupException e) {
            journal(null, null, null, e.getMessage());
            throw e;
        } finally {
            PgTools.deleteQuietly(dump);
            PgTools.deleteQuietly(part);
        }
    }

    private static String schemaVersion(java.sql.Connection cx) throws java.sql.SQLException {
        try (Statement st = cx.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT to_regclass('flyway_schema_history') IS NOT NULL")) {
                rs.next();
                if (!rs.getBoolean(1)) return null;
            }
            try (ResultSet rs = st.executeQuery("""
                    SELECT version FROM flyway_schema_history WHERE success AND version IS NOT NULL
                     ORDER BY installed_rank DESC LIMIT 1""")) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    private static List<Company> companies(java.sql.Connection cx) throws java.sql.SQLException {
        List<Company> list = new ArrayList<>();
        try (Statement st = cx.createStatement();
             ResultSet rs = st.executeQuery("SELECT id::text, code, name FROM stores ORDER BY code")) {
            while (rs.next()) list.add(new Company(rs.getString(1), rs.getString(2), rs.getString(3)));
        }
        return list;
    }

    /** Tables ordinaires et partitionnees de tous les schemas utilisateur, avec leur nombre de lignes. */
    private static final String TABLES_SQL = """
            SELECT n.nspname, c.relname FROM pg_catalog.pg_class c
              JOIN pg_catalog.pg_namespace n ON n.oid = c.relnamespace
             WHERE c.relkind IN ('r','p') AND n.nspname NOT IN ('pg_catalog','information_schema')
               AND n.nspname NOT LIKE 'pg\\_toast%' AND n.nspname NOT LIKE 'pg\\_temp%'""";

    private static Map<String, Long> tableCounts(java.sql.Connection cx) throws java.sql.SQLException {
        List<String[]> tables = new ArrayList<>();
        try (Statement st = cx.createStatement(); ResultSet rs = st.executeQuery(TABLES_SQL + " ORDER BY 1, 2")) {
            while (rs.next()) tables.add(new String[] {rs.getString(1), rs.getString(2)});
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        try (Statement st = cx.createStatement()) {
            for (String[] t : tables) {
                try (ResultSet rs = st.executeQuery("SELECT count(*) FROM " + ident(t[0]) + "." + ident(t[1]))) {
                    rs.next();
                    counts.put(t[0] + "." + t[1], rs.getLong(1));
                }
            }
        }
        return counts;
    }

    // ------------------------------------------------------------------ verification et restauration

    /** Essai de restauration a blanc : tout est rejoue puis annule. Les autres postes attendent quelques secondes. */
    public VerifyResult verify(String name) {
        checkSingleCompany();
        Path archive = file(name);
        return withLock(() -> {
            Path dump = workDirectory().resolve(UUID.randomUUID() + ".dump");
            try {
                BackupMeta meta = readMeta(archive);
                extractChecked(archive, meta, dump);
                maintenance.enter("Verification d'une sauvegarde en cours : FasoGestion revient dans quelques secondes.",
                        1, props.maintenanceWait());
                try {
                    replay(dump, meta, true);
                } finally {
                    maintenance.leave();
                }
                return new VerifyResult(name, true, now().toString(), meta.tableCounts().size(), meta.totalRows(),
                        "Sauvegarde restaurable : " + meta.tableCounts().size() + " tables et " + meta.totalRows()
                                + " lignes rejouees puis annulees, sans rien changer.");
            } catch (BackupException e) {
                return new VerifyResult(name, false, now().toString(), 0, 0, e.getMessage());
            } finally {
                PgTools.deleteQuietly(dump);
            }
        });
    }

    public record RestoreRequest(String confirmation, String password) {}

    public RestoreResult restore(CurrentUser user, String name, RestoreRequest req) {
        checkSingleCompany();
        Path archive = file(name);
        if (req == null || req.confirmation() == null || !CONFIRMATION_WORD.equalsIgnoreCase(req.confirmation().trim())) {
            throw new InvalidRequestException("Tapez le mot " + CONFIRMATION_WORD + " pour confirmer la restauration.");
        }
        String hash = jdbc.sql("SELECT password_hash FROM users WHERE id = ? AND store_id = ?")
                .params(user.userId(), user.storeId()).query(String.class).optional().orElse(null);
        if (hash == null || req.password() == null || !passwords.matches(req.password(), hash)) {
            throw new InvalidRequestException("Mot de passe incorrect : la restauration n'a pas ete lancee.");
        }
        return withLock(() -> {
            Path dump = workDirectory().resolve(UUID.randomUUID() + ".dump");
            try {
                BackupMeta meta = readMeta(archive);
                if (!meta.containsCompany(user.storeId())) {
                    throw new BackupException("Cette sauvegarde ne contient pas votre entreprise ("
                            + meta.companies().stream().map(Company::code).toList() + ") : restauration refusee.");
                }
                Optional<MigrationVersion> latest = latestSchemaVersion();
                if (meta.schemaVersion() != null && latest.isPresent()
                        && MigrationVersion.fromVersion(meta.schemaVersion()).isNewerThan(latest.get().getVersion())) {
                    throw new BackupException("Cette sauvegarde vient d'une version plus recente de FasoGestion (schema "
                            + meta.schemaVersion() + ", ce serveur : " + latest.get() + "). Mettez FasoGestion a jour avant de la restaurer.");
                }
                extractChecked(archive, meta, dump);

                // filet : etat actuel sauvegarde avant d'y toucher
                BackupView safety = createLocked(BackupKind.SAFETY, "Avant restauration de " + name, user.username());

                boolean migrated = false;
                maintenance.enter("Restauration d'une sauvegarde en cours : FasoGestion revient dans quelques instants.",
                        1, props.maintenanceWait());
                try {
                    evictConnections();
                    replay(dump, meta, false);
                    evictConnections();   // plans prepares des anciennes tables : nouvelles connexions
                    if (latest.isPresent() && (meta.schemaVersion() == null
                            || latest.get().isNewerThan(meta.schemaVersion()))) {
                        migrated = flyway.migrate().migrationsExecuted > 0;
                    }
                } finally {
                    maintenance.leave();
                }
                audit(user, name, meta, safety.name());
                log.warn("Base restauree par {} a partir de {} (securite : {})", user.username(), name, safety.name());
                return new RestoreResult(name, safety.name(), meta.schemaVersion(),
                        latestSchemaVersion().map(MigrationVersion::getVersion).orElse(null), migrated,
                        meta.tableCounts().size(), meta.totalRows());
            } finally {
                PgTools.deleteQuietly(dump);
            }
        });
    }

    private void extractChecked(Path archive, BackupMeta meta, Path dump) {
        try {
            String sha = BackupArchive.extractDump(archive, dump);
            if (!sha.equalsIgnoreCase(meta.dumpSha256())) {
                throw new BackupException("Sauvegarde abimee : son contenu ne correspond plus a son empreinte "
                        + "(copie interrompue ou support defectueux).");
            }
        } catch (IOException e) {
            throw new BackupException("Sauvegarde illisible : " + e.getMessage(), e);
        }
    }

    /**
     * Rejoue la sauvegarde dans UNE transaction : vidage du schema du proprietaire, recreation, controle des
     * nombres de lignes. {@code dryRun} : une erreur volontaire a la fin annule tout.
     */
    private void replay(Path dump, BackupMeta meta, boolean dryRun) {
        Path work = workDirectory();
        String id = UUID.randomUUID().toString();
        Path prelude = work.resolve(id + "-1.sql");
        Path script = work.resolve(id + "-2.sql");
        Path check = work.resolve(id + "-3.sql");
        try {
            PgTools.Result r = tools.run(List.of(tools.tool("pg_restore").toString(), "--file=" + script, dump.toString()),
                    Map.of(), props.toolTimeout(), null);
            if (r.exitCode() != 0) throw new BackupException("Sauvegarde illisible par pg_restore : " + r.stderr());

            String owner = tools.connection().user();
            Files.writeString(prelude, """
                    SET client_min_messages = warning;
                    SET lock_timeout = '30s';
                    DROP OWNED BY %s;
                    """.formatted(ident(owner)), StandardCharsets.UTF_8);
            Files.writeString(check, checkScript(meta, dryRun), StandardCharsets.UTF_8);

            List<String> cmd = new ArrayList<>(List.of(tools.tool("psql").toString(), "-X", "--quiet",
                    "--set=ON_ERROR_STOP=1", "--single-transaction"));
            cmd.addAll(tools.connectionArgs());
            cmd.addAll(List.of("--file=" + prelude, "--file=" + script, "--file=" + check));
            r = tools.run(cmd, Map.of(), props.toolTimeout(), work.resolve(id + ".out"));
            PgTools.deleteQuietly(work.resolve(id + ".out"));
            if (dryRun) {
                if (r.stderr().contains(DRY_RUN_MARK)) return;
                throw new BackupException(explain(r.stderr()));
            }
            if (r.exitCode() != 0) throw new BackupException(explain(r.stderr()));
        } catch (IOException e) {
            throw new BackupException("Restauration impossible : " + e.getMessage(), e);
        } finally {
            PgTools.deleteQuietly(prelude);
            PgTools.deleteQuietly(script);   // contient toutes les donnees en clair
            PgTools.deleteQuietly(check);
        }
    }

    private static String checkScript(BackupMeta meta, boolean dryRun) {
        StringBuilder sb = new StringBuilder("DO $fg$\nDECLARE n bigint;\nBEGIN\n");
        sb.append("  SELECT count(*) INTO n FROM (").append(TABLES_SQL).append(") t;\n")
                .append("  IF n <> ").append(meta.tableCounts().size()).append(" THEN RAISE EXCEPTION '")
                .append(MISMATCH_MARK).append(" : % tables au lieu de ").append(meta.tableCounts().size())
                .append("', n; END IF;\n");
        for (Map.Entry<String, Long> e : meta.tableCounts().entrySet()) {
            String[] parts = e.getKey().split("\\.", 2);
            sb.append("  SELECT count(*) INTO n FROM ").append(ident(parts[0])).append('.').append(ident(parts[1]))
                    .append(";\n  IF n <> ").append(e.getValue()).append(" THEN RAISE EXCEPTION '").append(MISMATCH_MARK)
                    .append(" : table ").append(e.getKey().replace("'", "''")).append(" % lignes au lieu de ")
                    .append(e.getValue()).append("', n; END IF;\n");
        }
        sb.append("END\n$fg$;\n");
        if (dryRun) sb.append("DO $fg$ BEGIN RAISE EXCEPTION '").append(DRY_RUN_MARK).append("'; END $fg$;\n");
        return sb.toString();
    }

    /** Message d'erreur de psql traduit pour l'administrateur. */
    static String explain(String stderr) {
        String err = stderr == null ? "" : stderr;
        if (err.contains(MISMATCH_MARK)) {
            String detail = err.substring(err.indexOf(MISMATCH_MARK) + MISMATCH_MARK.length()).lines().findFirst().orElse("");
            return "Les donnees relues ne correspondent pas a la sauvegarde" + detail
                    + ". Rien n'a ete modifie.";
        }
        if (err.contains("lock timeout")) {
            return "La base est utilisee par un autre programme (pgAdmin, autre serveur FasoGestion...) : fermez-le "
                    + "et recommencez. Rien n'a ete modifie.";
        }
        String line = err.lines().filter(l -> l.contains("ERROR") || l.contains("ERREUR") || l.contains("FATAL"))
                .findFirst().orElse(err.lines().reduce((a, b) -> b).orElse("erreur inconnue"));
        return "Restauration impossible, rien n'a ete modifie : " + line.replaceFirst("^psql:[^:]*(:[^:]*)?:\\d+: ", "");
    }

    // ------------------------------------------------------------------ cle USB et fichiers

    /** Lecteurs ou copier une sauvegarde : cles USB et disques autres que celui du systeme. */
    public List<Drive> drives() {
        List<Path> roots = new ArrayList<>();
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        if (windows) {
            String sys = Objects.requireNonNullElse(System.getenv("SystemDrive"), "C:").toUpperCase(Locale.ROOT);
            for (java.io.File f : java.io.File.listRoots()) {
                if (!f.getPath().toUpperCase(Locale.ROOT).startsWith(sys)) roots.add(f.toPath());
            }
        } else {
            for (String base : List.of("/media", "/run/media", "/mnt", "/Volumes")) {
                Path b = Path.of(base);
                if (!Files.isDirectory(b)) continue;
                try (Stream<Path> s = Files.list(b)) {
                    for (Path p : s.filter(Files::isDirectory).toList()) {
                        // /media/<utilisateur>/<cle> ou /media/<cle>
                        if (isMountPoint(p)) roots.add(p);
                        else try (Stream<Path> s2 = Files.list(p)) {
                            s2.filter(Files::isDirectory).filter(BackupService::isMountPoint).forEach(roots::add);
                        } catch (IOException ignored) { /* dossier d'un autre utilisateur */ }
                    }
                } catch (IOException ignored) { /* illisible */ }
            }
        }
        List<Drive> drives = new ArrayList<>();
        for (Path r : roots) {
            try {
                FileStore fs = Files.getFileStore(r);
                String type = fs.type();
                boolean removable = type != null && type.toLowerCase(Locale.ROOT).matches(".*(fat|exfat|vfat|msdos).*");
                drives.add(new Drive(r.toString(), fs.name(), type, fs.getUsableSpace(), fs.getTotalSpace(), removable));
            } catch (IOException | RuntimeException ignored) {
                // lecteur vide (carte SD sans carte, DVD) : ignore
            }
        }
        return drives;
    }

    private static boolean isMountPoint(Path p) {
        try {
            return !Files.getFileStore(p).equals(Files.getFileStore(p.getParent()));
        } catch (IOException e) {
            return false;
        }
    }

    /** Copie une sauvegarde dans {@code destination}\FasoGestion-sauvegardes, puis relit la copie. */
    public CopyResult copy(String name, String destination) {
        checkSingleCompany();
        Path src = file(name);
        Path dest = existingDirectory(destination);
        return copyTo(src, dest, true);
    }

    private CopyResult copyTo(Path src, Path destination, boolean subFolder) {
        Path dir = subFolder ? destination.resolve(COPY_FOLDER) : destination;
        Path part = null;
        try {
            Files.createDirectories(dir);
            Path target = dir.resolve(src.getFileName().toString());
            part = dir.resolve(src.getFileName() + ".part");
            Files.copy(src, part, StandardCopyOption.REPLACE_EXISTING);
            if (!BackupArchive.sha256(part).equals(BackupArchive.sha256(src))) {
                throw new BackupException("La copie relue sur " + dir + " est differente de l'original : support defectueux ?");
            }
            Files.move(part, target, StandardCopyOption.REPLACE_EXISTING);
            return new CopyResult(target.toString(), Files.size(target));
        } catch (AccessDeniedException e) {
            throw new BackupException("Ecriture refusee dans " + dir + " (cle protegee en ecriture ou droits insuffisants).", e);
        } catch (IOException e) {
            throw new BackupException("Copie impossible vers " + dir + " : " + e.getMessage(), e);
        } finally {
            PgTools.deleteQuietly(part);
        }
    }

    /** Sauvegardes presentes dans un dossier (ou son sous-dossier FasoGestion-sauvegardes), sur une cle USB par exemple. */
    public List<ExternalBackup> external(CurrentUser user, String folder) {
        Path dir = existingDirectory(folder);
        List<Path> files = new ArrayList<>();
        for (Path d : List.of(dir, dir.resolve(COPY_FOLDER))) {
            if (!Files.isDirectory(d)) continue;
            try (Stream<Path> s = Files.list(d)) {
                s.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(BackupArchive.EXTENSION))
                        .forEach(files::add);
            } catch (IOException ignored) { /* dossier illisible */ }
        }
        List<ExternalBackup> list = new ArrayList<>();
        for (Path f : files) {
            long size = sizeOf(f);
            try {
                BackupMeta m = BackupArchive.readMeta(f, json);
                list.add(new ExternalBackup(f.toString(), f.getFileName().toString(), size, m.createdAt(), m.kind(),
                        m.label(), m.companies(), m.containsCompany(user.storeId()), null));
            } catch (IOException | RuntimeException e) {
                list.add(new ExternalBackup(f.toString(), f.getFileName().toString(), size, null, null, null,
                        List.of(), false, "Illisible : " + e.getMessage()));
            }
        }
        list.sort(Comparator.comparing((ExternalBackup e) -> e.createdAt() == null ? "" : e.createdAt()).reversed());
        return list;
    }

    /** Importe une sauvegarde depuis un fichier (cle USB) dans le dossier des sauvegardes. */
    public BackupView importFile(CurrentUser user, String path) {
        checkSingleCompany();
        Path src = Path.of(Objects.requireNonNullElse(path, "").trim());
        if (!src.isAbsolute() || !Files.isRegularFile(src) || !src.getFileName().toString().endsWith(BackupArchive.EXTENSION)) {
            throw new InvalidRequestException("Fichier de sauvegarde introuvable : " + path);
        }
        checkImportable(src, user);
        Path target = directory().resolve(importedName(src.getFileName().toString()));
        Path part = target.resolveSibling(target.getFileName() + ".part");
        try {
            Files.copy(src, part, StandardCopyOption.REPLACE_EXISTING);
            if (!BackupArchive.sha256(part).equals(BackupArchive.sha256(src))) {
                throw new BackupException("Copie differente de l'original : support defectueux ?");
            }
            Files.move(part, target);
            return view(target);
        } catch (IOException e) {
            throw new BackupException("Import impossible : " + e.getMessage(), e);
        } finally {
            PgTools.deleteQuietly(part);
        }
    }

    /** Importe une sauvegarde envoyee depuis le navigateur. */
    public BackupView upload(CurrentUser user, String originalName, InputStream content) {
        checkSingleCompany();
        Path part = workDirectory().resolve(UUID.randomUUID() + ".part");
        try {
            Files.copy(content, part);
            checkImportable(part, user);
            String base = originalName == null || originalName.isBlank() ? "envoi" : Path.of(originalName).getFileName().toString();
            Path target = directory().resolve(importedName(base));
            Files.move(part, target);
            return view(target);
        } catch (IOException e) {
            throw new BackupException("Envoi impossible : " + e.getMessage(), e);
        } finally {
            PgTools.deleteQuietly(part);
        }
    }

    private void checkImportable(Path f, CurrentUser user) {
        BackupMeta m;
        try {
            m = BackupArchive.readMeta(f, json);
        } catch (IOException e) {
            throw new BackupException("Ce fichier n'est pas une sauvegarde FasoGestion lisible : " + e.getMessage(), e);
        }
        if (!m.containsCompany(user.storeId())) {
            throw new BackupException("Cette sauvegarde est celle d'une autre entreprise ("
                    + m.companies().stream().map(Company::code).toList() + ").");
        }
    }

    public void delete(String name) {
        Path p = file(name);
        try {
            Files.delete(p);
            log.info("Sauvegarde supprimee : {}", name);
        } catch (IOException e) {
            throw new BackupException("Suppression impossible : " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ outils internes

    private <T> T withLock(java.util.function.Supplier<T> action) {
        if (!lock.tryLock()) throw new BackupBusyException();
        try {
            return action.get();
        } finally {
            lock.unlock();
        }
    }

    private void checkSingleCompany() {
        if (props.allowMultipleCompanies()) return;
        long n = jdbc.sql("SELECT count(*) FROM stores").query(Long.class).single();
        if (n > 1) {
            throw new BackupException("Cette base contient " + n + " entreprises : une sauvegarde les contient toutes. "
                    + "Les sauvegardes depuis l'interface sont reservees aux installations d'une seule entreprise "
                    + "(reglage fasogestion.backup.allow-multiple-companies).");
        }
    }

    Path directory() {
        Path dir = props.directory().toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            throw new BackupException("Impossible de creer le dossier des sauvegardes " + dir + " : " + e.getMessage(), e);
        }
        return dir;
    }

    /** Fichiers temporaires (contiennent des donnees) : sous le dossier des sauvegardes, pas dans le TEMP commun. */
    private Path workDirectory() {
        Path w = directory().resolve(".travail");
        try {
            Files.createDirectories(w);
        } catch (IOException e) {
            throw new BackupException("Impossible de creer " + w + " : " + e.getMessage(), e);
        }
        return w;
    }

    private static Path existingDirectory(String path) {
        if (path == null || path.isBlank()) throw new InvalidRequestException("Choisissez un lecteur ou un dossier.");
        Path p = Path.of(path.trim());
        if (!p.isAbsolute() || !Files.isDirectory(p)) {
            throw new InvalidRequestException("Dossier introuvable : " + path + " (la cle USB est-elle branchee sur l'ordinateur principal ?)");
        }
        return p;
    }

    private BackupView view(Path p) {
        String name = p.getFileName().toString();
        long size = sizeOf(p);
        BackupKind kind = kindOf(name);
        try {
            BackupMeta m = BackupArchive.readMeta(p, json);
            String problem = null;
            Optional<MigrationVersion> latest = latestSchemaVersion();
            if (m.schemaVersion() != null && latest.isPresent()
                    && MigrationVersion.fromVersion(m.schemaVersion()).isNewerThan(latest.get().getVersion())) {
                problem = "Faite avec une version plus recente de FasoGestion : mettez a jour avant de la restaurer.";
            }
            return new BackupView(name, size, m.createdAt(), kind, m.label(), m.createdBy(), m.schemaVersion(),
                    m.companies(), m.tableCounts() == null ? 0 : m.tableCounts().size(), m.totalRows(), problem == null, problem);
        } catch (IOException | RuntimeException e) {
            String at = null;
            try {
                at = Files.getLastModifiedTime(p).toInstant().atZone(ZONE).toOffsetDateTime().toString();
            } catch (IOException ignored) { /* sans date */ }
            return new BackupView(name, size, at, kind, null, null, null, List.of(), 0, 0, false,
                    "Fichier illisible : " + e.getMessage());
        }
    }

    /** L'origine se lit dans le nom : une sauvegarde importee n'entre jamais dans la rotation. */
    static BackupKind kindOf(String name) {
        if (name.endsWith("_auto" + BackupArchive.EXTENSION)) return BackupKind.AUTO;
        if (name.endsWith("_securite" + BackupArchive.EXTENSION)) return BackupKind.SAFETY;
        if (name.endsWith("_manuelle" + BackupArchive.EXTENSION)) return BackupKind.MANUAL;
        return BackupKind.IMPORTED;
    }

    private static String suffix(BackupKind kind) {
        return switch (kind) {
            case AUTO -> "auto";
            case SAFETY -> "securite";
            case MANUAL -> "manuelle";
            case IMPORTED -> "importee";
        } + BackupArchive.EXTENSION;
    }

    private static String baseName(List<Company> companies) {
        String code = companies.size() == 1 ? companies.getFirst().code() : "base";
        return "FasoGestion_" + code.replaceAll("[^A-Za-z0-9-]", "-");
    }

    private String importedName(String original) {
        String base = original.endsWith(BackupArchive.EXTENSION)
                ? original.substring(0, original.length() - BackupArchive.EXTENSION.length()) : original;
        base = base.replaceAll("[^A-Za-z0-9_.-]", "_").replaceAll("^[^A-Za-z0-9]+", "");
        if (base.isEmpty()) base = "sauvegarde";
        if (base.length() > 120) base = base.substring(0, 120);
        return uniqueName(base + "_importee" + BackupArchive.EXTENSION);
    }

    /** Nom d'une nouvelle sauvegarde ; le suffixe d'origine (_auto...) reste toujours a la fin. */
    private String newName(String stem, BackupKind kind) {
        Path dir = directory();
        String name = stem + "_" + suffix(kind);
        for (int i = 2; Files.exists(dir.resolve(name)); i++) name = stem + "-" + i + "_" + suffix(kind);
        return name;
    }

    private String uniqueName(String name) {
        Path dir = directory();
        if (!Files.exists(dir.resolve(name))) return name;
        String stem = name.substring(0, name.length() - BackupArchive.EXTENSION.length());
        for (int i = 2; ; i++) {
            String n = stem + "-" + i + BackupArchive.EXTENSION;
            if (!Files.exists(dir.resolve(n))) return n;
        }
    }

    /** Garde les {@code keep} plus recentes sauvegardes de cette origine dans {@code dir}. */
    private void rotate(Path dir, BackupKind kind, int keep) {
        if (keep < 1) return;
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> files = s.filter(p -> kindOf(p.getFileName().toString()) == kind && Files.isRegularFile(p))
                    .sorted(Comparator.comparing(BackupService::modified).reversed())
                    .toList();
            for (Path old : files.subList(Math.min(keep, files.size()), files.size())) {
                Files.deleteIfExists(old);
                log.info("Rotation : ancienne sauvegarde supprimee {}", old);
            }
        } catch (IOException e) {
            log.warn("Rotation des sauvegardes impossible dans {} : {}", dir, e.getMessage());
        }
    }

    private void journal(String name, String sha, Long size, String error) {
        try {
            jdbc.sql("""
                    INSERT INTO backups(store_id, file_name, destination, checksum_sha256, encrypted, status,
                                        completed_at, size_bytes, error_message)
                    SELECT id, ?, ?, ?, false, ?, now(), ?, ? FROM stores""")
                    .params(name == null ? "(echec)" : name, directory().toString(), sha,
                            error == null ? "SUCCESS" : "FAILED", size, error)
                    .update();
        } catch (RuntimeException e) {
            log.warn("Journal des sauvegardes non mis a jour : {}", e.getMessage());
        }
    }

    private void audit(CurrentUser user, String name, BackupMeta meta, String safety) {
        try {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("sauvegarde", name);
            v.put("dateSauvegarde", meta.createdAt());
            v.put("securite", safety);
            jdbc.sql("""
                    INSERT INTO audit_logs(store_id, user_id, entity_name, entity_id, action, new_values)
                    SELECT ?, u.id, 'database', ?, 'RESTORE', ?::jsonb FROM users u WHERE u.id = ? AND u.store_id = ?""")
                    .params(user.storeId(), name, json.writeValueAsString(v), user.userId(), user.storeId())
                    .update();
        } catch (RuntimeException e) {
            log.warn("Journal d'audit de la restauration non ecrit : {}", e.getMessage());
        }
    }

    private void evictConnections() {
        try {
            if (dataSource.isWrapperFor(HikariDataSource.class)) {
                var pool = dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean();
                if (pool != null) pool.softEvictConnections();
            }
        } catch (java.sql.SQLException e) {
            log.warn("Renouvellement des connexions impossible : {}", e.getMessage());
        }
    }

    Optional<MigrationVersion> latestSchemaVersion() {
        return Arrays.stream(flyway.info().all()).map(MigrationInfo::getVersion).filter(Objects::nonNull)
                .max(Comparator.naturalOrder());
    }

    private BackupMeta readMeta(Path archive) {
        try {
            return BackupArchive.readMeta(archive, json);
        } catch (IOException e) {
            throw new BackupException("Sauvegarde illisible : " + e.getMessage(), e);
        }
    }

    private static java.nio.file.attribute.FileTime modified(Path p) {
        try {
            return Files.getLastModifiedTime(p);
        } catch (IOException e) {
            return java.nio.file.attribute.FileTime.fromMillis(0);
        }
    }

    private static long sizeOf(Path p) {
        try {
            return Files.size(p);
        } catch (IOException e) {
            return 0;
        }
    }

    private static String clean(String label) {
        if (label == null || label.isBlank()) return null;
        String l = label.strip();
        return l.length() > 200 ? l.substring(0, 200) : l;
    }

    static String ident(String s) {
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZONE).withNano(0);
    }

    /** "0 30 19 * * *" -> "chaque jour a 19h30". */
    static String scheduleText(String cron) {
        if (cron == null || cron.isBlank() || cron.trim().equals("-")) return "desactivee";
        String[] f = cron.trim().split("\\s+");
        if (f.length == 6 && f[0].matches("\\d+") && f[1].matches("\\d+") && f[3].equals("*") && f[4].equals("*")
                && (f[5].equals("*") || f[5].equals("?"))) {
            String hours = f[2];
            if (hours.matches("\\d+(,\\d+)*")) {
                String m = String.format("%02d", Integer.parseInt(f[1]));
                return "chaque jour a " + String.join(" et ", Arrays.stream(hours.split(","))
                        .map(h -> Integer.parseInt(h) + "h" + m).toList());
            }
        }
        return "planification " + cron;
    }

    Duration sinceLastAutomatic() {
        return lastAutomaticDate().map(d -> Duration.between(d.toInstant(), Instant.now())).orElse(Duration.ofDays(365));
    }
}
