package bf.fasogestion.db;

import java.sql.SQLException;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.support.SQLErrorCodeSQLExceptionTranslator;
import org.springframework.jdbc.support.SQLExceptionTranslator;

/**
 * Traducteur JDBC du contrat : FGxxx -> BusinessRuleException, 40001/40P01/55P03/57014 ->
 * TransientDatabaseException, le reste -> traduction standard de Spring (DuplicateKeyException,
 * DataIntegrityViolationException, PermissionDeniedDataAccessException...).
 */
public class FgSqlExceptionTranslator implements SQLExceptionTranslator {

    private final SQLExceptionTranslator fallback;

    public FgSqlExceptionTranslator(javax.sql.DataSource dataSource) {
        this.fallback = new SQLErrorCodeSQLExceptionTranslator(dataSource);
    }

    @Override
    public DataAccessException translate(String task, String sql, SQLException ex) {
        DataAccessException mine = SqlErrors.translate(task, ex);
        return mine != null ? mine : fallback.translate(task, sql, ex);
    }
}
