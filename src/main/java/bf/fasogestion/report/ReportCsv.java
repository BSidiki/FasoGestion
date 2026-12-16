package bf.fasogestion.report;

import bf.fasogestion.report.ReportViews.CashMovementTotal;
import bf.fasogestion.report.ReportViews.CashRegisterState;
import bf.fasogestion.report.ReportViews.CashReport;
import bf.fasogestion.report.ReportViews.DebtRow;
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
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;

/**
 * Export CSV pour Excel ou LibreOffice en francais : separateur point-virgule, virgule decimale,
 * dates jj/mm/aaaa, UTF-8 avec BOM (accents corrects a l'ouverture dans Excel). Une cellule qui commence
 * par = + - @ est prefixee d'une apostrophe pour qu'un nom de client ne devienne jamais une formule.
 */
public final class ReportCsv {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Map<String, String> LABELS = Map.ofEntries(
            Map.entry("IN", "Entree"), Map.entry("OUT", "Sortie"), Map.entry("CASH", "Especes"),
            Map.entry("ORANGE_MONEY", "Orange Money"), Map.entry("MOOV_MONEY", "Moov Money"),
            Map.entry("BANK_TRANSFER", "Virement"), Map.entry("OTHER", "Autre"), Map.entry("SALE", "Vente"),
            Map.entry("CUSTOMER_PAYMENT", "Reglement client"), Map.entry("SUPPLIER_PAYMENT", "Reglement fournisseur"),
            Map.entry("EXPENSE", "Depense"), Map.entry("DEPOSIT", "Apport"), Map.entry("WITHDRAWAL", "Retrait"),
            Map.entry("OPENING", "Ouverture"), Map.entry("CLOSING", "Cloture"), Map.entry("ADJUSTMENT", "Ajustement"),
            Map.entry("RUPTURE", "Rupture"), Map.entry("FAIBLE", "Stock faible"));

    private final StringBuilder b = new StringBuilder("﻿");

    private ReportCsv() {}

    public byte[] bytes() { return b.toString().getBytes(StandardCharsets.UTF_8); }

    private ReportCsv row(Object... cells) {
        for (int i = 0; i < cells.length; i++) {
            if (i > 0) b.append(';');
            b.append(cell(cells[i]));
        }
        b.append("\r\n");
        return this;
    }

    static String cell(Object v) {
        if (v == null) return "";
        String s;
        if (v instanceof BigDecimal d) return d.stripTrailingZeros().toPlainString().replace('.', ',');
        else if (v instanceof LocalDate d) return d.format(DAY);
        else if (v instanceof OffsetDateTime d) return d.atZoneSameInstant(ReportService.ZONE).format(DAY_TIME);
        else s = v.toString();
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        if (s.indexOf(';') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
            s = '"' + s.replace("\"", "\"\"") + '"';
        }
        return s;
    }

    private static String label(String code) { return code == null ? null : LABELS.getOrDefault(code, code); }

    private ReportCsv header(String title, String scope, Period p) {
        row(title);
        if (p != null) row("Periode", p.from(), p.to());
        if (scope != null) row("Perimetre", scope);
        row("Montants en FCFA");
        return row();
    }

    public static ReportCsv sales(SalesReport r) {
        ReportCsv c = new ReportCsv().header("Ventes", r.scope(), r.period());
        c.row("Periode", "Nombre de ventes", "CA brut", "Remises", "CA", "Retours", "CA net", "Cout (CUMP)",
                "Marge", "Taux de marge %", "Encaisse", "A credit", "Panier moyen");
        for (SalesTotals t : r.rows()) c.salesLine(t.period(), t);
        c.salesLine("TOTAL", r.total());
        return c;
    }

    private void salesLine(Object label, SalesTotals t) {
        row(label, t.salesCount(), t.grossAmount(), t.discountAmount(), t.revenue(), t.returnsAmount(), t.netRevenue(),
                t.netCost(), t.margin(), t.marginRate(), t.amountPaid(), t.creditAmount(), t.averageBasket());
    }

