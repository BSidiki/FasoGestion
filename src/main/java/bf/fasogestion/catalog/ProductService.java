package bf.fasogestion.catalog;

import static bf.fasogestion.catalog.CatalogDtos.*;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.BusinessRuleException;
import bf.fasogestion.db.FgError;
import bf.fasogestion.domain.catalog.Category;
import bf.fasogestion.domain.catalog.CategoryRepository;
import bf.fasogestion.domain.catalog.Product;
import bf.fasogestion.domain.catalog.ProductPriceHistory;
import bf.fasogestion.domain.catalog.ProductPriceHistoryRepository;
import bf.fasogestion.domain.catalog.ProductRepository;
import bf.fasogestion.domain.catalog.ProductUnit;
import bf.fasogestion.domain.catalog.ProductUnitRepository;
import bf.fasogestion.domain.catalog.Unit;
import bf.fasogestion.domain.catalog.UnitRepository;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Sort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Catalogue : produits, conditionnements, prix, categories. Ecritures JPA ordinaires (aucune colonne
 * protegee) ; la base controle la licence (FG011), la coherence de l'unite de base (FG004) et les
 * cycles de categories (FG010). Chaque changement de prix est historise.
 */
@Service
public class ProductService {

    private final ProductRepository products;
    private final ProductUnitRepository packagings;
    private final ProductPriceHistoryRepository priceHistory;
    private final CategoryRepository categories;
    private final UnitRepository units;
    private final JdbcClient jdbc;

    public ProductService(ProductRepository products, ProductUnitRepository packagings,
                          ProductPriceHistoryRepository priceHistory, CategoryRepository categories,
                          UnitRepository units, JdbcClient jdbc) {
        this.products = products;
        this.packagings = packagings;
        this.priceHistory = priceHistory;
        this.categories = categories;
        this.units = units;
        this.jdbc = jdbc;
    }

    // ------------------------------------------------------------------ lectures

    @Transactional(readOnly = true)
    public PageResult<ProductSummary> list(CurrentUser user, String q, Boolean active, int page, int size) {
        String like = q == null || q.isBlank() ? null : "%" + q.trim().toLowerCase() + "%";
        String where = "\n" + """
                 WHERE p.store_id = :store
                   AND (CAST(:like AS text) IS NULL OR lower(p.name) LIKE :like OR lower(p.reference) LIKE :like
                        OR p.barcode = :q)
                   AND (CAST(:active AS boolean) IS NULL OR p.active = :active)""";
        long total = jdbc.sql("SELECT count(*) FROM products p" + where)
                .param("store", user.storeId()).param("like", like).param("q", q == null ? null : q.trim())
                .param("active", active).query(Long.class).single();
        List<ProductSummary> items = jdbc.sql("""
                SELECT p.id, p.name, p.reference, p.barcode, p.category_id, u.symbol, pu.selling_price,
                       COALESCE((SELECT sum(sb.quantity_on_hand) FROM stock_balances sb WHERE sb.product_id = p.id), 0) AS qty,
                       p.minimum_stock, p.active
                  FROM products p
                  JOIN units u ON u.id = p.base_unit_id
                  LEFT JOIN product_units pu ON pu.product_id = p.id AND pu.is_base_unit
                """ + where + " ORDER BY lower(p.name), p.id LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("like", like).param("q", q == null ? null : q.trim())
                .param("active", active).param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> new ProductSummary(rs.getObject(1, UUID.class), rs.getString(2), rs.getString(3),
                        rs.getString(4), rs.getObject(5, UUID.class), rs.getString(6), rs.getBigDecimal(7),
                        rs.getBigDecimal(8), rs.getBigDecimal(9), rs.getBoolean(10)))
                .list();
        return PageResult.of(items, page, size, total);
    }

    @Transactional(readOnly = true)
    public ProductView get(CurrentUser user, UUID productId) {
        return view(user, find(user, productId));
    }

