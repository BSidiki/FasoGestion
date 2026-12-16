# FasoGestion : contrat entre Spring Boot et PostgreSQL (étape 3)

**Résultat :** le squelette Spring Boot 4.2 (Java 21) appelle les fonctions SQL de V4 à V6 à travers une passerelle unique, traduit FG001 à FG011 en erreurs métier et en réponses HTTP, et respecte les règles de transaction du pack. **32 tests sur 32** passent sur PostgreSQL 16.15 : 31 tests d'intégration sur une vraie base (Flyway applique V1 à V6 avec le compte propriétaire, l'application se connecte avec le rôle applicatif) et 1 test unitaire.

**Aucune migration V7 n'est nécessaire.** V1 à V6 sont copiées telles quelles, et un test vérifie leur somme SHA-256 contre le pack figé.

---

## 1. Comptes PostgreSQL

| Compte | Type | Utilisé par | Droits |
|---|---|---|---|
| `fasogestion_owner` | LOGIN, ni superutilisateur ni CREATEROLE | Flyway uniquement (`spring.flyway.user`) | Propriétaire de la base et du schéma |
| `fasogestion_app` | NOLOGIN (rôle de groupe) | Personne directement | Droits définis par V5 et V6 |
| `fasogestion_api` | LOGIN, membre de `fasogestion_app` | Spring Boot (`spring.datasource.username`) | Ceux de `fasogestion_app`, **propriétaire de rien** |

- Les trois rôles sont créés à l'avance par l'administrateur avec `docs/install_roles.sql`. Ainsi le propriétaire n'a pas besoin de `CREATEROLE` : le bloc `DO` de V5 voit que `fasogestion_app` existe déjà.
- Si `fasogestion_api` devenait propriétaire d'une table, les restrictions de V5 ne s'appliqueraient plus. Un test le vérifie à chaque campagne.
- Flyway : `validate-on-migrate: true`, `clean-disabled: true`, pas de `baseline-on-migrate`. Une base réelle qui aurait appliqué une ancienne version recevra une migration corrective, jamais une réécriture de l'historique.

## 2. Paramètres de session (posés par Hikari à chaque connexion)

| Paramètre | Valeur | Pourquoi |
|---|---|---|
| `lock_timeout` | 5 s | Un poste n'attend jamais plus de 5 s un verrou (numérotation, stock, fiche client). Au-delà : erreur 55P03, réponse 503 « réessayer ». |
| `statement_timeout` | 30 s | Aucune requête applicative ne bloque un poste. Un rapport long peut faire `SET LOCAL statement_timeout` dans sa propre transaction. |
| `idle_in_transaction_session_timeout` | 30 s | Une transaction oubliée ouverte (bogue, débogueur) est tuée, ce qui **libère le verrou de numérotation**. |
| `TimeZone` | `Africa/Ouagadougou` | `current_date` fixe l'année du numéro de document (`V-2026-000123`). |
| `spring.transaction.default-timeout` | 15 s | Plafond côté Spring. Les services d'encaissement utilisent `timeout = 10`. |
| `spring.jpa.open-in-view` | `false` | Aucune session ni connexion n'est gardée pendant le rendu HTTP. |

`install_roles.sql` pose aussi `lock_timeout` et `idle_in_transaction_session_timeout` sur le rôle (`ALTER ROLE`), en double sécurité.

## 3. Les fonctions SQL et leur méthode Java

Toutes les opérations qui touchent au stock ou à l'argent passent par `bf.fasogestion.db.FasoGestionSql`. Le code n'écrit jamais dans `stock_balances`, `stock_movements`, `document_sequences`, ni dans les colonnes de statut, de validation, de coût figé ou `amount_paid` (la base le refuse de toute façon : erreur 42501).

