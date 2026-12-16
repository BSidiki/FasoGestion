# Rapports et tableau de bord

Tout se consulte avec la permission **REPORT_READ** (« Consulter les rapports »), y compris avec une
licence expirée : consulter, exporter et imprimer restent toujours permis (politique V6).

## Ce que voit le commerçant

**Accueil (tableau de bord)**, pour un utilisateur qui a REPORT_READ (les autres gardent les tuiles simples) :

- chiffre d'affaires net et marge d'aujourd'hui (comparé à hier), de la semaine (depuis lundi) et du mois ;
- dépenses du mois et « marge du mois moins dépenses » ;
- graphique du CA net des 30 derniers jours (toucher une barre affiche le jour) ;
- 5 meilleures ventes du mois ;
- ruptures et stocks faibles ;
- dettes clients (et les 5 plus gros débiteurs) et dettes fournisseurs ;
- état des caisses (espèces attendues, écart de la dernière clôture) et encaissements du jour par moyen
  (espèces, Orange Money, Moov Money…) ;
- filtres boutique et dépôt.

**Menu Pilotage > Rapports**, un onglet par rapport, avec période (raccourcis : aujourd'hui, hier, semaine,
mois, mois dernier, année), filtres boutique / dépôt, **Exporter (Excel)** et **Imprimer / PDF** :

| Onglet | Contenu |
|---|---|
| Ventes et marges | par jour, semaine ou mois : ventes, CA, retours, CA net, coût, marge, taux, encaissé ; totaux |
| Par produit | classement par CA, quantité, marge ou marge la plus faible |
| Ruptures et stock faible | produit, dépôt, quantité, minimum, vendu sur 30 jours |
| Dettes | clients ou fournisseurs : montant dû, plus ancien impayé, dernier paiement |
| Caisse et paiements | état des caisses, mouvements de la période, paiements par moyen |
| Dépenses | par catégorie, avec la part de chacune |

L'impression utilise le navigateur : choisir « Enregistrer en PDF » comme imprimante pour obtenir un PDF.
L'en-tête imprimé porte le nom de l'entreprise, le rapport, la période, le périmètre et la date.
Aucune ressource Internet n'est utilisée (pas de bibliothèque de graphiques ni de police externe).

## Définitions

- **Ventes retenues** : validées, retournées en partie ou en totalité ; brouillons et ventes annulées exclus.
  Une vente compte à sa date (`sale_date`), un retour à la date du retour.
- **CA** = total après remises ; **CA net** = CA − avoirs des retours validés.
- **Coût** = quantité (unité de base) × CUMP figé sur la ligne au moment de la validation ; un retour remis
  en stock retire son coût. **Marge** = CA net − coût net. Les produits non suivis en stock ont un coût nul.
- **Par produit** : la remise de pied de vente est répartie sur les lignes au prorata.
- **Stock faible** : quantité ≤ stock minimum de la fiche ; **rupture** : quantité ≤ 0. Un produit actif suivi
  en stock qui n'a jamais été reçu est en rupture (« jamais reçu »).
- **Dettes** : mêmes calculs que les fiches clients / fournisseurs (vues de V8). Elles concernent toute
  l'entreprise : un client n'appartient pas à une boutique, le filtre boutique ne s'y applique pas.
- **Paiements avec filtre boutique** : encaissements alloués aux ventes de la boutique et dépenses de la
  boutique (un règlement fournisseur n'est rattaché à aucune boutique).
- **Dépenses avec filtre boutique** : les dépenses générales (sans boutique) ne sont pas comptées.
- Jours, semaines et mois : calendrier de Ouagadougou ; la semaine commence le lundi.

## Droits et isolement

- Toutes les requêtes filtrent l'entreprise de l'utilisateur connecté (jeton).
- Un utilisateur limité à certaines boutiques (`user_store_locations`) ne voit que celles-ci et leurs dépôts ;
  demander une autre boutique ou un autre dépôt renvoie **403**. Une boutique ou un dépôt d'une autre
  entreprise renvoie **422** (inconnu).
- Les fonctions SQL sont en lecture seule, exécutées avec les droits SELECT du rôle applicatif.

## API

Toutes en `GET`, dates `aaaa-mm-jj` incluses (défaut : mois en cours), filtres facultatifs
`storeLocationId` et `stockLocationId`.

| Adresse | Paramètres propres |
|---|---|
| `/api/reports/dashboard` | — |
| `/api/reports/sales` | `groupBy` = `day` (≤ 400 jours), `week`, `month`, `all` |
| `/api/reports/products` | `sort` = `revenue`, `quantity`, `margin`, `lowMargin` ; `limit` ≤ 500 |
| `/api/reports/stock-alerts` | `kind` = `ALL`, `RUPTURE`, `FAIBLE` |
| `/api/reports/debts` | `kind` = `customers`, `suppliers` |
| `/api/reports/cash` | — (pas de dépôt) |
| `/api/reports/expenses` | — (pas de dépôt) |
| `/api/reports/{rapport}/csv` | `rapport` = `ventes`, `produits`, `stock`, `dettes-clients`, `dettes-fournisseurs`, `caisse`, `depenses` ; mêmes paramètres |

CSV : séparateur point-virgule, virgule décimale, dates jj/mm/aaaa, UTF-8 avec BOM (s'ouvre directement
dans Excel ou LibreOffice). Une cellule commençant par `=`, `+`, `-` ou `@` est préfixée d'une apostrophe.
L'export par produit contient tous les produits (l'écran en affiche 200).

## Base de données : V10

`V10__reports.sql` (nouvelle migration, V1 à V9 inchangées ; V9 ajoutée à la liste des migrations figées) :

- fonctions `fn_report_sales`, `fn_report_products`, `fn_report_stock_alerts`, `fn_report_payments`,
  `fn_report_expenses`, `fn_report_cash_movements`, `fn_report_cash_registers` ;
- index : retours par date, mouvements de caisse par date, soldes par dépôt, lignes de vente « couvrantes »
  (lecture sans accès à la table) et montants alloués par paiement (accélère aussi les vues d'encours de V8).

## Tests et performances

- Pack SQL : `database/tests/19b_v10_reports.sql` (chiffres exacts d'un mois de test : remise, retour,
  vente annulée, brouillon, marge au CUMP, filtres, isolement, droits) ; 252/252.
- Spring : `ReportIT` (écart avant / après une vente, permissions, gérant limité à sa boutique, isolement,
  licence expirée, CSV, paramètres invalides).
- Volume : `database/tests/31_perf_rapports.sh` sur 300 000 ventes par an, 10 boutiques, 20 000 produits ;
  résultats dans `database/tests/resultats_perf_rapports.txt`. Tableau de bord complet ≈ 2 s pour
  l'entreprise entière, ≈ 1,2 s filtré sur une boutique (≈ 30 000 ventes par an), dont ≈ 0,6 s pour les
  dettes clients (100 000 ventes à crédit). Un rapport annuel par mois ≈ 1,7 s ; l'export annuel par produit
  ≈ 4 s.
