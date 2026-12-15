package bf.fasogestion.web;

import bf.fasogestion.db.PaymentLine;
import bf.fasogestion.db.PaymentMethod;
import bf.fasogestion.sales.SaleCheckoutService;
import bf.fasogestion.sales.SaleCheckoutService.CheckoutResult;
import bf.fasogestion.security.CurrentUserResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/sales")
public class SaleController {

    private final SaleCheckoutService service;
    private final CurrentUserResolver users;

    public SaleController(SaleCheckoutService service, CurrentUserResolver users) {
        this.service = service;
        this.users = users;
    }

    public record PaymentDto(@NotNull PaymentMethod method, @NotNull @Positive BigDecimal amount, String reference) {}
    public record CheckoutRequest(UUID cashSessionId, List<@Valid PaymentDto> payments) {}
    public record CancelRequest(@NotBlank String reason, boolean cancelPayments) {}

    @PostMapping("/{saleId}/checkout")
    public CheckoutResult checkout(@PathVariable UUID saleId, @Valid @RequestBody CheckoutRequest body,
                                   HttpServletRequest http) {
        List<PaymentLine> lines = body.payments() == null ? List.of()
                : body.payments().stream().map(p -> new PaymentLine(p.method(), p.amount(), p.reference())).toList();
        return service.checkout(users.resolve(http), saleId, lines, body.cashSessionId());
    }

    @PostMapping("/{saleId}/cancel")
    public ResponseEntity<Void> cancel(@PathVariable UUID saleId, @Valid @RequestBody CancelRequest body,
                                       HttpServletRequest http) {
        service.cancel(users.resolve(http), saleId, body.reason(), body.cancelPayments());
        return ResponseEntity.noContent().build();
    }
}
