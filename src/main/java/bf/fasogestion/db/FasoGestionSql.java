package bf.fasogestion.db;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Passerelle unique vers les fonctions d'entree SQL (V4 a V6). Regles du contrat :
 * <ul>
 *   <li>propagation MANDATORY : la transaction appartient au service appelant, jamais a la passerelle ;</li>
 *   <li>avant chaque appel, le contexte JPA est flushe pour que la fonction voie les brouillons ;</li>
 *   <li>avant le COMMIT, les contraintes differees (FG007 credit sans client, FG008 plafond) sont
 *       declenchees par SET CONSTRAINTS ALL IMMEDIATE, pour qu'elles remontent comme une
 *       BusinessRuleException ordinaire et non comme un echec de commit ;</li>
 *   <li>apres un appel, les entites JPA concernees (statut, amount_paid, stock) sont perimees :
 *       les relire (refresh ou nouvelle requete).</li>
 * </ul>
 */
@Component
@Transactional(propagation = Propagation.MANDATORY)
public class FasoGestionSql {

    private final JdbcClient jdbc;
    private final JdbcTemplate jdbcTemplate;
    private final JsonMapper json;

    @PersistenceContext
    private EntityManager entityManager;

    public FasoGestionSql(JdbcClient jdbc, JdbcTemplate jdbcTemplate, JsonMapper json) {
        this.jdbc = jdbc;
        this.jdbcTemplate = jdbcTemplate;
        this.json = json;
    }

    // ------------------------------------------------------------------ numerotation

    /** Verrouille la sequence du type jusqu'au COMMIT : transaction courte obligatoire. */
    public String nextDocumentNumber(UUID storeId, DocumentType type) {
        prepare();
        return jdbc.sql("SELECT fn_next_document_number(?, ?, ?)")
                .params(storeId, type.name(), type.prefix()).query(String.class).single();
    }

    // ------------------------------------------------------------------ ventes

    public void validateSale(UUID saleId, UUID userId) {
        call("SELECT fn_validate_sale(?, ?)", saleId, userId);
    }

    /** Valide la vente et enregistre les reglements ; renvoie le reste a payer. */
    public BigDecimal checkoutSale(UUID saleId, UUID userId, List<PaymentLine> payments, UUID cashSessionId) {
        prepare();
        return jdbc.sql("SELECT fn_checkout_sale(?, ?, ?::jsonb, ?)")
                .params(saleId, userId, paymentsJson(payments), cashSessionId)
                .query(BigDecimal.class).single();
    }

    public void cancelSale(UUID saleId, UUID userId, String reason, boolean cancelPayments) {
        call("SELECT fn_cancel_sale(?, ?, ?, ?)", saleId, userId, reason, cancelPayments);
    }

    public void validateSalesReturn(UUID returnId, UUID userId) {
        call("SELECT fn_validate_sales_return(?, ?)", returnId, userId);
    }

    // ------------------------------------------------------------------ paiements

    public UUID recordPayment(PaymentRequest p) {
        prepare();
        return jdbc.sql("""
                SELECT fn_record_payment(p_store => ?, p_user => ?, p_direction => ?, p_method => ?,
                       p_amount => ?, p_customer => ?, p_supplier => ?, p_sale => ?, p_purchase => ?,
                       p_cash_session => ?, p_reference => ?)""")
                .params(p.storeId(), p.userId(), p.direction().name(), p.method().name(), p.amount(),
                        p.customerId(), p.supplierId(), p.saleId(), p.purchaseId(), p.cashSessionId(),
                        p.reference())
                .query(UUID.class).single();
    }

    /**
     * Annule un paiement (UPDATE autorise au role applicatif). Les triggers recalculent amount_paid
     * et contre-passent les especes dans la session de caisse (refuse si la session est close).
     */
    public void cancelPayment(UUID storeId, UUID paymentId, String note) {
        prepare();
        int n = jdbc.sql("""
                UPDATE payments SET status = 'CANCELLED', notes = concat_ws(' | ', notes, ?)
                 WHERE id = ? AND store_id = ? AND status <> 'CANCELLED'""")
                .params(note, paymentId, storeId).update();
        if (n == 0) {
            throw new BusinessRuleException(FgError.FG002, "Paiement introuvable ou deja annule", null, null);
        }
    }

    /**
     * Allocation d'une partie d'un paiement a une vente ou a un achat (reglement d'une dette). Le trigger
     * verifie le tiers, le sens et les plafonds (FG002/FG003/FG004) puis recalcule amount_paid.
     */
    public void allocatePayment(UUID storeId, UUID paymentId, UUID saleId, UUID purchaseId, BigDecimal amount) {
        prepare();
        jdbc.sql("""
                INSERT INTO payment_allocations(store_id, payment_id, sale_id, purchase_id, allocated_amount)
                VALUES (?, ?, ?, ?, ?)""").params(storeId, paymentId, saleId, purchaseId, amount).update();
    }

    /** Ajoute une note libre a un paiement (motif d'un remboursement, d'un reglement...). */
    public void notePayment(UUID storeId, UUID paymentId, String note) {
        prepare();
        jdbc.sql("UPDATE payments SET notes = concat_ws(' | ', notes, ?) WHERE id = ? AND store_id = ?")
                .params(note, paymentId, storeId).update();
    }

    // ------------------------------------------------------------------ caisse et depenses (V8)

    public UUID openCashSession(UUID registerId, UUID userId, BigDecimal openingAmount) {
        prepare();
        return jdbc.sql("SELECT fn_open_cash_session(?, ?, ?)").params(registerId, userId, openingAmount)
                .query(UUID.class).single();
    }

