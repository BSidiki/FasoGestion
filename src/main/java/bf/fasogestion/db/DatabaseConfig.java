package bf.fasogestion.db;

import javax.sql.DataSource;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration(proxyBeanMethods = false)
public class DatabaseConfig {

    /** JdbcTemplate de l'application : meme DataSource que JPA, traducteur d'erreurs du contrat. */
    @Bean
    JdbcTemplate jdbcTemplate(DataSource dataSource) {
        JdbcTemplate t = new JdbcTemplate(dataSource);
        t.setExceptionTranslator(new FgSqlExceptionTranslator(dataSource));
        return t;
    }

    @Bean
    JdbcClient jdbcClient(JdbcTemplate jdbcTemplate) {
        return JdbcClient.create(jdbcTemplate);
    }
}
