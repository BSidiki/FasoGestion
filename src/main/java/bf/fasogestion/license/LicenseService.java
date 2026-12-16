package bf.fasogestion.license;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.security.CurrentUser;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LicenseService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final JdbcClient jdbc;
    private final LicenseKeyVerifier verifier;
    private final FasoGestionSql sql;

    public LicenseService(JdbcClient jdbc, LicenseKeyVerifier verifier, FasoGestionSql sql) {
        this.jdbc = jdbc;
        this.verifier = verifier;
        this.sql = sql;
    }

    @Transactional(readOnly = true)
    public Optional<LicenseStatus> status(UUID storeId) {
        return jdbc.sql("""
                SELECT store_id, license_state, ends_at, grace_days, restricted_from,
                       plan_code, max_users, max_locations, store_code, store_name, plan_name,
                       billing_period, starts_at, license_serial, activated_at
                  FROM v_license_status WHERE store_id = ?""")
                .param(storeId)
                .query((rs, i) -> {
                    LicenseState st = LicenseState.valueOf(rs.getString("license_state"));
                    UUID id = rs.getObject("store_id", UUID.class);
                    return new LicenseStatus(
                            id, st,
                            rs.getObject("ends_at", OffsetDateTime.class),
                            (Integer) rs.getObject("grace_days"),
                            rs.getObject("restricted_from", OffsetDateTime.class),
                            rs.getString("plan_code"),
                            (Integer) rs.getObject("max_users"),
                            (Integer) rs.getObject("max_locations"),
                            st.allowsCommercialOperations(), st.allowsAdministration(),
                            rs.getString("store_code"), rs.getString("store_name"), rs.getString("plan_name"),
                            rs.getString("billing_period"),
                            rs.getObject("starts_at", OffsetDateTime.class),
                            rs.getString("license_serial"),
                            rs.getObject("activated_at", OffsetDateTime.class),
                            id, verifier.isTestKey());
                })
                .optional();
    }

    /**
     * Verifie la signature de la cle (hors ligne), qu'elle est bien faite pour cette entreprise et encore valable,
     * puis l'enregistre (fn_activate_license, qui refait les controles de dates, de doublon et de formule : FG012).
     */
    @Transactional
    public LicenseStatus activate(CurrentUser user, String keyText) {
        LicenseKey key = verifier.verify(keyText);
        if (!key.storeId().equals(user.storeId())) {
            throw new InvalidRequestException("Cette clé a été faite pour une autre entreprise ("
                    + (key.storeCode().isBlank() ? "code d'installation " + key.storeId() : key.storeCode())
                    + "). Envoyez à votre fournisseur le code d'installation affiché sur cet écran.");
        }
        if (key.ends().isBefore(LocalDate.now(LicenseKey.ZONE))) {
            throw new InvalidRequestException("Cette clé a expiré le " + DAY.format(key.ends())
                    + ". Demandez une nouvelle clé à votre fournisseur.");
        }
        Integer used = jdbc.sql("SELECT count(*) FROM licenses WHERE license_serial = ?")
                .param(key.serial()).query(Integer.class).single();
        if (used > 0) {
            throw new InvalidRequestException("Cette clé (numéro " + key.serial() + ") est déjà enregistrée. "
                    + "Pour renouveler, demandez une nouvelle clé.");
        }
        sql.activateLicense(user.storeId(), user.userId(), key);
        return status(user.storeId()).orElseThrow();
    }
}
