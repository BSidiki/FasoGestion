package bf.fasogestion.backup;

import bf.fasogestion.backup.BackupMeta.Company;
import java.util.List;

/** Reponses de l'API /api/backups. */
public final class BackupViews {

    private BackupViews() {}

    /** Une sauvegarde du dossier. {@code problem} non nul : fichier illisible ou non restaurable ici. */
    public record BackupView(String name, long size, String createdAt, BackupKind kind, String label,
                             String createdBy, String schemaVersion, List<Company> companies, int tables,
                             long rows, boolean restorable, String problem) {}

    /** Etat des outils PostgreSQL : sans pg_dump utilisable, aucune sauvegarde n'est possible. */
    public record ToolsStatus(boolean ok, String pgDumpPath, String pgDumpVersion, String serverVersion,
                              String message) {}

    /** Resultat de la derniere sauvegarde automatique depuis le demarrage du serveur. */
    public record LastRun(String at, boolean ok, String name, String message) {}

    public record Overview(String directory, String schedule, String scheduleText, int keepAutomatic,
                           int keepSafety, String mirrorDirectory, ToolsStatus tools, LastRun lastAutomatic,
                           String currentSchemaVersion, List<BackupView> backups) {}

    public record VerifyResult(String name, boolean ok, String checkedAt, int tables, long rows, String message) {}

    public record RestoreResult(String name, String safetyBackup, String restoredSchemaVersion,
                                String currentSchemaVersion, boolean migrated, int tables, long rows) {}

    /** Lecteur ou dossier ou copier une sauvegarde (cle USB, disque externe). */
    public record Drive(String path, String label, String fileSystem, long freeBytes, long totalBytes,
                        boolean removable) {}

    public record CopyResult(String path, long size) {}

    /** Sauvegarde trouvee hors du dossier des sauvegardes (cle USB...), pas encore importee. */
    public record ExternalBackup(String path, String name, long size, String createdAt, BackupKind kind,
                                 String label, List<Company> companies, boolean sameCompany, String problem) {}
}
