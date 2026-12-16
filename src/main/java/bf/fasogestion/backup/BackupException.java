package bf.fasogestion.backup;

/** Echec d'une sauvegarde, d'une verification ou d'une restauration. Reponse 422, code BACKUP. */
public class BackupException extends RuntimeException {
    public BackupException(String message) { super(message); }
    public BackupException(String message, Throwable cause) { super(message, cause); }
}
