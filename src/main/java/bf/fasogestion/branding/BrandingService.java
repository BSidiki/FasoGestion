package bf.fasogestion.branding;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.security.CurrentUser;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

/**
 * Apparence choisie par l'entreprise (table store_branding, V11) : nom affiche, slogan, couleur principale,
 * couleur d'accent, logo et message en bas des tickets. Tout champ vide = valeur FasoGestion par defaut.
 * Le logo voyage en "data URL" (data:image/png;base64,...) : l'ecran l'affiche et le garde sur le poste
 * tel quel, sans autre requete, ce qui marche hors ligne et sans jeton dans une balise img.
 */
@Service
public class BrandingService {

    private static final Logger log = LoggerFactory.getLogger(BrandingService.class);

    /** Taille maximale du logo une fois decode (meme limite que la base). */
    public static final int MAX_LOGO_BYTES = 300 * 1024;
    private static final Pattern HEX = Pattern.compile("^#[0-9a-f]{6}$");
    private static final Pattern DATA_URL = Pattern.compile("^data:(image/(?:png|jpeg|webp));base64,([A-Za-z0-9+/=\\s]+)$");

    private final JdbcClient jdbc;
    private final JsonMapper json;

    public BrandingService(JdbcClient jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** Ce que l'ecran recoit ; null = valeur par defaut. */
    public record BrandingView(String storeName, String displayName, String slogan, String primaryColor,
                               String accentColor, String ticketMessage, String logo, OffsetDateTime updatedAt,
                               boolean customized) {}

    /** Ce que l'administrateur envoie : la nouvelle apparence complete (un champ absent revient au defaut). */
    public record BrandingRequest(String displayName, String slogan, String primaryColor, String accentColor,
                                  String ticketMessage, String logo) {}

    @Transactional(readOnly = true)
    public BrandingView get(UUID storeId) {
        String storeName = jdbc.sql("SELECT name FROM stores WHERE id = ?").param(storeId)
                .query(String.class).optional().orElse(null);
        return jdbc.sql("""
                SELECT display_name, slogan, primary_color, accent_color, ticket_message, logo, logo_mime, updated_at
                  FROM store_branding WHERE store_id = ?""")
                .param(storeId)
                .query((rs, i) -> {
                    byte[] logo = rs.getBytes("logo");
                    String dataUrl = logo == null ? null
                            : "data:" + rs.getString("logo_mime") + ";base64," + Base64.getEncoder().encodeToString(logo);
                    return new BrandingView(storeName, rs.getString("display_name"), rs.getString("slogan"),
                            rs.getString("primary_color"), rs.getString("accent_color"), rs.getString("ticket_message"),
                            dataUrl, rs.getObject("updated_at", OffsetDateTime.class), true);
                })
                .optional()
                .orElse(new BrandingView(storeName, null, null, null, null, null, null, null, false));
    }

    @Transactional
    public BrandingView save(CurrentUser user, BrandingRequest r) {
        String name = text(r.displayName(), 60, "Le nom affiché");
        String slogan = text(r.slogan(), 120, "Le slogan");
        String ticket = text(r.ticketMessage(), 200, "Le message des tickets");
        String primary = color(r.primaryColor(), "La couleur principale");
        String accent = color(r.accentColor(), "La couleur d'accent");
        if (primary != null && contrast(primary, "#ffffff") < 3.0) {
            throw new InvalidRequestException("Couleur principale trop claire : le texte blanc des boutons serait "
                    + "illisible. Choisissez une teinte plus foncée.");
        }
        if (accent != null && contrast(accent, "#000000") < 4.5) {
            throw new InvalidRequestException("Couleur d'accent trop foncée : elle sert de touche lumineuse "
                    + "(étoile, initiales) sur fond sombre. Choisissez une teinte plus claire.");
        }
        Logo logo = logo(r.logo());

        if (name == null && slogan == null && ticket == null && primary == null && accent == null && logo == null) {
            return reset(user);
        }
        jdbc.sql("""
                INSERT INTO store_branding(store_id, display_name, slogan, primary_color, accent_color, ticket_message,
                                           logo, logo_mime, updated_at, updated_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, now(), ?)
                ON CONFLICT (store_id) DO UPDATE SET
                  display_name = EXCLUDED.display_name, slogan = EXCLUDED.slogan,
                  primary_color = EXCLUDED.primary_color, accent_color = EXCLUDED.accent_color,
                  ticket_message = EXCLUDED.ticket_message, logo = EXCLUDED.logo, logo_mime = EXCLUDED.logo_mime,
                  updated_at = now(), updated_by = EXCLUDED.updated_by""")
                .params(user.storeId(), name, slogan, primary, accent, ticket,
                        logo == null ? null : logo.bytes(), logo == null ? null : logo.mime(), user.userId())
                .update();
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("displayName", name);
        v.put("slogan", slogan);
        v.put("primaryColor", primary);
        v.put("accentColor", accent);
        v.put("ticketMessage", ticket);
        v.put("logo", logo == null ? null : logo.mime() + ", " + logo.bytes().length + " octets");
        audit(user, "UPDATE", v);
        return get(user.storeId());
    }

    /** Retour a l'apparence FasoGestion par defaut. */
    @Transactional
    public BrandingView reset(CurrentUser user) {
        int n = jdbc.sql("DELETE FROM store_branding WHERE store_id = ?").param(user.storeId()).update();
        if (n > 0) audit(user, "RESET", Map.of());
        return get(user.storeId());
    }

    // ------------------------------------------------------------------ validation

    private static String text(String s, int max, String label) {
        if (s == null) return null;
        String t = s.strip().replaceAll("\\s+", " ");
        if (t.isEmpty()) return null;
        if (t.length() > max) throw new InvalidRequestException(label + " ne doit pas dépasser " + max + " caractères.");
        return t;
    }

    static String color(String s, String label) {
        if (s == null || s.isBlank()) return null;
        String c = s.strip().toLowerCase(Locale.ROOT);
        if (!HEX.matcher(c).matches()) {
            throw new InvalidRequestException(label + " doit être une couleur au format #RRGGBB (ex. : #059669).");
        }
        return c;
    }

    record Logo(String mime, byte[] bytes) {}

    static Logo logo(String dataUrl) {
        if (dataUrl == null || dataUrl.isBlank()) return null;
        var m = DATA_URL.matcher(dataUrl.strip());
        if (!m.matches()) {
            throw new InvalidRequestException("Logo refusé : seules les images PNG, JPEG ou WebP sont acceptées.");
        }
        byte[] bytes;
        try {
            bytes = Base64.getMimeDecoder().decode(m.group(2));
        } catch (IllegalArgumentException e) {
            throw new InvalidRequestException("Logo refusé : image illisible.");
        }
        if (bytes.length == 0) throw new InvalidRequestException("Logo refusé : image vide.");
        if (bytes.length > MAX_LOGO_BYTES) {
            throw new InvalidRequestException("Logo trop lourd (" + (bytes.length / 1024) + " Ko) : 300 Ko au plus.");
        }
        String mime = m.group(1);
        if (!signatureMatches(mime, bytes)) {
            throw new InvalidRequestException("Logo refusé : le contenu ne correspond pas à une image " + mime.substring(6).toUpperCase(Locale.ROOT) + ".");
        }
        return new Logo(mime, bytes);
    }

    /** Verifie les premiers octets : on ne garde pas un fichier quelconque renomme en image. */
    static boolean signatureMatches(String mime, byte[] b) {
        return switch (mime) {
            case "image/png" -> b.length > 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
            case "image/jpeg" -> b.length > 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff;
            case "image/webp" -> b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                    && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P';
            default -> false;
        };
    }

    /** Rapport de contraste WCAG entre deux couleurs #rrggbb. */
    static double contrast(String a, String b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(String hex) {
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = Integer.parseInt(hex.substring(1 + 2 * i, 3 + 2 * i), 16) / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private void audit(CurrentUser user, String action, Map<String, Object> values) {
        try {
            jdbc.sql("""
                    INSERT INTO audit_logs(store_id, user_id, entity_name, entity_id, action, new_values)
                    VALUES (?, ?, 'store_branding', ?, ?, ?::jsonb)""")
                    .params(user.storeId(), user.userId(), user.storeId().toString(), action, json.writeValueAsString(values))
                    .update();
        } catch (RuntimeException e) {
            log.warn("Journal d'audit de la personnalisation non ecrit : {}", e.getMessage());
        }
    }
}
