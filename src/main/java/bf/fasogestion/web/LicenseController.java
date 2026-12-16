package bf.fasogestion.web;

import bf.fasogestion.license.LicenseService;
import bf.fasogestion.license.LicenseStatus;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LicenseController {

    private final LicenseService licenses;

    public LicenseController(LicenseService licenses) {
        this.licenses = licenses;
    }

    /** Ecran "Ma licence" : toujours accessible a tout utilisateur connecte, meme licence expiree. */
    @GetMapping("/api/license")
    public LicenseStatus license(CurrentUser user) {
        return licenses.status(user.storeId())
                .orElseThrow(() -> new DocumentNotFoundException("Entreprise"));
    }
}
