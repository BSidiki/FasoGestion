package bf.fasogestion.it;

import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

/** Identifiants stables des donnees de test : md5(nom)::uuid, comme test.id() du pack SQL. */
public final class Ids {
    private Ids() {}

    public static UUID of(String name) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(name.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String h = HexFormat.of().formatHex(d);
            return UUID.fromString(h.substring(0, 8) + "-" + h.substring(8, 12) + "-" + h.substring(12, 16)
                    + "-" + h.substring(16, 20) + "-" + h.substring(20));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
