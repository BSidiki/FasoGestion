package bf.fasogestion.web;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.report.ReportCsv;
import bf.fasogestion.report.ReportService;
import bf.fasogestion.report.ReportViews.CashReport;
import bf.fasogestion.report.ReportViews.Dashboard;
import bf.fasogestion.report.ReportViews.DebtsReport;
import bf.fasogestion.report.ReportViews.ExpensesReport;
import bf.fasogestion.report.ReportViews.Period;
import bf.fasogestion.report.ReportViews.ProductsReport;
import bf.fasogestion.report.ReportViews.SalesReport;
import bf.fasogestion.report.ReportViews.StockAlertsReport;
import bf.fasogestion.security.CurrentUser;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Rapports et tableau de bord : permission REPORT_READ, lecture seule, permis avec une licence expiree.
 * Dates en jours (aaaa-mm-jj), bornes incluses ; par defaut le mois en cours.
 * Filtres facultatifs : storeLocationId (boutique), stockLocationId (depot).
 * Export : meme adresse suivie de /csv (fichier pour Excel) ; l'impression en PDF se fait depuis l'ecran.
 */
@RestController
@RequestMapping("/api/reports")
@PreAuthorize("hasAuthority('REPORT_READ')")
public class ReportController {

    private static final MediaType CSV = new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8);

    private final ReportService service;

    public ReportController(ReportService service) {
        this.service = service;
    }

    @GetMapping("/dashboard")
    public Dashboard dashboard(CurrentUser user, @RequestParam(required = false) UUID storeLocationId,
                               @RequestParam(required = false) UUID stockLocationId) {
        return service.dashboard(user, service.scope(user, storeLocationId, stockLocationId));
    }

    @GetMapping("/sales")
    public SalesReport sales(CurrentUser user, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                             @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                             @RequestParam(required = false) String groupBy,
                             @RequestParam(required = false) UUID storeLocationId,
                             @RequestParam(required = false) UUID stockLocationId) {
        return service.sales(user, service.scope(user, storeLocationId, stockLocationId), ReportService.period(from, to), groupBy);
    }

    @GetMapping("/products")
    public ProductsReport products(CurrentUser user, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                   @RequestParam(required = false) String sort,
                                   @RequestParam(defaultValue = "50") int limit,
                                   @RequestParam(required = false) UUID storeLocationId,
                                   @RequestParam(required = false) UUID stockLocationId) {
        return service.products(user, service.scope(user, storeLocationId, stockLocationId), ReportService.period(from, to),
                sort, Math.clamp(limit, 1, 500));
    }

    @GetMapping("/stock-alerts")
    public StockAlertsReport stockAlerts(CurrentUser user, @RequestParam(required = false) String kind,
                                         @RequestParam(defaultValue = "200") int limit,
                                         @RequestParam(required = false) UUID storeLocationId,
                                         @RequestParam(required = false) UUID stockLocationId) {
        return service.stockAlerts(user, service.scope(user, storeLocationId, stockLocationId), kind, Math.clamp(limit, 1, 2000));
    }

    @GetMapping("/debts")
    public DebtsReport debts(CurrentUser user, @RequestParam(defaultValue = "customers") String kind,
                             @RequestParam(defaultValue = "200") int limit) {
        return service.debts(user, kind, Math.clamp(limit, 1, 5000));
    }

    @GetMapping("/cash")
    public CashReport cash(CurrentUser user, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                           @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                           @RequestParam(required = false) UUID storeLocationId) {
        return service.cash(user, service.scope(user, storeLocationId, null), ReportService.period(from, to));
    }

    @GetMapping("/expenses")
    public ExpensesReport expenses(CurrentUser user, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                   @RequestParam(required = false) UUID storeLocationId) {
        return service.expenses(user, service.scope(user, storeLocationId, null), ReportService.period(from, to));
    }

    /** Export CSV d'un rapport : ventes, produits, stock, dettes-clients, dettes-fournisseurs, caisse, depenses. */
    @GetMapping("/{report}/csv")
    public ResponseEntity<byte[]> csv(CurrentUser user, @PathVariable String report,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
                                      @RequestParam(required = false) String groupBy,
                                      @RequestParam(required = false) String sort,
                                      @RequestParam(required = false) String kind,
                                      @RequestParam(required = false) UUID storeLocationId,
                                      @RequestParam(required = false) UUID stockLocationId) {
        Period p = ReportService.period(from, to);
        String suffix = "-" + p.from() + "_" + p.to();
        ReportCsv csv;
        switch (report) {
            case "ventes" -> csv = ReportCsv.sales(service.sales(user, service.scope(user, storeLocationId, stockLocationId), p, groupBy));
            case "produits" -> csv = ReportCsv.products(service.products(user,
                    service.scope(user, storeLocationId, stockLocationId), p, sort, 100_000));
            case "stock" -> {
                csv = ReportCsv.stock(service.stockAlerts(user, service.scope(user, storeLocationId, stockLocationId), kind, 100_000));
                suffix = "-" + LocalDate.now(ReportService.ZONE);
            }
            case "dettes-clients", "dettes-fournisseurs" -> {
                csv = ReportCsv.debts(service.debts(user, report.equals("dettes-clients") ? "customers" : "suppliers", 100_000));
                suffix = "-" + LocalDate.now(ReportService.ZONE);
            }
            case "caisse" -> csv = ReportCsv.cash(service.cash(user, service.scope(user, storeLocationId, null), p));
            case "depenses" -> csv = ReportCsv.expenses(service.expenses(user, service.scope(user, storeLocationId, null), p));
            default -> throw new InvalidRequestException("Rapport inconnu : " + report);
        }
        String file = "rapport-" + report + suffix + ".csv";
        return ResponseEntity.ok()
                .contentType(CSV)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file).build().toString())
                .body(csv.bytes());
    }
}
