package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** Section 6 du contrat : v_license_status pour l'ecran "Ma licence". */
class LicenseIT extends AbstractIT {

    @Test
    void licenceActive() throws Exception {
        Http r = get("/api/license", S1, ADMIN);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("state").asString()).isEqualTo("ACTIVE");
        assertThat(r.body().get("planCode").asString()).isEqualTo("MULTI");
        assertThat(r.body().get("graceDays").asInt()).isEqualTo(7);
        assertThat(r.body().get("canSell").asBoolean()).isTrue();
        assertThat(r.body().get("canManageUsersAndLocations").asBoolean()).isTrue();
    }

    @Test
    void licenceExpireeToujoursConsultable() throws Exception {
        Http r = get("/api/license", SX, SX_ADMIN);
        assertThat(r.status()).isEqualTo(200);
        assertThat(r.body().get("state").asString()).isEqualTo("EXPIRED");
        assertThat(r.body().get("canSell").asBoolean()).isFalse();
        assertThat(r.body().get("canManageUsersAndLocations").asBoolean()).isFalse();
    }
}
