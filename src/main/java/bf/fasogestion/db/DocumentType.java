package bf.fasogestion.db;

/**
 * Types de documents numerotes par fn_next_document_number(store, type, prefixe).
 * Numero obtenu : PREFIXE-AAAA-000001, sans trou ni doublon (la ligne de document_sequences reste
 * verrouillee jusqu'au COMMIT ; un ROLLBACK rend le numero).
 * PAYMENT est numerote par fn_record_payment elle-meme : ne pas l'appeler depuis l'application.
 */
public enum DocumentType {
    SALE("V"), PURCHASE("A"), GOODS_RECEIPT("BR"), SALES_RETURN("RC"),
    STOCK_TRANSFER("TR"), INVENTORY_COUNT("INV"), EXPENSE("DEP");

    private final String prefix;
    DocumentType(String prefix) { this.prefix = prefix; }
    public String prefix() { return prefix; }
}
