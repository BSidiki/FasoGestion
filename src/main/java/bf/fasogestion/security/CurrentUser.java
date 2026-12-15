package bf.fasogestion.security;

import java.util.UUID;

/**
 * Utilisateur authentifie et son entreprise. Le parametre p_user des fonctions SQL vient TOUJOURS
 * d'ici, jamais du corps de la requete : la base verifie l'appartenance a l'entreprise et a la
 * boutique, pas l'authentification.
 */
public record CurrentUser(UUID userId, UUID storeId) {
}
