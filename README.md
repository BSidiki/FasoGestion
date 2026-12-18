# FasoGestion (backend étapes 3 à 5, interface étape 6)

Spring Boot 4.2, Java 21, PostgreSQL 16, Flyway. Le contrat entre l'application et la base est décrit dans
[docs/CONTRAT_SPRING_POSTGRESQL.md](docs/CONTRAT_SPRING_POSTGRESQL.md).

## Interface web (Angular)
L'interface se trouve dans [`frontend/`](frontend/). Guide de lancement sous Windows, commandes PowerShell comprises,
et utilisation depuis un téléphone sur le Wi-Fi de la boutique : [frontend/README.md](frontend/README.md).
En résumé, backend démarré, dans une deuxième fenêtre PowerShell :
```powershell
cd frontend
npm install      # une seule fois, Internet nécessaire
npm start        # puis ouvrir http://localhost:4200
```
Écrans et choix techniques : [docs/ETAPE6_ANGULAR.md](docs/ETAPE6_ANGULAR.md).

## Structure
| Paquet | Rôle |
|---|---|
| `bf.fasogestion.db` | Passerelle `FasoGestionSql` (fonctions SQL), `FgError` (FG001 à FG011), traduction des erreurs |
| `bf.fasogestion.domain` | Entités JPA et repositories (étape 4), voir [docs/ETAPE4_JPA.md](docs/ETAPE4_JPA.md) |
| `bf.fasogestion.license` | `LicenseService` (vue `v_license_status`) |
| `bf.fasogestion.security` | Spring Security : connexion, jeton JWT, permissions, périmètre des boutiques (étape 5) |
| `bf.fasogestion.catalog`, `partner`, `purchasing`, `stock`, `sales` | Services métier (étape 5), voir [docs/ETAPE5_API.md](docs/ETAPE5_API.md) |
| `bf.fasogestion.web` | Contrôleurs REST et `ApiExceptionHandler` (réponses `application/problem+json`) |
| `src/main/resources/db/migration` | V1 à V6, copies **identiques** du pack figé (vérifié par test), puis V7 (en-têtes figés) |
| `database/` | Pack SQL de référence : migrations V1 à V10, tests SQL (`tests/run_all.sh`), `RAPPORT.md` |
| `docs/install_roles.sql` | Création des comptes `fasogestion_owner`, `fasogestion_app` et `fasogestion_api` |
| `docs/premier_administrateur.sql` | Création d'une entreprise et de son premier administrateur |
| `frontend/` | Interface Angular (étape 6) |
| `bf.fasogestion.install`, `installateur/` | Installateur Windows tout-en-un (Java et PostgreSQL embarqués, services, pare-feu), voir [docs/INSTALLATEUR.md](docs/INSTALLATEUR.md) |

> **Installer chez un commerçant** : un seul fichier `FasoGestion-Installation-x.y.z.exe`, rien d'autre à installer
> ni à lancer. Comment le construire et l'utiliser : [docs/INSTALLATEUR.md](docs/INSTALLATEUR.md).

## Lancer l'application

### Premier démarrage sur un poste (Windows ou Linux), pas à pas
1. **Partir du clone git à jour**, pas d'une copie téléchargée en .zip : `git clone https://github.com/BSidiki/FasoGestion.git`
   puis, les fois suivantes, `git pull` dans ce même dossier. C'est **ce dossier-là** (celui qui contient `pom.xml`) qu'il
   faut ouvrir dans l'IDE et depuis lequel il faut lancer Maven.
2. **Créer les comptes PostgreSQL, une seule fois**, en tant que `postgres`, en choisissant deux mots de passe :
   ```bash
   psql -U postgres -v owner_pw="'motdepasse1'" -v api_pw="'motdepasse2'" -f docs/install_roles.sql
   ```
   Le script crée `fasogestion_owner` (Flyway), `fasogestion_api` (application), le rôle `fasogestion_app` et la base
   `fasogestion`. Sous Windows, `psql` se trouve dans `C:\Program Files\PostgreSQL\16\bin` (ou ajouter ce dossier au PATH).
3. **Créer `application-local.yml` à côté de `pom.xml`** en copiant `docs/application-local.example.yml`, puis remplacer
   les **deux** `changer-moi` : `spring.datasource.password` = mot de passe de `fasogestion_api`,
   `spring.flyway.password` = mot de passe de `fasogestion_owner`. Ne pas y mettre le compte `postgres` : un
   superutilisateur contourne les droits posés par V5. Sous Windows, vérifier que le Bloc-notes n'a pas ajouté `.txt`.
4. **Lancer** depuis ce même dossier : `mvn spring-boot:run`. Flyway applique les migrations avec `fasogestion_owner`,
   puis l'application se connecte avec `fasogestion_api`.

Si la connexion échoue, le démarrage affiche un message « APPLICATION FAILED TO START » qui dit quel compte a échoué,
dans quel dossier l'application a cherché `application-local.yml` et si elle l'a trouvé.

### Sans fichier local (serveur, script)
```bash
FG_DB_URL=jdbc:postgresql://localhost:5432/fasogestion \
FG_DB_USER=fasogestion_api FG_DB_PASSWORD=motdepasse2 \
FG_DB_OWNER=fasogestion_owner FG_DB_OWNER_PASSWORD=motdepasse1 \
FG_JWT_SECRET=$(openssl rand -base64 32) \
mvn spring-boot:run
```

## Tests
```bash
mvn verify        # 1 test unitaire + 66 tests d'intégration sur un vrai PostgreSQL
```
Les tests d'intégration ont besoin d'un PostgreSQL 16 et d'un compte administrateur qui peut créer des rôles et des bases :

| Variable | Défaut |
|---|---|
| `FG_IT_ADMIN_URL` | `jdbc:postgresql://localhost:5432/postgres` |
| `FG_IT_ADMIN_USER` / `FG_IT_ADMIN_PASSWORD` | `postgres` / `postgres` |
| `FG_IT_DB` | `fasogestion_it` (supprimée puis recréée à chaque campagne) |

Avec Docker : `docker run -d -p 5432:5432 -e POSTGRES_PASSWORD=postgres postgres:16`.
