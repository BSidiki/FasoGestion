package bf.fasogestion.web;

import bf.fasogestion.license.LicenseService;
import bf.fasogestion.license.LicenseStatus;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUserResolver;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LicenseController {

    private final LicenseService licenses;
    private final CurrentUserResolver users;

    public LicenseController(LicenseService licenses, CurrentUserResolver users) {
        this.licenses = licenses;
        this.users = users;
    }

    /** Ecran "Ma licence" : toujours accessible, meme licence expiree. */
    @GetMapping("/api/license")
    public LicenseStatus license(HttpServletRequest http) {
        return licenses.status(users.resolve(http).storeId())
                .orElseThrow(() -> new DocumentNotFoundException("Entreprise"));
    }
}
