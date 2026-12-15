package bf.fasogestion.license;

/**
 * Etat calcule par fn_license_state (V6). La base reste l'autorite : ces methodes servent seulement
 * a griser les boutons cote interface, jamais a autoriser une operation que la base refuserait.
 */
public enum LicenseState {
    ACTIVE, GRACE, EXPIRED, NONE;

    /** Ventes, catalogue, achats, receptions, transferts. */
    public boolean allowsCommercialOperations() { return this == ACTIVE || this == GRACE; }

    /** Creation ou reactivation d'utilisateurs et de boutiques (en plus du quota de la formule). */
    public boolean allowsAdministration() { return this == ACTIVE; }

    /** Consultation, export, sauvegarde, paiements, retours, annulations, inventaires, caisse. */
    public boolean allowsAlwaysPermittedOperations() { return true; }
}
