package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import bf.fasogestion.db.DocumentType;
import bf.fasogestion.db.PaymentLine;
import bf.fasogestion.db.PaymentMethod;
import bf.fasogestion.db.SqlErrors;
import bf.fasogestion.domain.common.DocumentStatus;
import bf.fasogestion.domain.org.UserStoreLocation;
import bf.fasogestion.domain.org.UserStoreLocationRepository;
import bf.fasogestion.domain.partner.Supplier;
import bf.fasogestion.domain.partner.SupplierRepository;
import bf.fasogestion.domain.purchasing.GoodsReceipt;
import bf.fasogestion.domain.purchasing.GoodsReceiptItem;
import bf.fasogestion.domain.purchasing.GoodsReceiptItemRepository;
import bf.fasogestion.domain.purchasing.GoodsReceiptRepository;
import bf.fasogestion.domain.purchasing.Purchase;
import bf.fasogestion.domain.purchasing.PurchaseItem;
import bf.fasogestion.domain.purchasing.PurchaseItemRepository;
import bf.fasogestion.domain.purchasing.PurchaseRepository;
import bf.fasogestion.domain.purchasing.PurchaseStatus;
import bf.fasogestion.domain.sales.Sale;
import bf.fasogestion.domain.sales.SaleItem;
import bf.fasogestion.domain.sales.SaleItemRepository;
import bf.fasogestion.domain.sales.SaleRepository;
import bf.fasogestion.domain.sales.SaleStatus;
import bf.fasogestion.domain.stock.StockBalance;
import bf.fasogestion.domain.stock.StockBalanceRepository;
import bf.fasogestion.domain.stock.StockMovementRepository;
import bf.fasogestion.domain.stock.StockMovementType;
import bf.fasogestion.domain.system.AuditLog;
import bf.fasogestion.domain.system.AuditLogRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;

/**
 * Etape 4 : les entites JPA respectent les responsabilites des fonctions SQL. Toutes les ecritures se
 * font avec le role applicatif (fasogestion_api), comme en production.
 */
class JpaEntitiesIT extends AbstractIT {

    @PersistenceContext EntityManager em;
    @Autowired SaleRepository sales;
    @Autowired SaleItemRepository saleItems;
    @Autowired StockBalanceRepository balances;
    @Autowired StockMovementRepository movements;
    @Autowired SupplierRepository suppliers;
    @Autowired PurchaseRepository purchases;
    @Autowired PurchaseItemRepository purchaseItems;
    @Autowired GoodsReceiptRepository receipts;
    @Autowired GoodsReceiptItemRepository receiptItems;
    @Autowired UserStoreLocationRepository userLocations;
    @Autowired AuditLogRepository audit;

    private Sale newDraftSale(UUID store, UUID pv, UUID depot) {
        Sale s = Sale.create();
        s.setStoreId(store);
        s.setStoreLocationId(pv);
        s.setStockLocationId(depot);
        s.setCustomerId(C1);
        s.setCreatedBy(ADMIN);
        s.setSaleNumber(sql.nextDocumentNumber(store, DocumentType.SALE));
        return sales.save(s);
    }

    private SaleItem newLine(Sale sale, UUID product, UUID unit, String qty, String price) {
        SaleItem i = SaleItem.create();
        i.setStoreId(sale.getStoreId());
        i.setSaleId(sale.getId());
        i.setProductId(product);
        i.setProductUnitId(unit);
        i.setQuantity(new BigDecimal(qty));
        i.setUnitPrice(new BigDecimal(price));
        i.setLineTotal(new BigDecimal(qty).multiply(new BigDecimal(price)).setScale(2));
        return saleItems.save(i);
    }

