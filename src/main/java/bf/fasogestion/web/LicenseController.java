package bf.fasogestion.web;

import bf.fasogestion.license.LicenseService;
import bf.fasogestion.license.LicenseStatus;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LicenseController {

    private final LicenseService licenses;

    public LicenseController(LicenseService licenses) {
        this.licenses = licenses;
    }

    /** Ecran "Licence" : toujours accessible a tout utilisateur connecte, meme licence expiree. */
    @GetMapping("/api/license")
    public LicenseStatus license(CurrentUser user) {
        return licenses.status(user.storeId())
                .orElseThrow(() -> new DocumentNotFoundException("Entreprise"));
    }

    public record ActivateRequest(String key) {}

    /**
     * Enregistre une cle de licence signee par l'editeur. Possible meme licence expiree ou absente
     * (c'est le moyen d'en sortir), reserve aux administrateurs (SETTINGS_MANAGE).
     */
    @PostMapping("/api/license/activate")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public LicenseStatus activate(CurrentUser user, @RequestBody ActivateRequest request) {
        return licenses.activate(user, request.key());
    }
}
