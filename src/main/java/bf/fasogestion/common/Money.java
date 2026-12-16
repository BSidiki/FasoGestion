package bf.fasogestion.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Calculs identiques aux CHECK de la base : line_total = round(quantite * prix, 2) - remise. */
public final class Money {
    private Money() {}

    public static BigDecimal lineTotal(BigDecimal quantity, BigDecimal unitPrice, BigDecimal discount) {
        BigDecimal gross = quantity.multiply(unitPrice).setScale(2, RoundingMode.HALF_UP);
        BigDecimal total = gross.subtract(discount == null ? BigDecimal.ZERO : discount);
        if (total.signum() < 0) throw new InvalidRequestException("La remise d'une ligne depasse son montant");
        return total;
    }

    public static BigDecimal orZero(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }
}