    /** Lecture du code-barres a la caisse. */
    @Transactional(readOnly = true)
    public ProductView byBarcode(CurrentUser user, String barcode) {
        Product p = products.findByStoreIdAndBarcode(user.storeId(), barcode)
                .orElseThrow(() -> new DocumentNotFoundException("Produit"));
        return view(user, p);
    }

    @Transactional(readOnly = true)
    public List<PriceChange> priceHistory(CurrentUser user, UUID productId, UUID packagingId) {
        findPackaging(user, productId, packagingId);
        return jdbc.sql("""
                SELECT effective_at, purchase_price, selling_price, changed_by FROM product_price_history
                 WHERE store_id = ? AND product_unit_id = ? ORDER BY effective_at DESC, id""")
                .params(user.storeId(), packagingId)
                .query((rs, i) -> new PriceChange(rs.getObject(1, java.time.OffsetDateTime.class),
                        rs.getBigDecimal(2), rs.getBigDecimal(3), rs.getObject(4, UUID.class)))
                .list();
    }

    // ------------------------------------------------------------------ ecritures

    @Transactional(timeout = 10)
    public ProductView create(CurrentUser user, CreateProduct req) {
        return view(user, insert(user, req));
    }

    /** Creation sans relecture de la fiche (utilisee aussi par l'import de fichier). Transaction en cours. */
    public Product insert(CurrentUser user, CreateProduct req) {
        requireCategory(user, req.categoryId());
        Unit base = requireUnit(req.baseUnitId());
        Product p = Product.create();
        p.setStoreId(user.storeId());
        p.setName(req.name().trim());
        p.setReference(blankToNull(req.reference()));
        p.setBarcode(blankToNull(req.barcode()));
        p.setDescription(req.description());
        p.setCategoryId(req.categoryId());
        p.setBaseUnitId(base.getId());
        if (req.minimumStock() != null) p.setMinimumStock(req.minimumStock());
        if (req.trackStock() != null) p.setTrackStock(req.trackStock());
        products.saveAndFlush(p);

        addPackaging(user, p, base.getId(), BigDecimal.ONE, true, req.purchasePrice(), req.sellingPrice());
        if (req.packagings() != null) {
            for (NewPackaging np : req.packagings()) {
                if (np.unitId().equals(base.getId())) {
                    throw new InvalidRequestException("Le conditionnement de base est deja cree avec le produit");
                }
                addPackaging(user, p, requireUnit(np.unitId()).getId(), np.conversionFactor(), false,
                        np.purchasePrice(), np.sellingPrice());
            }
        }
        packagings.flush();
        return p;
    }

    /**
     * Mise a jour par l'import : seuls les champs non nuls changent ; les prix concernent le
     * conditionnement de base et sont historises s'ils changent.
     */
    public void importUpdate(CurrentUser user, UUID productId, String name, String reference, String barcode,
                      UUID categoryId, String description, BigDecimal minimumStock,
                      BigDecimal purchasePrice, BigDecimal sellingPrice) {
        Product p = find(user, productId);
        if (name != null) p.setName(name.trim());
        if (reference != null) p.setReference(blankToNull(reference));
        if (barcode != null) p.setBarcode(blankToNull(barcode));
        if (categoryId != null) p.setCategoryId(categoryId);
        if (description != null) p.setDescription(description);
        if (minimumStock != null) p.setMinimumStock(minimumStock);
        products.flush();
        if (purchasePrice == null && sellingPrice == null) return;
        ProductUnit pu = packagings.findByStoreIdAndProductId(user.storeId(), productId).stream()
                .filter(ProductUnit::getIsBaseUnit).findFirst()
                .orElseThrow(() -> new IllegalStateException("Produit sans conditionnement de base"));
        BigDecimal pp = purchasePrice != null ? purchasePrice : pu.getPurchasePrice();
        BigDecimal sp = sellingPrice != null ? sellingPrice : pu.getSellingPrice();
        if (pu.getPurchasePrice().compareTo(pp) != 0 || pu.getSellingPrice().compareTo(sp) != 0) {
            pu.setPurchasePrice(pp);
            pu.setSellingPrice(sp);
            history(user, pu);
            packagings.flush();
        }
    }

