package bf.fasogestion.sales;

/** Document absent ou appartenant a une autre entreprise (on ne distingue pas : 404 dans les deux cas). */
public class DocumentNotFoundException extends RuntimeException {
    public DocumentNotFoundException(String what) { super(what + " introuvable"); }
}
