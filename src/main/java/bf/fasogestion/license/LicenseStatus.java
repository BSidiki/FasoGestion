package bf.fasogestion.license;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Une ligne de v_license_status (ecran "Licence"). Les champs de formule sont nuls si NONE.
 * installationCode = identifiant de l'entreprise : le commercant le communique a l'editeur, qui signe une cle
 * valable pour cette entreprise seulement. testKey = les cles sont verifiees avec la cle de test du depot.
 */
public record LicenseStatus(UUID storeId, LicenseState state, OffsetDateTime endsAt, Integer graceDays,
                            OffsetDateTime restrictedFrom, String planCode, Integer maxUsers,
                            Integer maxLocations,
                            boolean canSell, boolean canManageUsersAndLocations,
                            String storeCode, String storeName, String planName, String billingPeriod,
                            OffsetDateTime startsAt, String licenseSerial, OffsetDateTime activatedAt,
                            UUID installationCode, boolean testKey) {
}
