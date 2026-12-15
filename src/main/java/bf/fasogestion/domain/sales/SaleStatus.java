package bf.fasogestion.domain.sales;

/** Statut d'une vente (CHECK de V1). Change uniquement par fn_validate_sale, fn_checkout_sale, fn_cancel_sale et les retours. */
public enum SaleStatus { DRAFT, VALIDATED, PARTIALLY_RETURNED, RETURNED, CANCELLED }
