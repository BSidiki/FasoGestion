package bf.fasogestion.db;

/** Valeurs admises par payments.payment_method. Seul CASH passe par la caisse physique. */
public enum PaymentMethod { CASH, ORANGE_MONEY, MOOV_MONEY, BANK_TRANSFER, OTHER }
