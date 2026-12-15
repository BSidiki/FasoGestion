package bf.fasogestion.license;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Une ligne de v_license_status (ecran "Ma licence"). Les champs de formule sont nuls si NONE. */
public record LicenseStatus(UUID storeId, LicenseState state, OffsetDateTime endsAt, Integer graceDays,
                            OffsetDateTime restrictedFrom, String planCode, Integer maxUsers,
                            Integer maxLocations,
                            boolean canSell, boolean canManageUsersAndLocations) {
}
