# FasoGestion : API métier restantes (étape 5, suite)

**Résultat :** l'API couvre maintenant les retours clients, les transferts entre dépôts, les inventaires, la caisse, les dettes clients et fournisseurs avec leurs règlements, les dépenses, et l'administration des utilisateurs et des rôles. Une migration **V8** corrige trois points de la base découverts en écrivant ces services (dette après un retour, caisse, dépenses). **79 tests sur 79** passent sur PostgreSQL 16 (12 nouveaux tests d'API), et le pack SQL passe **213 tests sur 213** avec V8 (26 nouveaux).

Mêmes conventions qu'à l'étape 5 : passerelle `FasoGestionSql` vers les fonctions SQL, une opération = une transaction courte, codes FG → HTTP, permission vérifiée par `@PreAuthorize`, boutique vérifiée avant la base. V1 à V7 sont inchangées ; V7 est ajoutée à la liste des migrations figées (somme SHA vérifiée).

## 1. Points d'entrée

Pagination : `?page=0&size=50` (200 au plus), réponse `{items, page, size, total}`. Quantités de stock en unité de base.

| Domaine | Point d'entrée | Permission | Fonction SQL |
|---|---|---|---|
| Retours | `POST /api/sales/{saleId}/returns` (`validate: true` et `refund` facultatifs) | RETURN_MANAGE | `fn_validate_sales_return`, `fn_record_payment` |
| | `GET /api/sales-returns?saleId=&status=&from=&to=`, `GET /api/sales-returns/{id}` | RETURN_MANAGE ou REPORT_READ | – |
| | `PUT /api/sales-returns/{id}` (brouillon), `POST …/validate` (`{refund}`), `POST …/cancel` | RETURN_MANAGE | idem, `fn_cancel_draft_document` |
| Transferts | `GET /api/stock-transfers?status=&stockLocationId=`, `GET …/{id}` | STOCK_TRANSFER ou STOCK_READ | – |
| | `POST /api/stock-transfers` (`validate: true` facultatif), `PUT …/{id}`, `POST …/validate`, `POST …/cancel` | STOCK_TRANSFER | `fn_validate_stock_transfer`, `fn_cancel_draft_document` |
| Inventaires | `GET /api/inventory-counts`, `GET …/{id}` | INVENTORY_MANAGE ou STOCK_READ | – |
| | `POST /api/inventory-counts`, `PUT …/{id}`, `POST …/validate`, `POST …/cancel` | INVENTORY_MANAGE | `fn_validate_inventory_count` |
| Caisse | `GET /api/cash-registers` (avec la session ouverte de chaque caisse) | connecté | – |
| | `POST /api/cash-registers`, `PUT …/{id}` | SETTINGS_MANAGE | – |
| | `POST /api/cash-sessions` `{cashRegisterId, openingAmount}` | CASH_OPEN_CLOSE | `fn_open_cash_session` |
| | `POST /api/cash-sessions/{id}/movements` (apport ou retrait), `POST …/close` `{actualAmount}` | CASH_OPEN_CLOSE | `fn_close_cash_session` |
| | `GET /api/cash-sessions?cashRegisterId=&status=`, `GET …/{id}` (totaux et mouvements) | CASH_OPEN_CLOSE ou REPORT_READ | `v_cash_session_totals` |
| Dettes | `GET /api/customers/balances?q=&debtorsOnly=`, `GET /api/customers/{id}/statement` | CUSTOMER_MANAGE, PAYMENT_MANAGE ou REPORT_READ | `v_customer_balance` |
| | `POST /api/customers/{id}/payments` `{amount, method, cashSessionId, reference, documentIds}` | PAYMENT_MANAGE | `fn_record_payment` + allocations |
| | `GET /api/suppliers/balances`, `GET /api/suppliers/{id}/statement`, `POST /api/suppliers/{id}/payments` | SUPPLIER_MANAGE… / PAYMENT_MANAGE | `v_supplier_balance` |
| Paiements | `GET /api/payments?customerId=&supplierId=&direction=&from=&to=`, `GET …/{id}` | PAYMENT_MANAGE ou REPORT_READ | – |
| | `POST /api/payments/{id}/cancel` `{reason}` | PAYMENT_MANAGE | contre-passation des espèces |
| Dépenses | `GET/POST /api/expense-categories`, `PUT …/{id}` | EXPENSE_MANAGE (lecture aussi REPORT_READ) | – |
| | `GET /api/expenses?categoryId=&storeLocationId=&status=&from=&to=`, `GET …/{id}` | EXPENSE_MANAGE ou REPORT_READ | – |
| | `POST /api/expenses`, `POST /api/expenses/{id}/cancel` | EXPENSE_MANAGE | `fn_record_expense`, `fn_cancel_expense` |
| Utilisateurs | `GET /api/users`, `GET …/{id}`, `POST /api/users`, `PUT …/{id}`, `POST …/{id}/password` | USER_MANAGE | licence et quota (triggers V6) |
| | `GET /api/roles`, `POST /api/roles`, `PUT …/{id}`, `GET /api/permissions` | USER_MANAGE | – |
| | `POST /api/auth/password` `{currentPassword, newPassword}` | connecté | – |

## 2. Règles appliquées par les services

**Retours clients**
- L'avoir par défaut d'une ligne est sa part du montant net (la remise globale de la vente est répartie), au prorata de la quantité. Il est calculé sur le cumul des retours, moins ce qui a déjà été crédité : la somme des avoirs ne dépasse jamais le montant de la ligne, même après plusieurs retours partiels (testé : 1 083,33 + 2 166,67 = 3 250,00).
- Depuis V8, l'avoir d'un retour validé diminue la dette du client. Le remboursement est facultatif. Son plafond est l'avoir du retour, et, pour un client en compte, ce qu'il a réellement payé en trop. Un retour sur une vente à crédit non payée diminue donc la dette sans sortie d'argent ; une demande de remboursement y est refusée (422).
- `restock: false` pour un article abîmé : avoir sans remise en stock. Le dépôt de réintégration doit être rattaché à la boutique de la vente.
- Le remboursement en espèces doit passer par une caisse ouverte de la boutique de la vente. Il est lié au retour par une note du paiement.

**Transferts et inventaires**
- Lignes en unité de base ; produit suivi en stock, sans doublon. Un utilisateur limité à certaines boutiques n'agit que sur les dépôts rattachés à l'une d'elles (403).
- Inventaire : la quantité théorique du brouillon n'est qu'indicative. À la validation, l'écart est recalculé sur le stock réel (ventes faites pendant le comptage), puis le stock est ajusté au CUMP. La réponse donne l'écart en valeur. Un produit compté dans un dépôt où il n'a jamais eu de stock entre à un coût de 0.

**Caisse**
- Une seule session ouverte par caisse (FG002). Le montant attendu est calculé par la base à la clôture (fond + entrées − sorties), jamais fourni par l'écran ; la réponse donne l'écart.
- Une session clôturée ne reçoit plus rien, et une clôture qui arrive pendant un encaissement attend celui-ci (testé en SQL avec deux sessions parallèles).
- Seules les espèces entrent dans la caisse ; Orange Money, Moov Money et virements restent dans les paiements.

**Dettes et règlements**
- Un règlement est un seul paiement (un seul numéro `P-`), alloué d'abord aux documents demandés (`documentIds`), puis aux plus anciens. Le reste n'est pas alloué : il règle le solde d'ouverture ou devient une avance (encours négatif).
- La fiche du client ou du fournisseur est verrouillée pendant le règlement : deux encaissements simultanés du même client s'enchaînent.
- Annuler un paiement recalcule les montants payés et contre-passe les espèces dans leur session, refusé si elle est clôturée (FG002). Le paiement d'une dépense s'annule avec la dépense.
- Dette fournisseur : achats confirmés (reçus ou non), plus le solde d'ouverture, moins les avances.

**Dépenses**
- Numéro `DEP-`, paiement sortant et, pour les espèces, mouvement de caisse de type `EXPENSE`, écrits ensemble par la base. Pour les espèces, la boutique est celle de la caisse.

**Utilisateurs et rôles**
- Mot de passe de 8 caractères au moins, haché en BCrypt, jamais renvoyé. Identifiant en lettres, chiffres, `.`, `_` ou `-`.
- Boutiques : liste vide = toutes les boutiques (règle C02).
- Création et réactivation : licence active et quota de la formule, contrôlés par la base (FG011 ou FG009, 403).
- Garde-fous : on ne peut pas désactiver son propre compte, et au moins un compte actif doit garder USER_MANAGE après chaque modification (422). Le code d'un rôle système ne change pas.
- Les permissions sont relues à chaque requête : retirer un rôle ou désactiver un compte prend effet immédiatement (testé).

## 3. V8 : ce qui change dans la base

| Repère | Constat | Correction |
|---|---|---|
| C32 | Un retour validé ne diminuait pas la dette du client ; un acompte non plus. | Nouvel encours : solde d'ouverture + reste dû des ventes − avoirs − acomptes + remboursements. Même calcul pour `fn_customer_outstanding` (plafond de crédit) et `v_customer_balance`. Nouvelle vue `v_supplier_balance`. |
| C33 | L'application pouvait clôturer une session avec un montant attendu inventé, la rouvrir ou modifier un mouvement. | `fn_open_cash_session` / `fn_close_cash_session` ; sessions en lecture seule, mouvements en ajout seul ; verrou partagé entre clôture et encaissement. |
| C34 | Une dépense, son paiement et son mouvement de caisse étaient écrits séparément. | `fn_record_expense` / `fn_cancel_expense` ; dépenses en lecture seule pour l'application. |

Aucun nouveau code d'erreur. Détail et tests : `database/RAPPORT.md`, `database/tests/18_v8_credit_cash_expenses.sql`, test C10 de `database/tests/20_concurrency.sh`.

Côté Java, `CashSession` et `Expense` deviennent `@Immutable`, et `CashMovement` n'est plus modifiable. Le test `JpaMappingIT` vérifie qu'Hibernate n'écrit aucune colonne que le rôle applicatif n'a pas le droit d'écrire.

## 4. Tests (79 sur 79)

| Classe | Nb | Ce qui est vérifié |
|---|---|---|
| `ReturnIT` | 3 | Retour sur vente à crédit : avoir 1 250, dette diminuée, stock remis, remboursement refusé (422) ; dépassement FG003 ; client de passage avec remise globale : avoirs 1 083,33 puis 2 166,67 remboursés en espèces, article abîmé non remis en stock, vente RETURNED ; retour validé figé (409) ; droits, ligne d'une autre vente, dépôt non rattaché, vente étrangère (404), brouillon annulé |
| `TransferInventoryIT` | 3 | Transfert brouillon, modification, validation, coût figé, retour ; FG001 sans rien écrire ; mêmes dépôts, doublon, dépôt étranger (422) ; vendeur 403 ; inventaire avec produit jamais stocké, ajustements, écart en valeur ; dépôt figé, quantité négative 400 |
| `CashDebtIT` | 3 | Ouverture, double ouverture FG002, règlement espèces réparti sur deux ventes, avance, annulation, retrait, clôture avec écart, session close (422/409), annulation tardive FG002 ; règlement ciblé ; dette fournisseur, règlement partiel puis avance ; droits et écriture directe refusée |
| `ExpenseAdminIT` | 3 | Dépense en espèces (mouvement EXPENSE) et Orange Money, annulation avec contre-passation, refus ; utilisateur créé avec rôle et boutique, connexion, changement de mot de passe, retrait de rôle et désactivation immédiats, réinitialisation ; garde-fous du dernier administrateur et des rôles système, rôle étranger, licence expirée FG011 |
| Étapes 3 à 5 | 67 | Inchangés, sauf `MigrationContractIT` (V8 appliquée, V7 figée) |

Lancement : `mvn verify` ; pack SQL : `database/tests/run_all.sh`.

## 5. Pour la suite
- Étape 6 : écrans Angular.
- Administration des boutiques et des dépôts ; limitation des tentatives de connexion.
- Rapports (ventes par période, marge, valeur du stock, dettes).
- Vérification de la signature des licences et mise à jour de `subscriptions`.
