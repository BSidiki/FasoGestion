package bf.fasogestion.web;

import static bf.fasogestion.purchasing.PurchaseDtos.*;

import bf.fasogestion.common.PageResult;
import bf.fasogestion.domain.purchasing.PurchaseStatus;
import bf.fasogestion.purchasing.GoodsReceiptService;
import bf.fasogestion.purchasing.PurchaseService;
import bf.fasogestion.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.UUID;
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

/** Achats (PURCHASE_MANAGE) et receptions (PURCHASE_RECEIVE). */
@RestController
@RequestMapping("/api")
public class PurchaseController {

    private final PurchaseService purchases;
    private final GoodsReceiptService receipts;

    public PurchaseController(PurchaseService purchases, GoodsReceiptService receipts) {
        this.purchases = purchases;
        this.receipts = receipts;
    }

    @GetMapping("/purchases")
    @PreAuthorize("hasAnyAuthority('PURCHASE_MANAGE', 'PURCHASE_RECEIVE')")
    public PageResult<PurchaseSummary> list(CurrentUser user, @RequestParam(required = false) PurchaseStatus status,
                                            @RequestParam(required = false) UUID supplierId,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int size) {
        return purchases.list(user, status, supplierId, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/purchases/{id}")
    @PreAuthorize("hasAnyAuthority('PURCHASE_MANAGE', 'PURCHASE_RECEIVE')")
    public PurchaseView get(CurrentUser user, @PathVariable UUID id) {
        return purchases.get(user, id);
    }

    @PostMapping("/purchases")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PURCHASE_MANAGE')")
    public PurchaseView create(CurrentUser user, @Valid @RequestBody PurchaseDraft body) {
        return purchases.create(user, body);
    }

    @PutMapping("/purchases/{id}")
    @PreAuthorize("hasAuthority('PURCHASE_MANAGE')")
    public PurchaseView update(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody PurchaseDraft body) {
        return purchases.update(user, id, body);
    }

    @PostMapping("/purchases/{id}/confirm")
    @PreAuthorize("hasAuthority('PURCHASE_MANAGE')")
    public PurchaseView confirm(CurrentUser user, @PathVariable UUID id) {
        return purchases.confirm(user, id);
    }

    @PostMapping("/purchases/{id}/cancel")
    @PreAuthorize("hasAuthority('PURCHASE_MANAGE')")
    public PurchaseView cancel(CurrentUser user, @PathVariable UUID id) {
        return purchases.cancel(user, id);
    }

    @PostMapping("/purchases/{id}/receipts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PURCHASE_RECEIVE')")
    public ReceiptView receive(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody ReceiptDraft body) {
        return receipts.create(user, id, body);
    }

    @GetMapping("/goods-receipts/{id}")
    @PreAuthorize("hasAnyAuthority('PURCHASE_MANAGE', 'PURCHASE_RECEIVE')")
    public ReceiptView receipt(CurrentUser user, @PathVariable UUID id) {
        return receipts.get(user, id);
    }

    @PostMapping("/goods-receipts/{id}/validate")
    @PreAuthorize("hasAuthority('PURCHASE_RECEIVE')")
    public ReceiptView validate(CurrentUser user, @PathVariable UUID id) {
        return receipts.validate(user, id);
    }

    @PostMapping("/goods-receipts/{id}/cancel")
    @PreAuthorize("hasAuthority('PURCHASE_RECEIVE')")
    public ReceiptView cancelReceipt(CurrentUser user, @PathVariable UUID id) {
        return receipts.cancel(user, id);
    }
}
