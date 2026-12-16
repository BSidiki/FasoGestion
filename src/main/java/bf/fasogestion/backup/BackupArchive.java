package bf.fasogestion.backup;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import tools.jackson.databind.json.JsonMapper;

/**
 * Archive de sauvegarde FasoGestion (.fgbak) : un fichier ZIP qui contient
 * <ul>
 *   <li>{@value #META_ENTRY} : la fiche {@link BackupMeta} (JSON) ;</li>
 *   <li>{@value #DUMP_ENTRY} : la base, au format personnalise de pg_dump (-Fc).</li>
 * </ul>
 * Un seul fichier a copier sur une cle USB ou a envoyer ; il s'ouvre avec n'importe quel outil ZIP.
 */
public final class BackupArchive {

    public static final String EXTENSION = ".fgbak";
    public static final String META_ENTRY = "fasogestion-sauvegarde.json";
    public static final String DUMP_ENTRY = "base.dump";

    private BackupArchive() {}

    public static void write(Path target, BackupMeta meta, Path dump, JsonMapper json) throws IOException {
        try (OutputStream out = Files.newOutputStream(target); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.setLevel(Deflater.BEST_SPEED);   // le fichier pg_dump est deja compresse
            zip.setComment("Sauvegarde FasoGestion - restaurer depuis l'ecran Administration > Sauvegardes");
            zip.putNextEntry(new ZipEntry(META_ENTRY));
            zip.write(json.writerWithDefaultPrettyPrinter().writeValueAsBytes(meta));
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry(DUMP_ENTRY));
            Files.copy(dump, zip);
            zip.closeEntry();
        }
    }

    /** Lit la fiche sans extraire la base. */
    public static BackupMeta readMeta(Path archive, JsonMapper json) throws IOException {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            ZipEntry e = zip.getEntry(META_ENTRY);
            if (e == null || zip.getEntry(DUMP_ENTRY) == null) {
                throw new IOException("ce fichier n'est pas une sauvegarde FasoGestion");
            }
            try (InputStream in = zip.getInputStream(e)) {
                BackupMeta meta = json.readValue(in, BackupMeta.class);
                if (meta.format() != BackupMeta.FORMAT) {
                    throw new IOException("format de sauvegarde " + meta.format() + " inconnu de cette version");
                }
                return meta;
            }
        } catch (java.util.zip.ZipException ex) {
            throw new IOException("fichier abime ou qui n'est pas une sauvegarde FasoGestion", ex);
        }
    }

    /** Extrait le fichier pg_dump et renvoie son empreinte SHA-256 (en hexadecimal). */
    public static String extractDump(Path archive, Path target) throws IOException {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            ZipEntry e = zip.getEntry(DUMP_ENTRY);
            if (e == null) throw new IOException("ce fichier n'est pas une sauvegarde FasoGestion");
            MessageDigest md = sha256();
            try (InputStream in = new DigestInputStream(zip.getInputStream(e), md)) {
                Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (java.util.zip.ZipException ex) {
            // CRC faux, archive tronquee... : le fichier a ete abime (copie interrompue, cle USB defectueuse)
            throw new IOException("fichier abime : " + ex.getMessage(), ex);
        }
    }

    public static String sha256(Path file) throws IOException {
        MessageDigest md = sha256();
        try (InputStream in = new DigestInputStream(Files.newInputStream(file), md)) {
            in.transferTo(OutputStream.nullOutputStream());
        }
        return HexFormat.of().formatHex(md.digest());
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
