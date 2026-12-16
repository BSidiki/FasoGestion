package bf.fasogestion.report;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** Reponses de l'API des rapports. Montants en FCFA, quantites en unite de base. */
public final class ReportViews {
    private ReportViews() {}

    /** Periode affichee : du {@code from} au {@code to} inclus (jours de Ouagadougou). */
    public record Period(LocalDate from, LocalDate to) {}

    /** Ventes d'une periode (ou d'une tranche jour / semaine / mois). */
    public record SalesTotals(LocalDate period, long salesCount, BigDecimal grossAmount, BigDecimal discountAmount,
                              BigDecimal revenue, BigDecimal returnsAmount, BigDecimal netRevenue, BigDecimal cost,
                              BigDecimal netCost, BigDecimal margin, BigDecimal marginRate, BigDecimal amountPaid,
                              BigDecimal creditAmount, BigDecimal averageBasket) {}

    public record SalesReport(Period period, String groupBy, String scope, SalesTotals total, List<SalesTotals> rows) {}

    public record ProductRow(UUID productId, String productName, String reference, String unitSymbol,
                             String categoryName, BigDecimal quantity, BigDecimal revenue, BigDecimal cost,
                             BigDecimal margin, BigDecimal marginRate, long salesCount) {}

    public record ProductsReport(Period period, String scope, String sort, long totalProducts, List<ProductRow> rows) {}

    public record StockAlert(UUID productId, String productName, String reference, String unitSymbol,
                             UUID stockLocationId, String stockLocationName, BigDecimal quantityOnHand,
                             BigDecimal minimumStock, BigDecimal averageUnitCost, String alert, BigDecimal sold30d) {}

    public record StockAlertsReport(String scope, long ruptures, long faibles, List<StockAlert> rows) {}

    public record DebtRow(UUID id, String name, String phone, BigDecimal outstanding, BigDecimal creditLimit,
                          OffsetDateTime oldestUnpaidAt, OffsetDateTime lastPaymentAt) {}

    public record DebtsReport(String kind, BigDecimal total, long count, List<DebtRow> rows) {}

    public record MethodTotal(String direction, String method, BigDecimal amount, long count) {}

    public record CashRegisterState(UUID cashRegisterId, String name, UUID storeLocationId, String storeLocationName,
                                    boolean active, UUID openSessionId, OffsetDateTime openedAt,
                                    BigDecimal openingAmount, BigDecimal cashIn, BigDecimal cashOut,
                                    BigDecimal expectedCash, OffsetDateTime lastClosedAt, BigDecimal lastDifference) {}

    public record CashMovementTotal(UUID cashRegisterId, String registerName, String movementType, String direction,
                                    BigDecimal amount, long count) {}

    public record CashReport(Period period, String scope, List<CashRegisterState> registers,
                             List<CashMovementTotal> movements, List<MethodTotal> payments,
                             BigDecimal cashIn, BigDecimal cashOut) {}

    public record ExpenseRow(UUID categoryId, String categoryName, BigDecimal amount, long count) {}

    public record ExpensesReport(Period period, String scope, BigDecimal total, List<ExpenseRow> rows) {}

    public record DayPoint(LocalDate day, BigDecimal netRevenue, BigDecimal margin, long salesCount) {}

    public record DebtTotal(BigDecimal total, long count) {}

    /** Tableau de bord d'accueil : chiffres du jour, de la semaine et du mois, et alertes. */
    public record Dashboard(OffsetDateTime generatedAt, String scope, LocalDate today,
                            SalesTotals todaySales, SalesTotals yesterdaySales, SalesTotals weekSales,
                            SalesTotals monthSales, List<DayPoint> last30Days, List<ProductRow> topProducts,
                            long ruptures, long faibles, List<StockAlert> stockAlerts,
                            DebtTotal customerDebts, DebtTotal supplierDebts, List<DebtRow> topDebtors,
                            List<CashRegisterState> registers, List<MethodTotal> todayPayments,
                            BigDecimal monthExpenses, List<ExpenseRow> monthExpensesByCategory) {}
}