| Fonction SQL | Méthode Java | Licence exigée | Erreurs possibles |
|---|---|---|---|
| `fn_next_document_number` | `nextDocumentNumber(store, DocumentType)` | – | 55P03 |
| `fn_validate_sale` | `validateSale(sale, user)` | Active ou grâce | FG001, FG002, FG004, FG005, FG007\*, FG008\*, FG011 |
| `fn_checkout_sale` | `checkoutSale(sale, user, List<PaymentLine>, cashSession)` → reste à payer | Active ou grâce | idem + FG003 |
| `fn_record_payment` | `recordPayment(PaymentRequest)` → id du paiement | Toujours | FG002, FG003, FG004, FG007\* |
| `UPDATE payments SET status='CANCELLED'` | `cancelPayment(store, payment, note)` | Toujours | FG002, FG003, FG004 |
| `fn_cancel_sale` | `cancelSale(sale, user, motif, cancelPayments)` | Toujours | FG002, FG004, FG005 |
| `INSERT INTO payment_allocations` (V8) | `allocatePayment(store, payment, sale, purchase, montant)` | Toujours | FG002, FG003, FG004 |
| `fn_open_cash_session` (V8) | `openCashSession(caisse, user, fond)` → id de la session | Toujours | FG002, FG004, FG005 |
| `fn_close_cash_session` (V8) | `closeCashSession(session, user, compté)` → écart | Toujours | FG002, FG004, FG005 |
| `fn_record_expense` (V8) | `recordExpense(...)` → id de la dépense | Toujours | FG002, FG004, FG005 |
| `fn_cancel_expense` (V8) | `cancelExpense(dépense, user, motif)` | Toujours | FG002, FG004, FG005 |
| `fn_validate_sales_return` | `validateSalesReturn(retour, user)` | Toujours | FG002, FG003, FG004, FG005 |
| `fn_confirm_purchase` | `confirmPurchase(achat, user)` | Active ou grâce | FG002, FG004, FG005, FG011 |
| `fn_cancel_purchase` | `cancelPurchase(achat, user)` | Toujours | FG002, FG005 |
| `fn_validate_goods_receipt` | `validateGoodsReceipt(réception, user)` | Active ou grâce | FG002, FG003, FG005, FG011 |
| `fn_validate_stock_transfer` | `validateStockTransfer(transfert, user)` | Active ou grâce | FG001, FG002, FG004, FG005, FG011 |
| `fn_validate_inventory_count` | `validateInventoryCount(inventaire, user)` | Toujours | FG002, FG005 |
| `fn_cancel_draft_document` | `cancelDraftDocument(DraftDocumentType, id, user)` | Toujours | FG002, FG005 |
| `fn_stock_initial` | `stockInitial(store, dépôt, produit, qté, coût, user)` | Toujours | FG002, FG004, FG005 |
| `fn_record_loss` | `recordLoss(store, dépôt, produit, qté, user, motif)` | Toujours | FG001, FG005 |
| `fn_customer_outstanding` | `customerOutstanding(client)` | – | – |
| `v_license_status` | `LicenseService.status(store)` | – | – |

\* contrôle différé, voir la section 5.3.

**Règles d'appel**
- `p_user` vient toujours de l'utilisateur authentifié (`CurrentUser`), jamais du corps de la requête. La base vérifie que l'utilisateur appartient à l'entreprise et a accès à la boutique, mais pas qu'il est authentifié.
- Avant d'appeler une fonction, le service vérifie que le document appartient à l'entreprise de l'utilisateur. Sinon : 404, sans distinguer « inexistant » de « autre entreprise ».
- Montants et quantités en `BigDecimal`, jamais en `double`. Les règlements sont envoyés à `fn_checkout_sale` en JSON (`?::jsonb`), construit par la passerelle.
- Préfixes de numérotation proposés : vente `V`, achat `A`, réception `BR`, retour client `RC`, transfert `TR`, inventaire `INV`, dépense `DEP`. Les paiements (`P`) sont numérotés par `fn_record_payment` elle-même. Les préfixes peuvent changer librement avant la mise en production.

## 4. Codes d'erreur : SQLSTATE → exception → HTTP

`FgSqlExceptionTranslator` (branché sur le `JdbcTemplate`) et `SqlErrors` (qui parcourt toute la chaîne des causes) produisent :

| SQLSTATE | Exception Java | HTTP | Titre affiché |
|---|---|---|---|
| FG001 | `BusinessRuleException` | 409 | Stock insuffisant |
| FG002 | `BusinessRuleException` | 409 | Statut du document incompatible |
| FG003 | `BusinessRuleException` | 422 | Quantité ou montant dépassé |
| FG004 | `BusinessRuleException` | 422 | Rattachement incorrect |
| FG005 | `BusinessRuleException` | 422 | Document vide ou incohérent |
| FG006 | `BusinessRuleException` | 409 | Modification interdite |
| FG007 | `BusinessRuleException` | 422 | Client obligatoire pour une vente à crédit |
| FG008 | `BusinessRuleException` | 422 | Plafond de crédit dépassé |
| FG009 | `BusinessRuleException` | 403 | Limite de l'abonnement atteinte |
| FG010 | `BusinessRuleException` | 422 | Catégorie invalide |
| FG011 | `BusinessRuleException` (+ `hint`) | 403 | Licence expirée ou absente |
| 40001, 40P01, 55P03, 57014 | `TransientDatabaseException` | 503 + `Retry-After: 1` | Base occupée (`retryable: true`) |
| 23505 | `DuplicateKeyException` | 409 | Doublon |
| autres 23xxx | `DataIntegrityViolationException` | 422 | Données incohérentes |
| 42501, 42883… | `DataAccessException` | 500 (journalisé) | Erreur technique : c'est un bogue de l'application |

