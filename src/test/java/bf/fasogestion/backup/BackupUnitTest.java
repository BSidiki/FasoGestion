package bf.fasogestion.backup;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class BackupUnitTest {

    @Test
    void origineLueDansLeNom() {
        assertThat(BackupService.kindOf("FasoGestion_S1_2026-12-16_19h30m00s_auto.fgbak")).isEqualTo(BackupKind.AUTO);
        assertThat(BackupService.kindOf("FasoGestion_S1_2026-12-16_19h30m00s-2_auto.fgbak")).isEqualTo(BackupKind.AUTO);
        assertThat(BackupService.kindOf("FasoGestion_S1_x_securite.fgbak")).isEqualTo(BackupKind.SAFETY);
        assertThat(BackupService.kindOf("FasoGestion_S1_x_manuelle.fgbak")).isEqualTo(BackupKind.MANUAL);
        // une sauvegarde automatique importee d'une cle n'entre pas dans la rotation
        assertThat(BackupService.kindOf("FasoGestion_S1_x_auto_importee.fgbak")).isEqualTo(BackupKind.IMPORTED);
    }

    @Test
    void planificationLisible() {
        assertThat(BackupService.scheduleText("0 30 19 * * *")).isEqualTo("chaque jour a 19h30");
        assertThat(BackupService.scheduleText("0 0 12,19 * * *")).isEqualTo("chaque jour a 12h00 et 19h00");
        assertThat(BackupService.scheduleText("-")).isEqualTo("desactivee");
        assertThat(BackupService.scheduleText("0 0 20 * * MON-SAT")).isEqualTo("planification 0 0 20 * * MON-SAT");
    }

    @Test
    void messagesDePsqlTraduits() {
        assertThat(BackupService.explain("psql:/x/1.sql:3: ERROR:  canceling statement due to lock timeout"))
                .contains("utilisee par un autre programme").contains("Rien n'a ete modifie");
        assertThat(BackupService.explain("psql:/x/2.sql:120: ERROR:  relation \"x\" already exists"))
                .isEqualTo("Restauration impossible, rien n'a ete modifie : ERROR:  relation \"x\" already exists");
    }

    @Test
    void versionDesOutils() {
        assertThat(PgTools.major("17.2")).isEqualTo(17);
        assertThat(PgTools.major("16.11 (Ubuntu 16.11-0ubuntu0.24.04.1)")).isEqualTo(16);
    }

    @Test
    void maintenanceRefuseLesAutresRequetes() throws Exception {
        MaintenanceFilter f = new MaintenanceFilter();
        f.enter("Restauration en cours", 0, Duration.ZERO);
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/products");
        req.setRequestURI("/api/products");
        MockHttpServletResponse res = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();
        f.doFilter(req, res, chain);
        assertThat(res.getStatus()).isEqualTo(503);
        assertThat(res.getContentAsString()).contains("\"code\":\"MAINTENANCE\"").contains("Restauration en cours");
        assertThat(chain.getRequest()).isNull();   // la requete n'est pas allee plus loin

        f.leave();
        MockHttpServletResponse ok = new MockHttpServletResponse();
        MockFilterChain chain2 = new MockFilterChain();
        f.doFilter(req, ok, chain2);
        assertThat(ok.getStatus()).isEqualTo(200);
        assertThat(chain2.getRequest()).isNotNull();
    }
}
