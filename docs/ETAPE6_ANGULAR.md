# FasoGestion : interface Angular (étape 6)

**Résultat :** une interface web en français, utilisable sur ordinateur et sur téléphone Android, couvre toutes les
API des étapes 5 : point de vente, ventes et retours, clients et dettes, fournisseurs, caisse, dépenses, paiements,
achats et réceptions, produits et prix, stock, transferts, inventaires, utilisateurs et rôles, licence. Elle est dans
`frontend/` ; le lancement sous Windows est décrit pas à pas dans [frontend/README.md](../frontend/README.md).

Côté backend, une seule addition : `GET /api/store-locations` (boutiques accessibles à l'utilisateur), testée.

## 1. Choix techniques

| Sujet | Choix | Pourquoi |
|---|---|---|
| Version | Angular 22, composants autonomes, signaux, chargement des écrans à la demande | Version actuelle ; premier chargement léger sur téléphone |
| Dépendances | Aucune en dehors d'Angular (pas de bibliothèque graphique, pas de police ni d'icône en ligne) | Fonctionnement en réseau local sans Internet ; formats français fournis par le navigateur (`Intl`) |
| Appels | Adresses relatives `/api/...` ; en développement, `proxy.conf.json` les transmet à `http://localhost:8080` | Une seule adresse à ouvrir sur les téléphones (port 4200), pas de CORS à régler pour chaque adresse IP |
| Connexion | `POST /api/auth/login` ; jeton gardé dans le navigateur du poste ; `GET /api/auth/me` relu à l'ouverture | Les permissions changées par un administrateur sont prises en compte sans reconnexion |
| Permissions | Menu et gardes de route calculés à partir des permissions (`nav.ts`) | Le vendeur ne voit que ses écrans ; le serveur reste le seul juge (403) |
| Erreurs | `problem+json` traduit en phrase : `detail` du serveur (FG001…FG011), cas « serveur injoignable », 400, 403, 503 | Le commerçant lit « Stock insuffisant… », pas un code |
| Adresses | `#/vente`, `#/achats/…` | La version construite pourra être servie telle quelle par n'importe quel serveur, y compris Spring Boot |
| Montants | `12 500 FCFA`, centimes affichés seulement s'il y en a (avoirs au prorata) ; arrondis au centime comme la base | Habitudes locales ; mêmes totaux que les `CHECK` SQL |

## 2. Point de vente

- Recherche par nom, référence ou code-barres ; une douchette qui tape le code puis Entrée ajoute le produit.
- Choix du conditionnement par ligne (pièce, carton de 24…), au prix de vente du conditionnement, modifiable.
- Avertissement si la quantité dépasse le stock connu ; la base tranche (FG001) au moment d'encaisser.
- Paiements mixtes : les paiements électroniques d'abord, puis les espèces, plafonnées au reste dû ; le surplus
  d'espèces est affiché comme **monnaie à rendre** et n'est pas envoyé au serveur.
- Reste à payer accepté seulement si un client est choisi (vente à crédit) ; la base contrôle le plafond.
- Espèces refusées tant qu'aucune caisse de la boutique n'est ouverte (lien direct vers l'ouverture).
- Une seule requête `POST /api/sales/counter` : si la base refuse, rien n'est écrit et le panier reste en place.
- Ticket imprimable (format 80 mm) ; le panier est gardé dans le navigateur si la page se recharge.

## 3. Addition côté backend : `GET /api/store-locations`

Aucune API ne listait les boutiques (points de vente), alors que la vente, la caisse, les dépenses et
l'administration des utilisateurs en ont besoin.

| Point d'entrée | Permission | Réponse |
|---|---|---|
| `GET /api/store-locations` | connecté | `[{id, code, name, address, phone, active, isDefault, defaultStockLocationId, stockLocationIds}]`, limitée aux boutiques de l'utilisateur (`user_store_locations`, liste vide = toutes) |

Test ajouté dans `StockIT` : l'administrateur voit PV1 (par défaut, dépôt D1) et PV2 ; le vendeur limité à PV2 ne voit
que PV2. Aucune migration.

## 4. Vérifications faites

- `npm run build` sans erreur ni avertissement (TypeScript strict, `strictTemplates`) ; `npm test` : 5 tests de formats.
- Parcours complet dans Chromium contre le vrai backend et PostgreSQL 16, sans erreur dans la console : connexion,
  création de caisse et ouverture, fournisseur, client avec plafond, produit avec carton de 24, achat confirmé et
  réceptionné, vente espèces avec monnaie rendue, vente à crédit, règlement depuis le compte client, retour partiel
  (avoir 2 900 FCFA), dépense en espèces, paiement fournisseur Orange Money, inventaire, apport/retrait et clôture
  de caisse (attendu 10 750 FCFA, cohérent avec les opérations), utilisateur vendeur et son menu réduit, mauvais mot
  de passe.
- Même parcours de vente sur un écran de téléphone (Pixel 5) : menu repliable, panier et ticket lisibles.
- `mvn verify` : tout passe, dont 79 tests d'intégration sur PostgreSQL 16 (avec le nouveau test de `StockIT`) et 0 échec.

## 5. Pour la suite

- Servir la version construite par Spring Boot (un seul programme et un seul port à ouvrir sur le poste principal).
- Rapports (ventes par période, marge, valeur du stock).
- Administration des boutiques et des dépôts (il faut aujourd'hui passer par SQL pour un second dépôt).
- Impression directe sur imprimante thermique, si les boutiques en ont.
