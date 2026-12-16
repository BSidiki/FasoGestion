package bf.fasogestion.security;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Reglages de securite (prefixe fasogestion.security).
 *
 * @param jwtSecret   cle HMAC des jetons, en Base64 (32 octets au moins). Vide : une cle aleatoire est
 *                    tiree au demarrage, et tous les postes doivent se reconnecter apres un redemarrage.
 * @param tokenTtl    duree de validite d'un jeton (une journee de travail par defaut).
 * @param corsOrigins origines autorisees a appeler l'API depuis un navigateur (Angular en developpement).
 */
@ConfigurationProperties("fasogestion.security")
public record SecurityProperties(String jwtSecret,
                                 @DefaultValue("12h") Duration tokenTtl,
                                 @DefaultValue List<String> corsOrigins) {
}
