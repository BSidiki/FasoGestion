# FasoGestion backend (étapes 3 et 4)

Spring Boot 4.2, Java 21, PostgreSQL 16, Flyway. Le contrat entre l'application et la base est décrit dans
[docs/CONTRAT_SPRING_POSTGRESQL.md](docs/CONTRAT_SPRING_POSTGRESQL.md).

## Structure
| Paquet | Rôle |
|---|---|
| `bf.fasogestion.db` | Passerelle `FasoGestionSql` (fonctions SQL), `FgError` (FG001 à FG011), traduction des erreurs |
| `bf.fasogestion.domain` | Entités JPA et repositories (étape 4), voir [docs/ETAPE4_JPA.md](docs/ETAPE4_JPA.md) |
| `bf.fasogestion.license` | `LicenseService` (vue `v_license_status`) |
| `bf.fasogestion.sales` | `SaleCheckoutService` : exemple de service transactionnel conforme au contrat |
| `bf.fasogestion.web` | Contrôleurs d'exemple et `ApiExceptionHandler` (réponses `application/problem+json`) |
| `src/main/resources/db/migration` | V1 à V6, copies **identiques** du pack figé (vérifié par test) |
| `database/` | Pack SQL de référence : migrations V1 à V6, tests SQL (`tests/run_all.sh`), `RAPPORT.md` |
| `docs/install_roles.sql` | Création des comptes `fasogestion_owner`, `fasogestion_app` et `fasogestion_api` |

## Lancer l'application
```bash
psql -U postgres -v owner_pw="'motdepasse1'" -v api_pw="'motdepasse2'" -f docs/install_roles.sql
FG_DB_URL=jdbc:postgresql://localhost:5432/fasogestion \
FG_DB_USER=fasogestion_api FG_DB_PASSWORD=motdepasse2 \
FG_DB_OWNER=fasogestion_owner FG_DB_OWNER_PASSWORD=motdepasse1 \
mvn spring-boot:run
```
Flyway applique V1 à V6 au démarrage avec le compte propriétaire, puis l'application se connecte avec `fasogestion_api`.

Depuis l'IDE, sans variables d'environnement : copier `docs/application-local.example.yml` en `./application-local.yml` (ignoré par git) et y mettre les mots de passe du poste. Ne jamais lancer l'application avec le compte `postgres` : un superutilisateur contourne les droits posés par V5.

## Tests
```bash
mvn verify        # 1 test unitaire + 44 tests d'intégration sur un vrai PostgreSQL
```
Les tests d'intégration ont besoin d'un PostgreSQL 16 et d'un compte administrateur qui peut créer des rôles et des bases :

| Variable | Défaut |
|---|---|
| `FG_IT_ADMIN_URL` | `jdbc:postgresql://localhost:5432/postgres` |
| `FG_IT_ADMIN_USER` / `FG_IT_ADMIN_PASSWORD` | `postgres` / `postgres` |
| `FG_IT_DB` | `fasogestion_it` (supprimée puis recréée à chaque campagne) |

Avec Docker : `docker run -d -p 5432:5432 -e POSTGRES_PASSWORD=postgres postgres:16`.
