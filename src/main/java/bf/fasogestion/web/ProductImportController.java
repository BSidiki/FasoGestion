package bf.fasogestion.web;

import bf.fasogestion.catalog.importing.ImportDtos.ImportOptions;
import bf.fasogestion.catalog.importing.ImportDtos.ImportReport;
import bf.fasogestion.catalog.importing.ProductImportService;
import bf.fasogestion.catalog.importing.SpreadsheetReader;
import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.security.CurrentUser;
import java.io.IOException;
import java.util.UUID;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Import de produits depuis un fichier Excel (.xlsx) ou CSV : modele a telecharger, apercu, import.
 * PRODUCT_MANAGE ; la colonne « Stock initial » demande en plus STOCK_ADJUST (verifie par le service).
 */
@RestController
@RequestMapping("/api/products/import")
@PreAuthorize("hasAuthority('PRODUCT_MANAGE')")
public class ProductImportController {

    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ProductImportService service;

    public ProductImportController(ProductImportService service) {
        this.service = service;
    }

    @GetMapping("/template")
    public ResponseEntity<byte[]> template() {
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("modele-produits-fasogestion.xlsx").build().toString())
                .body(service.template());
    }

    /** Apercu : rien n'est enregistre. */
    @PostMapping(path = "/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportReport preview(CurrentUser user, @RequestParam("file") MultipartFile file,
                                @RequestParam(defaultValue = "false") boolean updateExisting,
                                @RequestParam(defaultValue = "true") boolean createCategories,
                                @RequestParam(required = false) UUID stockLocationId) throws IOException {
        return service.preview(user, file.getOriginalFilename(), bytes(file),
                new ImportOptions(updateExisting, createCategories, stockLocationId));
    }

    /** Import des lignes valides, tout ou rien. */
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportReport apply(CurrentUser user, @RequestParam("file") MultipartFile file,
                              @RequestParam(defaultValue = "false") boolean updateExisting,
                              @RequestParam(defaultValue = "true") boolean createCategories,
                              @RequestParam(required = false) UUID stockLocationId) throws IOException {
        return service.apply(user, file.getOriginalFilename(), bytes(file),
                new ImportOptions(updateExisting, createCategories, stockLocationId));
    }

    private static byte[] bytes(MultipartFile file) throws IOException {
        if (file.getSize() > SpreadsheetReader.MAX_FILE_BYTES) {
            throw new InvalidRequestException("Fichier trop gros (5 Mo au plus)");
        }
        return file.getBytes();
    }
}
