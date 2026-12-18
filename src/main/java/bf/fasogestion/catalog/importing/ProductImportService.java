package bf.fasogestion.catalog.importing;

import static bf.fasogestion.catalog.importing.ImportDtos.*;

import bf.fasogestion.catalog.CatalogDtos.CreateProduct;
import bf.fasogestion.catalog.ProductService;
import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.db.BusinessRuleException;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.db.FgError;
import bf.fasogestion.db.SqlErrors;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.security.LocationAccess;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Import de produits depuis un fichier Excel (.xlsx) ou CSV, en deux temps :
 * <ol>
 *   <li>{@link #preview} lit le fichier et dit, ligne par ligne, ce qui sera fait (rien n'est enregistre) ;</li>
 *   <li>{@link #apply} relit le meme fichier et enregistre les lignes valides dans <b>une seule
 *       transaction</b> : si la base refuse une ligne (licence expiree, doublon apparu entre-temps...),
 *       rien n'est enregistre et le message cite la ligne.</li>
 * </ol>
 * Les lignes en erreur sont ignorees a l'import (l'apercu les montre). Un produit deja present est
 * reconnu par sa reference, sinon son code-barres, sinon son nom exact (pour qu'importer deux fois le
 * meme fichier ne cree pas de doublons).
 */
@Service
public class ProductImportService {

    /** Colonnes reconnues : cle interne -> libelle de l'en-tete du modele, puis variantes acceptees. */
    static final Map<String, List<String>> COLUMNS = new LinkedHashMap<>();
    static {
        COLUMNS.put("name", List.of("Nom", "nom du produit", "produit", "designation", "libelle", "article", "nom article"));
        COLUMNS.put("reference", List.of("Référence", "ref", "code", "code produit", "code article"));
        COLUMNS.put("barcode", List.of("Code-barres", "code barre", "codebarre", "ean", "gencod", "barcode"));
        COLUMNS.put("category", List.of("Catégorie", "categories", "famille", "rayon"));
        COLUMNS.put("unit", List.of("Unité", "unite de base", "unite de vente"));
        COLUMNS.put("purchasePrice", List.of("Prix d'achat", "prix achat", "pa", "cout d'achat", "cout achat", "cout"));
        COLUMNS.put("sellingPrice", List.of("Prix de vente", "prix vente", "pv", "prix"));
        COLUMNS.put("minimumStock", List.of("Stock minimum", "stock min", "seuil", "seuil d'alerte", "minimum"));
        COLUMNS.put("initialStock", List.of("Stock initial", "quantite", "qte", "stock", "quantite en stock"));
        COLUMNS.put("description", List.of("Description", "details", "observation", "remarque"));
    }

    private static final Pattern SCIENTIFIC = Pattern.compile("^\\d+([.,]\\d+)?[eE][+-]?\\d+$");
    private static final Pattern GROUPED = Pattern.compile("^[1-9]\\d{0,2}([. ]\\d{3})+$");

    private final ProductService products;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;
    private final LocationAccess access;
    private final EntityManager em;

    public ProductImportService(ProductService products, FasoGestionSql sql, JdbcClient jdbc, LocationAccess access,
                                EntityManager em) {
        this.em = em;
        this.products = products;
        this.sql = sql;
        this.jdbc = jdbc;
        this.access = access;
    }

    // ------------------------------------------------------------------ API

    @Transactional(readOnly = true)
    public ImportReport preview(CurrentUser user, String fileName, byte[] data, ImportOptions opt) {
        return plan(user, fileName, data, opt).report(false);
    }

    @Transactional(timeout = 300)
    public ImportReport apply(CurrentUser user, String fileName, byte[] data, ImportOptions opt) {
        Plan plan = plan(user, fileName, data, opt);
        if (!plan.problems.isEmpty()) throw new InvalidRequestException(String.join(" ", plan.problems));
        if (plan.lines.stream().noneMatch(l -> l.action == Action.CREATE || l.action == Action.UPDATE)) {
            throw new InvalidRequestException("Aucune ligne à importer");
        }
        Map<String, UUID> newCategories = new HashMap<>();
        for (String c : plan.newCategories) newCategories.put(key(c), products.insertCategory(user, c));

        int done = 0;
        for (Row r : plan.lines) {
            if (r.action != Action.CREATE && r.action != Action.UPDATE) continue;
            if (++done % 100 == 0) {   // contexte JPA allege : sinon chaque flush reverifie tous les produits deja crees
                em.flush();
                em.clear();
            }
            try {
                UUID category = r.categoryId != null ? r.categoryId
                        : r.category == null ? null : newCategories.get(key(r.category));
                if (r.action == Action.CREATE) {
                    r.productId = products.insert(user, new CreateProduct(r.name, r.reference, r.barcode,
                            r.description, category, r.unitId, r.minimumStock, true,
                            r.purchasePrice == null ? BigDecimal.ZERO : r.purchasePrice, r.sellingPrice, null)).getId();
                } else {
                    products.importUpdate(user, r.productId, r.name, r.reference, r.barcode, category,
                            r.description, r.minimumStock, r.purchasePrice, r.sellingPrice);
                }
                if (r.stockApplies) {
                    BigDecimal cost = r.purchasePrice != null ? r.purchasePrice : basePurchasePrice(user, r.productId);
                    sql.stockInitial(user.storeId(), opt.stockLocationId(), r.productId, r.initialStock, cost, user.userId());
                }
            } catch (DataAccessException e) {
                // erreur du contrat (FGxxx), qu'elle vienne d'un appel SQL ou d'un flush Hibernate
                DataAccessException fg = e instanceof BusinessRuleException ? e
                        : SqlErrors.translateChain(e).orElse(null);
                if (fg instanceof BusinessRuleException b) {
                    if (b.error() == FgError.FG011) throw b;   // licence : reponse 403 habituelle
                    throw new InvalidRequestException(lineMessage(r, b.dbMessage()));
                }
                if (fg != null) throw fg;                    // passagere (verrou...) : 503 a relancer
                throw new InvalidRequestException(lineMessage(r, "la base a refusé cette ligne (doublon de référence "
                        + "ou de code-barres ?)"));
            }
        }
        return plan.report(true);
    }

    /** Modele Excel a remplir : en-tetes, deux exemples et une feuille d'aide. */
    public byte[] template() {
        List<String> headers = COLUMNS.values().stream().map(List::getFirst).toList();
        List<List<Object>> examples = List.of(
                List.of("Riz parfumé 25 kg", "RIZ-25", "6001234567890", "Céréales", "Sac", 15000, 17500, 5, 20, ""),
                List.of("Huile Dinor 1 L", "HUI-1L", "", "Huiles", "Unité", 1000, 1250, 12, 48, "Bouteille plastique"));
        List<List<String>> help = new ArrayList<>();
        help.add(List.of("Comment remplir la feuille Produits"));
        help.add(List.of("Nom", "Obligatoire. Nom du produit tel qu'il apparaîtra sur les tickets."));
        help.add(List.of("Référence", "Facultatif. Code interne unique (ex. RIZ-25). Sert à reconnaître un produit déjà présent."));
        help.add(List.of("Code-barres", "Facultatif. Laissez la colonne au format Texte pour qu'Excel ne transforme pas le code."));
        help.add(List.of("Catégorie", "Facultatif. Nom de la catégorie ; elle est créée si elle n'existe pas encore."));
        help.add(List.of("Unité", "Facultatif (Unité par défaut). Unités possibles : " + String.join(", ", unitNames()) + "."));
        help.add(List.of("Prix d'achat", "Facultatif (0 par défaut). En FCFA, sans le symbole : 1250 ou 1 250."));
        help.add(List.of("Prix de vente", "Obligatoire. En FCFA, pour une unité."));
        help.add(List.of("Stock minimum", "Facultatif. Seuil en dessous duquel le produit est signalé."));
        help.add(List.of("Stock initial", "Facultatif. Quantité déjà en boutique ; vous choisirez le dépôt au moment de l'import. Le coût retenu est le prix d'achat."));
        help.add(List.of("Description", "Facultatif."));
        help.add(List.of(""));
        help.add(List.of("Conseils", "Supprimez les deux lignes d'exemple. Une ligne par produit, 5 000 produits au plus par fichier. "
                + "Vous pouvez aussi enregistrer le fichier au format CSV. Avant d'importer, FasoGestion affiche un aperçu ligne par ligne."));
        return XlsxTemplate.build(headers, examples, List.of(1, 2), help);
    }

    // ------------------------------------------------------------------ analyse

    private static final class Row {
        int line;
        Action action = Action.CREATE;
        UUID productId, categoryId, unitId;
        String name, reference, barcode, category, unit, description;
        BigDecimal purchasePrice, sellingPrice, minimumStock, initialStock;
        boolean stockApplies;
        final List<String> errors = new ArrayList<>(), warnings = new ArrayList<>();

        ImportLine view() {
            return new ImportLine(line, action, productId, name, reference, barcode, category, unit, purchasePrice,
                    sellingPrice, minimumStock, initialStock, List.copyOf(errors), List.copyOf(warnings));
        }
    }

    private record Existing(UUID id, String name, String reference, String barcode, UUID baseUnitId) {}

    private record Unit(UUID id, String code, String name, String symbol) {}

    private final class Plan {
        final String fileName;
        final List<Row> lines = new ArrayList<>();
        final List<String> problems = new ArrayList<>();
        final List<String> recognized = new ArrayList<>(), ignored = new ArrayList<>();
        final Set<String> newCategories = new LinkedHashSet<>();

        Plan(String fileName) { this.fileName = fileName; }

        ImportReport report(boolean applied) {
            int create = 0, update = 0, skip = 0, err = 0, stock = 0;
            for (Row r : lines) {
                switch (r.action) {
                    case CREATE -> create++;
                    case UPDATE -> update++;
                    case SKIP -> skip++;
                    case ERROR -> err++;
                }
                if (r.stockApplies) stock++;
            }
            return new ImportReport(fileName, applied, lines.size(), create, update, skip, err, stock,
                    List.copyOf(recognized), List.copyOf(ignored), List.copyOf(newCategories), List.copyOf(problems),
                    lines.stream().map(Row::view).toList());
        }
    }

    private Plan plan(CurrentUser user, String fileName, byte[] data, ImportOptions opt) {
        Plan plan = new Plan(fileName);
        List<List<String>> rows = SpreadsheetReader.read(fileName, data);

        // en-tete = premiere ligne non vide
        int h = 0;
        while (h < rows.size() && blank(rows.get(h))) h++;
        if (h == rows.size()) throw new InvalidRequestException("Le fichier ne contient aucune ligne");
        Map<String, Integer> col = new HashMap<>();
        List<String> header = rows.get(h);
        for (int c = 0; c < header.size(); c++) {
            String title = header.get(c) == null ? "" : header.get(c).trim();
            if (title.isEmpty()) continue;
            String field = fieldFor(title);
            if (field == null || col.containsKey(field)) plan.ignored.add(title);
            else { col.put(field, c); plan.recognized.add(title); }
        }
        if (!col.containsKey("name") || !col.containsKey("sellingPrice")) {
            throw new InvalidRequestException("Colonnes « Nom » et « Prix de vente » introuvables sur la première ligne"
                    + " du fichier. Téléchargez le modèle pour voir les en-têtes attendus. Colonnes lues : "
                    + (header.stream().filter(x -> x != null && !x.isBlank()).toList()));
        }

        // donnees de reference
        Map<String, Unit> unitByKey = new HashMap<>();
        Unit defaultUnit = null;
        for (Unit u : jdbc.sql("SELECT id, code, name, symbol FROM units WHERE active ORDER BY code")
                .query((rs, i) -> new Unit(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3), rs.getString(4)))
                .list()) {
            for (String k : List.of(u.code, u.name, u.symbol)) {
                unitByKey.putIfAbsent(key(k), u);
                unitByKey.putIfAbsent(key(k) + "s", u);
            }
            if (u.code.equals("UNIT")) defaultUnit = u;
        }
        unitByKey.putIfAbsent("piece", defaultUnit);
        unitByKey.putIfAbsent("pieces", defaultUnit);
        unitByKey.putIfAbsent("pce", defaultUnit);
        Map<String, UUID> categoryByKey = new HashMap<>();
        jdbc.sql("SELECT id, name FROM categories WHERE store_id = ?").param(user.storeId())
                .query((rs, i) -> categoryByKey.putIfAbsent(key(rs.getString(2)), rs.getObject(1, UUID.class))).list();
        List<Existing> existing = jdbc.sql("SELECT id, name, reference, barcode, base_unit_id FROM products WHERE store_id = ?")
                .param(user.storeId())
                .query((rs, i) -> new Existing(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getObject(5, UUID.class))).list();
        Map<String, Existing> byRef = new HashMap<>(), byBarcode = new HashMap<>();
        Map<String, List<Existing>> byName = new HashMap<>();
        for (Existing e : existing) {
            if (e.reference != null) byRef.put(e.reference.toLowerCase(Locale.ROOT), e);
            if (e.barcode != null) byBarcode.put(e.barcode, e);
            byName.computeIfAbsent(key(e.name), k -> new ArrayList<>()).add(e);
        }

        // lignes
        Map<String, Integer> seenRef = new HashMap<>(), seenBarcode = new HashMap<>(), seenName = new HashMap<>();
        boolean anyStock = false;
        for (int i = h + 1; i < rows.size(); i++) {
            List<String> raw = rows.get(i);
            if (blank(raw)) continue;
            Row r = new Row();
            r.line = i + 1;
            plan.lines.add(r);

            r.name = text(raw, col.get("name"));
            r.reference = text(raw, col.get("reference"));
            r.barcode = text(raw, col.get("barcode"));
            r.category = text(raw, col.get("category"));
            r.unit = text(raw, col.get("unit"));
            r.description = text(raw, col.get("description"));
            r.purchasePrice = money(r, raw, col.get("purchasePrice"), "Prix d'achat");
            r.sellingPrice = money(r, raw, col.get("sellingPrice"), "Prix de vente");
            r.minimumStock = quantity(r, raw, col.get("minimumStock"), "Stock minimum");
            r.initialStock = quantity(r, raw, col.get("initialStock"), "Stock initial");

            if (r.name == null) r.errors.add("Nom manquant");
            else if (r.name.length() > 180) r.errors.add("Nom trop long (180 caractères au plus)");
            if (r.reference != null && r.reference.length() > 60) r.errors.add("Référence trop longue (60 caractères au plus)");
            if (r.barcode != null) {
                if (SCIENTIFIC.matcher(r.barcode).matches()) {
                    r.errors.add("Code-barres abîmé par Excel (" + r.barcode + ") : mettre la colonne au format Texte et le retaper");
                } else if (r.barcode.length() > 80) {
                    r.errors.add("Code-barres trop long (80 caractères au plus)");
                }
            }
            if (r.description != null && r.description.length() > 2000) r.errors.add("Description trop longue");

            // unite
            boolean unitGiven = r.unit != null;
            Unit unit = r.unit == null ? defaultUnit : unitByKey.get(key(r.unit));
            if (unit == null) {
                r.errors.add("Unité inconnue « " + r.unit + " » (possibles : " + String.join(", ", unitNames()) + ")");
            } else {
                r.unitId = unit.id;
                r.unit = unit.name;
            }

            // categorie
            if (r.category != null) {
                if (r.category.length() > 120) r.errors.add("Catégorie trop longue (120 caractères au plus)");
                else {
                    r.categoryId = categoryByKey.get(key(r.category));
                    if (r.categoryId == null && !opt.createCategories()) {
                        r.errors.add("Catégorie inconnue « " + r.category + " »");
                    }
                }
            }

            // doublons dans le fichier
            dup(r, seenRef, r.reference == null ? null : r.reference.toLowerCase(Locale.ROOT), "même référence");
            dup(r, seenBarcode, r.barcode, "même code-barres");
            if (r.reference == null && r.barcode == null && r.name != null) dup(r, seenName, key(r.name), "même nom");

            // produit deja present ?
            Existing e = null;
            Existing er = r.reference == null ? null : byRef.get(r.reference.toLowerCase(Locale.ROOT));
            Existing eb = r.barcode == null ? null : byBarcode.get(r.barcode);
            if (er != null && eb != null && !er.id.equals(eb.id)) {
                r.errors.add("La référence désigne « " + er.name + " » mais le code-barres désigne « " + eb.name + " »");
            } else if (er != null || eb != null) {
                e = er != null ? er : eb;
            } else if (r.reference == null && r.barcode == null && r.name != null) {
                List<Existing> same = byName.getOrDefault(key(r.name), List.of());
                if (same.size() == 1) e = same.getFirst();
                else if (same.size() > 1) r.errors.add("Plusieurs produits portent déjà ce nom : ajoutez une référence");
            }
            if (e != null) {
                r.productId = e.id;
                if (unit != null && unitGiven && !unit.id.equals(e.baseUnitId)) {
                    r.warnings.add("L'unité d'un produit existant n'est pas modifiée");
                }
            }

            if (r.sellingPrice == null && e == null && r.errors.stream().noneMatch(x -> x.startsWith("Prix de vente"))) {
                r.errors.add("Prix de vente manquant");
            }

            if (!r.errors.isEmpty()) { r.action = Action.ERROR; continue; }
            if (e != null) {
                if (opt.updateExisting()) {
                    r.action = Action.UPDATE;
                } else {
                    r.action = Action.SKIP;
                    r.warnings.add("Déjà présent (« " + e.name + " ») : laissé tel quel");
                }
            }
            if (r.categoryId == null && r.category != null) plan.newCategories.add(r.category.trim());
            if (r.initialStock != null && r.initialStock.signum() > 0 && r.action != Action.SKIP) {
                r.stockApplies = true;
                anyStock = true;
            }
        }
        if (plan.lines.isEmpty()) throw new InvalidRequestException("Le fichier ne contient aucun produit sous la ligne d'en-tête");

        // stock initial : depot et permission
        if (anyStock) {
            if (!user.has("STOCK_ADJUST")) {
                plan.problems.add("La colonne « Stock initial » est remplie mais vous n'avez pas le droit d'ajuster le stock :"
                        + " videz cette colonne ou demandez ce droit.");
            } else if (opt.stockLocationId() == null) {
                plan.problems.add("Choisissez le dépôt qui reçoit le stock initial.");
            } else {
                access.requireDepot(user, opt.stockLocationId());
                Set<UUID> withMovements = new HashSet<>(jdbc.sql(
                                "SELECT DISTINCT product_id FROM stock_movements WHERE store_id = ? AND stock_location_id = ?")
                        .params(user.storeId(), opt.stockLocationId()).query(UUID.class).list());
                for (Row r : plan.lines) {
                    if (r.stockApplies && r.productId != null && withMovements.contains(r.productId)) {
                        r.stockApplies = false;
                        r.warnings.add("Stock initial ignoré : ce produit a déjà du stock dans ce dépôt (faites un inventaire)");
                    }
                }
            }
        }
        return plan;
    }

    // ------------------------------------------------------------------ outils

    private List<String> unitNames() {
        return jdbc.sql("SELECT name FROM units WHERE active ORDER BY name").query(String.class).list();
    }

    private BigDecimal basePurchasePrice(CurrentUser user, UUID productId) {
        return jdbc.sql("SELECT purchase_price FROM product_units WHERE store_id = ? AND product_id = ? AND is_base_unit")
                .params(user.storeId(), productId).query(BigDecimal.class).optional().orElse(BigDecimal.ZERO);
    }

    private static String lineMessage(Row r, String why) {
        return "Ligne " + r.line + " (« " + r.name + " ») : " + why + ". Rien n'a été importé.";
    }

    private static void dup(Row r, Map<String, Integer> seen, String k, String what) {
        if (k == null) return;
        Integer first = seen.putIfAbsent(k, r.line);
        if (first != null) r.errors.add("Même produit que la ligne " + first + " (" + what + ")");
    }

    static String fieldFor(String title) {
        String k = key(title);
        for (var e : COLUMNS.entrySet()) {
            if (e.getKey().equalsIgnoreCase(k)) return e.getKey();
            for (String alias : e.getValue()) if (key(alias).equals(k)) return e.getKey();
        }
        return null;
    }

    /** Cle de comparaison : minuscules, sans accents ni ponctuation ("Prix d'achat" -> "prixdachat"). */
    static String key(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static boolean blank(List<String> row) {
        return row.stream().allMatch(c -> c == null || c.isBlank());
    }

    private static String text(List<String> row, Integer c) {
        if (c == null || c >= row.size() || row.get(c) == null) return null;
        String s = row.get(c).replace('\u00A0', ' ').trim();
        return s.isEmpty() ? null : s;
    }

    private static BigDecimal money(Row r, List<String> raw, Integer c, String label) {
        BigDecimal d = number(r, raw, c, label);
        return d == null ? null : d.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal quantity(Row r, List<String> raw, Integer c, String label) {
        BigDecimal d = number(r, raw, c, label);
        if (d != null && d.scale() > 3) {
            r.errors.add(label + " : 3 décimales au plus");
            return null;
        }
        return d;
    }

    /** "1250", "1 250", "1.250" (milliers), "1250,50", "1 250 FCFA" ; negatif refuse. */
    static BigDecimal number(Row r, List<String> raw, Integer c, String label) {
        String s = text(raw, c);
        if (s == null) return null;
        BigDecimal d = parseNumber(s);
        if (d == null) { r.errors.add(label + " illisible : « " + s + " »"); return null; }
        if (d.signum() < 0) { r.errors.add(label + " négatif"); return null; }
        if (d.compareTo(new BigDecimal("1000000000000")) >= 0) { r.errors.add(label + " trop grand"); return null; }
        return d;
    }

    static BigDecimal parseNumber(String input) {
        String s = input.replaceAll("(?i)\\s*(f\\s*cfa|fcfa|cfa|xof|f)$", "")
                .replace('\u00A0', ' ').replace('\u202F', ' ').trim();
        if (GROUPED.matcher(s).matches()) s = s.replace(".", "").replace(" ", "");
        s = s.replace(" ", "");
        if (s.indexOf(',') >= 0 && s.indexOf('.') >= 0) {
            // le dernier separateur est la virgule decimale, l'autre separe les milliers
            if (s.lastIndexOf(',') > s.lastIndexOf('.')) s = s.replace(".", "").replace(',', '.');
            else s = s.replace(",", "");
        } else if (s.chars().filter(ch -> ch == ',').count() == 1) {
            s = s.replace(',', '.');
        }
        try {
            BigDecimal d = new BigDecimal(s).stripTrailingZeros();
            return d.scale() < 0 ? d.setScale(0) : d;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
