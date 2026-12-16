package bf.fasogestion.web;

import static bf.fasogestion.catalog.CatalogDtos.*;

import bf.fasogestion.catalog.ProductService;
import bf.fasogestion.common.PageResult;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Catalogue : lecture PRODUCT_READ, ecriture PRODUCT_MANAGE. */
@RestController
@RequestMapping("/api")
public class CatalogController {

    private final ProductService service;

    public CatalogController(ProductService service) {
        this.service = service;
    }

    @GetMapping("/products")
    @PreAuthorize("hasAuthority('PRODUCT_READ')")
    public PageResult<ProductSummary> list(CurrentUser user, @RequestParam(required = false) String q,
                                           @RequestParam(required = false) Boolean active,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "50") int size) {
        return service.list(user, q, active, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/products/{id}")
    @PreAuthorize("hasAuthority('PRODUCT_READ')")
    public ProductView get(CurrentUser user, @PathVariable UUID id) {
        return service.get(user, id);
    }

    @GetMapping("/products/barcode/{barcode}")
    @PreAuthorize("hasAuthority('PRODUCT_READ')")
    public ProductView byBarcode(CurrentUser user, @PathVariable String barcode) {
        return service.byBarcode(user, barcode);
    }

    @PostMapping("/products")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRODUCT_MANAGE')")
    public ProductView create(CurrentUser user, @Valid @RequestBody CreateProduct body) {
        return service.create(user, body);
    }

    @PutMapping("/products/{id}")
    @PreAuthorize("hasAuthority('PRODUCT_MANAGE')")
    public ProductView update(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody UpdateProduct body) {
        return service.update(user, id, body);
    }

    @PostMapping("/products/{id}/packagings")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRODUCT_MANAGE')")
    public ProductView addPackaging(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody NewPackaging body) {
        return service.addPackaging(user, id, body);
    }

    @PutMapping("/products/{id}/packagings/{packagingId}")
    @PreAuthorize("hasAuthority('PRODUCT_MANAGE')")
    public ProductView updatePackaging(CurrentUser user, @PathVariable UUID id, @PathVariable UUID packagingId,
                                       @Valid @RequestBody UpdatePackaging body) {
        return service.updatePackaging(user, id, packagingId, body);
    }

    @GetMapping("/products/{id}/packagings/{packagingId}/prices")
    @PreAuthorize("hasAuthority('PRODUCT_READ')")
    public List<PriceChange> prices(CurrentUser user, @PathVariable UUID id, @PathVariable UUID packagingId) {
        return service.priceHistory(user, id, packagingId);
    }

    @GetMapping("/categories")
    @PreAuthorize("hasAuthority('PRODUCT_READ')")
    public List<CategoryView> categories(CurrentUser user) {
        return service.categories(user);
    }

    @PostMapping("/categories")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PRODUCT_MANAGE')")
    public CategoryView createCategory(CurrentUser user, @Valid @RequestBody CreateCategory body) {
        return service.createCategory(user, body);
    }

    @GetMapping("/units")
    public List<UnitView> units() {
        return service.units();
    }
}
