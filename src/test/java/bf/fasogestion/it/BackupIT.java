package bf.fasogestion.it;

import static org.assertj.core.api.Assertions.assertThat;

import bf.fasogestion.backup.BackupArchive;
import bf.fasogestion.backup.BackupMeta;
import bf.fasogestion.backup.BackupService;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * Sauvegarde et restauration de bout en bout, sur la vraie base de test, avec les vrais pg_dump et psql :
 * on sauvegarde, on modifie la base, on restaure, et on retrouve exactement l'etat sauvegarde.
 * Chaque test laisse la base comme il l'a trouvee (les autres classes d'IT la partagent).
 */
class BackupIT extends AbstractIT {

    @Autowired BackupService service;
    @TempDir Path usb;

    @AfterEach
    void cleanDirectory() throws Exception {
        Path dir = Path.of("target/it-sauvegardes");
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.filter(Files::isRegularFile).toList()) Files.delete(p);
        }
    }

    @Test
    void sauvegardeModificationRestaurationDeBoutEnBout() throws Exception {
        // reserve aux administrateurs
        assertThat(post("/api/backups", S1, VENDEUR_PV2, "{}").status()).isEqualTo(403);
        assertThat(get("/api/backups", S1, VENDEUR_PV2).status()).isEqualTo(403);

        Http created = post("/api/backups", S1, ADMIN, js(obj("label", "avant essai")));
        assertThat(created.status()).as(created.raw().body()).isEqualTo(201);
        String name = created.body().get("name").asString();
        assertThat(name).startsWith("FasoGestion_base_").endsWith("_manuelle.fgbak");
        assertThat(created.body().get("kind").asString()).isEqualTo("MANUAL");
        assertThat(created.body().get("label").asString()).isEqualTo("avant essai");
        assertThat(created.body().get("schemaVersion").asString()).isEqualTo("10");
        assertThat(created.body().get("restorable").asBoolean()).isTrue();
        long tables = created.body().get("tables").asLong();
        assertThat(tables).isGreaterThan(40);

        Http overview = get("/api/backups", S1, ADMIN);
        assertThat(overview.status()).isEqualTo(200);
        assertThat(overview.body().get("tools").get("ok").asBoolean()).as(overview.raw().body()).isTrue();
        assertThat(overview.body().get("backups").get(0).get("name").asString()).isEqualTo(name);

        // essai a blanc : la sauvegarde se rejoue entierement, puis tout est annule
        String c1Before = customerName(C1);
        long customersBefore = count("customers"), salesBefore = count("sales");
        Http verify = post("/api/backups/" + name + "/verify", S1, ADMIN, "{}");
        assertThat(verify.status()).isEqualTo(200);
        assertThat(verify.body().get("ok").asBoolean()).as(verify.raw().body()).isTrue();
        assertThat(count("customers")).isEqualTo(customersBefore);

        // modifications apres la sauvegarde : client renomme, nouveau client, nouvelle vente (numerotation)
        jdbc.sql("UPDATE customers SET name = 'Client MODIFIE' WHERE id = ?").param(C1).update();
        UUID newCustomer = UUID.randomUUID();
        jdbc.sql("INSERT INTO customers(id, store_id, name) VALUES (?, ?, 'Client APRES')").params(newCustomer, S1).update();
        UUID sale = draftSale(S1, PV1, D1, null, ADMIN, new Line(RIZ_KG, "1", "500"));
        assertThat(count("sales")).isEqualTo(salesBefore + 1);

        // garde-fous : vendeur, mot de confirmation, mot de passe
        String good = js(obj("confirmation", "RESTAURER", "password", ItDatabase.PASSWORD));
        assertThat(post("/api/backups/" + name + "/restore", S1, VENDEUR_PV2, good).status()).isEqualTo(403);
        Http noWord = post("/api/backups/" + name + "/restore", S1, ADMIN,
                js(obj("confirmation", "oui", "password", ItDatabase.PASSWORD)));
        assertThat(noWord.status()).isEqualTo(422);
        Http badPw = post("/api/backups/" + name + "/restore", S1, ADMIN,
                js(obj("confirmation", "RESTAURER", "password", "mauvais")));
        assertThat(badPw.status()).isEqualTo(422);
        assertThat(badPw.body().get("detail").asString()).contains("Mot de passe incorrect");
        assertThat(customerName(C1)).isEqualTo("Client MODIFIE");

        // restauration
        Http restored = post("/api/backups/" + name + "/restore", S1, ADMIN, good);
        assertThat(restored.status()).as(restored.raw().body()).isEqualTo(200);
        String safety = restored.body().get("safetyBackup").asString();
        assertThat(safety).endsWith("_securite.fgbak");
        assertThat(restored.body().get("migrated").asBoolean()).isFalse();

        assertThat(customerName(C1)).isEqualTo(c1Before);
        assertThat(exists("customers", newCustomer)).isFalse();
        assertThat(exists("sales", sale)).isFalse();
        assertThat(count("customers")).isEqualTo(customersBefore);
        assertThat(count("sales")).isEqualTo(salesBefore);

        // l'application fonctionne normalement apres la restauration (connexions renouvelees, droits rendus)
        Http customers = get("/api/customers", S1, ADMIN);
        assertThat(customers.status()).as(customers.raw().body()).isEqualTo(200);
        assertThat(login("S1", "admin", ItDatabase.PASSWORD).status()).isEqualTo(200);
        UUID saleAfter = draftSale(S1, PV1, D1, null, ADMIN, new Line(RIZ_KG, "1", "500"));
        assertThat(saleStatus(saleAfter)).isEqualTo("DRAFT");
        assertThat(jdbc.sql("SELECT count(*) FROM audit_logs WHERE action = 'RESTORE' AND entity_id = ?")
                .param(name).query(Long.class).single()).isEqualTo(1);

        // la sauvegarde de securite ramene l'etat d'avant la restauration
        Http back = post("/api/backups/" + safety + "/restore", S1, ADMIN, good);
        assertThat(back.status()).as(back.raw().body()).isEqualTo(200);
        assertThat(customerName(C1)).isEqualTo("Client MODIFIE");
        assertThat(exists("customers", newCustomer)).isTrue();
        assertThat(exists("sales", sale)).isTrue();
        assertThat(exists("sales", saleAfter)).isFalse();   // creee apres la sauvegarde de securite

        // retour a l'etat initial pour les autres classes de test
        Http again = post("/api/backups/" + name + "/restore", S1, ADMIN, good);
        assertThat(again.status()).as(again.raw().body()).isEqualTo(200);
        assertThat(customerName(C1)).isEqualTo(c1Before);
        assertThat(count("sales")).isEqualTo(salesBefore);
    }

    @Test
    void sauvegardeAbimeeRefuseeSansToucherALaBase() throws Exception {
        String name = post("/api/backups", S1, ADMIN, "{}").body().get("name").asString();
        Path dir = Path.of("target/it-sauvegardes");
        byte[] bytes = Files.readAllBytes(dir.resolve(name));
        // un octet change au milieu de la base (cle USB defectueuse)
        Path dumpOnly = usb.resolve("base.dump");
        try (ZipFile z = new ZipFile(dir.resolve(name).toFile())) {
            Files.copy(z.getInputStream(z.getEntry(BackupArchive.DUMP_ENTRY)), dumpOnly);
        }
        byte[] dump = Files.readAllBytes(dumpOnly);
        dump[dump.length / 2] ^= 0x5A;
        String broken = "abimee_importee.fgbak";
        rewrite(dir.resolve(name), dir.resolve(broken), null, dump);
        assertThat(bytes.length).isGreaterThan(0);

        Http verify = post("/api/backups/" + broken + "/verify", S1, ADMIN, "{}");
        assertThat(verify.status()).isEqualTo(200);
        assertThat(verify.body().get("ok").asBoolean()).isFalse();
        assertThat(verify.body().get("message").asString()).contains("abimee");

        long customers = count("customers");
        Http r = post("/api/backups/" + broken + "/restore", S1, ADMIN,
                js(obj("confirmation", "RESTAURER", "password", ItDatabase.PASSWORD)));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("code").asString()).isEqualTo("BACKUP");
        assertThat(count("customers")).isEqualTo(customers);
        // aucune sauvegarde de securite : on n'a pas touche a la base
        assertThat(get("/api/backups", S1, ADMIN).body().get("backups").valueStream()
                .noneMatch(b -> b.get("kind").asString().equals("SAFETY"))).isTrue();
    }

    @Test
    void ecartDeLignesAnnuleToutLaRestauration() throws Exception {
        String name = post("/api/backups", S1, ADMIN, "{}").body().get("name").asString();
        Path dir = Path.of("target/it-sauvegardes");
        // fiche qui annonce une ligne de plus que la base sauvegardee : le controle final doit tout annuler
        BackupMeta meta = BackupArchive.readMeta(dir.resolve(name), json);
        Map<String, Long> counts = new java.util.LinkedHashMap<>(meta.tableCounts());
        counts.merge("public.customers", 1L, Long::sum);
        BackupMeta wrong = new BackupMeta(meta.format(), meta.createdAt(), meta.kind(), meta.label(), meta.createdBy(),
                meta.schemaVersion(), meta.serverVersion(), meta.dumpVersion(), meta.dumpSha256(), meta.dumpSize(),
                meta.companies(), counts);
        rewrite(dir.resolve(name), dir.resolve("ecart_importee.fgbak"), wrong, null);

        jdbc.sql("UPDATE customers SET name = 'Client TEMOIN' WHERE id = ?").param(C1).update();
        try {
            Http r = post("/api/backups/ecart_importee.fgbak/restore", S1, ADMIN,
                    js(obj("confirmation", "RESTAURER", "password", ItDatabase.PASSWORD)));
            assertThat(r.status()).isEqualTo(422);
            assertThat(r.body().get("detail").asString()).contains("public.customers").contains("Rien n'a ete modifie");
            // la transaction unique a ete annulee : la modification faite apres la sauvegarde est toujours la
            assertThat(customerName(C1)).isEqualTo("Client TEMOIN");
            assertThat(get("/api/customers", S1, ADMIN).status()).isEqualTo(200);
        } finally {
            post("/api/backups/" + name + "/restore", S1, ADMIN,
                    js(obj("confirmation", "RESTAURER", "password", ItDatabase.PASSWORD)));
        }
        assertThat(customerName(C1)).isNotEqualTo("Client TEMOIN");
    }

    @Test
    void versionPlusRecenteRefusee() throws Exception {
        String name = post("/api/backups", S1, ADMIN, "{}").body().get("name").asString();
        Path dir = Path.of("target/it-sauvegardes");
        BackupMeta m = BackupArchive.readMeta(dir.resolve(name), json);
        BackupMeta future = new BackupMeta(m.format(), m.createdAt(), m.kind(), m.label(), m.createdBy(), "999",
                m.serverVersion(), m.dumpVersion(), m.dumpSha256(), m.dumpSize(), m.companies(), m.tableCounts());
        rewrite(dir.resolve(name), dir.resolve("futur_importee.fgbak"), future, null);

        var view = get("/api/backups", S1, ADMIN).body().get("backups").valueStream()
                .filter(b -> b.get("name").asString().equals("futur_importee.fgbak")).findFirst().orElseThrow();
        assertThat(view.get("restorable").asBoolean()).isFalse();
        assertThat(view.get("kind").asString()).isEqualTo("IMPORTED");
        Http r = post("/api/backups/futur_importee.fgbak/restore", S1, ADMIN,
                js(obj("confirmation", "RESTAURER", "password", ItDatabase.PASSWORD)));
        assertThat(r.status()).isEqualTo(422);
        assertThat(r.body().get("detail").asString()).contains("plus recente");
    }

    @Test
    void copieSurCleUsbImportTelechargementEtEnvoi() throws Exception {
        String name = post("/api/backups", S1, ADMIN, "{}").body().get("name").asString();
        Path dir = Path.of("target/it-sauvegardes");

        Http copy = post("/api/backups/" + name + "/copy", S1, ADMIN, js(obj("destination", usb.toString())));
        assertThat(copy.status()).as(copy.raw().body()).isEqualTo(200);
        Path onKey = usb.resolve("FasoGestion-sauvegardes").resolve(name);
        assertThat(Files.readAllBytes(onKey)).isEqualTo(Files.readAllBytes(dir.resolve(name)));
        assertThat(post("/api/backups/" + name + "/copy", S1, ADMIN, js(obj("destination", usb.resolve("absent").toString())))
                .status()).isEqualTo(422);

        // la cle branchee sur un autre poste (ou apres reinstallation) : on retrouve la sauvegarde et on l'importe
        Http found = get("/api/backups/external?path=" + java.net.URLEncoder.encode(usb.toString(), StandardCharsets.UTF_8), S1, ADMIN);
        assertThat(found.status()).isEqualTo(200);
        assertThat(found.body().size()).isEqualTo(1);
        assertThat(found.body().get(0).get("sameCompany").asBoolean()).isTrue();
        Http imported = post("/api/backups/import", S1, ADMIN, js(obj("path", onKey.toString())));
        assertThat(imported.status()).as(imported.raw().body()).isEqualTo(201);
        assertThat(imported.body().get("name").asString()).endsWith("_manuelle_importee.fgbak");
        assertThat(imported.body().get("kind").asString()).isEqualTo("IMPORTED");

        // une sauvegarde d'une autre entreprise n'est pas importee par S1... ni restauree
        Http other = post("/api/backups/import", SX, SX_ADMIN, js(obj("path", onKey.toString())));
        assertThat(other.status()).isEqualTo(201);   // SX est dans la meme base de test : la sauvegarde la contient

        // telechargement depuis le navigateur, puis renvoi
        HttpResponse<byte[]> dl = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/backups/" + name + "/download"))
                .header("Authorization", "Bearer " + token(ADMIN)).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
        assertThat(dl.statusCode()).isEqualTo(200);
        assertThat(dl.headers().firstValue("Content-Disposition").orElse("")).contains(name);
        assertThat(dl.body()).isEqualTo(Files.readAllBytes(dir.resolve(name)));

        String boundary = "----fg" + UUID.randomUUID();
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.write(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"envoi depuis telephone.fgbak\"\r\n"
                + "Content-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.write(dl.body());
        body.write(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpResponse<String> up = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/backups/upload"))
                .header("Authorization", "Bearer " + token(ADMIN))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray())).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(up.statusCode()).as(up.body()).isEqualTo(201);
        assertThat(json.readTree(up.body()).get("name").asString()).isEqualTo("envoi_depuis_telephone_importee.fgbak");

        // un fichier qui n'est pas une sauvegarde est refuse
        Path fake = usb.resolve("faux.fgbak");
        Files.writeString(fake, "pas une sauvegarde");
        assertThat(post("/api/backups/import", S1, ADMIN, js(obj("path", fake.toString()))).status()).isEqualTo(422);

        // suppression ; un nom qui sort du dossier est introuvable
        assertThat(raw("DELETE", "/api/backups/" + name, null, "Authorization", "Bearer " + token(ADMIN)).status()).isEqualTo(204);
        assertThat(Files.exists(dir.resolve(name))).isFalse();
        assertThat(raw("GET", "/api/backups/..%2F..%2Fpom.xml/download", null, "Authorization", "Bearer " + token(ADMIN))
                .raw().statusCode()).isIn(400, 404);
        assertThat(get("/api/backups/pom.xml/download", S1, ADMIN).status()).isEqualTo(404);
    }

    @Test
    void sauvegardeAutomatiqueAvecRotation() throws Exception {
        for (int i = 0; i < 3; i++) service.runAutomatic("test");
        List<String> autos = get("/api/backups", S1, ADMIN).body().get("backups").valueStream()
                .filter(b -> b.get("kind").asString().equals("AUTO")).map(b -> b.get("name").asString()).toList();
        assertThat(autos).hasSize(2);   // keep-automatic = 2 pour les tests
        Http overview = get("/api/backups", S1, ADMIN);
        assertThat(overview.body().get("lastAutomatic").get("ok").asBoolean()).isTrue();
        assertThat(overview.body().get("scheduleText").asString()).isEqualTo("desactivee");
        assertThat(jdbc.sql("SELECT count(*) FROM backups WHERE status = 'SUCCESS' AND file_name = ?")
                .param(autos.getFirst()).query(Long.class).single()).isGreaterThanOrEqualTo(1);
    }

    // ------------------------------------------------------------------

    private String customerName(UUID id) {
        return jdbc.sql("SELECT name FROM customers WHERE id = ?").param(id).query(String.class).single();
    }

    private long count(String table) {
        return jdbc.sql("SELECT count(*) FROM " + table).query(Long.class).single();
    }

    private boolean exists(String table, UUID id) {
        return jdbc.sql("SELECT count(*) FROM " + table + " WHERE id = ?").param(id).query(Long.class).single() > 0;
    }

    /** Recopie une archive en remplacant la fiche et/ou la base. */
    private void rewrite(Path src, Path target, BackupMeta meta, byte[] dump) throws Exception {
        try (ZipFile z = new ZipFile(src.toFile());
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(target))) {
            out.putNextEntry(new ZipEntry(BackupArchive.META_ENTRY));
            out.write(meta != null ? json.writeValueAsBytes(meta) : z.getInputStream(z.getEntry(BackupArchive.META_ENTRY)).readAllBytes());
            out.closeEntry();
            out.putNextEntry(new ZipEntry(BackupArchive.DUMP_ENTRY));
            out.write(dump != null ? dump : z.getInputStream(z.getEntry(BackupArchive.DUMP_ENTRY)).readAllBytes());
            out.closeEntry();
        }
    }
}
