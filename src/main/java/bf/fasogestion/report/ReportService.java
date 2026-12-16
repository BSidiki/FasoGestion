package bf.fasogestion.report;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.license.LicenseKey;
import bf.fasogestion.report.ReportViews.CashMovementTotal;
import bf.fasogestion.report.ReportViews.CashRegisterState;
import bf.fasogestion.report.ReportViews.CashReport;
import bf.fasogestion.report.ReportViews.Dashboard;
import bf.fasogestion.report.ReportViews.DayPoint;
import bf.fasogestion.report.ReportViews.DebtRow;
import bf.fasogestion.report.ReportViews.DebtTotal;
import bf.fasogestion.report.ReportViews.DebtsReport;
import bf.fasogestion.report.ReportViews.ExpenseRow;
import bf.fasogestion.report.ReportViews.ExpensesReport;
import bf.fasogestion.report.ReportViews.MethodTotal;
import bf.fasogestion.report.ReportViews.Period;
import bf.fasogestion.report.ReportViews.ProductRow;
import bf.fasogestion.report.ReportViews.ProductsReport;
import bf.fasogestion.report.ReportViews.SalesReport;
import bf.fasogestion.report.ReportViews.SalesTotals;
import bf.fasogestion.report.ReportViews.StockAlert;
import bf.fasogestion.report.ReportViews.StockAlertsReport;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.security.LocationAccess;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Rapports et tableau de bord, en lecture seule. Les calculs sont dans les fonctions SQL de V10
 * (fn_report_*) ; ce service controle le perimetre (entreprise, boutiques autorisees, depot) et la periode.
 * Aucune verification de licence : consulter et exporter restent permis avec une licence expiree.
 * Une seule transaction en lecture seule par rapport : tous les chiffres viennent du meme instantane.
 */
@Service
public class ReportService {

    /** Jours de Ouagadougou : meme fuseau que la session PostgreSQL (application.yml). */
    public static final ZoneId ZONE = LicenseKey.ZONE;
    /** Tranches par jour au-dela de cette duree : trop de lignes, choisir semaine ou mois. */
    static final int MAX_DAYS_BY_DAY = 400;
    static final int MAX_PERIOD_DAYS = 3700;
    private static final Set<String> GROUPS = Set.of("day", "week", "month", "all");
    private static final Map<String, String> PRODUCT_SORT = Map.of(
            "revenue", "revenue DESC", "quantity", "quantity DESC", "margin", "margin DESC",
            "lowMargin", "margin ASC");
    private static final String SALE_DONE = "('VALIDATED','PARTIALLY_RETURNED','RETURNED')";
    private static final String PURCHASE_DONE = "('CONFIRMED','PARTIALLY_RECEIVED','RECEIVED')";

    private final JdbcClient jdbc;
    private final LocationAccess access;

    public ReportService(JdbcClient jdbc, LocationAccess access) {
        this.jdbc = jdbc;
        this.access = access;
    }

    // ------------------------------------------------------------------ perimetre et periode

    /**
     * Perimetre du rapport. Boutique choisie : elle doit exister dans l'entreprise (422) et etre
     * autorisee (403). Sans choix, un utilisateur limite a certaines boutiques ne voit que celles-ci.
     * Depot choisi : il doit exister dans l'entreprise (422) et, pour un utilisateur limite, etre rattache
     * a l'une de ses boutiques (403).
     */
    public ReportScope scope(CurrentUser user, UUID storeLocationId, UUID stockLocationId) {
        List<UUID> allowed = access.allowedLocations(user);
        List<UUID> locations;
        List<String> label = new ArrayList<>();
        if (storeLocationId != null) {
            String name = jdbc.sql("SELECT name FROM store_locations WHERE id = ? AND store_id = ?")
                    .params(storeLocationId, user.storeId()).query(String.class).optional()
                    .orElseThrow(() -> new InvalidRequestException("Boutique inconnue"));
            if (!allowed.isEmpty() && !allowed.contains(storeLocationId)) {
                throw new AccessDeniedException("Vous n'avez pas acces a cette boutique");
            }
            locations = List.of(storeLocationId);
            label.add("Boutique : " + name);
        } else {
            locations = allowed.isEmpty() ? null : List.copyOf(allowed);
            label.add(allowed.isEmpty() ? "Toutes les boutiques" : "Vos boutiques");
        }
        List<UUID> salesDepots = null;
        List<UUID> stockDepots;
        if (stockLocationId != null) {
            String name = jdbc.sql("SELECT name FROM stock_locations WHERE id = ? AND store_id = ?")
                    .params(stockLocationId, user.storeId()).query(String.class).optional()
                    .orElseThrow(() -> new InvalidRequestException("Depot inconnu"));
            if (!allowed.isEmpty() && !depotsOf(user, allowed).contains(stockLocationId)) {
                throw new AccessDeniedException("Vous n'avez pas acces a ce depot");
            }
            salesDepots = List.of(stockLocationId);
            stockDepots = salesDepots;
            label.add("Depot : " + name);
        } else {
            stockDepots = locations == null ? null : depotsOf(user, locations);
        }
        return new ReportScope(user.storeId(), locations, salesDepots, stockDepots, String.join(" - ", label));
    }

