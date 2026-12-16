package bf.fasogestion.web;

import static bf.fasogestion.sales.ReturnDtos.*;

import bf.fasogestion.common.PageResult;
import bf.fasogestion.domain.common.DocumentStatus;
import bf.fasogestion.sales.SalesReturnService;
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

/** Retours clients : RETURN_MANAGE (lecture aussi REPORT_READ). */
@RestController
@RequestMapping("/api")
public class SalesReturnController {

    private final SalesReturnService service;

    public SalesReturnController(SalesReturnService service) {
        this.service = service;
    }

    @PostMapping("/sales/{saleId}/returns")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('RETURN_MANAGE')")
    public ReturnView create(CurrentUser user, @PathVariable UUID saleId, @Valid @RequestBody ReturnDraft body) {
        return service.create(user, saleId, body);
    }

    @GetMapping("/sales-returns")
    @PreAuthorize("hasAnyAuthority('RETURN_MANAGE', 'REPORT_READ')")
    public PageResult<ReturnSummary> list(CurrentUser user, @RequestParam(required = false) UUID saleId,
                                          @RequestParam(required = false) DocumentStatus status,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "50") int size) {
        return service.list(user, saleId, status, from, to, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/sales-returns/{returnId}")
    @PreAuthorize("hasAnyAuthority('RETURN_MANAGE', 'REPORT_READ')")
    public ReturnView get(CurrentUser user, @PathVariable UUID returnId) {
        return service.get(user, returnId);
    }

    @PutMapping("/sales-returns/{returnId}")
    @PreAuthorize("hasAuthority('RETURN_MANAGE')")
    public ReturnView update(CurrentUser user, @PathVariable UUID returnId, @Valid @RequestBody ReturnDraft body) {
        return service.update(user, returnId, body);
    }

    @PostMapping("/sales-returns/{returnId}/validate")
    @PreAuthorize("hasAuthority('RETURN_MANAGE')")
    public ReturnView validate(CurrentUser user, @PathVariable UUID returnId,
                               @Valid @RequestBody(required = false) Validate body) {
        return service.validate(user, returnId, body == null ? null : body.refund());
    }

    @PostMapping("/sales-returns/{returnId}/cancel")
    @PreAuthorize("hasAuthority('RETURN_MANAGE')")
    public ReturnView cancel(CurrentUser user, @PathVariable UUID returnId) {
        return service.cancel(user, returnId);
    }
}
