package bf.fasogestion.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

/**
 * Emission et verification des jetons de connexion (JWT signe HS256). Le jeton ne porte que
 * l'identite (utilisateur, entreprise) : les permissions et l'etat actif sont relus en base a chaque
 * requete, pour qu'un compte desactive ou un role retire prenne effet immediatement.
 */
@Component
public class TokenService {

    private static final Logger log = LoggerFactory.getLogger(TokenService.class);
    static final String ISSUER = "fasogestion";
    static final String STORE_CLAIM = "store";

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final SecurityProperties props;

    public TokenService(SecurityProperties props) {
        this.props = props;
        SecretKey key = new SecretKeySpec(secret(props.jwtSecret()), "HmacSHA256");
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
        this.decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
    }

    public record IssuedToken(String token, Instant expiresAt) {}

    public IssuedToken issue(CurrentUser user) {
        Instant now = Instant.now();
        Instant exp = now.plus(props.tokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(ISSUER).issuedAt(now).expiresAt(exp)
                .subject(user.userId().toString())
                .claim(STORE_CLAIM, user.storeId().toString())
                .claim("username", user.username())
                .build();
        String token = encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
        return new IssuedToken(token, exp);
    }

    public JwtDecoder decoder() { return decoder; }

    private static byte[] secret(String configured) {
        if (configured == null || configured.isBlank()) {
            log.warn("fasogestion.security.jwt-secret absent : cle temporaire. Les postes devront se reconnecter "
                    + "apres chaque redemarrage du serveur.");
            byte[] b = new byte[32];
            new SecureRandom().nextBytes(b);
            return b;
        }
        byte[] b;
        try {
            b = Base64.getDecoder().decode(configured.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("fasogestion.security.jwt-secret n'est pas du Base64 valide. Generer une "
                    + "cle avec : openssl rand -base64 32 (ou laisser vide en developpement)", e);
        }
        if (b.length < 32) {
            throw new IllegalStateException("fasogestion.security.jwt-secret doit contenir au moins 32 octets (Base64)");
        }
        return b;
    }
}