    private List<UUID> depotsOf(CurrentUser user, List<UUID> locations) {
        if (locations.isEmpty()) return List.of();
        return jdbc.sql("""
                SELECT DISTINCT stock_location_id FROM store_location_stock_locations
                 WHERE store_id = :store AND store_location_id = ANY(CAST(:locs AS uuid[]))""")
                .param("store", user.storeId()).param("locs", ReportScope.pgArray(locations))
                .query(UUID.class).list();
    }

    /** Periode par defaut : le mois en cours jusqu'a aujourd'hui. Bornes incluses. */
    public static Period period(LocalDate from, LocalDate to) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate f = from != null ? from : (to != null ? to : today).withDayOfMonth(1);
        LocalDate t = to != null ? to : (from != null && from.isAfter(today) ? from : today);
        if (t.isBefore(f)) throw new InvalidRequestException("La date de fin precede la date de debut");
        if (ChronoUnit.DAYS.between(f, t) > MAX_PERIOD_DAYS) throw new InvalidRequestException("Periode trop longue (10 ans au plus)");
        return new Period(f, t);
    }

    static OffsetDateTime start(LocalDate d) { return d.atStartOfDay(ZONE).toOffsetDateTime(); }

    static OffsetDateTime endExclusive(LocalDate d) { return d.plusDays(1).atStartOfDay(ZONE).toOffsetDateTime(); }

    // ------------------------------------------------------------------ ventes

    @Transactional(readOnly = true, timeout = 30)
    public SalesReport sales(CurrentUser user, ReportScope scope, Period p, String groupBy) {
        String g = groupBy == null || groupBy.isBlank() ? "day" : groupBy;
        if (!GROUPS.contains(g)) throw new InvalidRequestException("Regroupement inconnu : day, week, month ou all");
        if (g.equals("day") && ChronoUnit.DAYS.between(p.from(), p.to()) >= MAX_DAYS_BY_DAY) {
            throw new InvalidRequestException("Periode trop longue pour un detail par jour : choisir par semaine ou par mois");
        }
        List<SalesTotals> rows = salesRows(scope, start(p.from()), endExclusive(p.to()), g);
        return new SalesReport(p, g, scope.label(), sum(p.from(), rows), rows);
    }

    private List<SalesTotals> salesRows(ReportScope s, OffsetDateTime from, OffsetDateTime to, String bucket) {
        return jdbc.sql("""
                SELECT * FROM fn_report_sales(:store, CAST(:locs AS uuid[]), CAST(:depots AS uuid[]), :from, :to, :bucket)""")
                .param("store", s.storeId()).param("locs", s.locs()).param("depots", s.salesDepotsArray())
                .param("from", from).param("to", to).param("bucket", bucket)
                .query((rs, i) -> totals(rs.getObject("period_start", OffsetDateTime.class).atZoneSameInstant(ZONE).toLocalDate(),
                        rs.getLong("sales_count"), rs.getBigDecimal("gross_amount"), rs.getBigDecimal("discount_amount"),
                        rs.getBigDecimal("revenue"), rs.getBigDecimal("returns_amount"), rs.getBigDecimal("net_revenue"),
                        rs.getBigDecimal("cost"), rs.getBigDecimal("net_cost"), rs.getBigDecimal("margin"),
                        rs.getBigDecimal("amount_paid"), rs.getBigDecimal("credit_amount")))
                .list();
    }

    private static SalesTotals totals(LocalDate period, long n, BigDecimal gross, BigDecimal disc, BigDecimal rev,
                                      BigDecimal ret, BigDecimal net, BigDecimal cost, BigDecimal netCost,
                                      BigDecimal margin, BigDecimal paid, BigDecimal credit) {
        return new SalesTotals(period, n, gross, disc, rev, ret, net, cost, netCost, margin, rate(margin, net), paid,
                credit, n == 0 ? BigDecimal.ZERO : rev.divide(BigDecimal.valueOf(n), 0, RoundingMode.HALF_UP));
    }

    /** Taux de marge en % du CA net, une decimale ; null si le CA net est nul. */
    static BigDecimal rate(BigDecimal margin, BigDecimal net) {
        if (net == null || net.signum() == 0) return null;
        return margin.multiply(BigDecimal.valueOf(100)).divide(net, 1, RoundingMode.HALF_UP);
    }

    static SalesTotals sum(LocalDate period, List<SalesTotals> rows) {
        long n = 0;
        BigDecimal[] a = new BigDecimal[10];
        java.util.Arrays.fill(a, BigDecimal.ZERO);
        for (SalesTotals r : rows) {
            n += r.salesCount();
            BigDecimal[] v = {r.grossAmount(), r.discountAmount(), r.revenue(), r.returnsAmount(), r.netRevenue(),
                    r.cost(), r.netCost(), r.margin(), r.amountPaid(), r.creditAmount()};
            for (int i = 0; i < v.length; i++) a[i] = a[i].add(v[i]);
        }
        return totals(period, n, a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7], a[8], a[9]);
    }

    // ------------------------------------------------------------------ produits

    @Transactional(readOnly = true, timeout = 30)
    public ProductsReport products(CurrentUser user, ReportScope scope, Period p, String sort, int limit) {
        String s = sort == null || sort.isBlank() ? "revenue" : sort;
        String order = PRODUCT_SORT.get(s);
        if (order == null) throw new InvalidRequestException("Tri inconnu : revenue, quantity, margin ou lowMargin");
        long[] total = {0};
        List<ProductRow> rows = jdbc.sql("\n" + """
                SELECT r.*, count(*) OVER () AS total_rows
                  FROM fn_report_products(:store, CAST(:locs AS uuid[]), CAST(:depots AS uuid[]), :from, :to) r
                 ORDER BY""" + " " + order + ", product_name LIMIT :limit")
                .param("store", scope.storeId()).param("locs", scope.locs()).param("depots", scope.salesDepotsArray())
                .param("from", start(p.from())).param("to", endExclusive(p.to())).param("limit", limit)
                .query((rs, i) -> {
                    total[0] = rs.getLong("total_rows");
                    return productRow(rs);
                })
                .list();
        return new ProductsReport(p, scope.label(), s, total[0], rows);
    }

    private static ProductRow productRow(ResultSet rs) throws SQLException {
        BigDecimal revenue = rs.getBigDecimal("revenue"), margin = rs.getBigDecimal("margin");
        return new ProductRow(rs.getObject("product_id", UUID.class), rs.getString("product_name"),
                rs.getString("reference"), rs.getString("unit_symbol"), rs.getString("category_name"),
                rs.getBigDecimal("quantity"), revenue, rs.getBigDecimal("cost"), margin, rate(margin, revenue),
                rs.getLong("sales_count"));
    }

    // ------------------------------------------------------------------ stock

    @Transactional(readOnly = true, timeout = 30)
    public StockAlertsReport stockAlerts(CurrentUser user, ReportScope scope, String kind, int limit) {
        String k = kind == null || kind.isBlank() ? "ALL" : kind.toUpperCase();
        if (!Set.of("ALL", "RUPTURE", "FAIBLE").contains(k)) throw new InvalidRequestException("Alerte inconnue : RUPTURE ou FAIBLE");
        long[] counts = {0, 0};
        List<StockAlert> rows = jdbc.sql("\n" + """
                SELECT a.*, count(*) FILTER (WHERE alert = 'RUPTURE') OVER () AS n_rupture,
                       count(*) FILTER (WHERE alert = 'FAIBLE') OVER () AS n_faible
                  FROM fn_report_stock_alerts(:store, CAST(:depots AS uuid[])) a
                 ORDER BY (alert = 'RUPTURE') DESC, sold_30d DESC, lower(product_name), stock_location_name""")
                .param("store", scope.storeId()).param("depots", scope.stockDepotsArray())
                .query((rs, i) -> {
                    counts[0] = rs.getLong("n_rupture");
                    counts[1] = rs.getLong("n_faible");
                    return new StockAlert(rs.getObject("product_id", UUID.class), rs.getString("product_name"),
                            rs.getString("reference"), rs.getString("unit_symbol"),
                            rs.getObject("stock_location_id", UUID.class), rs.getString("stock_location_name"),
                            rs.getBigDecimal("quantity_on_hand"), rs.getBigDecimal("minimum_stock"),
                            rs.getBigDecimal("average_unit_cost"), rs.getString("alert"), rs.getBigDecimal("sold_30d"));
                })
                .list();
        List<StockAlert> filtered = rows.stream().filter(a -> k.equals("ALL") || a.alert().equals(k)).limit(limit).toList();
        return new StockAlertsReport(scope.label(), counts[0], counts[1], filtered);
    }

    // ------------------------------------------------------------------ dettes

    /**
     * Dettes clients ou fournisseurs (encours positifs), les plus grosses d'abord. Un client ou un fournisseur
     * appartient a l'entreprise, pas a une boutique : ce rapport ne se filtre pas par boutique.
     */
    @Transactional(readOnly = true, timeout = 30)
    public DebtsReport debts(CurrentUser user, String kind, int limit) {
        boolean customers = kind == null || kind.isBlank() || kind.equals("customers");
        if (!customers && !kind.equals("suppliers")) throw new InvalidRequestException("Type inconnu : customers ou suppliers");
        // la vue d'encours n'est evaluee qu'une fois (MATERIALIZED) pour le total et la liste
        String sql = customers ? """
                WITH b AS MATERIALIZED (SELECT customer_id AS id, name, credit_limit, outstanding FROM v_customer_balance
                                         WHERE store_id = :store AND outstanding > 0),
                     t AS (SELECT COALESCE(sum(outstanding), 0) AS total, count(*) AS n FROM b),
                     top AS (SELECT * FROM b ORDER BY outstanding DESC, name LIMIT :limit)
                SELECT t.total, t.n, top.id, top.name, c.phone, top.outstanding, top.credit_limit,
                       (SELECT min(s.sale_date) FROM sales s
                         WHERE s.customer_id = top.id AND s.status IN %s AND s.total_amount > s.amount_paid
                           AND s.total_amount - s.amount_paid > COALESCE((SELECT sum(ri.refund_amount)
                                 FROM sales_returns r JOIN sales_return_items ri ON ri.sales_return_id = r.id
                                WHERE r.sale_id = s.id AND r.status = 'VALIDATED'), 0)) AS oldest,
                       (SELECT max(p.payment_date) FROM payments p
                         WHERE p.customer_id = top.id AND p.direction = 'IN' AND p.status = 'CONFIRMED') AS last_payment
                  FROM t LEFT JOIN top ON true LEFT JOIN customers c ON c.id = top.id
                 ORDER BY top.outstanding DESC, top.name""".formatted(SALE_DONE) : """
                WITH b AS MATERIALIZED (SELECT supplier_id AS id, name, outstanding FROM v_supplier_balance
                                         WHERE store_id = :store AND outstanding > 0),
                     t AS (SELECT COALESCE(sum(outstanding), 0) AS total, count(*) AS n FROM b),
                     top AS (SELECT * FROM b ORDER BY outstanding DESC, name LIMIT :limit)
                SELECT t.total, t.n, top.id, top.name, f.phone, top.outstanding, NULL::numeric AS credit_limit,
                       (SELECT min(x.purchase_date) FROM purchases x
                         WHERE x.supplier_id = top.id AND x.status IN %s AND x.total_amount > x.amount_paid) AS oldest,
                       (SELECT max(p.payment_date) FROM payments p
                         WHERE p.supplier_id = top.id AND p.direction = 'OUT' AND p.status = 'CONFIRMED') AS last_payment
                  FROM t LEFT JOIN top ON true LEFT JOIN suppliers f ON f.id = top.id
                 ORDER BY top.outstanding DESC, top.name""".formatted(PURCHASE_DONE);
        BigDecimal[] total = {BigDecimal.ZERO};
        long[] count = {0};
        List<DebtRow> rows = new ArrayList<>();
        jdbc.sql("\n" + sql).param("store", user.storeId()).param("limit", limit).query((ResultSet rs) -> {
            total[0] = rs.getBigDecimal("total");
            count[0] = rs.getLong("n");
            UUID id = rs.getObject("id", UUID.class);
            if (id != null) {
                rows.add(new DebtRow(id, rs.getString("name"), rs.getString("phone"), rs.getBigDecimal("outstanding"),
                        rs.getBigDecimal("credit_limit"), rs.getObject("oldest", OffsetDateTime.class),
                        rs.getObject("last_payment", OffsetDateTime.class)));
            }
        });
        return new DebtsReport(customers ? "customers" : "suppliers", total[0], count[0], rows);
    }

    private DebtTotal debtTotal(UUID store, boolean customers) {
        String view = customers ? "v_customer_balance" : "v_supplier_balance";
        return jdbc.sql("SELECT COALESCE(sum(outstanding), 0), count(*) FROM " + view + " WHERE store_id = ? AND outstanding > 0")
                .param(store).query((rs, i) -> new DebtTotal(rs.getBigDecimal(1), rs.getLong(2))).single();
    }

    // ------------------------------------------------------------------ caisse et paiements

    @Transactional(readOnly = true, timeout = 30)
    public CashReport cash(CurrentUser user, ReportScope scope, Period p) {
        List<CashRegisterState> registers = registers(scope);
        Map<UUID, String> names = new HashMap<>();
        registers.forEach(r -> names.put(r.cashRegisterId(), r.name()));
        List<CashMovementTotal> movements = jdbc.sql("""
                SELECT * FROM fn_report_cash_movements(:store, CAST(:locs AS uuid[]), :from, :to)
                 ORDER BY cash_register_id, direction, movement_type""")
                .param("store", scope.storeId()).param("locs", scope.locs())
                .param("from", start(p.from())).param("to", endExclusive(p.to()))
                .query((rs, i) -> {
                    UUID reg = rs.getObject("cash_register_id", UUID.class);
                    return new CashMovementTotal(reg, names.get(reg), rs.getString("movement_type"),
                            rs.getString("direction"), rs.getBigDecimal("amount"), rs.getLong("movements_count"));
                })
                .list();
        BigDecimal in = BigDecimal.ZERO, out = BigDecimal.ZERO;
        for (CashMovementTotal m : movements) {
            if (m.direction().equals("IN")) in = in.add(m.amount()); else out = out.add(m.amount());
        }
        return new CashReport(p, scope.label(), registers, movements,
                payments(scope, start(p.from()), endExclusive(p.to())), in, out);
    }

    private List<CashRegisterState> registers(ReportScope scope) {
        return jdbc.sql("""
                SELECT * FROM fn_report_cash_registers(:store, CAST(:locs AS uuid[]))
                 ORDER BY store_location_name, register_name""")
                .param("store", scope.storeId()).param("locs", scope.locs())
                .query((rs, i) -> new CashRegisterState(rs.getObject("cash_register_id", UUID.class),
                        rs.getString("register_name"), rs.getObject("store_location_id", UUID.class),
                        rs.getString("store_location_name"), rs.getBoolean("active"),
                        rs.getObject("open_session_id", UUID.class), rs.getObject("opened_at", OffsetDateTime.class),
                        rs.getBigDecimal("opening_amount"), rs.getBigDecimal("cash_in"), rs.getBigDecimal("cash_out"),
                        rs.getBigDecimal("expected_cash"), rs.getObject("last_closed_at", OffsetDateTime.class),
                        rs.getBigDecimal("last_difference")))
                .list();
    }

    private List<MethodTotal> payments(ReportScope scope, OffsetDateTime from, OffsetDateTime to) {
        return jdbc.sql("""
                SELECT * FROM fn_report_payments(:store, CAST(:locs AS uuid[]), :from, :to)
                 ORDER BY direction, amount DESC""")
                .param("store", scope.storeId()).param("locs", scope.locs()).param("from", from).param("to", to)
                .query((rs, i) -> new MethodTotal(rs.getString("direction"), rs.getString("payment_method"),
                        rs.getBigDecimal("amount"), rs.getLong("payments_count")))
                .list();
    }

    // ------------------------------------------------------------------ depenses

    @Transactional(readOnly = true, timeout = 30)
    public ExpensesReport expenses(CurrentUser user, ReportScope scope, Period p) {
        List<ExpenseRow> rows = expenseRows(scope, start(p.from()), endExclusive(p.to()));
        return new ExpensesReport(p, scope.label(), rows.stream().map(ExpenseRow::amount).reduce(BigDecimal.ZERO, BigDecimal::add), rows);
    }

    private List<ExpenseRow> expenseRows(ReportScope scope, OffsetDateTime from, OffsetDateTime to) {
        return jdbc.sql("""
                SELECT * FROM fn_report_expenses(:store, CAST(:locs AS uuid[]), :from, :to)
                 ORDER BY amount DESC, category_name""")
                .param("store", scope.storeId()).param("locs", scope.locs()).param("from", from).param("to", to)
                .query((rs, i) -> new ExpenseRow(rs.getObject("expense_category_id", UUID.class),
                        rs.getString("category_name"), rs.getBigDecimal("amount"), rs.getLong("expenses_count")))
                .list();
    }

    // ------------------------------------------------------------------ tableau de bord

    @Transactional(readOnly = true, timeout = 30)
    public Dashboard dashboard(CurrentUser user, ReportScope scope) {
        LocalDate today = LocalDate.now(ZONE);
        LocalDate weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDate first30 = today.minusDays(29);
        LocalDate from = min(min(weekStart, monthStart), first30);

        List<SalesTotals> days = salesRows(scope, start(from), endExclusive(today), "day");
        Map<LocalDate, SalesTotals> byDay = new HashMap<>();
        days.forEach(d -> byDay.put(d.period(), d));
        List<DayPoint> last30 = new ArrayList<>();
        for (LocalDate d = first30; !d.isAfter(today); d = d.plusDays(1)) {
            SalesTotals t = byDay.get(d);
            last30.add(t == null ? new DayPoint(d, BigDecimal.ZERO, BigDecimal.ZERO, 0)
                    : new DayPoint(d, t.netRevenue(), t.margin(), t.salesCount()));
        }
        SalesTotals todayT = sum(today, between(days, today, today));
        SalesTotals yesterday = sum(today.minusDays(1), between(days, today.minusDays(1), today.minusDays(1)));
        SalesTotals week = sum(weekStart, between(days, weekStart, today));
        SalesTotals month = sum(monthStart, between(days, monthStart, today));

        Period monthPeriod = new Period(monthStart, today);
        List<ProductRow> top = products(user, scope, monthPeriod, "revenue", 5).rows();
        StockAlertsReport alerts = stockAlerts(user, scope, "ALL", 8);
        DebtsReport debtors = debts(user, "customers", 5);
        DebtTotal suppliers = debtTotal(user.storeId(), false);
        List<ExpenseRow> exp = expenseRows(scope, start(monthStart), endExclusive(today));
        return new Dashboard(OffsetDateTime.now(ZONE), scope.label(), today, todayT, yesterday, week, month, last30, top,
                alerts.ruptures(), alerts.faibles(), alerts.rows(),
                new DebtTotal(debtors.total(), debtors.count()), suppliers, debtors.rows(),
                registers(scope), payments(scope, start(today), endExclusive(today)),
                exp.stream().map(ExpenseRow::amount).reduce(BigDecimal.ZERO, BigDecimal::add),
                exp.stream().limit(5).toList());
    }

    private static List<SalesTotals> between(List<SalesTotals> days, LocalDate from, LocalDate to) {
        return days.stream().filter(d -> !d.period().isBefore(from) && !d.period().isAfter(to)).toList();
    }

    private static LocalDate min(LocalDate a, LocalDate b) { return a.isBefore(b) ? a : b; }
}
