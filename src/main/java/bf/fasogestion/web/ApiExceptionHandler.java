package bf.fasogestion.web;

import bf.fasogestion.db.BusinessRuleException;
import bf.fasogestion.db.SqlErrors;
import bf.fasogestion.db.TransientDatabaseException;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUserResolver.UnauthenticatedException;
import java.net.URI;
import java.sql.SQLException;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.TransactionException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Traduction HTTP du contrat (RFC 9457, application/problem+json). Proprietes ajoutees :
 * code (FG001... ou TECH_xxx), retryable, hint (FG011), dbMessage (message brut de la base).
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    @ExceptionHandler(BusinessRuleException.class)
    ResponseEntity<ProblemDetail> business(BusinessRuleException ex) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(ex.error().httpStatus(), ex.error().userMessage());
        pd.setType(URI.create("urn:fasogestion:error:" + ex.error().name()));
        pd.setTitle(ex.error().title());
        pd.setProperty("code", ex.error().name());
        pd.setProperty("retryable", false);
        pd.setProperty("dbMessage", ex.dbMessage());
        if (ex.hint() != null) pd.setProperty("hint", ex.hint());
        return ResponseEntity.status(pd.getStatus()).body(pd);
    }

    @ExceptionHandler(TransientDatabaseException.class)
    ResponseEntity<ProblemDetail> transientError(TransientDatabaseException ex) {
        log.warn("Erreur passagere {} : {}", ex.sqlState(), ex.getMessage());
        ProblemDetail pd = technical(HttpStatus.SERVICE_UNAVAILABLE, "TECH_BUSY",
                "Base occupee", "Un autre poste effectue la meme operation. Reessayez dans un instant.");
        pd.setProperty("retryable", true);
        pd.setProperty("sqlState", ex.sqlState());
        return ResponseEntity.status(pd.getStatus()).header(HttpHeaders.RETRY_AFTER, "1").body(pd);
    }

    /** Filet de securite : erreur du contrat enveloppee (echec au COMMIT, flush Hibernate...). */
    @ExceptionHandler({DataAccessException.class, TransactionException.class,
            jakarta.persistence.PersistenceException.class})
    ResponseEntity<ProblemDetail> dataAccess(RuntimeException ex) {
        Optional<DataAccessException> mine = SqlErrors.translateChain(ex);
        if (mine.isPresent() && mine.get() instanceof BusinessRuleException b) return business(b);
        if (mine.isPresent() && mine.get() instanceof TransientDatabaseException t) return transientError(t);

        String state = SqlErrors.findSqlException(ex).map(SQLException::getSQLState).orElse("");
        ProblemDetail pd;
        if (state.equals("23505")) {
            pd = technical(HttpStatus.CONFLICT, "TECH_DUPLICATE", "Doublon", "Cet element existe deja (code, numero ou code-barres).");
        } else if (state.startsWith("23")) {
            pd = technical(HttpStatus.UNPROCESSABLE_CONTENT, "TECH_INTEGRITY", "Donnees incoherentes",
                    "Les donnees envoyees ne respectent pas les regles de la base.");
        } else {
            // 42501 (droit manquant), 42883 (fonction inconnue)... : bogue de l'application, a corriger
            log.error("Erreur base inattendue (SQLSTATE {})", state, ex);
            pd = technical(HttpStatus.INTERNAL_SERVER_ERROR, "TECH_DATABASE", "Erreur technique",
                    "Une erreur technique est survenue. Elle a ete enregistree.");
        }
        if (!state.isEmpty()) pd.setProperty("sqlState", state);
        return ResponseEntity.status(pd.getStatus()).body(pd);
    }

    @ExceptionHandler(DocumentNotFoundException.class)
    ResponseEntity<ProblemDetail> notFound(DocumentNotFoundException ex) {
        ProblemDetail pd = technical(HttpStatus.NOT_FOUND, "NOT_FOUND", "Introuvable", ex.getMessage());
        return ResponseEntity.status(pd.getStatus()).body(pd);
    }

    @ExceptionHandler(UnauthenticatedException.class)
    ResponseEntity<ProblemDetail> unauthenticated(UnauthenticatedException ex) {
        ProblemDetail pd = technical(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Non connecte", ex.getMessage());
        return ResponseEntity.status(pd.getStatus()).body(pd);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ProblemDetail> badRequest(IllegalArgumentException ex) {
        ProblemDetail pd = technical(HttpStatus.BAD_REQUEST, "BAD_REQUEST", "Requete invalide", ex.getMessage());
        return ResponseEntity.status(pd.getStatus()).body(pd);
    }

    private static ProblemDetail technical(HttpStatus status, String code, String title, String detail) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setType(URI.create("urn:fasogestion:error:" + code));
        pd.setTitle(title);
        pd.setProperty("code", code);
        pd.setProperty("retryable", false);
        return pd;
    }
}