La logique : **409** quand l'état actuel empêche l'opération (le même envoi pourrait réussir plus tard ou ailleurs), **422** quand la demande elle-même est incorrecte, **403** quand la licence ou la formule bloque. Le tableau est dans l'énumération `FgError`. Un test vérifie que chaque `ERRCODE = 'FGxxx'` présent dans les migrations y figure : un futur FG012 en V7 fera échouer les tests tant qu'il n'est pas ajouté.

**Format de réponse** (RFC 9457, `application/problem+json`) :

```json
{
  "type": "urn:fasogestion:error:FG001",
  "title": "Stock insuffisant",
  "status": 409,
  "detail": "La quantité demandée dépasse le stock disponible dans ce dépôt.",
  "code": "FG001",
  "retryable": false,
  "dbMessage": "Stock insuffisant pour le produit … (disponible 4, demande 6)"
}
```

Angular s'appuie sur `code`, jamais sur le texte. `dbMessage` est le message brut de la base (sans accents, il peut contenir des identifiants) : utile au support, à ne pas afficher tel quel. Pour FG011, `hint` dit quoi faire et l'interface peut renvoyer vers l'écran « Ma licence ».

## 5. Transactions Spring

### 5.1 Une opération métier = une transaction courte
- La transaction appartient au **service** (`@Transactional(timeout = 10)`). La passerelle est en `Propagation.MANDATORY` : un appel hors transaction lève `IllegalTransactionStateException` (testé).
- **Interdit dans une transaction** : appel réseau (SMS, Orange Money, serveur de licences), impression du ticket, attente d'une saisie. L'impression se fait **après** le retour du service, donc après le COMMIT.
- Le gestionnaire est `JpaTransactionManager` (testé) : JPA et `JdbcTemplate` partagent la même connexion et la même transaction.

### 5.2 Verrou de numérotation
`fn_next_document_number` verrouille la ligne `(entreprise, type, année)` de `document_sequences` **jusqu'au COMMIT**. Conséquences vérifiées par les tests :
- un second poste qui demande un numéro du même type attend le COMMIT du premier, puis reçoit le numéro suivant ;
- un ROLLBACK rend le numéro : pas de trou ;
- si l'attente dépasse `lock_timeout`, l'erreur 55P03 devient `TransientDatabaseException` (503).

`fn_record_payment` prend aussi ce verrou (type `PAYMENT`). Tous les encaissements d'une entreprise passent donc l'un après l'autre sur ce point, d'où l'importance de transactions courtes. Le test de volume du pack donne 636 encaissements par seconde avec 8 postes, ce qui laisse une large marge.

### 5.3 Contraintes différées (FG007, FG008)
Le crédit sans client (FG007) et le plafond de crédit (FG008) sont contrôlés **au COMMIT**, pour qu'un acompte enregistré après la validation compte. Sans précaution, l'erreur apparaîtrait pendant le commit de Spring, enveloppée dans une `JpaSystemException` (constaté par un test).

**Règle du contrat :** au premier appel dans une transaction, la passerelle inscrit une synchronisation `beforeCommit` qui exécute `entityManager.flush()` puis `SET CONSTRAINTS ALL IMMEDIATE`. Les contrôles différés s'exécutent donc juste avant le COMMIT, toujours dans la transaction, et remontent comme une `BusinessRuleException` ordinaire. Spring annule alors tout : la vente reste en brouillon, le stock et la caisse ne bougent pas (testé). Si le crochet est retiré, le test correspondant échoue : il est donc bien nécessaire.

Filet de sécurité : si une contrainte différée échoue quand même au COMMIT (code qui contournerait la passerelle), le gestionnaire d'erreurs HTTP retrouve FGxxx dans la chaîne des causes et renvoie la bonne réponse (testé).

