package bf.fasogestion.domain.purchasing;

/** Statut d'un achat (CHECK de V1). Change uniquement par les fonctions SQL (confirmation, reception, annulation). */
public enum PurchaseStatus { DRAFT, CONFIRMED, PARTIALLY_RECEIVED, RECEIVED, CANCELLED }
