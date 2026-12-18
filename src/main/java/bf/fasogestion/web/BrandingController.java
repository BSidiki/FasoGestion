package bf.fasogestion.web;

import bf.fasogestion.branding.BrandingService;
import bf.fasogestion.branding.BrandingService.BrandingRequest;
import bf.fasogestion.branding.BrandingService.BrandingView;
import bf.fasogestion.security.CurrentUser;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** Personnalisation de l'apparence : lue par tout utilisateur connecte, modifiee avec SETTINGS_MANAGE. */
@RestController
public class BrandingController {

    private final BrandingService service;

    public BrandingController(BrandingService service) {
        this.service = service;
    }

    @GetMapping("/api/branding")
    public BrandingView get(CurrentUser user) {
        return service.get(user.storeId());
    }

    @PutMapping("/api/branding")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public BrandingView save(CurrentUser user, @RequestBody BrandingRequest body) {
        return service.save(user, body);
    }

    @DeleteMapping("/api/branding")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public BrandingView reset(CurrentUser user) {
        return service.reset(user);
    }
}
