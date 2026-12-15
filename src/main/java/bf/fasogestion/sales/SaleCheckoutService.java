package bf.fasogestion.sales;

import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.db.PaymentLine;
import bf.fasogestion.security.CurrentUser;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Exemple de service conforme au contrat : une operation metier = une transaction courte,
 * sans appel reseau, impression ou attente d'utilisateur a l'interieur.
 * L'impression du ticket se fait APRES le retour de cette methode (donc apres le COMMIT).
 */
@Service
public class SaleCheckoutService {

    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    public SaleCheckoutService(FasoGestionSql sql, JdbcClient jdbc) {
        this.sql = sql;
        this.jdbc = jdbc;
    }

    /** Isolement des entreprises : une vente d'une autre entreprise est traitee comme inexistante. */
    private void requireSameStore(CurrentUser user, UUID saleId) {
        boolean ok = jdbc.sql("SELECT EXISTS (SELECT 1 FROM sales WHERE id = ? AND store_id = ?)")
                .params(saleId, user.storeId()).query(Boolean.class).single();
        if (!ok) throw new DocumentNotFoundException("Vente");
    }

    public record CheckoutResult(UUID saleId, BigDecimal remainingDue) {}

    @Transactional(timeout = 10)
    public CheckoutResult checkout(CurrentUser user, UUID saleId, List<PaymentLine> payments, UUID cashSessionId) {
        requireSameStore(user, saleId);
        BigDecimal remaining = sql.checkoutSale(saleId, user.userId(), payments, cashSessionId);
        return new CheckoutResult(saleId, remaining);
    }

    @Transactional(timeout = 10)
    public void cancel(CurrentUser user, UUID saleId, String reason, boolean cancelPayments) {
        requireSameStore(user, saleId);
        sql.cancelSale(saleId, user.userId(), reason, cancelPayments);
    }
}
