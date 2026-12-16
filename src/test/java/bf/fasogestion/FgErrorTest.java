package bf.fasogestion;

import static org.assertj.core.api.Assertions.assertThat;

import bf.fasogestion.db.FgError;
import org.junit.jupiter.api.Test;

/** Test unitaire (sans base) du tableau SQLSTATE -> HTTP. */
class FgErrorTest {
    @Test
    void tableauDuContrat() {
        assertThat(FgError.values()).hasSize(12);
        assertThat(FgError.FG001.httpStatus().value()).isEqualTo(409);
        assertThat(FgError.FG002.httpStatus().value()).isEqualTo(409);
        assertThat(FgError.FG006.httpStatus().value()).isEqualTo(409);
        assertThat(FgError.FG009.httpStatus().value()).isEqualTo(403);
        assertThat(FgError.FG011.httpStatus().value()).isEqualTo(403);
        for (FgError e : new FgError[]{FgError.FG003, FgError.FG004, FgError.FG005, FgError.FG007, FgError.FG008, FgError.FG010, FgError.FG012}) {
            assertThat(e.httpStatus().value()).as(e.name()).isEqualTo(422);
        }
        assertThat(FgError.fromSqlState("23505")).isEmpty();
    }
}
