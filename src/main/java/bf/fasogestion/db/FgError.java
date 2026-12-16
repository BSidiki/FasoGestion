package bf.fasogestion.db;

import java.util.Arrays;
import java.util.Optional;
import org.springframework.http.HttpStatus;

/**
 * Codes d'erreur metier leves par PostgreSQL (SQLSTATE FG001 a FG012, migrations V4 a V9).
 * Ce tableau est LE contrat : un nouveau code ajoute en V7+ doit d'abord etre ajoute ici
 * (un test verifie que chaque code present dans les migrations est connu de cette enumeration).
 */
public enum FgError {
    FG001(HttpStatus.CONFLICT, "Stock insuffisant",
            "La quantite demandee depasse le stock disponible dans ce depot."),
    FG002(HttpStatus.CONFLICT, "Statut du document incompatible",
            "Le document a deja ete valide, annule ou retourne : l'operation n'est plus possible."),
    FG003(HttpStatus.UNPROCESSABLE_CONTENT, "Quantite ou montant depasse",
            "La quantite ou le montant saisi depasse ce qui reste disponible."),
    FG004(HttpStatus.UNPROCESSABLE_CONTENT, "Rattachement incorrect",
            "L'element choisi n'appartient pas a cette boutique, ce depot, ce client ou cette caisse."),
    FG005(HttpStatus.UNPROCESSABLE_CONTENT, "Document vide ou incoherent",
            "Le document est introuvable, vide, ou ses totaux ne correspondent pas a ses lignes."),
    FG006(HttpStatus.CONFLICT, "Modification interdite",
            "Ce document ou cette ligne n'est plus modifiable."),
    FG007(HttpStatus.UNPROCESSABLE_CONTENT, "Client obligatoire pour une vente a credit",
            "Il reste un montant a payer : choisissez un client ou encaissez la totalite."),
    FG008(HttpStatus.UNPROCESSABLE_CONTENT, "Plafond de credit depasse",
            "Cette vente ferait depasser le plafond de credit du client."),
    FG009(HttpStatus.FORBIDDEN, "Limite de l'abonnement atteinte",
            "Votre formule ne permet pas d'ajouter d'autres utilisateurs ou boutiques."),
    FG010(HttpStatus.UNPROCESSABLE_CONTENT, "Categorie invalide",
            "Une categorie ne peut pas etre placee sous l'une de ses sous-categories."),
    FG011(HttpStatus.FORBIDDEN, "Licence expiree ou absente",
            "Cette operation demande une licence valide. Renouvelez votre licence."),
    FG012(HttpStatus.UNPROCESSABLE_CONTENT, "Cle de licence refusee",
            "Cette cle de licence ne peut pas etre enregistree.");

    private final HttpStatus httpStatus;
    private final String title;
    private final String userMessage;

    FgError(HttpStatus httpStatus, String title, String userMessage) {
        this.httpStatus = httpStatus;
        this.title = title;
        this.userMessage = userMessage;
    }

    public String sqlState() { return name(); }
    public HttpStatus httpStatus() { return httpStatus; }
    public String title() { return title; }
    public String userMessage() { return userMessage; }

    public static Optional<FgError> fromSqlState(String sqlState) {
        if (sqlState == null) return Optional.empty();
        return Arrays.stream(values()).filter(e -> e.name().equals(sqlState)).findFirst();
    }
}
