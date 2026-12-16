package bf.fasogestion.web;

import bf.fasogestion.partner.PartnerService;
import bf.fasogestion.partner.PartnerService.CustomerView;
import bf.fasogestion.partner.PartnerService.PartnerRequest;
import bf.fasogestion.partner.PartnerService.SupplierView;
import bf.fasogestion.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Fournisseurs (SUPPLIER_MANAGE, lecture aussi PURCHASE_MANAGE) et clients (CUSTOMER_MANAGE, lecture aussi SALE_CREATE). */
@RestController
@RequestMapping("/api")
public class PartnerController {

    private final PartnerService service;

    public PartnerController(PartnerService service) {
        this.service = service;
    }

    @GetMapping("/suppliers")
    @PreAuthorize("hasAnyAuthority('SUPPLIER_MANAGE', 'PURCHASE_MANAGE')")
    public List<SupplierView> suppliers(CurrentUser user) {
        return service.suppliers(user);
    }

    @PostMapping("/suppliers")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SUPPLIER_MANAGE')")
    public SupplierView createSupplier(CurrentUser user, @Valid @RequestBody PartnerRequest body) {
        return service.createSupplier(user, body);
    }

    @PutMapping("/suppliers/{id}")
    @PreAuthorize("hasAuthority('SUPPLIER_MANAGE')")
    public SupplierView updateSupplier(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody PartnerRequest body) {
        return service.updateSupplier(user, id, body);
    }

    @GetMapping("/customers")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_MANAGE', 'SALE_CREATE')")
    public List<CustomerView> customers(CurrentUser user) {
        return service.customers(user);
    }

    @GetMapping("/customers/{id}")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_MANAGE', 'SALE_CREATE')")
    public CustomerView customer(CurrentUser user, @PathVariable UUID id) {
        return service.customer(user, id);
    }

    @PostMapping("/customers")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CUSTOMER_MANAGE')")
    public CustomerView createCustomer(CurrentUser user, @Valid @RequestBody PartnerRequest body) {
        return service.createCustomer(user, body);
    }

    @PutMapping("/customers/{id}")
    @PreAuthorize("hasAuthority('CUSTOMER_MANAGE')")
    public CustomerView updateCustomer(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody PartnerRequest body) {
        return service.updateCustomer(user, id, body);
    }
}
