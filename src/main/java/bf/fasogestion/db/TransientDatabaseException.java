package bf.fasogestion.db;

import org.springframework.dao.TransientDataAccessException;

/**
 * Erreur passagere : interblocage (40P01), conflit de serialisation (40001), attente de verrou
 * trop longue (55P03, lock_timeout) ou requete trop longue (57014, statement_timeout).
 * L'operation n'a rien ecrit ; elle peut etre relancee telle quelle.
 */
public class TransientDatabaseException extends TransientDataAccessException {

    private final String sqlState;

    public TransientDatabaseException(String sqlState, String msg, Throwable cause) {
        super(msg, cause);
        this.sqlState = sqlState;
    }

    public String sqlState() { return sqlState; }
}
