# FasoGestion : services métier et API REST (étape 5)

**Résultat :** l'API couvre les produits, les achats, les réceptions, le stock et les ventes. Spring Security remplace l'identité provisoire (en-têtes `X-FG-User` / `X-FG-Store`, qui ne sont plus lus). Une migration **V7** fige l'en-tête des documents validés. **67 tests sur 67** passent sur PostgreSQL 16 (22 nouveaux), et le pack SQL passe **187 tests sur 187** avec V7.

## 1. Connexion et droits

| Élément | Choix |
|---|---|
| Connexion | `POST /api/auth/login` `{storeCode, username, password}` → `{token, expiresAt, userId, storeId, username, permissions}`. Le code entreprise est demandé car un identifiant n'est unique qu'au sein d'une entreprise. |
| Jeton | JWT signé HS256 (`Authorization: Bearer …`), valable 12 h par défaut. Aucune session serveur, pas de cookie, donc pas de CSRF. |
| Clé | `fasogestion.security.jwt-secret` (`FG_JWT_SECRET`, Base64, 32 octets au moins : `openssl rand -base64 32`). Sans clé, une clé temporaire est tirée au démarrage et les postes doivent se reconnecter après un redémarrage. |
| Mots de passe | BCrypt (`{bcrypt}$2y$…`). Un hachage sans préfixe connu ne correspond à aucun mot de passe. Même réponse 401 « Identifiants incorrects » que l'entreprise, le compte ou le mot de passe soit faux, avec le même temps de calcul. |
| À chaque requête | L'identité vient du jeton ; l'état actif du compte et de l'entreprise et les permissions (`users → user_roles → role_permissions → permissions`) sont relus en base. Un compte désactivé ou un rôle retiré prend effet immédiatement (testé). |
| Permissions | Les 21 codes de V3 deviennent des autorités Spring, contrôlées par `@PreAuthorize` sur chaque point d'entrée (tableau ci-dessous). |
| Boutiques | `LocationAccess` applique `user_store_locations` **avant** l'appel SQL : un vendeur limité à PV2 reçoit 403 sur PV1. La base reste le dernier rempart (FG004, testé en contournant l'application). |
| Erreurs | 401 `UNAUTHENTICATED` et 403 `ACCESS_DENIED`, en `application/problem+json` comme le reste du contrat. |
| CORS | `fasogestion.security.cors-origins` (`FG_CORS_ORIGINS`), vide par défaut ; `http://localhost:4200` pour Angular en développement. |

Dans les contrôleurs, il suffit de déclarer un paramètre `CurrentUser user`. Les services gardent la signature de l'étape 3.

**Installation d'une entreprise :** `docs/premier_administrateur.sql` crée l'entreprise, sa boutique et son dépôt, les rôles ADMIN et VENDEUR et le premier administrateur (essayé : connexion, licence, dépôts). La gestion des utilisateurs et des rôles par l'API viendra avec les écrans d'administration.

## 2. Points d'entrée

Pagination : `?page=0&size=50` (200 au plus), réponse `{items, page, size, total}`.

