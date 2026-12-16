package bf.fasogestion.backup;

import java.util.List;
import java.util.Map;

/**
 * Fiche d'une sauvegarde, rangee dans l'archive (.fgbak) a cote du fichier pg_dump. Les nombres de lignes sont
 * comptes dans le MEME instantane que pg_dump (pg_export_snapshot) : une restauration qui ne les retrouve pas
 * exactement est annulee.
 *
 * @param format        version du format d'archive (1).
 * @param createdAt     date de la sauvegarde (ISO 8601 avec fuseau).
 * @param kind          origine (MANUAL, AUTO, SAFETY) ; une archive importee garde son origine dans la fiche.
 * @param label         note libre de l'administrateur.
 * @param createdBy     nom de l'utilisateur, ou "automatique".
 * @param schemaVersion derniere migration Flyway appliquee dans la base sauvegardee (ex. "9").
 * @param serverVersion version de PostgreSQL (server_version).
 * @param dumpVersion   version de pg_dump utilisee.
 * @param dumpSha256    empreinte SHA-256 du fichier pg_dump contenu dans l'archive.
 * @param dumpSize      taille du fichier pg_dump.
 * @param companies     entreprises (table stores) contenues dans la base.
 * @param tableCounts   nombre de lignes par table (schema.table).
 */
public record BackupMeta(int format, String createdAt, BackupKind kind, String label, String createdBy,
                         String schemaVersion, String serverVersion, String dumpVersion,
                         String dumpSha256, long dumpSize, List<Company> companies,
                         Map<String, Long> tableCounts) {

    public static final int FORMAT = 1;

    public record Company(String id, String code, String name) {}

    public long totalRows() {
        return tableCounts == null ? 0 : tableCounts.values().stream().mapToLong(Long::longValue).sum();
    }

    public boolean containsCompany(java.util.UUID storeId) {
        return companies != null && companies.stream().anyMatch(c -> c.id().equals(storeId.toString()));
    }
}
