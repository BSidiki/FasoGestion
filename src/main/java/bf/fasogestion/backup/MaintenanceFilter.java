package bf.fasogestion.backup;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Mode maintenance pendant une restauration (ou un essai de restauration) : les autres postes recoivent
 * 503 MAINTENANCE au lieu de rester bloques sur un verrou de la base, et la restauration attend la fin des
 * requetes deja commencees avant de remplacer les tables.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class MaintenanceFilter extends OncePerRequestFilter {

    private final AtomicInteger inFlight = new AtomicInteger();
    private volatile String reason;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String r = reason;
        if (r != null) {
            res.setStatus(503);
            res.setHeader("Retry-After", "10");
            res.setContentType("application/problem+json");
            res.setCharacterEncoding("UTF-8");
            res.getWriter().write("{\"type\":\"urn:fasogestion:error:MAINTENANCE\",\"title\":\"Maintenance\",\"status\":503,"
                    + "\"code\":\"MAINTENANCE\",\"retryable\":true,\"detail\":\"" + r + "\"}");
            return;
        }
        inFlight.incrementAndGet();
        try {
            chain.doFilter(req, res);
        } finally {
            inFlight.decrementAndGet();
        }
    }

    /**
     * Ferme l'API aux nouvelles requetes puis attend que les requetes en cours (hors celle qui demande la
     * maintenance, comptee dans {@code own}) soient terminees, au plus {@code wait}.
     */
    public void enter(String message, int own, Duration wait) {
        reason = message.replace("\"", "'");
        long end = System.nanoTime() + wait.toNanos();
        while (inFlight.get() > own && System.nanoTime() < end) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    public void leave() {
        reason = null;
    }

    public boolean active() {
        return reason != null;
    }
}
