# FasoGestion : pack SQL vérifié (V1 à V8)

> V7 et V8 (étape 5) sont décrites dans les sections « V7 : en-têtes figés hors brouillon » et « V8 : dettes après retour, caisse et dépenses ». V1 à V7 restent identiques. Campagne complète avec V8 : **213 tests sur 213**.

**Résultat :** le pack passe **178 tests sur 178** sur PostgreSQL 16. Ces tests incluent :
- 14 tests de concurrence avec de vraies sessions en parallèle ;
- 4 tests de panne, dont un arrêt brutal du serveur ;
- 21 tests de droits d'accès, exécutés avec le rôle applicatif.

Flyway 11.20 applique V1 à V6 sur une base vierge sans avertissement, avec un utilisateur qui n'est pas superutilisateur. Le test de volume (300 000 ventes) est décrit plus bas.

Le pack d'origine acceptait des données incohérentes. Les 5 failles sont démontrées par `tests/demo_failles_pack_original.sql`.

## Contenu

| Fichier | Rôle |
|---|---|
| `migrations/V1__create_schema.sql` | Schéma corrigé (référence) |
| `migrations/V2__indexes_and_constraints.sql` | Index et unicités partielles (référence) |
| `migrations/V3__seed_reference_data.sql` | Référentiel (référence) |
| `migrations/V4__business_rules.sql` | CUMP, validations concurrentes, retours partiels, paiements (référence) |
| `migrations/V5__missing_rules_and_security.sql` | Annulation de vente, plafond de crédit, limites d'abonnement, cycles de catégories, droits d'accès |
| `migrations/V6__license_policy.sql` | Politique de licence : active, période de grâce, expirée |
| `fasogestion_schema_complet.sql` | V1 à V6 concaténés en un seul fichier |
| `tests/run_all.sh` | Recrée une base, applique V1 à V6 et lance tous les tests (`PG_CRASH_CMD=...` ajoute le test d'arrêt brutal) |
| `tests/30_perf.sh` | Test de volume (environ 3 minutes, base séparée) |
| `tests/flyway-pom.xml` | Projet Maven minimal pour rejouer Flyway |
| `tests/resultats_*.txt` | Sorties brutes des tests, de Flyway et du test de volume |

Pour lancer les tests : `./tests/run_all.sh nom_base` (il faut `psql` et le droit de créer une base).

> **Flyway :** V1 à V6 sont la référence pour les nouvelles installations. Les scripts ne contiennent plus de `BEGIN`/`COMMIT` (voir la section Flyway). Si une base réelle a déjà appliqué d'anciennes versions, il faudra une migration corrective plutôt que de modifier son historique.

## Failles constatées dans le pack d'origine

1. Une vente de la boutique PV2 pouvait sortir du stock d'un dépôt qui n'est pas rattaché à PV2.
2. Une ligne « Riz » pouvait utiliser le conditionnement « carton d'huile ».
3. `base_quantity` et `line_total` pouvaient contredire la quantité, le facteur de conversion et le prix.
4. Un retour pouvait viser une ligne d'une autre vente, pour une quantité supérieure à la quantité vendue.
5. Un mouvement `SALE_EXIT` pouvait être positif et n'être rattaché à aucune pièce.

## Corrections (marqueurs `[Cxx]` dans les scripts)

### 1. Clés primaires et étrangères
- **C09** : les lignes « enfants » portent maintenant l'identifiant de l'en-tête, avec des clés étrangères composites. Un article de réception doit appartenir à l'achat reçu, et un article retourné doit appartenir à la vente retournée (ajout de `purchase_id` et `sale_id`, remplis automatiquement par trigger).
- **C03** : une catégorie ne peut plus être son propre parent.
- **C06** : nouvelle table `document_sequences` et fonction `fn_next_document_number`, pour une numérotation sans doublon même quand plusieurs postes enregistrent en même temps.
- **C07, C10, C11** : contrôles de cohérence. Total = sous-total − remise. Remise ≤ sous-total. Montant payé ≤ total. Une vente à crédit exige un client. `base_quantity` = quantité × facteur. `line_total` = quantité × prix − remise. Écart d'inventaire = compté − théorique. Les dates et validateurs doivent correspondre au statut.
- **C15** : le journal `stock_movements` n'accepte que des ajouts. Le sens et la pièce justificative dépendent du type de mouvement, et l'état après chaque mouvement est conservé (`quantity_after`, `average_cost_after`).
- **C16** : une allocation de paiement exige le bon client ou fournisseur et le bon sens (encaissement ou décaissement), sans dépasser le montant du paiement ni le total du document.
- **C17** : cohérence de l'ouverture et de la clôture des sessions de caisse.
- `user_roles` passe en `ON DELETE CASCADE`, comme `role_permissions`. Une licence ne peut pas expirer avant d'avoir été émise. Une sauvegarde `SUCCESS` exige une date de fin et une somme de contrôle.

### 2. Conditionnement ↔ produit
- **C04** : nouvelle clé `UNIQUE (store_id, product_id, id)` sur `product_units`. Les lignes d'achat et de vente référencent `(store_id, product_id, product_unit_id)`, donc le conditionnement doit appartenir au produit de la ligne.
- **C05** : le conditionnement de base doit avoir un facteur égal à 1 et utiliser `products.base_unit_id` (contrôlé par trigger, y compris quand on change l'unité de base du produit).
- Le facteur de conversion est figé sur la ligne au moment de la saisie, et la quantité de base est recalculée automatiquement. Un conditionnement inactif est refusé.

### 3. Multi-boutiques et multi-dépôts
- **C01** : `sales (store_location_id, stock_location_id)` doit correspondre à un couple déclaré dans `store_location_stock_locations`.
- **C18** : un seul dépôt par défaut par boutique, un code-barres unique par entreprise et un seul abonnement en cours par entreprise.
- **C02** : nouvelle table `user_store_locations`. Un vendeur limité à PV2 ne peut pas valider une vente de PV1. Un utilisateur sans ligne dans cette table garde l'accès à toutes les boutiques.
- Un retour ne peut être remis en stock que dans un dépôt rattaché à la boutique de la vente.
- Toutes les clés étrangères internes restent composites `(store_id, …)`. Les tests confirment qu'aucune référence vers une autre entreprise n'est possible (client, dépôt, caisse, conditionnement).

### 4. CUMP, ventes concurrentes et retours partiels (V4)
Les documents sont saisis en `DRAFT`, puis validés **uniquement** par `fn_validate_sale`, `fn_validate_goods_receipt`, `fn_validate_sales_return`, `fn_validate_stock_transfer` et `fn_validate_inventory_count`.

**Règles CUMP (par dépôt et par produit, en unité de base, 6 décimales, C12)**
- Entrée : CUMP = (Q × CUMP + q × coût) / (Q + q). Si le stock était à 0, le CUMP devient le coût d'entrée.
- Sortie (vente, transfert sortant, perte) : valorisée au CUMP courant, qui ne change pas.
- Coût d'achat = coût net d'un conditionnement ÷ facteur (exemple : un sac de 12 500 F = 500 F/kg).
- Retour client : réintégré au coût figé sur la ligne vendue (`cost_unit_price_snapshot`).
- Transfert : le produit sort au CUMP du dépôt source et entre au même coût dans le dépôt de destination.
- Inventaire : l'écart est recalculé sur le stock réel au moment de la validation.

**Concurrence (C14)** : le document est verrouillé, puis les soldes de stock le sont toujours dans le même ordre (dépôt, produit). Le stock ne peut jamais devenir négatif (contrôle explicite, plus la contrainte `CHECK`).

**Retours partiels (C08, C13)** : les colonnes `sale_items.returned_quantity` et `purchase_items.received_quantity` sont bornées par une contrainte `CHECK`. Le statut évolue automatiquement : `PARTIALLY_RETURNED` puis `RETURNED`, et `PARTIALLY_RECEIVED` puis `RECEIVED`. Le remboursement cumulé ne peut pas dépasser le montant de la ligne.

**Codes d'erreur à traiter dans l'application** : `FG001` stock insuffisant, `FG002` statut incompatible, `FG003` quantité ou montant dépassé, `FG004` mauvais rattachement, `FG005` document vide ou incohérent, `FG006` modification interdite, `FG007` vente à crédit sans client, `FG008` plafond de crédit dépassé, `FG009` limite d'abonnement atteinte, `FG010` cycle dans les catégories, `FG011` licence expirée ou absente.

## Tests (178/178)

| Suite | Nb | Exemples |
|---|---|---|
| Conditionnement | 8 | Huile sur Riz refusé, unité de base, 2 sacs = 50 kg |
| Clés | 6 | Retour sur une autre vente, client d'une autre entreprise, mouvement incohérent |
| Multi-sites | 8 | Vente PV2 depuis D1 refusée, PV1 depuis le magasin central acceptée |
| CUMP | 18 | 500 → 533,333333 → 536,711711, retour, transfert, inventaire, dépôt vidé |
| Ventes | 7 | Stock insuffisant, crédit sans client, vendeur hors boutique |
| Retours | 10 | Retours partiels, plafond du remboursement |
| Paiements et caisse | 23 | Exemple 25 000 / 10 000 / 5 000, annulations, client de passage |
| Annulation | 9 | Remise en stock, double annulation, paiements à annuler d'abord |
| Crédit | 5 | Plafond, paiement partiel au comptoir, plafond 0 |
| Abonnement | 10 | ESSENTIEL / PRO / MULTI, désactivation, passage à une formule inférieure |
| Catégories | 3 | Cycles directs et indirects |
| Retour arrière | 4 | Échec à la 2e ligne, paiement refusé après validation |
| Droits | 21 | Exécutés sous `fasogestion_app` |
| Licence | 27 | Active, grâce, expirée, renouvellement, révocation, installation |
| Concurrence | 14 | C1 à C9, détaillés ci-dessous |
| Panne | 4 | Connexion coupée, arrêt brutal du serveur |
| Invariants | 1 | Cohérence globale vérifiée en fin de campagne |

**Tests de concurrence (sessions réellement parallèles)**
- **C1** : 2 caisses vendent 6 bouteilles alors qu'il en reste 10. La seconde reçoit `FG001`.
- **C2** : double validation simultanée de la même vente. Une seule sortie de stock est enregistrée.
- **C3** : 80 ventes croisées sur 2 postes. Aucun interblocage.
- **C4** : 2 retours simultanés de 3 sur une vente de 5. Le second est refusé.
- **C5** : 2 réceptions simultanées d'un produit neuf. CUMP de 750.
- **C6** : 400 numéros de document demandés en parallèle. Aucun doublon.
- **C7** : 2 ventes à crédit de 20 000 en même temps, pour un plafond de 30 000. Une seule passe.
- **C8** : 2 créations simultanées du 5e utilisateur en formule PRO. Une seule passe.
- **C9** : X placée sous Y et Y sous X en même temps. Le second changement est refusé.

**Invariants vérifiés en fin de campagne et après le test de volume**
- Stock = somme des mouvements.
- `amount_paid` = somme des allocations.
- Quantités retournées et reçues = somme des documents validés.
- Toute vente validée a ses sorties de stock.
- Aucun brouillon n'a de mouvement de stock.

## Paiements : source de vérité financière (décision de NBS, C20 et C21)
- `payments` et `payment_allocations` sont la **seule** source des montants encaissés. `sales.amount_paid` (et le nouveau `purchases.amount_paid`) ne sont plus que des caches recalculés par trigger à partir des paiements `CONFIRMED`. Toute modification directe est refusée (`FG006`).
- La caisse physique (`cash_movements`) ne bouge **que** pour les paiements `CASH`. Le mouvement doit avoir le même montant et le même sens que le paiement, et la session doit être ouverte. Orange Money, Moov Money et les virements restent dans `payments`, avec leur propre moyen.
- `fn_checkout_sale(vente, utilisateur, '[{"method":"CASH","amount":10000},{"method":"ORANGE_MONEY","amount":5000,"reference":"OM-…"}]', session)` valide la vente et enregistre tous les règlements dans une seule transaction. Elle renvoie le reste à payer.
- `fn_record_payment(...)` enregistre un règlement ultérieur : un client qui solde sa dette, ou un fournisseur payé.
- Pour les espèces, la caisse utilisée doit être celle de la boutique de la vente.
- Annuler un paiement met le cache à jour. Pour les espèces, une contre-passation est passée automatiquement dans la session (refusée si la session est clôturée).
- Une vente à crédit exige un client. Ce contrôle est fait **à la fin de la transaction** (`FG007`), ce qui permet de valider la vente puis d'enregistrer les paiements juste après.
- Vues de lecture : `v_sales_balance` (reste à payer), `v_sale_payments_by_method` et `v_cash_session_totals` (espèces attendues en caisse).
- Exemple testé : une vente de 25 000 F, payée 10 000 F en espèces et 5 000 F en Orange Money, donne 15 000 F encaissés et 10 000 F restant à payer. La caisse physique n'augmente que de 10 000 F.

## Décision confirmée
- Le plan **MULTI** inclut `customers_credit` et `cash`, comme le plan PRO (confirmé par NBS le 15/12/2026).

## V5 : règles métier complémentaires

**Annulation d'une vente (`fn_cancel_sale`, C22)**
- Un brouillon est simplement annulé.
- Une vente validée est remise en stock avec des mouvements `REVERSAL`, au coût figé de la vente. Le motif est obligatoire, et l'auteur et la date sont conservés.
- Une vente déjà retournée, même partiellement, est refusée : il faut passer par un retour.
- Si des paiements sont alloués à la vente, ils doivent être annulés d'abord. L'option `p_cancel_payments => true` les annule automatiquement, et les espèces sont alors contre-passées dans la caisse.

**Plafond de crédit (C23)**
- Encours = solde d'ouverture + reste à payer des ventes validées.
- Le contrôle se fait au COMMIT, ce qui permet de compter un acompte encaissé juste après la validation.
- La fiche client est verrouillée, donc deux ventes simultanées ne peuvent pas dépasser le plafond ensemble.
- Un plafond `NULL` signifie aucune limite. Un plafond de 0 interdit tout crédit.
- La vue `v_customer_balance` donne l'encours et le crédit disponible de chaque client.

**Limites d'abonnement (C24)**
- Le nombre d'utilisateurs actifs et de boutiques actives est contrôlé à chaque création, réactivation ou changement de formule.
- Les créations simultanées sont sérialisées.
- Ce contrôle porte sur l'abonnement le plus récent. La politique de licence est décrite dans la section V6.

**Catégories (C25)** : les cycles sont détectés, qu'ils soient directs ou indirects. Les modifications de l'arborescence d'une entreprise sont sérialisées.

**Gel des documents validés (C26)** : les lignes de transferts et d'inventaires ne sont plus modifiables après validation.

**Fonctions de cycle de vie (C27)** : `fn_confirm_purchase`, `fn_cancel_purchase`, `fn_cancel_draft_document`, `fn_stock_initial` (une seule fois par dépôt et par produit) et `fn_record_loss`.

## V6 : politique de licence (C30, validée par NBS)

| Opération | Licence active | Période de grâce | Licence expirée |
|---|---|---|---|
| Consulter, exporter, sauvegarder | Oui | Oui | Oui |
| Créer ou réactiver un utilisateur | Selon quota | Non | Non |
| Créer ou réactiver une boutique | Selon quota | Non | Non |
| Enregistrer une vente | Oui | Oui | Non |
| Modifier le catalogue (produits, conditionnements, catégories, prix) | Oui | Oui | Non |
| Confirmer un achat, réceptionner, transférer entre dépôts | Oui | Oui | Non |
| Encaisser une créance, payer un fournisseur, retours, annulations, inventaires, caisse | Oui | Oui | Oui |

**Calcul de l'état de licence**
- L'état est calculé à partir de l'abonnement le plus récent : active jusqu'à l'échéance, puis en grâce pendant `subscription_plans.grace_days` jours (7 par défaut, de 0 à 90), puis expirée.
- Un statut `EXPIRED` forcé (révocation) expire la licence immédiatement.
- L'application ne peut pas modifier la durée de grâce.

**Installation (aucun abonnement)**
- Seuls le premier utilisateur et la première boutique sont autorisés.
- Le catalogue et les ventes attendent l'activation d'une licence (ou d'un essai).

**Pour l'application**
- `fn_license_state(store)` et la vue `v_license_status` donnent l'état, l'échéance et la date de début des restrictions, pour l'écran « Ma licence ».
- La base applique la politique, mais l'authenticité de la licence (signature de `licenses`) reste vérifiée par l'application, qui met à jour `subscriptions`.

**Correctif de V5 au passage** : le rôle applicatif ne pouvait pas créer d'utilisateur, à cause d'un droit d'exécution manquant sur le contrôle de quota. C'est corrigé dans V6, et un test le vérifie maintenant avec le rôle applicatif.

## V7 : en-têtes figés hors brouillon (C31, étape 5)

**Constat :** V4 fige les lignes d'un document validé (FG006), mais le rôle applicatif garde le droit `UPDATE` sur les colonnes non protégées de l'en-tête. Une vente validée pouvait donc voir son total, son client (donc la dette), son dépôt ou son numéro modifiés après coup, sans mouvement de stock ni de paiement correspondant.

**Règle :** hors brouillon, seules les colonnes de suivi restent modifiables (statut, validation, annulation, montant payé, notes, motif). Toute autre colonne d'en-tête renvoie FG006. Ventes, achats, réceptions, retours, transferts et inventaires sont couverts par un seul trigger générique (`trg_header_frozen_after_draft`). Les fonctions de V4 à V6 ne touchent que des colonnes autorisées : rien ne change pour elles. Aucun nouveau code d'erreur.

**Tests :** `tests/17_v7_headers.sql`, 12 tests (refus sur vente validée et annulée, achat reçu, réception validée ; notes et annulation toujours possibles ; brouillon entièrement modifiable). Campagne complète le 2026-12-16 : 187 tests sur 187 (sans R2, l'arrêt brutal du serveur, qui demande `PG_CRASH_CMD`).

## V8 : dettes après retour, caisse et dépenses (C32 à C34, étape 5)

**C32, dette d'un client après un retour.** Un retour validé ne diminuait pas la dette : une vente à crédit entièrement retournée restait due. Un acompte, ou le règlement du solde d'ouverture (paiement du client non alloué à une vente), ne diminuait pas non plus l'encours. Nouveau calcul, le même dans `fn_customer_outstanding` (donc le plafond de crédit) et `v_customer_balance` :

> encours = solde d'ouverture + reste à payer des ventes validées − avoirs des retours validés − part non allouée des encaissements du client + remboursements versés au client

Un encours négatif est un avoir du client. `v_sales_balance.remaining_due` déduit les avoirs (jamais négatif) et gagne une colonne `returned_credit`. Nouvelle vue `v_supplier_balance` pour les dettes fournisseurs (achats confirmés, solde d'ouverture, avances).

**C33, caisse.** Le rôle applicatif pouvait clôturer une session avec un montant attendu inventé, la rouvrir ou modifier un mouvement passé. L'ouverture et la clôture passent maintenant par `fn_open_cash_session` et `fn_close_cash_session` ; le montant attendu est calculé par la base. Les sessions sont en lecture seule pour l'application, les mouvements en ajout seul. Le contrôle des mouvements prend un verrou partagé sur la session : une clôture et un encaissement en espèces simultanés s'enchaînent, et aucun mouvement n'entre dans une session après le calcul de son montant attendu (test C10, dans les deux ordres).

**C34, dépenses.** `fn_record_expense` écrit ensemble la dépense numérotée (`DEP-`), son paiement sortant et, pour les espèces, le mouvement de caisse de type `EXPENSE`. `fn_cancel_expense` annule la dépense et son paiement (contre-passation des espèces, refusée si la session est close). L'application ne peut plus modifier une dépense directement.

Aucun nouveau code d'erreur. **Tests :** `tests/18_v8_credit_cash_expenses.sql` (24 tests) et C10 dans `tests/20_concurrency.sh` (2 tests). Campagne complète le 2026-12-16 : 213 tests sur 213.

## Droits d'accès (C28)

**Mise en place**
- Le rôle `fasogestion_app` (NOLOGIN) est créé par V5.
- L'utilisateur de connexion de Spring Boot en est membre : `CREATE ROLE fasogestion_api LOGIN PASSWORD '...' IN ROLE fasogestion_app;`. Cela a été vérifié avec une vraie connexion.
- Cet utilisateur ne doit **pas** être propriétaire des tables, et Flyway doit utiliser un compte propriétaire distinct.

**Ce que l'application ne peut pas faire**
- Écrire dans `stock_balances`, `stock_movements` ou `document_sequences`.
- Modifier les colonnes de statut, de validation, de coût figé, `amount_paid`, `returned_quantity` ou `received_quantity`.
- Supprimer une vente ou un achat.
- Modifier le journal d'audit.
- Appeler les fonctions internes (`fn_stock_apply`…).

**Ce qu'elle passe par des fonctions** : toutes les opérations qui touchent au stock ou à l'argent passent par les 14 fonctions d'entrée (`fn_validate_*`, `fn_checkout_sale`, `fn_record_payment`, `fn_cancel_sale`…). Elles sont `SECURITY DEFINER`, avec un `search_path` figé.

**Limite connue** : le paramètre `p_user` est transmis par l'application. La base vérifie qu'il appartient à l'entreprise et qu'il a accès à la boutique, mais l'authentification elle-même reste du ressort de Spring Security.

## Flyway sur base vierge

Le test a été fait avec Flyway 11.20.3 (plugin Maven, comme dans Spring Boot) et un propriétaire qui n'est pas superutilisateur. Les étapes `migrate`, `validate`, un second `migrate` (« up to date ») et `info` réussissent toutes.

**Problème trouvé et corrigé :** les scripts contenaient `BEGIN;`/`COMMIT;`. Flyway affichait alors l'avertissement « there is already a transaction in progress », et le `COMMIT` du script validait la transaction de Flyway avant l'écriture de l'historique. Une panne entre les deux aurait laissé une migration appliquée mais non enregistrée. Ces lignes ont été retirées de V1 à V4. Le contenu ne change pas, mais les sommes de contrôle changent.

**Prérequis :** l'utilisateur Flyway doit avoir `CREATEROLE`, ou bien le rôle `fasogestion_app` doit être créé à l'avance par l'administrateur.

## Retours arrière et pannes

- Si la 2e ligne d'une vente est en rupture, rien n'est écrit : ni stock, ni CUMP, ni journal, et la vente reste en brouillon.
- Si le paiement d'un encaissement est refusé après la validation de la vente, toute l'opération est annulée.
- Une connexion coupée en pleine transaction n'a aucun effet.
- Arrêt brutal du serveur (`stop -m immediate`, équivalent à une coupure de courant) : la vente non validée en base disparaît sans trace, la vente déjà validée est complète, et tous les invariants restent vrais après redémarrage.

## Performances (300 000 ventes, 900 000 lignes, 1,1 million de mouvements, 1,1 Go)

Les sorties brutes sont dans `tests/resultats_perf.txt`. Les temps ont été mesurés dans ce conteneur, donc sur une machine de boutique ils peuvent varier.

| Opération | Temps |
|---|---|
| Code-barres, historique produit, caisse, encours d'un client | < 1 ms |
| Recherche produit par nom, ventes par jour, paiements du jour | 2 à 9 ms |
| Stock d'un dépôt (page de 50), alerte stock minimum | 24 et 68 ms |
| Liste des encours de 5 000 clients | 30 ms (contre 268 ms avant la vue ensembliste) |
| Top 20 produits et marge sur un mois (toute l'entreprise) | 170 à 245 ms |
| **Encaissement complet** (validation + paiement), 8 postes en parallèle | **636 ventes/s**, 12,6 ms en moyenne, 0 échec |

**À noter**
- Les rapports mensuels lisent toutes les lignes de vente. Si l'historique dépasse plusieurs millions de lignes, il faudra une table de synthèse journalière.
- La recherche « contient » sur le nom reste rapide à 20 000 produits. Au-delà, un index `pg_trgm` aidera.
- La numérotation des documents verrouille une ligne par type de document jusqu'au COMMIT. Les transactions Spring doivent donc rester courtes, sans appel réseau ni attente d'impression à l'intérieur.

## Ce qui reste du côté de l'application
- Restauration réelle d'une sauvegarde : à tester avec l'outil de sauvegarde de l'application, une fois celui-ci écrit.
- Compatibilité avec les transactions Spring : à vérifier à l'étape 3, qui fixera le contrat entre Spring Boot et PostgreSQL.
- Le code doit appeler les fonctions `fn_validate_*` et ne jamais modifier directement `stock_balances`.
