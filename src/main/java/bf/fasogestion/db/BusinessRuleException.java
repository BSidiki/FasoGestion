package bf.fasogestion.db;

import org.springframework.dao.NonTransientDataAccessException;

/**
 * Regle metier refusee par PostgreSQL (SQLSTATE FGxxx). Exception non verifiee : la transaction
 * Spring en cours est annulee (rollback), ce qui est voulu puisque PostgreSQL a deja interrompu la
 * transaction cote serveur.
 */
public class BusinessRuleException extends NonTransientDataAccessException {

    private final FgError error;
    private final String dbMessage;
    private final String hint;

    public BusinessRuleException(FgError error, String dbMessage, String hint, Throwable cause) {
        super(error.name() + " " + error.title() + " : " + dbMessage, cause);
        this.error = error;
        this.dbMessage = dbMessage;
        this.hint = hint;
    }

    public FgError error() { return error; }
    /** Message brut de la base (francais sans accents, peut contenir des identifiants). */
    public String dbMessage() { return dbMessage; }
    /** Indication facultative (HINT), par exemple pour FG011. */
    public String hint() { return hint; }
}
