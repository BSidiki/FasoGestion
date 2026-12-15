# FasoGestion : entités et repositories JPA (étape 4)

**Résultat :** les 43 tables du schéma (toutes sauf `document_sequences`) ont une entité JPA et un repository, dans `bf.fasogestion.domain`. Hibernate démarre en `ddl-auto: validate` sur le schéma Flyway V1 à V6, sans aucune migration V7. **45 tests sur 45** passent sur PostgreSQL 16 (13 nouveaux tests JPA, plus les 32 du contrat de l'étape 3).

## 1. Organisation

| Paquet | Entités |
|---|---|
| `domain.org` | `Store`, `StoreLocation`, `StockLocation`, `StoreLocationStockLocation`, `AppUser`, `Role`, `Permission`, `RolePermission`, `UserRole`, `UserStoreLocation` |
| `domain.catalog` | `Unit`, `Category`, `Product`, `ProductUnit`, `ProductPriceHistory` |
| `domain.partner` | `Customer`, `Supplier` |
| `domain.sales` | `Sale`, `SaleItem`, `SalesReturn`, `SalesReturnItem` |
| `domain.purchasing` | `Purchase`, `PurchaseItem`, `GoodsReceipt`, `GoodsReceiptItem` |
| `domain.stock` | `StockBalance`, `StockMovement`, `StockTransfer`, `StockTransferItem`, `InventoryCount`, `InventoryCountItem` |
| `domain.finance` | `Payment`, `PaymentAllocation`, `CashRegister`, `CashSession`, `CashMovement`, `ExpenseCategory`, `Expense` |
| `domain.system` | `SubscriptionPlan`, `Subscription`, `LicenseRecord`, `Backup`, `AuditLog` |
| `domain.common` | Interfaces de base des repositories, `DocumentStatus` |

- `users` s'appelle `AppUser` (évite la confusion avec `CurrentUser` et Spring Security). `licenses` s'appelle `LicenseRecord` (le paquet `license` décrit l'état calculé par `v_license_status`).
- `document_sequences` n'est pas mappée : on n'y touche que par `fn_next_document_number`.
- Les vues (`v_sales_balance`, `v_customer_balance`, etc.) restent lues en SQL (`JdbcClient`), comme `v_license_status`.

## 2. Règles de mapping

| Règle | Comment | Vérifié par |
|---|---|---|
| Le schéma appartient à Flyway | `spring.jpa.hibernate.ddl-auto: validate` | démarrage de chaque test |
| Clés étrangères en identifiants simples | `UUID storeId`, `UUID saleId`, etc., sans `@ManyToOne` | — |
| L'entreprise ne change jamais | `store_id` en `updatable = false` partout | `JpaMappingIT` |
| Colonnes protégées | `insertable = false, updatable = false` et `@Generated` : `status` des documents, `amount_paid`, `validated_*`, `cancelled_*`, `cancellation_reason`, `cost_unit_price_snapshot`, `returned_quantity`, `received_quantity`, `unit_cost_snapshot` | `JpaMappingIT` |
| Colonnes calculées par trigger | `conversion_factor_snapshot` et `base_quantity` : jamais envoyées, relues après chaque INSERT et UPDATE (`@Generated`) | `JpaEntitiesIT` |
| Tables écrites seulement par les fonctions | `stock_balances`, `stock_movements` : `@Immutable`, toutes les colonnes en lecture seule, repository sans `save` | `JpaMappingIT` |
| Référentiels | `units`, `permissions`, `subscription_plans` : `@Immutable` | `JpaMappingIT` |
| Journaux en ajout seulement | `audit_logs` (identifiant IDENTITY), `product_price_history` : `@Immutable` mais `save` permis | `JpaEntitiesIT` |
| Pas d'écrasement | `@DynamicUpdate` : un UPDATE n'envoie que les colonnes modifiées | `JpaEntitiesIT` |
| Valeurs par défaut | littérales (0, true, 'BF', 'OPEN'…) posées aussi côté Java ; `now()` laissé à NULL et posé par la base (`@DynamicInsert`) | `JpaEntitiesIT` |
| Statuts et types | 19 énumérations Java, chacune identique à son `CHECK` | `JpaMappingIT` |

Le test le plus important est `hibernateNEcritQueLesColonnesAutorisees` : pour chaque colonne qu'Hibernate peut envoyer dans un INSERT ou un UPDATE, il vérifie avec `has_column_privilege` que `fasogestion_api` en a le droit. Si quelqu'un ajoute une colonne protégée à une entité sans `insertable = false`, le test échoue au lieu d'une erreur 42501 en production.

## 3. Repositories : toujours par entreprise

Aucun repository n'expose `findById` ni `findAll` sur une table rattachée à une entreprise. Toutes les recherches prennent le `storeId` en premier paramètre, et ce `storeId` vient de `CurrentUser`.

| Interface | Pour | Méthodes |
|---|---|---|
| `ReadOnlyStoreScopedRepository` | stock, mouvements | `findByStoreIdAndId`, `existsByStoreIdAndId`, `findByStoreId` (tri ou page) |
| `StoreScopedRepository` | en-têtes, fiches | + `save`, `saveAndFlush`, `saveAll`, `flush`. Pas de `delete` : V5 ne donne pas ce droit |
| `DraftLineRepository` | lignes de documents, allocations | + `delete` (refusé par la base avec FG006 si le document n'est plus en brouillon) |
| `AppendOnlyStoreScopedRepository` | audit, historique des prix | lecture + `save` |
| `AssociationRepository` | tables de liaison à clé composite | `findById(Key)`, `findByStoreId`, `save`, `delete` |
| `GlobalReferenceRepository` | unités, permissions, formules | `findById`, `findAll(Sort)` |
| `TenantRepository` | `stores` | `findById`, `save` |

Exemple : `SaleCheckoutService` vérifie maintenant l'appartenance de la vente par `sales.existsByStoreIdAndId(user.storeId(), saleId)`.

## 4. Travailler avec les fonctions SQL

```java
@Transactional(timeout = 10)
public Sale encaisser(CurrentUser user, UUID saleId, List<PaymentLine> reglements, UUID session) {
    Sale vente = sales.findByStoreIdAndId(user.storeId(), saleId)
            .orElseThrow(() -> new DocumentNotFoundException("Vente"));
    vente.setNotes("...");                          // modification JPA ordinaire
    sql.checkoutSale(saleId, user.userId(), reglements, session); // flush JPA automatique avant l'appel
    entityManager.refresh(vente);                   // statut, amount_paid : relus
    return vente;
}
```

- **Avant** l'appel, rien à faire : la passerelle flushe JPA (contrat, section 5.4).
- **Après** l'appel, l'entité est périmée : `entityManager.refresh(entité)` ou nouvelle requête. Le stock se relit toujours par `StockBalanceRepository`.
- Une entité oubliée sans refresh ne casse rien : ses colonnes protégées ne sont jamais envoyées et `@DynamicUpdate` n'envoie que ce qui a changé (test `entitePerimeeNonRafraichie_rienNEstEcraseAuCommit`). Elle affiche simplement des valeurs anciennes.

## 5. Ce que les tests ont montré

- **Clés composites :** une ligne de vente de S1 qui pointe vers un produit de SX, ou un vendeur de S1 rattaché à une boutique de SX, est refusée par la base (`DataIntegrityViolationException`). Pas besoin de contrôle Java supplémentaire.
- **Piège évité :** une première version relisait les valeurs par défaut avec `@Generated(writable = true)`. Hibernate 7 renvoyait alors des valeurs périmées dans un UPDATE au COMMIT (constaté : `subtotal` remis à 0 après un encaissement, refusé par `sales_check3`). Les valeurs par défaut sont donc posées côté Java, ou laissées à la base pour `now()`.
- Les colonnes complétées par trigger quand elles sont NULL (`goods_receipt_items.purchase_id` et `unit_cost`, `sales_return_items.sale_id`) restent modifiables : les laisser à NULL, puis faire un refresh pour les lire.

## 6. Tests (13 nouveaux)

| Classe | Nb | Ce qui est vérifié |
|---|---|---|
| `JpaMappingIT` | 5 | Toutes les tables mappées ; aucune colonne envoyée sans droit SQL ; colonnes protégées du contrat jamais écrites ; tables de stock et référentiels `@Immutable` ; énumérations identiques aux `CHECK` |
| `JpaEntitiesIT` | 8 | Brouillon de vente créé par JPA puis relu ; encaissement par la fonction puis refresh (statut, montant payé, coût figé, stock, mouvement) ; entité périmée sans écrasement au COMMIT ; ligne d'une vente validée non modifiable ni supprimable (FG006) ; isolement des entreprises dans les repositories ; clés composites ; achat, confirmation et réception partielle ; journal d'audit |

## 7. Pour l'étape 5
- Les entités n'ont pas d'associations `@ManyToOne`. Les écrans qui affichent un document avec ses lignes, son client et ses produits passeront par des requêtes de projection (DTO), plus simples à garder rapides qu'un graphe d'entités.
- Les mots de passe (`AppUser.passwordHash`) seront gérés par Spring Security.
