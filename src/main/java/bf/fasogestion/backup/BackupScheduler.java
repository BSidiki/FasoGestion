package bf.fasogestion.backup;

import java.time.Duration;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Sauvegarde automatique : chaque jour a l'heure de fasogestion.backup.schedule, et au demarrage si la
 * derniere a plus de 24 h (ordinateur de la boutique souvent eteint a l'heure prevue).
 */
@Component
public class BackupScheduler {

    private static final Logger log = LoggerFactory.getLogger(BackupScheduler.class);

    private final BackupService service;
    private final BackupProperties props;
    private final TaskScheduler scheduler;

    public BackupScheduler(BackupService service, BackupProperties props, TaskScheduler scheduler) {
        this.service = service;
        this.props = props;
        this.scheduler = scheduler;
    }

    @Scheduled(cron = "${fasogestion.backup.schedule:0 30 19 * * *}", zone = "Africa/Ouagadougou")
    public void daily() {
        service.runAutomatic("planifiee");
    }

    @EventListener(ApplicationReadyEvent.class)
    public void catchUp() {
        if (!props.catchUp() || "-".equals(props.schedule().trim())) return;
        // laisse le serveur finir de demarrer et les postes se connecter
        scheduler.schedule(() -> {
            try {
                if (service.sinceLastAutomatic().compareTo(Duration.ofHours(24)) > 0) {
                    service.runAutomatic("rattrapage au demarrage");
                }
            } catch (RuntimeException e) {
                log.warn("Rattrapage de la sauvegarde automatique impossible : {}", e.getMessage());
            }
        }, Instant.now().plus(Duration.ofMinutes(2)));
    }
}
