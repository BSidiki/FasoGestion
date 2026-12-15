package bf.fasogestion.security;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * PROVISOIRE (etape 3) : lit l'utilisateur dans les en-tetes X-FG-User et X-FG-Store.
 * A remplacer a l'etape 5 par Spring Security (jeton de session) : la signature reste la meme.
 */
@Component
public class CurrentUserResolver {

    public CurrentUser resolve(HttpServletRequest request) {
        try {
            return new CurrentUser(UUID.fromString(request.getHeader("X-FG-User")),
                    UUID.fromString(request.getHeader("X-FG-Store")));
        } catch (RuntimeException e) {
            throw new UnauthenticatedException();
        }
    }

    public static class UnauthenticatedException extends RuntimeException {
        public UnauthenticatedException() { super("Utilisateur non identifie"); }
    }
}