    @Test
    void brouillonCreeParJpa_valeursDeLaBaseRelues() {
        tx.executeWithoutResult(st -> {
            Sale s = newDraftSale(S1, PV1, D1);
            SaleItem line = newLine(s, RIZ, RIZ_KG, "3", "1250");
            em.flush();
            // colonnes protegees relues apres l'INSERT (@Generated)
            assertThat(s.getStatus()).isEqualTo(SaleStatus.DRAFT);
            assertThat(s.getAmountPaid()).isEqualByComparingTo("0");
            // valeur par defaut litterale : posee cote Java, identique a la base
            assertThat(s.getDiscountAmount()).isEqualByComparingTo("0");
            // now() : laisse a NULL et pose par la base (@DynamicInsert), visible apres refresh
            assertThat(s.getSaleDate()).isNull();
            em.refresh(s);
            assertThat(s.getSaleDate()).isNotNull();
            assertThat(s.getCreatedAt()).isNotNull();
            // calcules par trigger : jamais envoyes, relus
            assertThat(line.getConversionFactorSnapshot()).isEqualByComparingTo("1");
            assertThat(line.getBaseQuantity()).isEqualByComparingTo("3");
            assertThat(line.getReturnedQuantity()).isEqualByComparingTo("0");
            // modification du brouillon : base_quantity recalculee par le trigger et relue apres l'UPDATE
            line.setQuantity(new BigDecimal("4"));
            line.setLineTotal(new BigDecimal("5000.00"));
            em.flush();
            assertThat(line.getBaseQuantity()).isEqualByComparingTo("4");
            st.setRollbackOnly();
        });
    }

    @Test
    void apresUnAppelDeFonction_lEntiteEstPerimeeJusquAuRefresh() {
        BigDecimal stockAvant = stock(D1, RIZ);
        UUID saleId = tx.execute(st -> {
            Sale s = newDraftSale(S1, PV1, D1);
            SaleItem line = newLine(s, RIZ, RIZ_KG, "2", "1250");
            s.setSubtotal(new BigDecimal("2500"));
            s.setTotalAmount(new BigDecimal("2500"));
            // la passerelle flushe JPA avant l'appel : la fonction voit le brouillon et son total
            BigDecimal reste = sql.checkoutSale(s.getId(), ADMIN,
                    List.of(new PaymentLine(PaymentMethod.CASH, new BigDecimal("1000"), null)), SESS1);
            assertThat(reste).isEqualByComparingTo("1500");

            // l'entite en memoire ne sait rien de la validation
            assertThat(s.getStatus()).isEqualTo(SaleStatus.DRAFT);
            assertThat(s.getAmountPaid()).isEqualByComparingTo("0");
            em.refresh(s);
            em.refresh(line);
            assertThat(s.getStatus()).isEqualTo(SaleStatus.VALIDATED);
            assertThat(s.getAmountPaid()).isEqualByComparingTo("1000");
            assertThat(s.getValidatedBy()).isEqualTo(ADMIN);
            assertThat(line.getCostUnitPriceSnapshot()).isEqualByComparingTo("500");

            // stock en lecture seule, lu par une nouvelle requete
            StockBalance b = balances.findByStoreIdAndStockLocationIdAndProductId(S1, D1, RIZ).orElseThrow();
            assertThat(b.getQuantityOnHand()).isEqualByComparingTo(stockAvant.subtract(new BigDecimal("2")));
            assertThat(movements.findByStoreIdAndSaleItemId(S1, line.getId()))
                    .singleElement()
                    .satisfies(m -> {
                        assertThat(m.getMovementType()).isEqualTo(StockMovementType.SALE_EXIT);
                        assertThat(m.getQuantityDelta()).isEqualByComparingTo("-2");
                    });
            return s.getId();
        });
        assertThat(saleStatus(saleId)).isEqualTo("VALIDATED");
    }

