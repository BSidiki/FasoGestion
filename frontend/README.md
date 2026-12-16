# FasoGestion : interface web (Angular, étape 6)

Interface en français pour ordinateur et téléphone Android, montants en FCFA. Elle parle uniquement au backend
FasoGestion (adresses `/api/...`) : aucune police, icône ou bibliothèque n'est chargée depuis Internet pendant
l'utilisation. Internet n'est nécessaire qu'**une fois**, pour `npm install`.

Angular 22, composants autonomes, signaux, formulaires simples. Aucune autre dépendance.

## Écrans

| Menu | Ce qu'on peut faire |
|---|---|
| Connexion | Code entreprise + identifiant + mot de passe (jeton gardé dans le navigateur, 12 h) |
| Accueil | Ventes du jour, état des caisses, produits sous le minimum, dettes clients, licence |
| Point de vente | Recherche ou douchette (code-barres + Entrée), conditionnements (pièce, carton…), remise, client, espèces avec monnaie à rendre, Orange Money, Moov Money, paiements mixtes, vente à crédit, ticket imprimable. Le panier est gardé si la page se recharge. |
| Ventes, retours | Liste par période, détail, réimpression, annulation, encaissement du reste, retour client (remise en stock ou article abîmé, remboursement facultatif) |
| Clients et dettes, fournisseurs | Fiches, plafond de crédit, compte (documents non soldés, derniers paiements), règlement ciblé ou automatique |
| Caisse | Création des caisses, ouverture avec fond, apports et retraits, clôture avec écart, historique |
| Dépenses, paiements | Catégories, dépense en espèces ou mobile money, annulation |
| Achats | Commande (brouillon, confirmation), réception partielle ou totale dans un dépôt, bons de réception |
| Produits | Fiche, code-barres, catégories, conditionnements, prix historisés |
| Stock | État par dépôt et valeur, alertes, journal des mouvements, stock initial, pertes et casse |
| Transferts, inventaires | Entre dépôts ; inventaire avec chargement du stock théorique et correction à la validation |
| Utilisateurs et rôles | Comptes, rôles, permissions, boutiques autorisées, mot de passe |
| Licence | État de l'abonnement, code d'installation à envoyer au fournisseur, saisie de la clé reçue (administrateur) |
| Mon compte | Résumé de la licence, changement de mot de passe |

Le menu n'affiche que ce que les permissions de l'utilisateur autorisent ; le serveur revérifie tout.

## Lancer sous Windows (PowerShell), pas à pas

### 1. Une seule fois : installer Node.js
1. Télécharger **Node.js 24 LTS** (« Windows Installer (.msi) ») sur <https://nodejs.org> et l'installer avec les options par défaut.
2. **Fermer puis rouvrir** PowerShell, et vérifier :
   ```powershell
   node -v
   npm -v
   ```
   `node -v` doit afficher `v24...` (ou `v22.22` au moins).
3. Si PowerShell répond « l'exécution de scripts est désactivée sur ce système » quand vous tapez `npm`, autorisez
   les scripts pour votre compte seulement, une fois :
   ```powershell
   Set-ExecutionPolicy -Scope CurrentUser -ExecutionPolicy RemoteSigned
   ```
   Répondez `O` (Oui) si la question est posée.

### 2. Une seule fois : installer les modules de l'interface (Internet nécessaire)
Dans le dossier du clone git (celui qui contient `pom.xml`, par exemple `D:\FasoGestion`) :
```powershell
cd D:\FasoGestion
git pull
cd frontend
npm install
```
`npm install` crée le dossier `frontend\node_modules` (quelques minutes). À refaire seulement après un `git pull` qui
modifie `frontend\package.json`.

### 3. À chaque utilisation
1. **Démarrer le backend** dans une première fenêtre PowerShell, comme d'habitude, depuis le dossier qui contient `pom.xml` :
   ```powershell
   cd D:\FasoGestion
   mvn spring-boot:run
   ```
   Attendre la ligne `Started FasoGestionApplication`.
