package bf.fasogestion.common;

import bf.fasogestion.db.BusinessRuleException;
import bf.fasogestion.db.FgError;
import bf.fasogestion.sales.DocumentNotFoundException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Modification d'un brouillon : verrouille l'en-tete (SELECT ... FOR UPDATE, meme verrou que les
 * fonctions fn_validate_*) puis verifie qu'il est encore DRAFT. Une validation concurrente attend donc
 * la fin de la modification, ou la modification voit le document deja valide (FG006, 409).
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class DocumentLocks {

    private static final Set<String> TABLES = Set.of("sales", "purchases", "goods_receipts", "sales_returns",
            "stock_transfers", "inventory_counts");

    private final JdbcClient jdbc;

    public DocumentLocks(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void lockDraft(String table, UUID storeId, UUID id, String what) {
        if (!TABLES.contains(table)) throw new IllegalArgumentException(table);
        List<String> status = jdbc.sql("SELECT status FROM " + table + " WHERE id = ? AND store_id = ? FOR UPDATE")
                .params(id, storeId).query(String.class).list();
        if (status.isEmpty()) throw new DocumentNotFoundException(what);
        if (!"DRAFT".equals(status.getFirst())) {
            throw new BusinessRuleException(FgError.FG006, what + " " + status.getFirst() + " : seul un brouillon est modifiable",
                    null, null);
        }
    }
}
