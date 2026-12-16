package bf.fasogestion.security;

import java.util.Set;
import java.util.UUID;

/**
 * Utilisateur authentifie et son entreprise, construit par Spring Security a partir du jeton.
 * Le parametre p_user des fonctions SQL vient TOUJOURS d'ici, jamais du corps de la requete : la base
 * verifie l'appartenance a l'entreprise et a la boutique, pas l'authentification.
 */
public record CurrentUser(UUID userId, UUID storeId, String username, Set<String> permissions) {

    public CurrentUser {
        permissions = permissions == null ? Set.of() : Set.copyOf(permissions);
    }

    public CurrentUser(UUID userId, UUID storeId) {
        this(userId, storeId, null, Set.of());
    }

    public boolean has(String permission) { return permissions.contains(permission); }
}