    /**
     * Une entite perimee (non rafraichie apres la fonction) ne reecrit rien au COMMIT : @DynamicUpdate
     * n'envoie que les colonnes modifiees, et les colonnes protegees ne sont jamais envoyees.
     */
    @Test
    void entitePerimeeNonRafraichie_rienNEstEcraseAuCommit() {
        UUID saleId = tx.execute(st -> {
            Sale s = newDraftSale(S1, PV1, D1);
            newLine(s, RIZ, RIZ_KG, "2", "1250");
            s.setSubtotal(new BigDecimal("2500"));
            s.setTotalAmount(new BigDecimal("2500"));
            sql.checkoutSale(s.getId(), ADMIN,
                    List.of(new PaymentLine(PaymentMethod.ORANGE_MONEY, new BigDecimal("2500"), "OM-JPA")), null);
            s.setNotes("note ajoutee apres validation, sans refresh");
            return s.getId();
        });
        var row = jdbc.sql("SELECT status, amount_paid, total_amount, notes FROM sales WHERE id = ?")
                .param(saleId).query().singleRow();
        assertThat(row.get("status")).isEqualTo("VALIDATED");
        assertThat((BigDecimal) row.get("amount_paid")).isEqualByComparingTo("2500");
        assertThat((BigDecimal) row.get("total_amount")).isEqualByComparingTo("2500");
        assertThat(row.get("notes")).isEqualTo("note ajoutee apres validation, sans refresh");
    }

    @Test
    void ligneDUneVenteValidee_modificationRefuseeParLaBase() {
        UUID[] ids = tx.execute(st -> {
            Sale s = newDraftSale(S1, PV1, D1);
            SaleItem line = newLine(s, RIZ, RIZ_KG, "1", "1250");
            s.setSubtotal(new BigDecimal("1250"));
            s.setTotalAmount(new BigDecimal("1250"));
            sql.checkoutSale(s.getId(), ADMIN,
                    List.of(new PaymentLine(PaymentMethod.CASH, new BigDecimal("1250"), null)), SESS1);
            return new UUID[] {s.getId(), line.getId()};
        });
        assertThatThrownBy(() -> tx.executeWithoutResult(st -> {
            SaleItem line = saleItems.findByStoreIdAndId(S1, ids[1]).orElseThrow();
            line.setUnitPrice(new BigDecimal("1"));
            line.setLineTotal(new BigDecimal("1.00"));
            saleItems.saveAndFlush(line);
        })).satisfies(e -> assertThat(SqlErrors.findSqlException(e).orElseThrow().getSQLState()).isEqualTo("FG006"));
        assertThatThrownBy(() -> tx.executeWithoutResult(st ->
                saleItems.delete(saleItems.findByStoreIdAndId(S1, ids[1]).orElseThrow())))
                .satisfies(e -> assertThat(SqlErrors.findSqlException(e).orElseThrow().getSQLState()).isEqualTo("FG006"));
    }

    @Test
    void lesRepositoriesNeVoientQueLEntrepriseDemandee() {
        UUID saleId = tx.execute(st -> newDraftSale(S1, PV1, D1).getId());
        assertThat(sales.findByStoreIdAndId(S1, saleId)).isPresent();
        assertThat(sales.findByStoreIdAndId(SX, saleId)).isEmpty();
        assertThat(sales.existsByStoreIdAndId(SX, saleId)).isFalse();
        assertThat(balances.findByStoreIdAndStockLocationIdAndProductId(SX, D1, RIZ)).isEmpty();
    }

    /** Les cles etrangeres composites (store_id, ...) empechent de melanger deux entreprises. */
    @Test
    void lesClesCompositesRefusentLeMelangeDEntreprises() {
        assertThatThrownBy(() -> tx.executeWithoutResult(st -> {
            Sale s = newDraftSale(S1, PV1, D1);
            newLine(s, Ids.of("SX_riz"), SX_RIZ_KG, "1", "600"); // produit de l'entreprise SX
            saleItems.flush();
        })).isInstanceOf(DataIntegrityViolationException.class);

        assertThatThrownBy(() -> tx.executeWithoutResult(st -> {
            UserStoreLocation l = UserStoreLocation.create();
            l.setStoreId(S1);
            l.setUserId(ADMIN);
            l.setStoreLocationId(SX_PV); // boutique de SX
            userLocations.saveAndFlush(l);
        })).isInstanceOf(DataIntegrityViolationException.class);
    }

