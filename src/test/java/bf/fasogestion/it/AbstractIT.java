package bf.fasogestion.it;

import bf.fasogestion.db.DocumentType;
import bf.fasogestion.db.FasoGestionSql;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public abstract class AbstractIT {

    protected static final UUID S1 = Ids.of("S1"), ADMIN = Ids.of("admin"), VENDEUR_PV2 = Ids.of("vendeur_pv2"),
            PV1 = Ids.of("PV1"), D1 = Ids.of("D1"), C1 = Ids.of("C1"), C2 = Ids.of("C2"),
            RIZ_KG = Ids.of("riz_kg"), SUCRE_KG = Ids.of("sucre_kg"), RIZ = Ids.of("riz"), SUCRE = Ids.of("sucre"),
            SESS1 = Ids.of("SESS1"),
            SX = Ids.of("SX"), SX_ADMIN = Ids.of("SX_admin"), SX_PV = Ids.of("SX_PV"), SX_D = Ids.of("SX_D"),
            SX_RIZ_KG = Ids.of("SX_riz_kg"), SP = Ids.of("SP"),
            PV2 = Ids.of("PV2"), D2 = Ids.of("D2"), F1 = Ids.of("F1"), STAGIAIRE = Ids.of("stagiaire"),
            ANCIEN = Ids.of("ancien");

    /** Jetons deja obtenus, par utilisateur (une connexion par utilisateur et par campagne). */
    private static final java.util.Map<UUID, String> TOKENS = new java.util.concurrent.ConcurrentHashMap<>();

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", ItDatabase::jdbcUrl);
        r.add("spring.datasource.username", () -> ItDatabase.API);
        r.add("spring.datasource.password", () -> ItDatabase.API_PW);
        r.add("spring.flyway.user", () -> ItDatabase.OWNER);
        r.add("spring.flyway.password", () -> ItDatabase.OWNER_PW);
        // sauvegardes : dossier jetable, pas de planification, base de test a plusieurs entreprises
        r.add("fasogestion.backup.directory", () -> "target/it-sauvegardes");
        r.add("fasogestion.backup.schedule", () -> "-");
        r.add("fasogestion.backup.allow-multiple-companies", () -> "true");
        r.add("fasogestion.backup.keep-automatic", () -> "2");
    }

    @LocalServerPort protected int port;
    @Autowired protected JdbcClient jdbc;            // connexion fasogestion_api
    @Autowired protected FasoGestionSql sql;
    @Autowired protected TransactionTemplate tx;
    @Autowired protected JsonMapper json;
    protected final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void fixture() {
        ItDatabase.loadFixtureOnce();
    }

    /** Ligne de brouillon : unite, quantite, prix unitaire. */
    protected record Line(UUID productUnit, String qty, String price) {}

    /**
     * Cree un brouillon de vente AVEC LE ROLE APPLICATIF (droits INSERT de V5), dans sa propre
     * transaction : numero via fn_next_document_number, lignes, puis sous-total et total.
     */
    protected UUID draftSale(UUID store, UUID pv, UUID depot, UUID customer, UUID createdBy, Line... lines) {
        return tx.execute(st -> {
            UUID id = UUID.randomUUID();
            String number = sql.nextDocumentNumber(store, DocumentType.SALE);
            jdbc.sql("""
                    INSERT INTO sales(id, store_id, store_location_id, stock_location_id, customer_id, sale_number, created_by)
                    VALUES (?, ?, ?, ?, ?, ?, ?)""").params(id, store, pv, depot, customer, number, createdBy).update();
            BigDecimal total = BigDecimal.ZERO;
            for (Line l : lines) {
                BigDecimal q = new BigDecimal(l.qty()), p = new BigDecimal(l.price());
                BigDecimal lt = q.multiply(p).setScale(2, RoundingMode.HALF_UP);
                total = total.add(lt);
                jdbc.sql("""
                        INSERT INTO sale_items(id, store_id, sale_id, product_id, product_unit_id, quantity,
                               conversion_factor_snapshot, base_quantity, unit_price, line_total)
                        SELECT gen_random_uuid(), ?, ?, pu.product_id, pu.id, ?, NULL, NULL, ?, ?
                          FROM product_units pu WHERE pu.id = ?""")
                        .params(store, id, q, p, lt, l.productUnit()).update();
            }
            jdbc.sql("UPDATE sales SET subtotal = ?, total_amount = ? WHERE id = ?").params(total, total, id).update();
            return id;
        });
    }

    protected String saleStatus(UUID sale) {
        return jdbc.sql("SELECT status FROM sales WHERE id = ?").param(sale).query(String.class).single();
    }

    protected BigDecimal stock(UUID depot, UUID product) {
        return jdbc.sql("SELECT quantity_on_hand FROM stock_balances WHERE stock_location_id = ? AND product_id = ?")
                .params(depot, product).query(BigDecimal.class).single();
    }

    protected record Http(int status, JsonNode body, HttpResponse<String> raw) {}

    /** Requete authentifiee comme {@code user} (connexion par /api/auth/login, jeton Bearer). */
    protected Http post(String path, UUID store, UUID user, String body) throws Exception {
        return send(authed(path, user).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    protected Http put(String path, UUID store, UUID user, String body) throws Exception {
        return send(authed(path, user).header("Content-Type", "application/json")
                .PUT(HttpRequest.BodyPublishers.ofString(body)).build());
    }

    protected Http get(String path, UUID store, UUID user) throws Exception {
        return send(authed(path, user).GET().build());
    }

    protected Http delete(String path, UUID store, UUID user) throws Exception {
        return send(authed(path, user).DELETE().build());
    }

    /** Requete sans jeton, ou avec des en-tetes libres (tests de securite). */
    protected Http raw(String method, String path, String body, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
        if (headers.length > 0) b.headers(headers);
        b.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        return send(b.build());
    }

    protected Http login(String storeCode, String username, String password) throws Exception {
        String body = json.writeValueAsString(java.util.Map.of("storeCode", storeCode, "username", username,
                "password", password));
        return raw("POST", "/api/auth/login", body, "Content-Type", "application/json");
    }

    protected String token(UUID user) {
        return TOKENS.computeIfAbsent(user, u -> {
            try (var c = ItDatabase.ownerConnection();
                 var ps = c.prepareStatement("SELECT s.code, u.username FROM users u JOIN stores s ON s.id = u.store_id WHERE u.id = ?")) {
                ps.setObject(1, u);
                try (var rs = ps.executeQuery()) {
                    if (!rs.next()) throw new IllegalArgumentException("Utilisateur de test inconnu " + u);
                    Http r = login(rs.getString(1), rs.getString(2), ItDatabase.PASSWORD);
                    if (r.status() != 200) throw new IllegalStateException("Connexion refusee : " + r.raw().body());
                    return r.body().get("token").asString();
                }
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
    }

    protected UUID unit(String code) {
        return jdbc.sql("SELECT id FROM units WHERE code = ?").param(code).query(UUID.class).single();
    }

    /** Objet JSON a partir de paires cle/valeur (valeurs nulles permises, listes et objets imbriques). */
    protected static java.util.Map<String, Object> obj(Object... kv) {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    protected String js(Object o) {
        return json.writeValueAsString(o);
    }

    protected UUID id(Http r) {
        return UUID.fromString(r.body().get("id").asString());
    }

    protected BigDecimal dec(tools.jackson.databind.JsonNode n) {
        return new BigDecimal(n.asString());
    }

    private HttpRequest.Builder authed(String path, UUID user) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Authorization", "Bearer " + token(user));
    }

    private Http send(HttpRequest req) throws Exception {
        HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
        // diagnostic : les reponses d'erreur apparaissent dans le journal du test
        if (r.statusCode() >= 400) System.out.println("HTTP " + r.statusCode() + " " + req.method() + " " + req.uri().getPath() + " -> " + r.body());
        String b = r.body() == null ? "" : r.body().strip();
        JsonNode body = b.startsWith("{") || b.startsWith("[") ? json.readTree(b) : null;
        return new Http(r.statusCode(), body, r);
    }
}
