package bf.fasogestion.security;

import bf.fasogestion.security.UserAuthenticationConverter.UserAuthentication;
import org.springframework.core.MethodParameter;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Fournit le {@link CurrentUser} aux controleurs : il suffit de declarer un parametre
 * {@code CurrentUser user}. Remplace la lecture provisoire des en-tetes X-FG-User / X-FG-Store
 * (etape 3), qui ne sont plus lus du tout.
 */
@Component
public class CurrentUserResolver implements HandlerMethodArgumentResolver {

    public static CurrentUser current() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth instanceof UserAuthentication ua) return ua.getPrincipal();
        throw new AuthenticationCredentialsNotFoundException("Utilisateur non identifie");
    }

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return CurrentUser.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mav,
                                  NativeWebRequest request, WebDataBinderFactory binderFactory) {
        return current();
    }
}