    /** Reception : purchase_id et unit_cost laisses a NULL sont completes par le trigger, puis relus. */
    @Test
    void achatEtReception_parJpaEtFonctions() {
        BigDecimal stockAvant = stock(D1, SUCRE);
        tx.executeWithoutResult(st -> {
            Supplier f = Supplier.create();
            f.setStoreId(S1);
            f.setName("Grossiste Sankaryare");
            suppliers.save(f);

            Purchase p = Purchase.create();
            p.setStoreId(S1);
            p.setSupplierId(f.getId());
            p.setCreatedBy(ADMIN);
            p.setPurchaseNumber(sql.nextDocumentNumber(S1, DocumentType.PURCHASE));
            p.setSubtotal(new BigDecimal("7000"));
            p.setTotalAmount(new BigDecimal("7000"));
            purchases.save(p);

            PurchaseItem pi = PurchaseItem.create();
            pi.setStoreId(S1);
            pi.setPurchaseId(p.getId());
            pi.setProductId(SUCRE);
            pi.setProductUnitId(SUCRE_KG);
            pi.setQuantity(new BigDecimal("10"));
            pi.setUnitCost(new BigDecimal("700"));
            pi.setLineTotal(new BigDecimal("7000.00"));
            purchaseItems.save(pi);

            sql.confirmPurchase(p.getId(), ADMIN);
            em.refresh(p);
            assertThat(p.getStatus()).isEqualTo(PurchaseStatus.CONFIRMED);

            GoodsReceipt r = GoodsReceipt.create();
            r.setStoreId(S1);
            r.setPurchaseId(p.getId());
            r.setStockLocationId(D1);
            r.setReceivedBy(ADMIN);
            r.setReceiptNumber(sql.nextDocumentNumber(S1, DocumentType.GOODS_RECEIPT));
            receipts.save(r);

            GoodsReceiptItem ri = GoodsReceiptItem.create();
            ri.setStoreId(S1);
            ri.setGoodsReceiptId(r.getId());
            ri.setPurchaseItemId(pi.getId());
            ri.setQuantityReceived(new BigDecimal("4"));
            receiptItems.save(ri);
            em.flush();
            assertThat(ri.getBaseQuantity()).isEqualByComparingTo("4"); // @Generated : relu a l'INSERT
            em.refresh(ri);                                              // completes par le trigger
            assertThat(ri.getPurchaseId()).isEqualTo(p.getId());
            assertThat(ri.getUnitCost()).isEqualByComparingTo("700");
            assertThat(ri.getBaseQuantity()).isEqualByComparingTo("4");
            assertThat(r.getStatus()).isEqualTo(DocumentStatus.DRAFT);

            sql.validateGoodsReceipt(r.getId(), ADMIN);
            em.refresh(r);
            em.refresh(p);
            em.refresh(pi);
            assertThat(r.getStatus()).isEqualTo(DocumentStatus.VALIDATED);
            assertThat(p.getStatus()).isEqualTo(PurchaseStatus.PARTIALLY_RECEIVED);
            assertThat(pi.getReceivedQuantity()).isEqualByComparingTo("4");
        });
        assertThat(stock(D1, SUCRE)).isEqualByComparingTo(stockAvant.add(new BigDecimal("4")));
    }

    @Test
    void journalDAudit_ajoutSeulementAvecIdentite() {
        Long id = tx.execute(st -> {
            AuditLog a = AuditLog.create();
            a.setStoreId(S1);
            a.setUserId(ADMIN);
            a.setEntityName("sales");
            a.setEntityId("test-jpa");
            a.setAction("EXPORT");
            a.setNewValues("{\"format\": \"csv\"}");
            audit.save(a);
            em.flush();
            assertThat(a.getId()).isNotNull(); // IDENTITY
            return a.getId();
        });
        assertThat(audit.findByStoreIdAndEntityNameAndEntityIdOrderByOccurredAtAsc(S1, "sales", "test-jpa"))
                .singleElement().satisfies(a -> {
                    assertThat(a.getId()).isEqualTo(id);
                    assertThat(a.getOccurredAt()).isNotNull(); // now() pose par la base
                    assertThat(a.getNewValues()).contains("csv");
                });
    }
}
