package bf.fasogestion.security;

import bf.fasogestion.domain.org.AppUser;
import bf.fasogestion.domain.org.AppUserRepository;
import bf.fasogestion.domain.org.Store;
import bf.fasogestion.domain.org.StoreRepository;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Connexion : code de l'entreprise + identifiant + mot de passe -> jeton. Le nom d'utilisateur n'est
 * unique qu'au sein d'une entreprise (UNIQUE (store_id, username)), d'ou le code entreprise.
 * Toute erreur renvoie le meme message, pour ne pas reveler si l'entreprise ou le compte existe.
 */
@Service
public class AuthService {

    /** Hachage factice : la verification prend le meme temps que le compte existe ou non. */
    private final String dummyHash;
    private final StoreRepository stores;
    private final AppUserRepository users;
    private final PasswordEncoder encoder;
    private final TokenService tokens;
    private final UserAuthenticationConverter converter;

    public AuthService(StoreRepository stores, AppUserRepository users, PasswordEncoder encoder,
                       TokenService tokens, UserAuthenticationConverter converter) {
        this.stores = stores;
        this.users = users;
        this.encoder = encoder;
        this.tokens = tokens;
        this.converter = converter;
        this.dummyHash = encoder.encode("fasogestion-dummy-password");
    }

    public record LoginResult(String token, Instant expiresAt, UUID userId, UUID storeId, String username,
                              Set<String> permissions) {}

    @Transactional(timeout = 10)
    public LoginResult login(String storeCode, String username, String password) {
        Optional<AppUser> found = stores.findByCode(storeCode.trim())
                .filter(Store::getActive)
                .flatMap(s -> users.findByStoreIdAndUsername(s.getId(), username.trim()))
                .filter(AppUser::getActive);
        String hash = found.map(AppUser::getPasswordHash).orElse(dummyHash);
        boolean ok = encoder.matches(password, hash);
        if (found.isEmpty() || !ok) throw new BadCredentialsException("Identifiants incorrects");

        AppUser u = found.get();
        u.setLastLoginAt(OffsetDateTime.now());     // seule colonne envoyee (@DynamicUpdate)
        CurrentUser cu = new CurrentUser(u.getId(), u.getStoreId(), u.getUsername(), Set.of());
        TokenService.IssuedToken t = tokens.issue(cu);
        Set<String> perms = converter.load(u.getId(), u.getStoreId()).permissions();
        return new LoginResult(t.token(), t.expiresAt(), u.getId(), u.getStoreId(), u.getUsername(), perms);
    }

    /** Hachage a enregistrer dans users.password_hash pour un nouveau mot de passe. */
    public String hash(String rawPassword) {
        return encoder.encode(rawPassword);
    }
}
