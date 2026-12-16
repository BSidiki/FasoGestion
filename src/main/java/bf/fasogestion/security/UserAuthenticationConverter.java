package bf.fasogestion.security;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.convert.converter.Converter;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/**
 * Jeton valide -> utilisateur authentifie. Relit en base, a chaque requete, que le compte et
 * l'entreprise sont actifs et quelles permissions donnent ses roles (users -> user_roles ->
 * role_permissions -> permissions). Les permissions deviennent des autorites Spring Security
 * (PRODUCT_READ, SALE_VALIDATE...), verifiees par @PreAuthorize sur les controleurs.
 */
@Component
public class UserAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private final JdbcClient jdbc;

    public UserAuthenticationConverter(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        UUID userId, storeId;
        try {
            userId = UUID.fromString(jwt.getSubject());
            storeId = UUID.fromString(jwt.getClaimAsString(TokenService.STORE_CLAIM));
        } catch (RuntimeException e) {
            throw new DisabledException("Jeton invalide");
        }
        return new UserAuthentication(load(userId, storeId), jwt);
    }

    /** Charge l'utilisateur actif et ses permissions ; DisabledException (401) s'il est inactif ou inconnu. */
    public CurrentUser load(UUID userId, UUID storeId) {
        List<String> username = jdbc.sql("""
                SELECT u.username FROM users u JOIN stores s ON s.id = u.store_id
                 WHERE u.id = ? AND u.store_id = ? AND u.active AND s.active""")
                .params(userId, storeId).query(String.class).list();
        if (username.isEmpty()) throw new DisabledException("Compte desactive ou supprime");
        Set<String> permissions = new HashSet<>(jdbc.sql("""
                SELECT DISTINCT p.code FROM user_roles ur
                  JOIN role_permissions rp ON rp.role_id = ur.role_id
                  JOIN permissions p ON p.id = rp.permission_id
                 WHERE ur.user_id = ? AND ur.store_id = ?""")
                .params(userId, storeId).query(String.class).list());
        return new CurrentUser(userId, storeId, username.getFirst(), permissions);
    }

    /** Authentification dont le principal est le CurrentUser. */
    public static final class UserAuthentication extends AbstractAuthenticationToken {
        private final CurrentUser user;
        private final Jwt jwt;

        UserAuthentication(CurrentUser user, Jwt jwt) {
            super(user.permissions().stream().map(SimpleGrantedAuthority::new).toList());
            this.user = user;
            this.jwt = jwt;
            setAuthenticated(true);
        }

        @Override public Object getCredentials() { return jwt; }
        @Override public CurrentUser getPrincipal() { return user; }
        @Override public String getName() { return user.userId().toString(); }
    }
}