| Domaine | Point d'entrée | Permission | Fonction SQL |
|---|---|---|---|
| Connexion | `POST /api/auth/login`, `GET /api/auth/me` | publique / connecté | – |
| Licence | `GET /api/license` | connecté | `v_license_status` |
| Produits | `GET /api/products?q=&active=`, `GET /api/products/{id}`, `GET /api/products/barcode/{code}` | PRODUCT_READ | – |
| | `POST /api/products` (avec conditionnement de base et autres conditionnements), `PUT /api/products/{id}` | PRODUCT_MANAGE | licence (trigger V6) |
| | `POST /api/products/{id}/packagings`, `PUT …/packagings/{pid}` (prix historisés), `GET …/packagings/{pid}/prices` | PRODUCT_MANAGE / PRODUCT_READ | – |
| | `GET /api/categories`, `POST /api/categories`, `GET /api/units` | PRODUCT_READ / PRODUCT_MANAGE / connecté | FG010 |
| Partenaires | `GET/POST/PUT /api/suppliers` | SUPPLIER_MANAGE (lecture aussi PURCHASE_MANAGE) | – |
| | `GET/POST/PUT /api/customers`, `GET /api/customers/{id}` (avec l'encours) | CUSTOMER_MANAGE (lecture aussi SALE_CREATE) | `fn_customer_outstanding` |
| Achats | `GET /api/purchases`, `GET /api/purchases/{id}` | PURCHASE_MANAGE ou PURCHASE_RECEIVE | – |
| | `POST /api/purchases`, `PUT /api/purchases/{id}` (brouillon) | PURCHASE_MANAGE | – |
| | `POST /api/purchases/{id}/confirm`, `…/cancel` | PURCHASE_MANAGE | `fn_confirm_purchase`, `fn_cancel_purchase` |
| Réceptions | `POST /api/purchases/{id}/receipts` (sans ligne : tout le reste à recevoir ; `validate: true` : entrée en stock immédiate) | PURCHASE_RECEIVE | `fn_validate_goods_receipt` |
| | `GET /api/goods-receipts/{id}`, `POST …/validate`, `POST …/cancel` | PURCHASE_RECEIVE | `fn_validate_goods_receipt`, `fn_cancel_draft_document` |
| Stock | `GET /api/stock?stockLocationId=&productId=&q=&belowMinimum=`, `GET /api/stock/movements?productId=&from=&to=` | STOCK_READ | – |
| | `POST /api/stock/initial`, `POST /api/stock/losses` (quantités en unité de base) | STOCK_ADJUST | `fn_stock_initial`, `fn_record_loss` |
| | `GET /api/stock-locations` | connecté | – |
| Ventes | `GET /api/sales` (limitée aux boutiques de l'utilisateur), `GET /api/sales/{id}` | SALE_CREATE ou REPORT_READ | – |
| | `POST /api/sales`, `PUT /api/sales/{id}` (brouillon) | SALE_CREATE | – |
| | `POST /api/sales/{id}/checkout` | SALE_VALIDATE | `fn_checkout_sale` |
| | `POST /api/sales/counter` : brouillon + encaissement en une requête et une transaction | SALE_CREATE et SALE_VALIDATE | `fn_checkout_sale` |
| | `POST /api/sales/{id}/cancel` | SALE_CANCEL | `fn_cancel_sale` |

Les réponses de vente, d'achat et de réception sont relues en SQL après l'appel de fonction (statut, montant payé, reste à payer, quantités reçues), donc elles montrent l'état laissé par la base.

## 3. Règles appliquées par les services

- **Une opération = une transaction courte** (`@Transactional(timeout = 10)`), sans appel réseau ni impression. La vente au comptoir prend le numéro en dernier : si l'encaissement échoue (FG001, FG007, FG008…), rien n'est écrit et le numéro n'est pas consommé (testé).
- **Brouillons :** la modification verrouille l'en-tête (`SELECT … FOR UPDATE`, même verrou que `fn_validate_*`) puis vérifie le statut DRAFT, sinon FG006 (409). Les lignes sont remplacées en entier.
- **Montants :** `line_total = round(quantité × prix, 2) − remise`, calculé en `BigDecimal` comme les `CHECK` de la base. Prix par défaut : prix de vente (ou d'achat) du conditionnement. Les totaux sont posés avant l'insertion de l'en-tête (`CHECK remise ≤ sous-total`).
- **Rattachements :** fournisseur, client, conditionnement, dépôt et catégorie sont vérifiés dans l'entreprise de l'utilisateur, avec une erreur 422 `VALIDATION` lisible. Un document d'une autre entreprise donne 404.
- **Dépôt de vente :** celui demandé s'il est rattaché à la boutique, sinon le dépôt par défaut de la boutique.

## 4. V7 : en-têtes figés hors brouillon (C31)

V4 fige les lignes d'un document validé, mais le rôle applicatif gardait le droit de modifier l'en-tête. Une vente validée pouvait changer de total ou de client (donc de débiteur) sans mouvement de stock ni paiement. V7 ajoute un trigger générique : hors brouillon, seules les colonnes de suivi (statut, validation, annulation, montant payé, notes) restent modifiables, sinon FG006. Il couvre ventes, achats, réceptions, retours, transferts et inventaires. Aucun nouveau code d'erreur, V1 à V6 inchangées (somme SHA vérifiée). Détail et tests : `database/RAPPORT.md`, `database/tests/17_v7_headers.sql`.

## 5. Tests (67 sur 67)

| Classe | Nb | Ce qui est vérifié |
|---|---|---|
| `SecurityIT` | 5 | Connexion et permissions ; 401 identique pour mot de passe, entreprise, compte inactif ou inconnu ; sans jeton, anciens en-têtes et jeton falsifié → 401 ; permission absente → 403 ; compte désactivé après connexion → 401 immédiat |
| `CatalogIT` | 5 | Produit avec carton de 12, changement de prix historisé, lecture du code-barres, recherche ; doublon → 409 ; autre entreprise → 404 ; licence expirée → FG011 mais consultation possible ; validations 400 et 422 ; arrêt du suivi d'un produit en stock → 409 |
| `PurchaseFlowIT` | 3 | Brouillon, modification, confirmation, réception partielle validée, dépassement FG003, réception du reste, statut RECEIVED, stock 400 kg et CUMP 420 ; annulations ; fournisseur étranger 422, vendeur 403 |
| `StockIT` | 2 | Stock initial, second stock initial refusé (FG002), perte, perte excessive FG001, alerte de stock minimum, journal des mouvements ; ajustement réservé (403), dépôt étranger 422 |
| `SaleFlowIT` | 6 | Brouillon, modification avec remises, encaissement espèces + Orange Money, reste à payer ; vente validée non modifiable ; vente au comptoir ; FG007 au comptoir sans rien écrire ; vendeur limité à sa boutique (403, liste filtrée) ; dépôt non rattaché 422, vente étrangère 404 ; V7 pour le rôle applicatif |
| Étapes 3 et 4 | 46 | Inchangés, sauf : identité par jeton ; FG004 provoqué par des espèces sans session de caisse ; nouveau test « vendeur hors de sa boutique : 403 avant la base, FG004 si on contourne » ; annulation → 200 avec la vente |

Lancement : `mvn verify`. Le jeu de données de test crée les rôles ADMIN et VENDEUR ; tous les comptes de test ont le mot de passe `ItDatabase.PASSWORD`.

## 6. Pour la suite
- Retours clients (`fn_validate_sales_return`), transferts entre dépôts et inventaires : les fonctions SQL et la passerelle existent, il reste les services et l'API.
- Caisse (ouverture, clôture), encaissement d'une dette client, paiement fournisseur, dépenses.
- Administration : utilisateurs, rôles, boutiques, mot de passe ; limitation des tentatives de connexion.
- Vérification de la signature des licences et mise à jour de `subscriptions`.
