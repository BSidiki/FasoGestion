package bf.fasogestion.backup;

import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Reglages des sauvegardes (prefixe fasogestion.backup). Voir docs/SAUVEGARDE.md.
 *
 * @param directory          dossier des sauvegardes, relatif au dossier de lancement (installateur Windows :
 *                           C:\ProgramData\FasoGestion\sauvegardes).
 * @param pgBin              dossier de pg_dump, pg_restore et psql. Vide : recherche automatique (dossier pgsql\bin a
 *                           cote du programme, PATH, puis C:\Program Files\PostgreSQL\NN\bin).
 * @param schedule           heure de la sauvegarde automatique (expression cron Spring, "-" pour la couper).
 * @param catchUp            au demarrage, sauvegarde automatique si la derniere a plus de 24 h (ordinateur eteint le soir).
 * @param keepAutomatic      nombre de sauvegardes automatiques gardees (les plus anciennes sont supprimees).
 * @param keepSafety         nombre de sauvegardes de securite (faites avant chaque restauration) gardees.
 * @param mirrorDirectory    second dossier (cle USB, disque externe, partage reseau) ou chaque sauvegarde
 *                           automatique est aussi copiee. Vide : pas de copie.
 * @param allowMultipleCompanies une sauvegarde contient TOUTE la base : si la base heberge plusieurs entreprises,
 *                           les actions depuis l'interface sont refusees, sauf si ce reglage vaut true.
 * @param toolTimeout        duree maximale d'un pg_dump / d'une restauration.
 * @param maintenanceWait    attente maximale de la fin des requetes en cours avant une restauration.
 */
@ConfigurationProperties("fasogestion.backup")
public record BackupProperties(@DefaultValue("sauvegardes") Path directory,
                               String pgBin,
                               @DefaultValue("0 30 19 * * *") String schedule,
                               @DefaultValue("true") boolean catchUp,
                               @DefaultValue("14") int keepAutomatic,
                               @DefaultValue("5") int keepSafety,
                               String mirrorDirectory,
                               @DefaultValue("false") boolean allowMultipleCompanies,
                               @DefaultValue("30m") Duration toolTimeout,
                               @DefaultValue("20s") Duration maintenanceWait) {

    public boolean hasMirror() {
        return mirrorDirectory != null && !mirrorDirectory.isBlank();
    }
}
