# Sauvegarde et restauration

Écran **Administration > Sauvegardes** (permission `BACKUP_MANAGE`). Restaurer exige en plus `SETTINGS_MANAGE`,
le mot `RESTAURER` et le mot de passe de l'administrateur. Aucune licence n'est exigée : sauvegarder reste
toujours permis, même licence expirée (politique V6).

## Ce que fait l'écran

| Action | Détail |
|---|---|
| Sauvegarder maintenant | Toute la base dans un fichier `.fgbak`, avec une note facultative. Les autres postes continuent à travailler. |
| Sauvegarde automatique | Chaque jour à 19h30 par défaut, et au démarrage du serveur si la dernière a plus de 24 h. Les 14 dernières sont gardées. |
| Vérifier | Essai de restauration à blanc : la sauvegarde est rejouée entièrement dans la vraie base puis **annulée**. Prouve qu'elle se restaure. Les autres postes attendent quelques secondes. |
| Copier sur clé USB | Copie dans `<clé>\FasoGestion-sauvegardes\`, puis relecture et comparaison avec l'original. La clé doit être branchée sur l'ordinateur principal. |
| Télécharger / envoyer | Télécharge le fichier sur l'appareil, ou envoie un `.fgbak` depuis l'appareil vers le serveur. |
| Récupérer | Cherche les sauvegardes sur une clé USB ou dans un dossier et les importe (après une réinstallation, par exemple). |
| Restaurer | Guidée en deux étapes, voir ci-dessous. |

Les sauvegardes manuelles et importées ne sont jamais supprimées automatiquement.

## Comment la restauration protège les données

1. Contrôles : mot `RESTAURER`, mot de passe, sauvegarde de **votre** entreprise, empreinte SHA-256 intacte,
   version du schéma pas plus récente que le serveur.
2. **Sauvegarde de sécurité** de l'état actuel (`…_securite.fgbak`, les 5 dernières sont gardées).
3. Mode maintenance : les autres postes reçoivent « Restauration en cours » (503) au lieu d'être bloqués.
4. Un seul script dans **une seule transaction** (`psql --single-transaction`) : `DROP OWNED BY` le propriétaire
   du schéma, recréation du schéma et des données, puis contrôle du nombre de lignes de chaque table (comptées
   au moment de la sauvegarde, dans le même instantané que `pg_dump`). Au moindre écart ou erreur, PostgreSQL
   annule tout : la base reste exactement comme avant.
5. Connexions renouvelées, puis migrations Flyway si la sauvegarde vient d'une version plus ancienne.
6. Ligne `RESTORE` dans `audit_logs`. Tous les utilisateurs se reconnectent.

## Format du fichier `.fgbak`

Un ZIP ordinaire contenant `fasogestion-sauvegarde.json` (date, auteur, version du schéma, entreprises,
empreinte, nombre de lignes par table) et `base.dump` (`pg_dump --format=custom`). Le fichier **n'est pas
chiffré** : il contient toutes les données, mots de passe hachés compris. Rangez la clé USB en lieu sûr.

## Réglages (`application-local.yml` ou variables d'environnement)

| Réglage | Variable | Défaut |
|---|---|---|
| `fasogestion.backup.directory` | `FG_BACKUP_DIR` | `sauvegardes` (relatif au dossier de lancement ; installateur Windows : `C:\ProgramData\FasoGestion\sauvegardes`) |
| `fasogestion.backup.pg-bin` | `FG_PG_BIN` | vide : `pgsql\bin` à côté du programme (installateur), puis PATH, puis `C:\Program Files\PostgreSQL\NN\bin` (version la plus haute) |
| `fasogestion.backup.schedule` | `FG_BACKUP_SCHEDULE` | `0 30 19 * * *` (cron Spring : seconde minute heure… ; `-` pour couper) |
| `fasogestion.backup.keep-automatic` | `FG_BACKUP_KEEP` | `14` |
| `fasogestion.backup.mirror-directory` | `FG_BACKUP_MIRROR` | vide ; sinon chaque sauvegarde automatique y est aussi copiée (clé laissée branchée, disque externe) |
| `fasogestion.backup.keep-safety` | | `5` |
| `fasogestion.backup.catch-up` | | `true` |
| `fasogestion.backup.allow-multiple-companies` | | `false` : une sauvegarde contient toute la base, donc les actions sont refusées si la base contient plusieurs entreprises |

Exemple pour une installation manuelle sous Windows (PostgreSQL 17 installé à part) :

```yaml
fasogestion:
  backup:
    pg-bin: "C:/Program Files/PostgreSQL/17/bin"
    directory: "D:/FasoGestion/sauvegardes"
```

`pg_dump` doit être de la même version majeure que le serveur, ou plus récent : l'écran l'indique sinon.

## Comptes utilisés

Sauvegarde et restauration passent par le **propriétaire** du schéma (`spring.flyway.user`, en général
`fasogestion_owner`), avec son mot de passe transmis par la variable `PGPASSWORD` du processus, jamais sur la
ligne de commande. Le compte de l'application (`fasogestion_api`) ne peut ni tout lire ni recréer le schéma.
Les fichiers de travail (script SQL en clair) sont écrits dans `<dossier des sauvegardes>\.travail` et effacés
aussitôt.

## API

`GET /api/backups` (état, liste) · `POST /api/backups` · `POST /api/backups/{nom}/verify` ·
`POST /api/backups/{nom}/restore` `{confirmation, password}` · `POST /api/backups/{nom}/copy` `{destination}` ·
`GET /api/backups/{nom}/download` · `DELETE /api/backups/{nom}` · `GET /api/backups/drives` ·
`GET /api/backups/external?path=` · `POST /api/backups/import` `{path}` · `POST /api/backups/upload` (multipart `file`).
Erreurs : `BACKUP` (422, le message dit pourquoi et que rien n'a changé), `BACKUP_BUSY` (409), `MAINTENANCE` (503).

## Tests

`BackupIT` (vrai PostgreSQL, vrais `pg_dump` et `psql`) : sauvegarde, essai à blanc, modifications, restauration,
retour exact à l'état sauvegardé, application fonctionnelle ensuite, restauration de la sauvegarde de sécurité ;
fichier abîmé refusé sans toucher à la base ; écart de lignes qui annule toute la restauration ; version plus
récente refusée ; copie sur « clé », import, téléchargement, envoi ; rotation des automatiques.

Constat fait pendant ces essais : après un `pg_dump`/restauration, PostgreSQL réécrit l'affichage des contraintes
`CHECK (col IN (...))` (`ARRAY[('A'::character varying)::text]` au lieu de `(ARRAY['A'::character varying])::text[]`).
La contrainte est identique ; `JpaMappingIT` accepte désormais les deux écritures.