### 5.4 JPA (réalisé à l'étape 4, voir [ETAPE4_JPA.md](ETAPE4_JPA.md))
- **Avant** chaque appel de fonction, la passerelle fait `entityManager.flush()`. Sinon, un brouillon créé par JPA dans la même transaction serait invisible pour `fn_validate_sale`.
- **Après** un appel, les entités chargées (statut, `amount_paid`, `returned_quantity`, stock) sont périmées : `entityManager.refresh(...)` ou nouvelle requête.
- Les colonnes que l'application ne peut pas écrire doivent être mappées `@Column(insertable = false, updatable = false)` : `status`, `amount_paid`, `validated_at`, `validated_by`, `cancelled_*`, `cost_unit_price_snapshot`, `returned_quantity`, `received_quantity`, `unit_cost_snapshot`. Sinon Hibernate les inclut dans ses INSERT et UPDATE, et la base répond 42501.
- `conversion_factor_snapshot` et `base_quantity` sont calculés par trigger : ne pas les envoyer, et les relire (`@Generated`).
- `stock_balances` et `stock_movements` : entités en lecture seule (`@Immutable`).
- `spring.jpa.hibernate.ddl-auto: validate` à l'étape 4 : le schéma appartient à Flyway.

### 5.5 Erreurs passagères et nouvelle tentative
- L'ordre de verrouillage des fonctions évite les interblocages (C3 du pack : 80 ventes croisées sans interblocage). Il n'y a donc **pas de nouvelle tentative automatique côté serveur**.
- Une erreur passagère renvoie 503 avec `retryable: true`. Angular peut relancer une fois.
- Relancer un encaissement ne crée pas de doublon : si le premier a été validé (réponse perdue), le second reçoit FG002 (409). L'interface relit alors la vente au lieu d'afficher une erreur.

## 6. Licence (`v_license_status`)
- `GET /api/license` renvoie l'état (`ACTIVE`, `GRACE`, `EXPIRED`, `NONE`), l'échéance, la durée de grâce, la date de début des restrictions, la formule et ses quotas. Il ajoute `canSell` et `canManageUsersAndLocations` pour griser les boutons.
- Cet écran reste accessible avec une licence expirée (testé).
- **La base reste l'autorité.** `LicenseState` sert seulement à l'affichage. Une opération refusée par la base renvoie FG011 (403), même si l'interface l'avait autorisée.
- L'authenticité de la licence (signature de `licenses`) reste vérifiée par l'application, qui met ensuite à jour `subscriptions` (à faire à l'étape 5).

## 7. Tests (32 sur 32)

| Classe | Nb | Ce qui est vérifié |
|---|---|---|
| `MigrationContractIT` | 7 | V1 à V6 appliquées par `fasogestion_owner` ; fichiers identiques au pack figé ; les 11 codes FG connus de l'application ; `fasogestion_api` non propriétaire et sans privilège ; écriture directe du stock et appel de `fn_stock_apply` refusés (42501) ; paramètres de session ; `SET CONSTRAINTS` permis |
| `ErrorTranslationIT` | 12 | FG001 à FG011, chacun provoqué pour de vrai, avec le statut HTTP et le corps JSON ; vente d'une autre entreprise → 404 |
| `TransactionContractIT` | 10 | Gestionnaire JPA ; refus hors transaction ; échec au 2e règlement → rien n'est écrit ; exemple 25 000 / 10 000 / 5 000 ; annulation avec paiements ; FG007 avant le COMMIT, et filet de sécurité au COMMIT ; verrou de numérotation tenu jusqu'au COMMIT, sans trou ; `lock_timeout` → 55P03 ; deux caisses simultanées → une seule passe, l'autre reçoit FG001 |
| `LicenseIT` | 2 | Licence active ; licence révoquée toujours consultable |
| `FgErrorTest` | 1 | Tableau SQLSTATE → HTTP (sans base) |

Lancement : `mvn verify` (voir le README pour les variables de connexion).

## 8. Ce qui reste à décider ou à faire
- ~~**Identité :** en-têtes provisoires `X-FG-User` et `X-FG-Store`.~~ Fait à l'étape 5 : Spring Security et jeton de connexion, voir [ETAPE5_API.md](ETAPE5_API.md).
- **V7 (étape 5) :** en-têtes des documents figés hors brouillon (FG006), sans nouveau code d'erreur.
- **V8 (étape 5, suite) :** dette client après retour et acomptes, dettes fournisseurs, caisse et dépenses par fonctions SQL, sans nouveau code d'erreur. Voir [ETAPE5_SUITE_API.md](ETAPE5_SUITE_API.md).
- **Option V7, non nécessaire aujourd'hui :** FG005 couvre aussi « document introuvable », et FG004 couvre aussi « utilisateur non autorisé sur cette boutique ». Le service vérifie déjà l'existence (404) et Spring Security vérifiera l'accès à la boutique (403) avant l'appel, donc la base ne sert que de dernier rempart. Si l'on veut des codes distincts côté base, une V7 pourrait introduire FG012 (introuvable) et FG013 (accès refusé).
