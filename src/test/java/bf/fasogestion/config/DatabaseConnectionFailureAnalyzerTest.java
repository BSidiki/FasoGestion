package bf.fasogestion.config;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.postgresql.util.PSQLException;
import org.postgresql.util.PSQLState;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.mock.env.MockEnvironment;

class DatabaseConnectionFailureAnalyzerTest {

    private final DatabaseConnectionFailureAnalyzer analyzer = new DatabaseConnectionFailureAnalyzer(
            new MockEnvironment().withProperty("spring.flyway.user", "fasogestion_owner")
                    .withProperty("spring.datasource.username", "fasogestion_api"));

    @Test
    void motDePasseVideCoteFlywayNommeLeCompteEtLeFichierLocal() {
        var psql = new PSQLException("The server requested SCRAM-based authentication, but the password is an empty string.",
                PSQLState.CONNECTION_REJECTED);
        var flyway = new org.flywaydb.core.api.FlywayException("Unable to obtain connection from database", psql);
        FailureAnalysis a = analyzer.analyze(new IllegalStateException("startup", flyway));
        assertNotNull(a);
        assertTrue(a.getDescription().contains("fasogestion_owner"), a.getDescription());
        assertTrue(a.getDescription().contains("spring.flyway.password"), a.getDescription());
        assertTrue(a.getDescription().contains("application-local.yml"), a.getDescription());
        assertTrue(a.getAction().contains("install_roles.sql"), a.getAction());
    }

    @Test
    void mauvaisMotDePasseCoteApplication() {
        var psql = new PSQLException("FATAL: password authentication failed for user \"fasogestion_api\"",
                PSQLState.INVALID_PASSWORD);
        FailureAnalysis a = analyzer.analyze(new IllegalStateException("startup", psql));
        assertNotNull(a);
        assertTrue(a.getDescription().contains("fasogestion_api"), a.getDescription());
    }

    @Test
    void autreErreurSqlLaisseeALAnalyseParDefaut() {
        var psql = new PSQLException("ERROR: syntax error", PSQLState.SYNTAX_ERROR);
        assertNull(analyzer.analyze(new IllegalStateException("startup", psql)));
    }
}
