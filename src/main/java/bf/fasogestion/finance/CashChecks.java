package bf.fasogestion.finance;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.security.LocationAccess;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Controles applicatifs d'une session de caisse avant un paiement en especes : session de l'entreprise
 * (422 sinon), ouverte (422), boutique de la caisse accessible a l'utilisateur (403). La base refait les
 * controles qui comptent (session ouverte au moment de l'ecriture, FG002 ; boutique d'une vente, FG004).
 */
@Component
public class CashChecks {

    private final JdbcClient jdbc;
    private final LocationAccess access;

    public CashChecks(JdbcClient jdbc, LocationAccess access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    /** Verifie la session et renvoie la boutique de sa caisse. */
    public UUID requireOpenSession(CurrentUser user, UUID sessionId) {
        if (sessionId == null) throw new InvalidRequestException("Paiement en especes : session de caisse obligatoire");
        List<Object[]> rows = jdbc.sql("""
                SELECT cs.status, r.store_location_id FROM cash_sessions cs JOIN cash_registers r ON r.id = cs.cash_register_id
                 WHERE cs.id = ? AND cs.store_id = ?""")
                .params(sessionId, user.storeId())
                .query((rs, i) -> new Object[] {rs.getString(1), rs.getObject(2, UUID.class)}).list();
        if (rows.isEmpty()) throw new InvalidRequestException("Session de caisse inconnue");
        if (!"OPEN".equals(rows.getFirst()[0])) throw new InvalidRequestException("Session de caisse cloturee");
        UUID location = (UUID) rows.getFirst()[1];
        access.require(user, location);
        return location;
    }

    /** Idem, et la caisse doit etre celle de la boutique du document. */
    public void requireSessionForLocation(CurrentUser user, UUID sessionId, UUID storeLocationId) {
        UUID location = requireOpenSession(user, sessionId);
        if (storeLocationId != null && !storeLocationId.equals(location)) {
            throw new InvalidRequestException("La caisse n'appartient pas a la boutique du document");
        }
    }
}
