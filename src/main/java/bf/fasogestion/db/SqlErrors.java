package bf.fasogestion.db;

import java.sql.SQLException;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.postgresql.util.PSQLException;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataAccessException;

/**
 * Lecture des erreurs PostgreSQL, ou qu'elles apparaissent : appel JdbcTemplate, flush Hibernate
 * ou COMMIT (contraintes differees FG007 / FG008). On parcourt toute la chaine des causes.
 */
public final class SqlErrors {

    /** SQLSTATE passagers : l'operation peut etre relancee. */
    public static final Set<String> TRANSIENT_STATES = Set.of("40001", "40P01", "55P03", "57014");

    private SqlErrors() {}

    /** Premiere SQLException de la chaine qui porte un SQLSTATE. */
    public static Optional<SQLException> findSqlException(Throwable t) {
        Map<Throwable, Boolean> seen = new IdentityHashMap<>();
        for (Throwable c = t; c != null && seen.put(c, Boolean.TRUE) == null; c = c.getCause()) {
            if (c instanceof SQLException sql) {
                for (SQLException e = sql; e != null; e = e.getNextException()) {
                    if (e.getSQLState() != null) return Optional.of(e);
                }
            }
        }
        return Optional.empty();
    }

    /** Traduit une SQLException en exception du contrat, ou renvoie null si elle n'est pas concernee. */
    public static DataAccessException translate(String task, SQLException ex) {
        String state = ex.getSQLState();
        Optional<FgError> fg = FgError.fromSqlState(state);
        if (fg.isPresent()) {
            return new BusinessRuleException(fg.get(), serverMessage(ex), serverHint(ex), ex);
        }
        if (state != null && TRANSIENT_STATES.contains(state)) {
            return new TransientDatabaseException(state, task + " : " + serverMessage(ex), ex);
        }
        return null;
    }

    /** Recherche une erreur du contrat n'importe ou dans la chaine (filet de securite au COMMIT). */
    public static Optional<DataAccessException> translateChain(Throwable t) {
        if (t instanceof BusinessRuleException || t instanceof TransientDatabaseException) {
            return Optional.of((DataAccessException) t);
        }
        Map<Throwable, Boolean> seen = new IdentityHashMap<>();
        for (Throwable c = t; c != null && seen.put(c, Boolean.TRUE) == null; c = c.getCause()) {
            if (c instanceof BusinessRuleException || c instanceof TransientDatabaseException) {
                return Optional.of((DataAccessException) c);
            }
        }
        return findSqlException(t).map(e -> translate("commit", e));
    }

    static String serverMessage(SQLException ex) {
        if (ex instanceof PSQLException p && p.getServerErrorMessage() != null) {
            ServerErrorMessage m = p.getServerErrorMessage();
            if (m.getMessage() != null) return m.getMessage();
        }
        return ex.getMessage();
    }

    static String serverHint(SQLException ex) {
        if (ex instanceof PSQLException p && p.getServerErrorMessage() != null) {
            return p.getServerErrorMessage().getHint();
        }
        return null;
    }
}