    /** Creation d'une categorie sans relecture (import). */
    public UUID insertCategory(CurrentUser user, String name) {
        Category c = Category.create();
        c.setStoreId(user.storeId());
        c.setName(name.trim());
        categories.saveAndFlush(c);
        return c.getId();
    }

    @Transactional(timeout = 10)
    public ProductView update(CurrentUser user, UUID productId, UpdateProduct req) {
        Product p = find(user, productId);
        requireCategory(user, req.categoryId());
        if (p.getTrackStock() && !req.trackStock() && hasStock(productId)) {
            throw new BusinessRuleException(FgError.FG006,
                    "Produit avec du stock : le suivi de stock ne peut pas etre desactive", null, null);
        }
        p.setName(req.name().trim());
        p.setReference(blankToNull(req.reference()));
        p.setBarcode(blankToNull(req.barcode()));
        p.setDescription(req.description());
        p.setCategoryId(req.categoryId());
        p.setMinimumStock(req.minimumStock());
        p.setTrackStock(req.trackStock());
        p.setActive(req.active());
        products.flush();
        return view(user, p);
    }

    @Transactional(timeout = 10)
    public ProductView addPackaging(CurrentUser user, UUID productId, NewPackaging req) {
        Product p = find(user, productId);
        if (req.unitId().equals(p.getBaseUnitId())) {
            throw new InvalidRequestException("Ce produit a deja son conditionnement de base");
        }
        addPackaging(user, p, requireUnit(req.unitId()).getId(), req.conversionFactor(), false,
                req.purchasePrice(), req.sellingPrice());
        packagings.flush();
        return view(user, p);
    }

    @Transactional(timeout = 10)
    public ProductView updatePackaging(CurrentUser user, UUID productId, UUID packagingId, UpdatePackaging req) {
        Product p = find(user, productId);
        ProductUnit pu = findPackaging(user, productId, packagingId);
        if (pu.getIsBaseUnit() && !req.active()) {
            throw new InvalidRequestException("Le conditionnement de base ne peut pas etre desactive : desactiver le produit");
        }
        boolean priceChanged = pu.getPurchasePrice().compareTo(req.purchasePrice()) != 0
                || pu.getSellingPrice().compareTo(req.sellingPrice()) != 0;
        pu.setPurchasePrice(req.purchasePrice());
        pu.setSellingPrice(req.sellingPrice());
        pu.setActive(req.active());
        if (priceChanged) history(user, pu);
        packagings.flush();
        return view(user, p);
    }

    // ------------------------------------------------------------------ categories et unites

    @Transactional(readOnly = true)
    public List<CategoryView> categories(CurrentUser user) {
        return categories.findByStoreId(user.storeId(), Sort.by("name")).stream()
                .map(c -> new CategoryView(c.getId(), c.getParentId(), c.getCode(), c.getName(), c.getActive()))
                .toList();
    }

    @Transactional(timeout = 10)
    public CategoryView createCategory(CurrentUser user, CreateCategory req) {
        requireCategory(user, req.parentId());
        Category c = Category.create();
        c.setStoreId(user.storeId());
        c.setName(req.name().trim());
        c.setCode(blankToNull(req.code()));
        c.setParentId(req.parentId());
        c.setDescription(req.description());
        categories.saveAndFlush(c);
        return new CategoryView(c.getId(), c.getParentId(), c.getCode(), c.getName(), c.getActive());
    }

    @Transactional(readOnly = true)
    public List<UnitView> units() {
        return units.findAll(Sort.by("code")).stream().filter(Unit::getActive)
                .map(u -> new UnitView(u.getId(), u.getCode(), u.getName(), u.getSymbol())).toList();
    }

