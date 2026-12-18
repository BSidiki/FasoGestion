# Installateur Windows tout-en-un

Chez le commerçant, il n'y a **qu'un seul fichier à lancer** : `FasoGestion-Installation-x.y.z.exe`. Ensuite, rien à
démarrer à la main : FasoGestion démarre avec Windows, et l'interface s'ouvre dans le navigateur, sur l'ordinateur
comme sur les téléphones Android connectés au Wi-Fi de la boutique. **Internet n'est jamais nécessaire**, ni pour
installer ni pour travailler.

## Ce que l'installateur met en place

| Élément | Où | Rôle |
|---|---|---|
| Programme FasoGestion (serveur **et** interface) | `C:\Program Files\FasoGestion\fasogestion.jar` | Un seul programme : il sert l'interface et l'API sur le port 8080 |
| Java 21 (Temurin) | `C:\Program Files\FasoGestion\java` | Embarqué : rien à installer à part, n'interfère pas avec un autre Java |
| PostgreSQL 17 | `C:\Program Files\FasoGestion\pgsql` | Embarqué (voir ci-dessous) |
| Données, configuration, journaux | `C:\ProgramData\FasoGestion` | Base (`base\`), `application-local.yml`, `journaux\` |
| Service Windows **FasoGestionBase** | | La base de données, démarrage automatique |
| Service Windows **FasoGestion** | | Le serveur, démarrage automatique (redémarre seul en cas d'arrêt) |
| Règle de pare-feu **FasoGestion (interface web)** | | Port 8080 ouvert pour les téléphones du réseau local |
| Raccourcis | Bureau et menu Démarrer | FasoGestion, Adresse pour les téléphones, Journaux |

L'assistant ne pose que trois questions : le **nom de l'entreprise**, le **code entreprise** (celui qu'on tape à
la connexion, par exemple `WK`) et l'**identifiant + mot de passe du premier administrateur**.

Les mots de passe des comptes de la base (`fasogestion_owner`, `fasogestion_api`, `postgres`) et la clé des jetons
de connexion sont **tirés au hasard** pendant l'installation et écrits dans `C:\ProgramData\FasoGestion`. Le
commerçant ne les voit jamais et n'en a pas besoin. Ce dossier n'est lisible que par les administrateurs de
l'ordinateur et par les services.

## Pourquoi PostgreSQL est embarqué

On avait deux possibilités : demander au commerçant d'installer PostgreSQL lui-même (comme vous l'avez fait sur votre
poste), ou le mettre dans l'installateur de FasoGestion. **Il est embarqué**, pour quatre raisons :

1. **Un seul installateur, aucune question technique.** Un commerçant n'a pas à choisir un mot de passe `postgres`,
   un port ou une langue de base de données, et ne peut pas se tromper d'étape.
2. **Pas de conflit.** Notre PostgreSQL utilise son propre port (`55432`) et son propre service. S'il y a déjà un
   PostgreSQL sur l'ordinateur (par exemple votre PostgreSQL 17 sur le port 5432), les deux cohabitent sans se gêner.
3. **Fermé au réseau.** La base n'écoute que sur l'ordinateur lui-même : un téléphone ou un autre poste du Wi-Fi ne
   peut parler qu'au serveur FasoGestion, jamais directement à la base.
4. **Version maîtrisée.** Tous les clients ont la même version, celle avec laquelle FasoGestion est testé.

Le prix à payer : l'installateur est plus gros (environ 100 Mo), et c'est à nous de livrer les mises à jour de
PostgreSQL dans les nouvelles versions de l'installateur. Un changement de version **majeure** (17 → 18) demandera
une étape de conversion des données, à préparer le moment venu ; les correctifs (17.12 → 17.13) passent tout seuls.

## Construire l'installateur

### Méthode 1 : sur GitHub, sans rien installer

Le workflow **Installateur Windows** (`.github/workflows/installateur-windows.yml`) construit l'installateur sur une
machine Windows de GitHub **puis l'essaie pour de vrai** : installation silencieuse, connexion, redémarrage du
service, mise à jour par-dessus, désinstallation. Il se lance à chaque pull request et à chaque envoi sur `main`.

Pour récupérer le `.exe` : sur GitHub, onglet **Actions** → **Installateur Windows** → la dernière exécution verte →
en bas, **Artifacts** → `FasoGestion-Installation` (un .zip qui contient le .exe).

> ⚠️ Au 16/12/2026, GitHub refuse de lancer les workflows de votre compte : « *The job was not started because your
> account is locked due to a billing issue* ». Ce n'est pas lié au code : il faut régler la facturation sur
> <https://github.com/settings/billing> (même pour un dépôt public, où les Actions sont gratuites). Ensuite, sur la
> pull request, bouton **Re-run jobs**, ou onglet Actions → **Installateur Windows** → **Run workflow**.

### Méthode 2 : sur votre PC Windows

À faire une seule fois : installer **Inno Setup 6** depuis <https://jrsoftware.org/isdl.php> (fichier
`innosetup-6.x.x.exe`, options par défaut).

Ensuite, à chaque nouvelle version, dans PowerShell :

```powershell
cd D:\FasoGestion
git pull
powershell -ExecutionPolicy Bypass -File installateur\construire.ps1
```

Le premier lancement télécharge Node.js, Java, PostgreSQL et WinSW (environ 400 Mo, gardés ensuite dans
`installateur\cache`). Comptez 5 à 10 minutes. À la fin, le script affiche le chemin du fichier :

```
==> Installateur pret : D:\FasoGestion\installateur\sortie\FasoGestion-Installation-0.1.0.exe (... Mo)
```

Si `mvn` n'est pas reconnu dans PowerShell (Maven seulement dans IntelliJ), construisez d'abord le jar dans
IntelliJ avec le profil `interface` (fenêtre Maven → Profiles → cocher `interface` → Lifecycle → `package`), puis :

```powershell
powershell -ExecutionPolicy Bypass -File installateur\construire.ps1 -SansCompilation
```

## Avant le premier vrai client : la clé de licence

Tant que `fasogestion.license.public-key` est vide dans `src/main/resources/application.yml`, le programme accepte
les licences signées avec la **clé de TEST** du dépôt. Avant de livrer un installateur à un vrai client, générez
votre paire de clés éditeur et mettez la clé publique dans `application.yml` (voir `docs/LICENCE.md`), puis
reconstruisez l'installateur.

## Installer chez un commerçant

1. Copier `FasoGestion-Installation-x.y.z.exe` sur l'ordinateur de la boutique (clé USB).
2. Double-cliquer dessus. Windows demande l'autorisation d'apporter des modifications : **Oui**.
   (Si Windows SmartScreen affiche « Windows a protégé votre ordinateur » : **Informations complémentaires** →
   **Exécuter quand même**. Ce message disparaîtra quand l'installateur sera signé numériquement.)
3. Remplir le nom de l'entreprise, le code entreprise, puis l'identifiant et le mot de passe de l'administrateur.
4. Patienter une à deux minutes pendant « Configuration de la base et du service FasoGestion ».
5. Laisser cochée la case **Ouvrir FasoGestion maintenant** et cliquer **Terminer**. Se connecter avec le code
   entreprise, l'identifiant et le mot de passe choisis.
6. Menu **Licence** : envoyer le code d'installation et coller la clé reçue (voir `docs/LICENCE.md`).

### Les téléphones

Menu Démarrer → **FasoGestion** → **Adresse pour les téléphones** : un bloc-notes s'ouvre avec l'adresse à taper
dans Chrome sur le téléphone, par exemple `http://192.168.1.20:8080/`. Le téléphone doit être sur **le même Wi-Fi**
que l'ordinateur. Dans Chrome, menu ⋮ → **Ajouter à l'écran d'accueil** donne une icône FasoGestion.

Conseil : l'adresse de l'ordinateur peut changer quand la box redémarre. Pour l'éviter, réserver une adresse fixe
pour cet ordinateur dans les réglages de la box (« bail DHCP statique » ou « réservation d'adresse »).

## Mettre à jour

Lancer simplement le nouvel installateur sur l'ordinateur de la boutique. Il arrête les services, remplace le
programme, applique les nouvelles migrations de la base et redémarre tout. Aucune question n'est posée : les données,
les mots de passe, les utilisateurs et la licence sont gardés.

## Désinstaller

Panneau de configuration → Programmes → **FasoGestion** → Désinstaller. Les services et la règle de pare-feu sont
retirés. **Les données restent** dans `C:\ProgramData\FasoGestion` : une réinstallation retrouve tout. Pour tout
effacer définitivement, supprimer ce dossier à la main après la désinstallation.

## En cas de problème

- **Journaux** : menu Démarrer → FasoGestion → **Journaux FasoGestion**.
  - `installation-AAAAMMJJ-HHMMSS.log` : le déroulé de chaque installation, l'erreur éventuelle est à la fin ;
  - `FasoGestion.out.log` / `FasoGestion.err.log` : le serveur.
- **« Le port 8080 est déjà utilisé par un autre programme »** : un autre logiciel occupe le port. Sur **votre** PC de
  développement, c'est souvent `mvn spring-boot:run` ou IntelliJ : arrêtez-le, puis relancez l'installateur.
- **Une installation interrompue** se reprend en relançant le même installateur : chaque étape déjà faite est sautée.
- **Redémarrer FasoGestion** sans redémarrer l'ordinateur, dans PowerShell ouvert en administrateur :
  ```powershell
  Restart-Service FasoGestion
  ```
- **Vérifier l'installation** (services, pare-feu, connexion), dans PowerShell ouvert en administrateur, depuis le
  dossier du clone git :
  ```powershell
  powershell -ExecutionPolicy Bypass -File installateur\essai-ci.ps1 -Code WK -Login admin -MotDePasse 'votre-mot-de-passe'
  ```
- **Accès à la base pour le support** : le mot de passe du superutilisateur `postgres` est dans
  `C:\ProgramData\FasoGestion\postgres-superutilisateur.txt` (lisible par un administrateur seulement), port `55432` :
  ```powershell
  & "C:\Program Files\FasoGestion\pgsql\bin\psql.exe" -h localhost -p 55432 -U postgres -d fasogestion
  ```

## Pour les développeurs

- `mvn -Pinterface package` : construit aussi `frontend/` (Node.js téléchargé dans `target/node`) et le place dans
  le jar (`classpath:/static`). Sans le profil, `mvn verify` et `mvn spring-boot:run` ne changent pas.
- Hors `/api`, le serveur ne répond qu'aux lectures (GET) des fichiers de l'interface ; `index.html` est toujours
  revalidé pour qu'une mise à jour soit vue tout de suite.
- `java -jar fasogestion.jar installer preparer --dossier D` puis `installer base --dossier D [--parametres f]` :
  l'outil appelé par `installateur/configurer.ps1`. Il exécute `docs/install_roles.sql` et
  `docs/premier_administrateur.sql`, embarqués tels quels dans le jar : ces deux fichiers restent la seule source.
- Installation silencieuse (déploiement, tests) :
  `FasoGestion-Installation-x.y.z.exe /VERYSILENT /SUPPRESSMSGBOXES /CODE=WK /NOM="Ma boutique" /LOGIN=admin /MOTDEPASSE=...`
  (code de sortie 10 si la configuration a échoué).