2. **Démarrer l'interface** dans une **deuxième** fenêtre PowerShell :
   ```powershell
   cd D:\FasoGestion\frontend
   npm start
   ```
   Attendre `Local: http://localhost:4200/`.
3. Ouvrir **http://localhost:4200** dans Chrome ou Edge, puis se connecter avec le code entreprise, l'identifiant et
   le mot de passe créés par `docs/premier_administrateur.sql`.

Pour arrêter : `Ctrl + C` dans chaque fenêtre.

### 4. Depuis un téléphone Android ou un autre poste de la boutique (même Wi-Fi, sans Internet)
1. À la place de `npm start`, lancer :
   ```powershell
   npm run start:reseau
   ```
2. Trouver l'adresse de l'ordinateur :
   ```powershell
   ipconfig
   ```
   Relever la ligne « Adresse IPv4 » de la carte Wi-Fi, par exemple `192.168.1.20`.
3. Sur le téléphone, ouvrir Chrome à l'adresse **http://192.168.1.20:4200** (avec votre adresse).
4. Si le téléphone n'arrive pas à se connecter, Windows bloque probablement le port. Ouvrir PowerShell **en tant
   qu'administrateur** (clic droit sur PowerShell, « Exécuter en tant qu'administrateur »), puis :
   ```powershell
   New-NetFirewallRule -DisplayName "FasoGestion 4200" -Direction Inbound -Protocol TCP -LocalPort 4200 -Action Allow -Profile Private
   ```
   Vérifier aussi que le Wi-Fi est déclaré en réseau **privé** (Paramètres > Réseau et Internet > Wi-Fi > votre réseau).

Les téléphones passent par l'ordinateur pour joindre l'API : seul le port 4200 doit être ouvert, pas le 8080.

## Problèmes fréquents

| Message | Cause et solution |
|---|---|
| « Le serveur FasoGestion ne répond pas » | Le backend n'est pas démarré (étape 3.1) ou s'est arrêté : regarder la première fenêtre PowerShell. |
| « Identifiants incorrects » | Code entreprise, identifiant ou mot de passe faux (le message est le même pour les trois, par sécurité). |
| « Votre session a expiré » | Le jeton dure 12 h, ou le backend a redémarré sans `jwt-secret` dans `application-local.yml` : se reconnecter. |
| `npm` n'est pas reconnu | Node.js n'est pas installé, ou PowerShell n'a pas été rouvert après l'installation. |
| `ng` n'est pas reconnu | Utiliser `npm start` (et non `ng serve`), depuis le dossier `frontend`. |
| Bandeau « Licence expirée » | Les ventes et achats sont bloqués par la base ; consultation, caisse et encaissement des dettes restent possibles. |

## Pour les développeurs
```powershell
npm start          # serveur de développement, http://localhost:4200, /api transmis à http://localhost:8080 (proxy.conf.json)
npm test           # tests unitaires (Vitest)
npm run build      # version optimisée dans dist\frontend\browser
```

Organisation de `src/app` :

| Dossier | Contenu |
|---|---|
| `core/` | `Api` (appels `/api`), `Auth` (session, permissions), intercepteur du jeton, gardes de route, messages d'erreur (`problem+json` → texte), formats FCFA et dates, listes de référence en cache, types de l'API (`models.ts`) |
| `shared/` | Recherche de produit (nom, référence, code-barres), pagination |
| `layout/` | Barre du haut, menu latéral (repliable sur téléphone), bandeau de licence, messages |
| `features/` | Un dossier par domaine (`pos`, `sales`, `partners`, `cash`, `expenses`, `payments`, `purchases`, `products`, `stock`, `admin`, `account`) |
| `nav.ts` | Menu et permissions de chaque écran (utilisé aussi par les gardes de route) |

Les adresses utilisent `#/` (par exemple `http://localhost:4200/#/vente`) : la version construite pourra être servie
telle quelle par le backend ou par n'importe quel serveur de fichiers du réseau local.
