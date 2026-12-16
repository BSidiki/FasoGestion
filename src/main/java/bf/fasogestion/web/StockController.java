package bf.fasogestion.web;

import bf.fasogestion.common.PageResult;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.stock.StockService;
import bf.fasogestion.stock.StockService.BalanceView;
import bf.fasogestion.stock.StockService.InitialStock;
import bf.fasogestion.stock.StockService.LocationView;
import bf.fasogestion.stock.StockService.Loss;
import bf.fasogestion.stock.StockService.MovementView;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Stock : lecture STOCK_READ ; stock initial et pertes STOCK_ADJUST. Quantites en unite de base. */
@RestController
@RequestMapping("/api")
public class StockController {

    private final StockService service;

    public StockController(StockService service) {
        this.service = service;
    }

    @GetMapping("/stock-locations")
    public List<LocationView> locations(CurrentUser user) {
        return service.locations(user);
    }

    /** Boutiques accessibles a l'utilisateur (ecran de vente, caisse, depenses). */
    @GetMapping("/store-locations")
    public List<StockService.StoreLocationView> storeLocations(CurrentUser user) {
        return service.storeLocations(user);
    }

    @GetMapping("/stock")
    @PreAuthorize("hasAuthority('STOCK_READ')")
    public PageResult<BalanceView> balances(CurrentUser user, @RequestParam(required = false) UUID stockLocationId,
                                            @RequestParam(required = false) UUID productId,
                                            @RequestParam(required = false) String q,
                                            @RequestParam(defaultValue = "false") boolean belowMinimum,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int size) {
        return service.balances(user, stockLocationId, productId, q, belowMinimum, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/stock/movements")
    @PreAuthorize("hasAuthority('STOCK_READ')")
    public PageResult<MovementView> movements(CurrentUser user, @RequestParam(required = false) UUID productId,
                                              @RequestParam(required = false) UUID stockLocationId,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                                              @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
                                              @RequestParam(defaultValue = "0") int page,
                                              @RequestParam(defaultValue = "50") int size) {
        return service.movements(user, productId, stockLocationId, from, to, Paging.page(page), Paging.size(size));
    }

    @PostMapping("/stock/initial")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('STOCK_ADJUST')")
    public BalanceView initial(CurrentUser user, @Valid @RequestBody InitialStock body) {
        return service.initialStock(user, body);
    }

    @PostMapping("/stock/losses")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('STOCK_ADJUST')")
    public BalanceView loss(CurrentUser user, @Valid @RequestBody Loss body) {
        return service.recordLoss(user, body);
    }
}
