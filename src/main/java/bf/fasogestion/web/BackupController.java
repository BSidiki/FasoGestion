package bf.fasogestion.web;

import bf.fasogestion.backup.BackupService;
import bf.fasogestion.backup.BackupService.RestoreRequest;
import bf.fasogestion.backup.BackupViews.BackupView;
import bf.fasogestion.backup.BackupViews.CopyResult;
import bf.fasogestion.backup.BackupViews.Drive;
import bf.fasogestion.backup.BackupViews.ExternalBackup;
import bf.fasogestion.backup.BackupViews.Overview;
import bf.fasogestion.backup.BackupViews.RestoreResult;
import bf.fasogestion.backup.BackupViews.VerifyResult;
import bf.fasogestion.security.CurrentUser;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Ecran Administration > Sauvegardes (permission BACKUP_MANAGE). Restaurer exige en plus SETTINGS_MANAGE,
 * le mot RESTAURER et le mot de passe de l'administrateur. Aucune licence exigee (V6 : sauvegarder est toujours
 * permis).
 */
@RestController
@RequestMapping("/api/backups")
@PreAuthorize("hasAuthority('BACKUP_MANAGE')")
public class BackupController {

    private final BackupService service;

    public BackupController(BackupService service) {
        this.service = service;
    }

    public record CreateRequest(String label) {}
    public record PathRequest(String path) {}
    public record CopyRequest(String destination) {}

    @GetMapping
    public Overview overview() {
        return service.overview();
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public BackupView create(CurrentUser user, @RequestBody(required = false) CreateRequest body) {
        return service.createManual(user, body == null ? null : body.label());
    }

    @GetMapping("/{name}/download")
    public ResponseEntity<Resource> download(@PathVariable String name) {
        Path p = service.file(name);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .body(new FileSystemResource(p));
    }

    @PostMapping("/{name}/verify")
    public VerifyResult verify(@PathVariable String name) {
        return service.verify(name);
    }

    @PostMapping("/{name}/restore")
    @PreAuthorize("hasAuthority('BACKUP_MANAGE') and hasAuthority('SETTINGS_MANAGE')")
    public RestoreResult restore(CurrentUser user, @PathVariable String name, @RequestBody RestoreRequest body) {
        return service.restore(user, name, body);
    }

    @PostMapping("/{name}/copy")
    public CopyResult copy(@PathVariable String name, @RequestBody CopyRequest body) {
        return service.copy(name, body.destination());
    }

    @DeleteMapping("/{name}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable String name) {
        service.delete(name);
    }

    @GetMapping("/drives")
    public List<Drive> drives() {
        return service.drives();
    }

    @GetMapping("/external")
    public List<ExternalBackup> external(CurrentUser user, @RequestParam String path) {
        return service.external(user, path);
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.CREATED)
    public BackupView importFile(CurrentUser user, @RequestBody PathRequest body) {
        return service.importFile(user, body.path());
    }

    @PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public BackupView upload(CurrentUser user, @RequestParam("file") MultipartFile file) throws IOException {
        return service.upload(user, file.getOriginalFilename(), file.getInputStream());
    }
}
