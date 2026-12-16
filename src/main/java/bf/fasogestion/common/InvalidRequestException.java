package bf.fasogestion.common;

/**
 * Demande incorrecte detectee par l'application avant d'appeler la base (element d'une autre
 * entreprise, montant negatif, ligne vide...). Reponse 422, code VALIDATION.
 */
public class InvalidRequestException extends RuntimeException {
    public InvalidRequestException(String message) { super(message); }
}
