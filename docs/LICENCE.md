# Licences FasoGestion : clés signées, vérifiées sans Internet

## En deux phrases

Le commerçant envoie à l'éditeur son **code d'installation** (affiché dans *Administration > Licence*).
L'éditeur fabrique avec sa **clé privée** une clé de licence valable pour cette entreprise seulement ; le commerçant
la colle dans le même écran, et l'application la vérifie sur place, sans Internet, avec la **clé publique** de l'éditeur.

## Pourquoi un commerçant ne peut pas se fabriquer une licence

C'est le principe d'un tampon officiel. La clé contient l'entreprise, la formule et les dates, et elle est
« tamponnée » (signature Ed25519) avec la clé privée de l'éditeur, qui ne quitte jamais l'ordinateur de l'éditeur.
L'application n'a que la clé publique : elle sait **reconnaître** le tampon, pas le **fabriquer**.

| Ce qu'un commerçant pourrait tenter | Résultat |
|---|---|
| Inventer une clé | Refusée : signature invalide |
| Modifier une clé reçue (date de fin, formule) | Refusée : un seul caractère changé casse la signature |
| Réutiliser la clé d'un autre commerçant | Refusée : elle porte le code d'installation de l'autre entreprise |
| Réenregistrer une ancienne clé | Refusée : chaque numéro de clé ne s'enregistre qu'une fois, et une clé ne raccourcit pas la licence en cours |
| Passer par l'application pour écrire directement la licence en base | Impossible : depuis V9, le compte de l'application n'a plus le droit d'écrire les tables `subscriptions` et `licenses` ; seule la fonction `fn_activate_license` le fait, après vérification de la signature |

Limite honnête : quelqu'un qui connaît le mot de passe **administrateur de PostgreSQL** de la boutique peut modifier
la base à la main, comme pour tout logiciel installé chez le client. D'où la règle d'installation : le commerçant
reçoit ses identifiants FasoGestion, **jamais** les mots de passe `postgres` ni `fasogestion_owner`.

## Format d'une clé

`FG1.<contenu>.<signature>` (environ 330 caractères, à envoyer par WhatsApp ou courriel ; les retours à la ligne
ajoutés par la messagerie sont ignorés).

- contenu : JSON en Base64 URL, par exemple
  `{"v":1,"serial":"FG-20261216-YP98C6","store":"<code d'installation>","storeCode":"WK","plan":"PRO","period":"YEARLY","starts":"2026-12-16","ends":"2027-12-15","issued":"2026-12-16"}`
- signature : Ed25519 de ces octets, en Base64 URL.

La clé est valable du jour `starts` 00:00 au jour `ends` 23:59 inclus (heure de Ouagadougou). Ensuite viennent
les jours de grâce de la formule (7 par défaut, voir V6). Le code d'installation est l'identifiant de l'entreprise
(`stores.id`) : il change si l'entreprise est recréée, pas lors d'une sauvegarde/restauration.

## Essai rapide sous Windows (clé de TEST)

