package bf.fasogestion.db;

import java.math.BigDecimal;
import java.util.Objects;

/** Un reglement passe a fn_checkout_sale. Montant en francs CFA, jamais en double. */
public record PaymentLine(PaymentMethod method, BigDecimal amount, String reference) {
    public PaymentLine {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(amount, "amount");
        if (amount.signum() <= 0) throw new IllegalArgumentException("Le montant doit etre positif");
    }
}