    public static ReportCsv products(ProductsReport r) {
        ReportCsv c = new ReportCsv().header("Ventes par produit", r.scope(), r.period());
        c.row("Produit", "Reference", "Categorie", "Quantite", "Unite", "CA net", "Cout (CUMP)", "Marge",
                "Taux de marge %", "Nombre de ventes");
        for (ProductRow p : r.rows()) {
            c.row(p.productName(), p.reference(), p.categoryName(), p.quantity(), p.unitSymbol(), p.revenue(), p.cost(),
                    p.margin(), p.marginRate(), p.salesCount());
        }
        return c;
    }

    public static ReportCsv stock(StockAlertsReport r) {
        ReportCsv c = new ReportCsv().header("Ruptures et stocks faibles", r.scope(), null);
        c.row("Alerte", "Produit", "Reference", "Depot", "Quantite", "Minimum", "Unite", "Vendu sur 30 jours",
                "CUMP");
        for (StockAlert a : r.rows()) {
            c.row(label(a.alert()), a.productName(), a.reference(),
                    a.stockLocationName() == null ? "Jamais recu" : a.stockLocationName(), a.quantityOnHand(),
                    a.minimumStock(), a.unitSymbol(), a.sold30d(), a.averageUnitCost());
        }
        return c;
    }

    public static ReportCsv debts(DebtsReport r) {
        boolean customers = r.kind().equals("customers");
        ReportCsv c = new ReportCsv().header(customers ? "Dettes clients" : "Dettes fournisseurs", null, null);
        c.row(customers ? "Client" : "Fournisseur", "Telephone", "Montant du", customers ? "Plafond" : "",
                "Plus ancien impaye", "Dernier paiement");
        for (DebtRow d : r.rows()) {
            c.row(d.name(), d.phone(), d.outstanding(), d.creditLimit(), d.oldestUnpaidAt(), d.lastPaymentAt());
        }
        c.row("TOTAL (" + r.count() + ")", null, r.total());
        return c;
    }

    public static ReportCsv cash(CashReport r) {
        ReportCsv c = new ReportCsv().header("Caisse et paiements", r.scope(), r.period());
        c.row("Etat des caisses");
        c.row("Caisse", "Boutique", "Etat", "Ouverte le", "Fond de caisse", "Entrees", "Sorties", "Especes attendues",
                "Derniere cloture", "Ecart a la cloture");
        for (CashRegisterState s : r.registers()) {
            c.row(s.name(), s.storeLocationName(), s.openSessionId() != null ? "Ouverte" : "Fermee", s.openedAt(),
                    s.openingAmount(), s.cashIn(), s.cashOut(), s.expectedCash(), s.lastClosedAt(), s.lastDifference());
        }
        c.row().row("Mouvements de caisse de la periode");
        c.row("Caisse", "Type", "Sens", "Montant", "Nombre");
        for (CashMovementTotal m : r.movements()) {
            c.row(m.registerName(), label(m.movementType()), label(m.direction()), m.amount(), m.count());
        }
        c.row("Total entrees", null, null, r.cashIn()).row("Total sorties", null, null, r.cashOut());
        c.row().row("Paiements par moyen");
        c.row("Sens", "Moyen", "Montant", "Nombre");
        for (MethodTotal m : r.payments()) c.row(label(m.direction()), label(m.method()), m.amount(), m.count());
        return c;
    }

    public static ReportCsv expenses(ExpensesReport r) {
        ReportCsv c = new ReportCsv().header("Depenses par categorie", r.scope(), r.period());
        c.row("Categorie", "Montant", "Nombre");
        for (ExpenseRow e : r.rows()) c.row(e.categoryName(), e.amount(), e.count());
        c.row("TOTAL", r.total());
        return c;
    }
}
