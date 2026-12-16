package bf.fasogestion.security;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring Security (etape 5) :
 * <ul>
 *   <li>POST /api/auth/login est le seul point d'entree public ; il renvoie un jeton Bearer ;</li>
 *   <li>toute autre requete exige un jeton valide (Authorization: Bearer ...), sans session serveur ;</li>
 *   <li>les permissions de la base (PRODUCT_READ, SALE_VALIDATE...) sont controlees par @PreAuthorize ;</li>
 *   <li>401 et 403 sont renvoyes en application/problem+json, comme les autres erreurs du contrat ;</li>
 *   <li>hors de /api, seules les lectures (GET) sont permises : ce sont les fichiers de l'interface.</li>
 * </ul>
 */
@Configuration
@EnableMethodSecurity
@EnableConfigurationProperties(SecurityProperties.class)
public class SecurityConfig {

    @Bean
    SecurityFilterChain api(HttpSecurity http, UserAuthenticationConverter converter, JsonMapper json,
                            SecurityProperties props) throws Exception {
        http.csrf(c -> c.disable())   // API sans cookie : le jeton est envoye explicitement, pas de CSRF possible
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .cors(c -> c.configurationSource(cors(props)))
                .httpBasic(b -> b.disable())
                .formLogin(f -> f.disable())
                .authorizeHttpRequests(a -> a
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/api/**").authenticated()
                        // interface Angular embarquee (classpath:/static) : fichiers publics, en lecture seule
                        .requestMatchers(HttpMethod.GET, "/**").permitAll()
                        .anyRequest().denyAll())
                .oauth2ResourceServer(o -> o
                        .jwt(j -> j.jwtAuthenticationConverter(converter))
                        .authenticationEntryPoint((req, res, ex) -> problem(json, res, 401, "UNAUTHENTICATED",
                                "Non connecte", "Connectez-vous pour continuer (jeton absent, expire ou compte desactive)."))
                        .accessDeniedHandler((req, res, ex) -> problem(json, res, 403, "ACCESS_DENIED",
                                "Acces refuse", "Vous n'avez pas la permission d'effectuer cette operation.")))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) -> problem(json, res, 401, "UNAUTHENTICATED",
                                "Non connecte", "Connectez-vous pour continuer."))
                        .accessDeniedHandler((req, res, ex) -> problem(json, res, 403, "ACCESS_DENIED",
                                "Acces refuse", "Vous n'avez pas la permission d'effectuer cette operation.")));
        return http.build();
    }

    @Bean
    JwtDecoder jwtDecoder(TokenService tokens) {
        return tokens.decoder();
    }

    /**
     * BCrypt par defaut ({bcrypt}...). Un hachage sans prefixe connu (ancien compte, valeur de test)
     * ne correspond a aucun mot de passe au lieu de lever une erreur.
     */
    @Bean
    PasswordEncoder passwordEncoder() {
        DelegatingPasswordEncoder enc = (DelegatingPasswordEncoder) PasswordEncoderFactories.createDelegatingPasswordEncoder();
        enc.setDefaultPasswordEncoderForMatches(new PasswordEncoder() {
            @Override public String encode(CharSequence raw) { throw new UnsupportedOperationException(); }
            @Override public boolean matches(CharSequence raw, String encoded) { return false; }
        });
        return enc;
    }

    private static CorsConfigurationSource cors(SecurityProperties props) {
        UrlBasedCorsConfigurationSource src = new UrlBasedCorsConfigurationSource();
        if (!props.corsOrigins().isEmpty()) {
            CorsConfiguration c = new CorsConfiguration();
            c.setAllowedOrigins(props.corsOrigins());
            c.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS"));
            c.setAllowedHeaders(List.of("Authorization", "Content-Type"));
            c.setExposedHeaders(List.of("Retry-After"));
            src.registerCorsConfiguration("/api/**", c);
        }
        return src;
    }

    static void problem(JsonMapper json, HttpServletResponse res, int status, String code, String title,
                        String detail) throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("type", "urn:fasogestion:error:" + code);
        body.put("title", title);
        body.put("status", status);
        body.put("detail", detail);
        body.put("code", code);
        body.put("retryable", false);
        res.setStatus(status);
        res.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        res.setCharacterEncoding("UTF-8");
        res.getWriter().write(json.writeValueAsString(body));
    }
}
