package bf.fasogestion.license;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.UUID;

/**
 * Contenu d'une cle de licence signee par l'editeur (format FG1, voir docs/LICENCE.md et
 * tools/licence/FasoLicence.java). Les dates sont des jours du calendrier de Ouagadougou ;
 * la cle est valable du premier jour 00:00 au dernier jour 23:59:59 inclus.
 *
 * @param text      cle complete telle que saisie (sans espaces), conservee en base pour reverification
 * @param payload   contenu JSON signe, tel quel
 * @param signature signature Ed25519, Base64 URL
 */
public record LicenseKey(String serial, UUID storeId, String storeCode, String planCode, String billingPeriod,
                         LocalDate starts, LocalDate ends, LocalDate issued,
                         String text, String payload, String signature) {

    public static final ZoneId ZONE = ZoneId.of("Africa/Ouagadougou");

    public OffsetDateTime startsAt() { return starts.atStartOfDay(ZONE).toOffsetDateTime(); }

    /** Fin exclusive : lendemain du dernier jour, 00:00. */
    public OffsetDateTime endsAt() { return ends.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime(); }

    public OffsetDateTime issuedAt() { return issued.atStartOfDay(ZONE).toOffsetDateTime(); }
}