Tant que `fasogestion.license.public-key` est vide, le serveur accepte les clés faites avec la clé de **test** du
dépôt (`tools\licence\test\`). L'écran Licence affiche alors un bandeau jaune « Clés de TEST ».

1. Démarrer le backend et l'interface comme d'habitude, se connecter en administrateur, ouvrir **Licence**,
   cliquer **Copier le code**.
2. Dans PowerShell, depuis le dossier du dépôt (Java 21 suffit, pas besoin de Maven) :

   ```powershell
   cd D:\FasoGestion
   java tools\licence\FasoLicence.java signer --cle-privee tools\licence\test\cle-TEST-privee.txt `
        --entreprise COLLER-ICI-LE-CODE --code WK --formule PRO --periode ANNUEL --debut 2026-12-16
   ```

   La dernière ligne affichée, qui commence par `FG1.`, est la clé. (Le `` ` `` en fin de ligne sert à continuer
   la commande sur la ligne suivante ; on peut aussi tout écrire sur une seule ligne.)
3. Coller la clé dans **Enregistrer une clé** : l'état passe à *Active*, catalogue et ventes sont débloqués.

Formules : `ESSENTIEL`, `PRO`, `MULTI`. Période : `MENSUEL` ou `ANNUEL` ; `--fin AAAA-MM-JJ` facultatif
(sinon début + 1 mois ou 1 an, moins un jour). `--serie` facultatif (sinon numéro tiré au hasard).

Le code d'installation se lit aussi en base :

```powershell
& "C:\Program Files\PostgreSQL\17\bin\psql.exe" -U fasogestion_owner -d fasogestion -c "SELECT id, code, name FROM stores"
```

Pour relire une clé reçue et vérifier sa signature :

```powershell
java tools\licence\FasoLicence.java lire --cle-publique tools\licence\test\cle-TEST-publique.txt FG1.xxxx.yyyy
```

## Avant le premier vrai client (à faire une seule fois)

1. Générer la paire de clés de l'éditeur **hors du dépôt** :

   ```powershell
   java tools\licence\FasoLicence.java cles D:\FasoGestion-editeur
   ```

2. `D:\FasoGestion-editeur\editeur-cle-privee.txt` : **secrète**. La sauvegarder sur deux supports hors de
   l'ordinateur (clé USB rangée, coffre). Si elle est perdue, on ne peut plus fabriquer de clés pour les
   installations existantes ; si elle fuit, n'importe qui peut en fabriquer. Le `.gitignore` refuse ce nom de fichier.
3. Copier le contenu de `editeur-cle-publique.txt` (une ligne qui commence par `MCow`) dans
   `src/main/resources/application.yml` à la place de la valeur vide de `fasogestion.license.public-key`
   (ou dans la variable d'environnement `FG_LICENSE_PUBLIC_KEY`). La clé publique n'est pas secrète : elle peut
   être commitée. Le bandeau « Clés de TEST » disparaît.
4. À partir de là, les clés se signent avec `--cle-privee D:\FasoGestion-editeur\editeur-cle-privee.txt`, et les
   clés de test sont refusées.

## Renouvellement, changement de formule, révocation

- Renouvellement ou changement de formule : l'éditeur signe une nouvelle clé (nouveau numéro) ; le commerçant
  la colle. L'ancien abonnement passe en `CANCELLED`, l'ancienne clé en `EXPIRED`. Une clé qui se termine avant
  la licence en cours est refusée. Passer à une formule plus petite échoue (FG009) si l'entreprise a plus
  d'utilisateurs ou de boutiques actifs que la nouvelle formule n'en permet.
- Révocation : hors ligne, l'éditeur ne peut pas désactiver une licence à distance. Sur place, le propriétaire
  du schéma peut forcer `UPDATE subscriptions SET status = 'EXPIRED' ...` (V6) ; une nouvelle clé de l'éditeur
  lève ensuite la révocation.

## Côté technique

- `V9__license_activation.sql` : `fn_activate_license` (SECURITY DEFINER, droit `SETTINGS_MANAGE` revérifié,
  erreurs FG012), colonne `subscriptions.license_id`, colonnes d'affichage ajoutées à `v_license_status`,
  retrait des droits d'écriture de `fasogestion_app` sur `subscriptions` et `licenses`.
- `bf.fasogestion.license.LicenseKeyVerifier` (signature, format), `LicenseService.activate` (entreprise, date,
  doublon), `POST /api/license/activate {"key": "FG1..."}` réservé à `SETTINGS_MANAGE`, possible même licence
  expirée. `GET /api/license` renvoie en plus `installationCode`, `planName`, `licenseSerial`, `testKey`...
- Erreurs : clé illisible, modifiée, d'une autre entreprise, expirée ou déjà enregistrée → 422 `VALIDATION` avec
  un message en français ; règle refusée par la base → 422 `FG012` ; vendeur → 403.
- Tests : `database/tests/19_v9_license_activation.sql` (pack SQL), `LicenseIT` (dont un parcours qui lance
  l'outil `FasoLicence.java` comme l'éditeur).
