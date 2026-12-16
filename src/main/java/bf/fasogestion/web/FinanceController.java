package bf.fasogestion.web;

import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.PaymentDirection;
import bf.fasogestion.finance.CashService;
import bf.fasogestion.finance.CashService.CloseSession;
import bf.fasogestion.finance.CashService.ManualMovement;
import bf.fasogestion.finance.CashService.OpenSession;
import bf.fasogestion.finance.CashService.RegisterRequest;
import bf.fasogestion.finance.CashService.RegisterView;
import bf.fasogestion.finance.CashService.SessionSummary;
import bf.fasogestion.finance.CashService.SessionView;
import bf.fasogestion.finance.ExpenseService;
import bf.fasogestion.finance.ExpenseService.CancelExpense;
import bf.fasogestion.finance.ExpenseService.CategoryRequest;
import bf.fasogestion.finance.ExpenseService.CategoryView;
import bf.fasogestion.finance.ExpenseService.ExpenseRequest;
import bf.fasogestion.finance.ExpenseService.ExpenseView;
import bf.fasogestion.finance.PaymentService;
import bf.fasogestion.finance.PaymentService.BalanceRow;
import bf.fasogestion.finance.PaymentService.CancelPayment;
import bf.fasogestion.finance.PaymentService.PaymentView;
import bf.fasogestion.finance.PaymentService.Settlement;
import bf.fasogestion.finance.PaymentService.Statement;
import bf.fasogestion.security.CurrentUser;
import jakarta.validation.Valid;
import java.time.OffsetDateTime;
import java.util.List;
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
 * Caisse (CASH_OPEN_CLOSE ; caisses SETTINGS_MANAGE), dettes et reglements (PAYMENT_MANAGE),
 * depenses (EXPENSE_MANAGE). Consultation aussi avec REPORT_READ.
 */
@RestController
@RequestMapping("/api")
public class FinanceController {

    private final CashService cash;
    private final PaymentService payments;
    private final ExpenseService expenses;

    public FinanceController(CashService cash, PaymentService payments, ExpenseService expenses) {
        this.cash = cash;
        this.payments = payments;
        this.expenses = expenses;
    }

    // ------------------------------------------------------------------ caisse

    /** Caisses des boutiques de l'utilisateur, avec la session ouverte (utile a l'ecran de vente). */
    @GetMapping("/cash-registers")
    public List<RegisterView> registers(CurrentUser user) {
        return cash.registers(user);
    }

    @PostMapping("/cash-registers")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public RegisterView createRegister(CurrentUser user, @Valid @RequestBody RegisterRequest body) {
        return cash.createRegister(user, body);
    }

    @PutMapping("/cash-registers/{id}")
    @PreAuthorize("hasAuthority('SETTINGS_MANAGE')")
    public RegisterView updateRegister(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody RegisterRequest body) {
        return cash.updateRegister(user, id, body);
    }

