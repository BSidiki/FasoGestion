package bf.fasogestion.web;

import bf.fasogestion.common.PageResult;
import bf.fasogestion.domain.common.DocumentStatus;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.stock.InventoryService;
import bf.fasogestion.stock.InventoryService.CountDraft;
import bf.fasogestion.stock.InventoryService.CountSummary;
import bf.fasogestion.stock.InventoryService.CountView;
import bf.fasogestion.stock.TransferService;
import bf.fasogestion.stock.TransferService.TransferDraft;
import bf.fasogestion.stock.TransferService.TransferSummary;
import bf.fasogestion.stock.TransferService.TransferView;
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
 * Transferts entre depots (STOCK_TRANSFER) et inventaires (INVENTORY_MANAGE) ; lecture aussi STOCK_READ.
 * Quantites en unite de base.
 */
@RestController
@RequestMapping("/api")
public class StockDocumentController {

    private final TransferService transfers;
    private final InventoryService inventories;

    public StockDocumentController(TransferService transfers, InventoryService inventories) {
        this.transfers = transfers;
        this.inventories = inventories;
    }

    // ------------------------------------------------------------------ transferts

    @GetMapping("/stock-transfers")
    @PreAuthorize("hasAnyAuthority('STOCK_TRANSFER', 'STOCK_READ')")
    public PageResult<TransferSummary> transfers(CurrentUser user, @RequestParam(required = false) DocumentStatus status,
                                                 @RequestParam(required = false) UUID stockLocationId,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                                                 @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
                                                 @RequestParam(defaultValue = "0") int page,
                                                 @RequestParam(defaultValue = "50") int size) {
        return transfers.list(user, status, stockLocationId, from, to, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/stock-transfers/{id}")
    @PreAuthorize("hasAnyAuthority('STOCK_TRANSFER', 'STOCK_READ')")
    public TransferView transfer(CurrentUser user, @PathVariable UUID id) {
        return transfers.get(user, id);
    }

    @PostMapping("/stock-transfers")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('STOCK_TRANSFER')")
    public TransferView createTransfer(CurrentUser user, @Valid @RequestBody TransferDraft body) {
        return transfers.create(user, body);
    }

    @PutMapping("/stock-transfers/{id}")
    @PreAuthorize("hasAuthority('STOCK_TRANSFER')")
    public TransferView updateTransfer(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody TransferDraft body) {
        return transfers.update(user, id, body);
    }

    @PostMapping("/stock-transfers/{id}/validate")
    @PreAuthorize("hasAuthority('STOCK_TRANSFER')")
    public TransferView validateTransfer(CurrentUser user, @PathVariable UUID id) {
        return transfers.validate(user, id);
    }

    @PostMapping("/stock-transfers/{id}/cancel")
    @PreAuthorize("hasAuthority('STOCK_TRANSFER')")
    public TransferView cancelTransfer(CurrentUser user, @PathVariable UUID id) {
        return transfers.cancel(user, id);
    }

    // ------------------------------------------------------------------ inventaires

    @GetMapping("/inventory-counts")
    @PreAuthorize("hasAnyAuthority('INVENTORY_MANAGE', 'STOCK_READ')")
    public PageResult<CountSummary> counts(CurrentUser user, @RequestParam(required = false) DocumentStatus status,
                                           @RequestParam(required = false) UUID stockLocationId,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "50") int size) {
        return inventories.list(user, status, stockLocationId, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/inventory-counts/{id}")
    @PreAuthorize("hasAnyAuthority('INVENTORY_MANAGE', 'STOCK_READ')")
    public CountView count(CurrentUser user, @PathVariable UUID id) {
        return inventories.get(user, id);
    }

    @PostMapping("/inventory-counts")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('INVENTORY_MANAGE')")
    public CountView createCount(CurrentUser user, @Valid @RequestBody CountDraft body) {
        return inventories.create(user, body);
    }

    @PutMapping("/inventory-counts/{id}")
    @PreAuthorize("hasAuthority('INVENTORY_MANAGE')")
    public CountView updateCount(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody CountDraft body) {
        return inventories.update(user, id, body);
    }

    @PostMapping("/inventory-counts/{id}/validate")
    @PreAuthorize("hasAuthority('INVENTORY_MANAGE')")
    public CountView validateCount(CurrentUser user, @PathVariable UUID id) {
        return inventories.validate(user, id);
    }

    @PostMapping("/inventory-counts/{id}/cancel")
    @PreAuthorize("hasAuthority('INVENTORY_MANAGE')")
    public CountView cancelCount(CurrentUser user, @PathVariable UUID id) {
        return inventories.cancel(user, id);
    }
}