    /** Cloture ; le montant attendu est calcule par la base. Renvoie l'ecart (compte - attendu). */
    public BigDecimal closeCashSession(UUID sessionId, UUID userId, BigDecimal actualAmount) {
        prepare();
        return jdbc.sql("SELECT fn_close_cash_session(?, ?, ?)").params(sessionId, userId, actualAmount)
                .query(BigDecimal.class).single();
    }

    public UUID recordExpense(UUID storeId, UUID userId, UUID categoryId, UUID storeLocationId, String description,
                              BigDecimal amount, PaymentMethod method, UUID cashSessionId, String reference,
                              java.time.OffsetDateTime expenseDate) {
        prepare();
        return jdbc.sql("SELECT fn_record_expense(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(storeId, userId, categoryId, storeLocationId, description, amount, method.name(),
                        cashSessionId, reference, expenseDate)
                .query(UUID.class).single();
    }

    public void cancelExpense(UUID expenseId, UUID userId, String reason) {
        call("SELECT fn_cancel_expense(?, ?, ?)", expenseId, userId, reason);
    }

    // ------------------------------------------------------------------ achats et stock

    public void confirmPurchase(UUID purchaseId, UUID userId) {
        call("SELECT fn_confirm_purchase(?, ?)", purchaseId, userId);
    }

    public void cancelPurchase(UUID purchaseId, UUID userId) {
        call("SELECT fn_cancel_purchase(?, ?)", purchaseId, userId);
    }

    public void validateGoodsReceipt(UUID receiptId, UUID userId) {
        call("SELECT fn_validate_goods_receipt(?, ?)", receiptId, userId);
    }

    public void validateStockTransfer(UUID transferId, UUID userId) {
        call("SELECT fn_validate_stock_transfer(?, ?)", transferId, userId);
    }

    public void validateInventoryCount(UUID countId, UUID userId) {
        call("SELECT fn_validate_inventory_count(?, ?)", countId, userId);
    }

    public void cancelDraftDocument(DraftDocumentType type, UUID documentId, UUID userId) {
        call("SELECT fn_cancel_draft_document(?, ?, ?)", type.name(), documentId, userId);
    }

    public void stockInitial(UUID storeId, UUID stockLocationId, UUID productId,
                             BigDecimal baseQuantity, BigDecimal unitCost, UUID userId) {
        call("SELECT fn_stock_initial(?, ?, ?, ?, ?, ?)",
                storeId, stockLocationId, productId, baseQuantity, unitCost, userId);
    }

    public void recordLoss(UUID storeId, UUID stockLocationId, UUID productId,
                           BigDecimal baseQuantity, UUID userId, String note) {
        call("SELECT fn_record_loss(?, ?, ?, ?, ?, ?)",
                storeId, stockLocationId, productId, baseQuantity, userId, note);
    }

    // ------------------------------------------------------------------ lectures

    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public BigDecimal customerOutstanding(UUID customerId) {
        return jdbc.sql("SELECT fn_customer_outstanding(?)").param(customerId)
                .query(BigDecimal.class).single();
    }

    // ------------------------------------------------------------------ mecanique

    // ------------------------------------------------------------------ licence (V9)

    /**
     * Enregistre une cle dont la signature a DEJA ete verifiee (LicenseKeyVerifier) et en fait l'abonnement
     * courant. FG012 si la cle est deja enregistree, expiree, raccourcit la licence ou vise une formule inconnue.
     */
    public UUID activateLicense(UUID storeId, UUID userId, bf.fasogestion.license.LicenseKey key) {
        prepare();
        return jdbc.sql("SELECT fn_activate_license(?, ?, ?, ?::jsonb, ?, ?, ?, ?, ?, ?)")
                .params(storeId, userId, key.serial(), key.payload(), key.text(), key.planCode(), key.billingPeriod(),
                        key.startsAt(), key.endsAt(), key.issuedAt())
                .query(UUID.class).single();
    }

    private void call(String sql, Object... params) {
        prepare();
        jdbc.sql(sql).params(params).query((rs, i) -> 1).list();
    }

    /** Flush JPA puis inscription (une fois par transaction) du controle des contraintes differees. */
    private void prepare() {
        entityManager.flush();
        boolean registered = TransactionSynchronizationManager.getSynchronizations().stream()
                .anyMatch(s -> s instanceof DeferredConstraintsCheck);
        if (!registered) {
            TransactionSynchronizationManager.registerSynchronization(new DeferredConstraintsCheck());
        }
    }

    private String paymentsJson(List<PaymentLine> payments) {
        ArrayNode arr = json.createArrayNode();
        if (payments != null) {
            for (PaymentLine p : payments) {
                ObjectNode o = arr.addObject();
                o.put("method", p.method().name());
                o.put("amount", p.amount());
                if (p.reference() != null) o.put("reference", p.reference());
            }
        }
        return arr.toString();
    }

    /**
     * Juste avant le COMMIT : flush JPA, puis execution immediate des contraintes differees.
     * Une erreur FG007/FG008 leve alors une BusinessRuleException et Spring annule la transaction.
     */
    private final class DeferredConstraintsCheck implements TransactionSynchronization {
        @Override
        public void beforeCommit(boolean readOnly) {
            if (readOnly) return;
            entityManager.flush();
            jdbcTemplate.execute("SET CONSTRAINTS ALL IMMEDIATE");
        }

        @Override
        public int getOrder() {
            return LOWEST_PRECEDENCE; // apres les autres synchronisations applicatives
        }
    }
}
