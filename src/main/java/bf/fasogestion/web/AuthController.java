package bf.fasogestion.web;

import bf.fasogestion.security.AuthService;
import bf.fasogestion.security.AuthService.LoginResult;
import bf.fasogestion.security.CurrentUser;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    public record LoginRequest(@NotBlank @Size(max = 30) String storeCode,
                               @NotBlank @Size(max = 80) String username,
                               @NotBlank @Size(max = 200) String password) {}

    /** Public : renvoie le jeton a placer dans l'en-tete Authorization: Bearer ... */
    @PostMapping("/login")
    public LoginResult login(@Valid @RequestBody LoginRequest body) {
        return auth.login(body.storeCode(), body.username(), body.password());
    }

    /** Utilisateur connecte et ses permissions (pour griser les menus). */
    @GetMapping("/me")
    public CurrentUser me(CurrentUser user) {
        return user;
    }
}
