package bf.fasogestion.domain.finance;

/** Statut d'un paiement (payments.status). CANCELLED via FasoGestionSql.cancelPayment. */
public enum PaymentStatus { PENDING, CONFIRMED, CANCELLED }