    // ------------------------------------------------------------------ interne

    private void addPackaging(CurrentUser user, Product p, UUID unitId, BigDecimal factor, boolean base,
                              BigDecimal purchase, BigDecimal selling) {
        ProductUnit pu = ProductUnit.create();
        pu.setStoreId(user.storeId());
        pu.setProductId(p.getId());
        pu.setUnitId(unitId);
        pu.setConversionFactor(factor);
        pu.setIsBaseUnit(base);
        pu.setPurchasePrice(purchase);
        pu.setSellingPrice(selling);
        packagings.save(pu);
        history(user, pu);
    }

    private void history(CurrentUser user, ProductUnit pu) {
        packagings.flush();   // la ligne d'historique reference le conditionnement (cle composite)
        ProductPriceHistory h = ProductPriceHistory.create();
        h.setStoreId(user.storeId());
        h.setProductUnitId(pu.getId());
        h.setPurchasePrice(pu.getPurchasePrice());
        h.setSellingPrice(pu.getSellingPrice());
        h.setChangedBy(user.userId());
        priceHistory.save(h);
    }

    private Product find(CurrentUser user, UUID productId) {
        return products.findByStoreIdAndId(user.storeId(), productId)
                .orElseThrow(() -> new DocumentNotFoundException("Produit"));
    }

    private ProductUnit findPackaging(CurrentUser user, UUID productId, UUID packagingId) {
        return packagings.findByStoreIdAndId(user.storeId(), packagingId)
                .filter(pu -> pu.getProductId().equals(productId))
                .orElseThrow(() -> new DocumentNotFoundException("Conditionnement"));
    }

    private void requireCategory(CurrentUser user, UUID categoryId) {
        if (categoryId != null && !categories.existsByStoreIdAndId(user.storeId(), categoryId)) {
            throw new InvalidRequestException("Categorie inconnue");
        }
    }

    private Unit requireUnit(UUID unitId) {
        return units.findById(unitId).filter(Unit::getActive)
                .orElseThrow(() -> new InvalidRequestException("Unite inconnue ou inactive"));
    }

    private boolean hasStock(UUID productId) {
        return jdbc.sql("SELECT EXISTS (SELECT 1 FROM stock_balances WHERE product_id = ? AND quantity_on_hand <> 0)")
                .param(productId).query(Boolean.class).single();
    }

    private ProductView view(CurrentUser user, Product p) {
        Map<UUID, Unit> unitById = units.findAll(Sort.unsorted()).stream()
                .collect(Collectors.toMap(Unit::getId, Function.identity()));
        List<PackagingView> pv = new ArrayList<>();
        for (ProductUnit pu : packagings.findByStoreIdAndProductId(user.storeId(), p.getId())) {
            Unit u = unitById.get(pu.getUnitId());
            pv.add(new PackagingView(pu.getId(), pu.getUnitId(), u.getCode(), u.getSymbol(), pu.getConversionFactor(),
                    pu.getIsBaseUnit(), pu.getPurchasePrice(), pu.getSellingPrice(), pu.getActive()));
        }
        pv.sort((a, b) -> a.baseUnit() != b.baseUnit() ? (a.baseUnit() ? -1 : 1)
                : a.conversionFactor().compareTo(b.conversionFactor()));
        BigDecimal qty = jdbc.sql("SELECT COALESCE(sum(quantity_on_hand), 0) FROM stock_balances WHERE store_id = ? AND product_id = ?")
                .params(user.storeId(), p.getId()).query(BigDecimal.class).single();
        return new ProductView(p.getId(), p.getName(), p.getReference(), p.getBarcode(), p.getDescription(),
                p.getCategoryId(), p.getBaseUnitId(), p.getMinimumStock(), p.getTrackStock(), p.getActive(), qty, pv);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

}
