package bf.fasogestion.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Interface Angular servie par le serveur : la page d'entree (index.html) est toujours revalidee, pour qu'un
 * telephone ou un poste voie la nouvelle version juste apres une mise a jour. Les autres fichiers ont un nom
 * qui change a chaque version (empreinte) : le navigateur peut les garder.
 */
@Component
public class InterfaceCacheFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return !("/".equals(uri) || "/index.html".equals(uri));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        response.setHeader("Cache-Control", "no-cache");
        chain.doFilter(request, response);
    }
}