    @GetMapping("/cash-sessions")
    @PreAuthorize("hasAnyAuthority('CASH_OPEN_CLOSE', 'REPORT_READ')")
    public PageResult<SessionSummary> sessions(CurrentUser user, @RequestParam(required = false) UUID cashRegisterId,
                                               @RequestParam(required = false) String status,
                                               @RequestParam(defaultValue = "0") int page,
                                               @RequestParam(defaultValue = "50") int size) {
        return cash.sessions(user, cashRegisterId, status, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/cash-sessions/{id}")
    @PreAuthorize("hasAnyAuthority('CASH_OPEN_CLOSE', 'REPORT_READ')")
    public SessionView session(CurrentUser user, @PathVariable UUID id) {
        return cash.get(user, id);
    }

    @PostMapping("/cash-sessions")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('CASH_OPEN_CLOSE')")
    public SessionView open(CurrentUser user, @Valid @RequestBody OpenSession body) {
        return cash.open(user, body);
    }

    @PostMapping("/cash-sessions/{id}/movements")
    @PreAuthorize("hasAuthority('CASH_OPEN_CLOSE')")
    public SessionView movement(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody ManualMovement body) {
        return cash.addMovement(user, id, body);
    }

    @PostMapping("/cash-sessions/{id}/close")
    @PreAuthorize("hasAuthority('CASH_OPEN_CLOSE')")
    public SessionView close(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody CloseSession body) {
        return cash.close(user, id, body);
    }

    // ------------------------------------------------------------------ dettes et paiements

    @GetMapping("/customers/balances")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_MANAGE', 'PAYMENT_MANAGE', 'REPORT_READ')")
    public PageResult<BalanceRow> customerBalances(CurrentUser user, @RequestParam(required = false) String q,
                                                   @RequestParam(defaultValue = "true") boolean debtorsOnly,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "50") int size) {
        return payments.customerBalances(user, q, debtorsOnly, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/customers/{id}/statement")
    @PreAuthorize("hasAnyAuthority('CUSTOMER_MANAGE', 'PAYMENT_MANAGE', 'REPORT_READ')")
    public Statement customerStatement(CurrentUser user, @PathVariable UUID id) {
        return payments.customerStatement(user, id);
    }

    @PostMapping("/customers/{id}/payments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PAYMENT_MANAGE')")
    public PaymentView settleCustomer(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody Settlement body) {
        return payments.settleCustomer(user, id, body);
    }

    @GetMapping("/suppliers/balances")
    @PreAuthorize("hasAnyAuthority('SUPPLIER_MANAGE', 'PAYMENT_MANAGE', 'REPORT_READ')")
    public PageResult<BalanceRow> supplierBalances(CurrentUser user, @RequestParam(required = false) String q,
                                                   @RequestParam(defaultValue = "true") boolean creditorsOnly,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "50") int size) {
        return payments.supplierBalances(user, q, creditorsOnly, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/suppliers/{id}/statement")
    @PreAuthorize("hasAnyAuthority('SUPPLIER_MANAGE', 'PAYMENT_MANAGE', 'REPORT_READ')")
    public Statement supplierStatement(CurrentUser user, @PathVariable UUID id) {
        return payments.supplierStatement(user, id);
    }

    @PostMapping("/suppliers/{id}/payments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('PAYMENT_MANAGE')")
    public PaymentView settleSupplier(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody Settlement body) {
        return payments.settleSupplier(user, id, body);
    }

    @GetMapping("/payments")
    @PreAuthorize("hasAnyAuthority('PAYMENT_MANAGE', 'REPORT_READ')")
    public PageResult<PaymentView> payments(CurrentUser user, @RequestParam(required = false) UUID customerId,
                                            @RequestParam(required = false) UUID supplierId,
                                            @RequestParam(required = false) PaymentDirection direction,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int size) {
        return payments.list(user, customerId, supplierId, direction, from, to, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/payments/{id}")
    @PreAuthorize("hasAnyAuthority('PAYMENT_MANAGE', 'REPORT_READ')")
    public PaymentView payment(CurrentUser user, @PathVariable UUID id) {
        return payments.get(user, id);
    }

    @PostMapping("/payments/{id}/cancel")
    @PreAuthorize("hasAuthority('PAYMENT_MANAGE')")
    public PaymentView cancelPayment(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody CancelPayment body) {
        return payments.cancel(user, id, body);
    }

    // ------------------------------------------------------------------ depenses

    @GetMapping("/expense-categories")
    @PreAuthorize("hasAnyAuthority('EXPENSE_MANAGE', 'REPORT_READ')")
    public List<CategoryView> categories(CurrentUser user) {
        return expenses.categories(user);
    }

    @PostMapping("/expense-categories")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('EXPENSE_MANAGE')")
    public CategoryView createCategory(CurrentUser user, @Valid @RequestBody CategoryRequest body) {
        return expenses.createCategory(user, body);
    }

    @PutMapping("/expense-categories/{id}")
    @PreAuthorize("hasAuthority('EXPENSE_MANAGE')")
    public CategoryView updateCategory(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody CategoryRequest body) {
        return expenses.updateCategory(user, id, body);
    }

    @GetMapping("/expenses")
    @PreAuthorize("hasAnyAuthority('EXPENSE_MANAGE', 'REPORT_READ')")
    public PageResult<ExpenseView> expenses(CurrentUser user, @RequestParam(required = false) UUID categoryId,
                                            @RequestParam(required = false) UUID storeLocationId,
                                            @RequestParam(required = false) String status,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime from,
                                            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime to,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "50") int size) {
        return expenses.list(user, categoryId, storeLocationId, status, from, to, Paging.page(page), Paging.size(size));
    }

    @GetMapping("/expenses/{id}")
    @PreAuthorize("hasAnyAuthority('EXPENSE_MANAGE', 'REPORT_READ')")
    public ExpenseView expense(CurrentUser user, @PathVariable UUID id) {
        return expenses.get(user, id);
    }

    @PostMapping("/expenses")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('EXPENSE_MANAGE')")
    public ExpenseView createExpense(CurrentUser user, @Valid @RequestBody ExpenseRequest body) {
        return expenses.create(user, body);
    }

    @PostMapping("/expenses/{id}/cancel")
    @PreAuthorize("hasAuthority('EXPENSE_MANAGE')")
    public ExpenseView cancelExpense(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody CancelExpense body) {
        return expenses.cancel(user, id, body);
    }
}
