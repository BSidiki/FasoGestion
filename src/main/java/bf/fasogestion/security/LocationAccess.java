package bf.fasogestion.security;

import bf.fasogestion.common.InvalidRequestException;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

/**
 * Perimetre multi-boutiques (table user_store_locations, regle C02 du pack) verifie AVANT l'appel des
 * fonctions SQL : un utilisateur limite a certaines boutiques recoit 403 sur les autres. Sans ligne
 * dans user_store_locations, l'utilisateur a acces a toutes les boutiques de son entreprise (meme
 * regle que fn_check_user_location). La base reste le dernier rempart (FG004).
 */
@Component
public class LocationAccess {

    private final JdbcClient jdbc;

    public LocationAccess(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** La boutique existe dans l'entreprise (422 sinon) et l'utilisateur y a acces (403 sinon). */
    public void require(CurrentUser user, UUID storeLocationId) {
        if (storeLocationId == null) throw new InvalidRequestException("Boutique obligatoire");
        Boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM store_locations WHERE id = ? AND store_id = ?)")
                .params(storeLocationId, user.storeId()).query(Boolean.class).single();
        if (!exists) throw new InvalidRequestException("Boutique inconnue");
        List<UUID> allowed = allowedLocations(user);
        if (!allowed.isEmpty() && !allowed.contains(storeLocationId)) {
            throw new AccessDeniedException("Vous n'avez pas acces a cette boutique");
        }
    }

    /**
     * Depot actif de l'entreprise (422 sinon). Un utilisateur limite a certaines boutiques n'agit que sur
     * les depots rattaches a l'une d'elles (403 sinon) ; sans limitation, tous les depots.
     */
    public void requireDepot(CurrentUser user, UUID stockLocationId) {
        if (stockLocationId == null) throw new InvalidRequestException("Depot obligatoire");
        Boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM stock_locations WHERE id = ? AND store_id = ? AND active)")
                .params(stockLocationId, user.storeId()).query(Boolean.class).single();
        if (!exists) throw new InvalidRequestException("Depot inconnu ou inactif");
        List<UUID> allowed = allowedLocations(user);
        if (allowed.isEmpty()) return;
        Boolean linked = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM store_location_stock_locations l JOIN user_store_locations u
                                   ON u.store_location_id = l.store_location_id AND u.user_id = ?
                                WHERE l.stock_location_id = ? AND l.store_id = ?)""")
                .params(user.userId(), stockLocationId, user.storeId()).query(Boolean.class).single();
        if (!linked) throw new AccessDeniedException("Vous n'avez pas acces a ce depot");
    }

    /** Boutiques autorisees ; liste vide = toutes. */
    public List<UUID> allowedLocations(CurrentUser user) {
        return jdbc.sql("SELECT store_location_id FROM user_store_locations WHERE store_id = ? AND user_id = ?")
                .params(user.storeId(), user.userId()).query(UUID.class).list();
    }
}
