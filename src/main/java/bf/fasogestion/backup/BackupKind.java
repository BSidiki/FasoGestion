package bf.fasogestion.backup;

/** Origine d'une sauvegarde : decide de sa conservation (seules AUTO et SAFETY tournent). */
public enum BackupKind {
    /** Faite par un administrateur depuis l'ecran Sauvegardes : jamais supprimee automatiquement. */
    MANUAL,
    /** Planifiee (chaque jour) : les plus anciennes au-dela de keep-automatic sont supprimees. */
    AUTO,
    /** Faite automatiquement juste avant une restauration, pour pouvoir revenir en arriere. */
    SAFETY,
    /** Recue d'ailleurs (cle USB, autre ordinateur, envoi depuis le navigateur) : jamais supprimee automatiquement. */
    IMPORTED
}
