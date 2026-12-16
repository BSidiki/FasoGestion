package bf.fasogestion.backup;

/** Une autre sauvegarde ou restauration est en cours. Reponse 409, code BACKUP_BUSY. */
public class BackupBusyException extends RuntimeException {
    public BackupBusyException() {
        super("Une sauvegarde ou une restauration est deja en cours. Reessayez dans un instant.");
    }
}
