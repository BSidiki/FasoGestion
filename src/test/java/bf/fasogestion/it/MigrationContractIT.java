package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bf.fasogestion.db.FgError;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.UncategorizedSQLException;

/** Section 1 et 2 du contrat : migrations figees, comptes, droits, parametres de session. */
class MigrationContractIT extends AbstractIT {

    @Test
    void flywayAppliqueV1aV12AvecLeProprietaire() {
        List<String> rows = jdbc.sql("""
                SELECT version || ':' || success || ':' || installed_by FROM flyway_schema_history
                 WHERE version IS NOT NULL ORDER BY installed_rank""").query(String.class).list();
        assertThat(rows).containsExactly("1:true:fasogestion_owner", "2:true:fasogestion_owner",
                "3:true:fasogestion_owner", "4:true:fasogestion_owner", "5:true:fasogestion_owner",
                "6:true:fasogestion_owner", "7:true:fasogestion_owner",
                "8:true:fasogestion_owner", "9:true:fasogestion_owner",
                "10:true:fasogestion_owner", "11:true:fasogestion_owner", "12:true:fasogestion_owner");
    }

    @Test
    void lesMigrationsSontIdentiquesAuPackFige() throws Exception {
        String expected = new ClassPathResource("frozen-migrations.sha256").getContentAsString(StandardCharsets.UTF_8);
        for (String line : expected.strip().split("\n")) {
            String[] p = line.trim().split("\\s+");
            byte[] content = new ClassPathResource("db/migration/" + p[1]).getContentAsByteArray();
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
            assertThat(sha).as(p[1] + " a ete modifie : les migrations publiees sont figees, passer par une nouvelle version").isEqualTo(p[0]);
        }
    }

    @Test
    void chaqueCodeFgDesMigrationsEstConnuDeLApplication() throws Exception {
        Set<String> inSql = new TreeSet<>();
        Pattern p = Pattern.compile("ERRCODE\\s*=\\s*'(FG\\d{3})'");
        for (var r : new PathMatchingResourcePatternResolver().getResources("classpath:db/migration/*.sql")) {
            Matcher m = p.matcher(r.getContentAsString(StandardCharsets.UTF_8));
            while (m.find()) inSql.add(m.group(1));
        }
        assertThat(inSql).hasSize(12);
        for (String code : inSql) assertThat(FgError.fromSqlState(code)).as(code).isPresent();
    }

    @Test
    void lApplicationSeConnecteAvecUnRoleNonProprietaire() {
        assertThat(jdbc.sql("SELECT current_user").query(String.class).single()).isEqualTo("fasogestion_api");
        assertThat(jdbc.sql("SELECT pg_has_role('fasogestion_app', 'MEMBER')").query(Boolean.class).single()).isTrue();
        assertThat(jdbc.sql("""
                SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                 WHERE n.nspname = 'public' AND pg_get_userbyid(c.relowner) = current_user""")
                .query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT rolsuper OR rolcreaterole FROM pg_roles WHERE rolname = current_user")
                .query(Boolean.class).single()).isFalse();
    }

    @Test
    void ecritureDirecteDuStockRefuseeAuRoleApplicatif() {
        assertThatThrownBy(() -> tx.executeWithoutResult(s ->
                jdbc.sql("UPDATE stock_balances SET quantity_on_hand = 0").update()))
                .isInstanceOf(DataAccessException.class)
                .satisfies(e -> assertThat(bf.fasogestion.db.SqlErrors.findSqlException(e).orElseThrow().getSQLState())
                        .isEqualTo("42501"));
        assertThatThrownBy(() -> tx.executeWithoutResult(s ->
                jdbc.sql("UPDATE sales SET status = 'VALIDATED'").update()))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> tx.executeWithoutResult(s ->
                jdbc.sql("SELECT fn_stock_apply(?, ?, ?, 'ADJUSTMENT_IN', 1)").params(S1, D1, RIZ).query(String.class).list()))
                .satisfies(e -> assertThat(bf.fasogestion.db.SqlErrors.findSqlException(e).orElseThrow().getSQLState())
                        .isEqualTo("42501"));
    }

    @Test
    void parametresDeSessionPosesParHikari() {
        assertThat(jdbc.sql("SHOW lock_timeout").query(String.class).single()).isEqualTo("5s");
        assertThat(jdbc.sql("SHOW statement_timeout").query(String.class).single()).isEqualTo("30s");
        assertThat(jdbc.sql("SHOW idle_in_transaction_session_timeout").query(String.class).single()).isEqualTo("30s");
        assertThat(jdbc.sql("SHOW TimeZone").query(String.class).single()).isEqualTo("Africa/Ouagadougou");
    }

    @Test
    void setConstraintsAutoriseAuRoleApplicatif() {
        tx.executeWithoutResult(s -> jdbc.sql("SET CONSTRAINTS ALL IMMEDIATE").update());
    }
}
