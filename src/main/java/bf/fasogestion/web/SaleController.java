package bf.fasogestion.web;

import static bf.fasogestion.sales.SaleDtos.*;

import bf.fasogestion.common.PageResult;
import bf.fasogestion.domain.sales.SaleStatus;
import bf.fasogestion.sales.SaleService;
import bf.fasogestion.security.CurrentUser;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Ventes : brouillon SALE_CREATE, encaissement SALE_VALIDATE, vente au comptoir les deux,
 * annulation SALE_CANCEL. Le ticket s'imprime apres la reponse (donc apres le COMMIT).
 */
@RestController
@RequestMapping("/api/sales")
public class SaleController {

    private final SaleService service;

    public SaleController(SaleService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyAuthority('SALE_CREATE', 'REPORT_READ')")
    public PageResult<SaleSummary> list(CurrentUser user, @RequestParam(required = false) SaleStatus status,
                                        @RequestParam(required = false) UUID storeLocationId,
                                        @RequestParam(required = false) UUID customerId,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
                                        @RequestParam(defaultValue = "0") int page,
                                        @RequestParam(defaultValue = "50") int size) {
        return service.list(user, status, storeLocationId, customerId, from, to, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/{saleId}")
    @PreAuthorize("hasAnyAuthority('SALE_CREATE', 'REPORT_READ')")
    public SaleView get(CurrentUser user, @PathVariable UUID saleId) {
        return service.get(user, saleId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SALE_CREATE')")
    public SaleView createDraft(CurrentUser user, @Valid @RequestBody SaleDraft body) {
        return service.createDraft(user, body);
    }

    @PutMapping("/{saleId}")
    @PreAuthorize("hasAuthority('SALE_CREATE')")
    public SaleView updateDraft(CurrentUser user, @PathVariable UUID saleId, @Valid @RequestBody SaleDraft body) {
        return service.updateDraft(user, saleId, body);
    }

    @PostMapping("/{saleId}/checkout")
    @PreAuthorize("hasAuthority('SALE_VALIDATE')")
    public SaleView checkout(CurrentUser user, @PathVariable UUID saleId, @Valid @RequestBody Checkout body) {
        return service.checkout(user, saleId, body);
    }

    @PostMapping("/counter")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SALE_CREATE') and hasAuthority('SALE_VALIDATE')")
    public SaleView counter(CurrentUser user, @Valid @RequestBody CounterSale body) {
        return service.counterSale(user, body);
    }

    @PostMapping("/{saleId}/cancel")
    @PreAuthorize("hasAuthority('SALE_CANCEL')")
    public SaleView cancel(CurrentUser user, @PathVariable UUID saleId, @Valid @RequestBody Cancel body) {
        return service.cancel(user, saleId, body);
    }
}
