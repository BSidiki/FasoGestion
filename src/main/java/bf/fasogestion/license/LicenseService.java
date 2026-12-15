package bf.fasogestion.license;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LicenseService {

    private final JdbcClient jdbc;

    public LicenseService(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Optional<LicenseStatus> status(UUID storeId) {
        return jdbc.sql("""
                SELECT store_id, license_state, ends_at, grace_days, restricted_from,
                       plan_code, max_users, max_locations
                  FROM v_license_status WHERE store_id = ?""")
                .param(storeId)
                .query((rs, i) -> {
                    LicenseState st = LicenseState.valueOf(rs.getString("license_state"));
                    return new LicenseStatus(
                            rs.getObject("store_id", UUID.class), st,
                            rs.getObject("ends_at", OffsetDateTime.class),
                            (Integer) rs.getObject("grace_days"),
                            rs.getObject("restricted_from", OffsetDateTime.class),
                            rs.getString("plan_code"),
                            (Integer) rs.getObject("max_users"),
                            (Integer) rs.getObject("max_locations"),
                            st.allowsCommercialOperations(), st.allowsAdministration());
                })
                .optional();
    }
}
