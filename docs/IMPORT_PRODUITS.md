# Import de produits depuis un fichier (Excel ou CSV)

Écran **Produits → Importer un fichier** (`#/produits/importer`), réservé au droit `PRODUCT_MANAGE`.

## Pour le commerçant
1. **Télécharger le modèle Excel** : une feuille « Produits » (en-têtes + 2 exemples) et une feuille « Aide ».
   Les colonnes Référence et Code-barres sont au format Texte pour qu'Excel n'abîme pas les codes-barres.
2. **Choisir le fichier** (.xlsx ou .csv, glisser-déposer possible). Un aperçu ligne par ligne s'affiche :
   à créer, à mettre à jour, déjà présents, en erreur, avec la raison de chaque erreur. Rien n'est enregistré.
3. **Importer N produits** : les lignes valides sont enregistrées en une seule fois. Les lignes en erreur sont
   ignorées ; il suffit de corriger le fichier et de le rechoisir.

| Colonne | Obligatoire | Remarques |
|---|---|---|
| Nom | oui | 180 caractères au plus |
| Référence | non | unique ; sert à reconnaître un produit déjà présent |
| Code-barres | non | unique ; un code transformé par Excel (`6,00E+12`) est signalé |
| Catégorie | non | par son nom, sans tenir compte des accents ni des majuscules ; créée si absente (option) |
| Unité | non | code, nom ou symbole (`Sac`, `kg`, `pièce`...) ; Unité par défaut |
| Prix d'achat | non | 0 par défaut ; sert aussi de coût du stock initial |
| Prix de vente | oui (création) | prix de l'unité de base |
| Stock minimum | non | |
| Stock initial | non | demande un dépôt (choisi à l'écran) et le droit `STOCK_ADJUST` |
| Description | non | |

Les en-têtes sont reconnus avec des variantes (`Désignation`, `PV`, `Prix achat`, `Qté`, `Famille`...). Les
colonnes inconnues sont ignorées et listées dans l'aperçu. Nombres acceptés : `1250`, `1 250`, `1.250`,
`1250,50`, `1 500 F`.

**Produit déjà présent** : reconnu par sa référence, sinon son code-barres, sinon son nom exact (ligne sans
référence ni code-barres). Réimporter le même fichier ne crée donc pas de doublons. Par défaut il est laissé tel
quel ; avec l'option « Mettre à jour », son nom, sa catégorie, son stock minimum, sa description et les prix de
son unité de base sont remplacés par ceux du fichier (cellules vides = inchangé ; changement de prix historisé).
L'unité de base d'un produit existant n'est jamais changée.

**Stock initial** : passe par `fn_stock_initial` (mouvement `INITIAL_STOCK`, CUMP = prix d'achat). Ignoré, avec
un avertissement, si le produit a déjà des mouvements dans ce dépôt (faire un inventaire).

## API
| Méthode | Chemin | Rôle |
|---|---|---|
| GET | `/api/products/import/template` | modèle .xlsx |
| POST | `/api/products/import/preview` | aperçu (multipart `file`), rien n'est écrit |
| POST | `/api/products/import` | import (multipart `file`) |

Paramètres des deux POST : `updateExisting` (faux), `createCategories` (vrai), `stockLocationId`.
Réponse : `ImportReport` (compteurs, `problems` bloquants, `lines` avec `action` CREATE/UPDATE/SKIP/ERROR,
`errors`, `warnings`). `problems` non vide (dépôt manquant, droit de stock absent) → l'import répond 422.

## Choix techniques
- Pas de bibliothèque Excel : un .xlsx est un zip de XML, lu avec `java.util.zip` + StAX
  (`SpreadsheetReader`) ; le modèle est écrit de la même façon (`XlsxTemplate`). Protections : 5 Mo par fichier,
  40 Mo par XML décompressé, DTD et entités externes désactivées, 5 000 produits par fichier.
  Les anciens .xls et les .ods sont refusés avec un message qui dit comment réenregistrer le fichier.
- CSV : séparateur détecté (`;` Excel français, `,`, tabulation), UTF-8 sinon Windows-1252, guillemets gérés.
- Import **tout ou rien** (une transaction, `timeout = 300`) : si la base refuse une ligne, le message cite la
  ligne et rien n'est enregistré. Licence expirée → 403 FG011 comme pour une création à la main.
- Le contexte JPA est vidé tous les 100 produits. Mesure : 5 000 produits avec stock initial en ~31 s,
  aperçu ~1,3 s (PostgreSQL 16 local).
- Aucune migration : les écritures passent par `ProductService` et `fn_stock_initial`.

Tests : `ProductImportIT` (5 parcours sur vrai PostgreSQL) et `ProductImportParsingTest` (lecture, nombres,
en-têtes).
