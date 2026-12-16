package bf.fasogestion.finance;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.common.PageResult;
import bf.fasogestion.db.FasoGestionSql;
import bf.fasogestion.db.PaymentDirection;
import bf.fasogestion.domain.finance.CashMovement;
import bf.fasogestion.domain.finance.CashMovementRepository;
import bf.fasogestion.domain.finance.CashMovementType;
import bf.fasogestion.domain.finance.CashRegister;
import bf.fasogestion.domain.finance.CashRegisterRepository;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.CurrentUser;
import bf.fasogestion.security.LocationAccess;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Caisse physique (especes seulement) : caisses par boutique, sessions (ouverture et cloture par
 * fn_open_cash_session / fn_close_cash_session, montant attendu calcule par la base), apports et
 * retraits manuels. Les encaissements especes y entrent automatiquement par fn_record_payment.
 */
@Service
public class CashService {

    private final CashRegisterRepository registers;
    private final CashMovementRepository movements;
    private final LocationAccess access;
    private final CashChecks checks;
    private final FasoGestionSql sql;
    private final JdbcClient jdbc;

    public CashService(CashRegisterRepository registers, CashMovementRepository movements, LocationAccess access,
                       CashChecks checks, FasoGestionSql sql, JdbcClient jdbc) {
        this.registers = registers;
        this.movements = movements;
        this.access = access;
        this.checks = checks;
        this.sql = sql;
        this.jdbc = jdbc;
    }

    public record RegisterRequest(@NotNull UUID storeLocationId, @NotBlank @Size(max = 30) String code,
                                  @NotBlank @Size(max = 100) String name, Boolean active) {}

    public record RegisterView(UUID id, UUID storeLocationId, String storeLocationName, String code, String name,
                               boolean active, UUID openSessionId) {}

    public record OpenSession(@NotNull UUID cashRegisterId, @NotNull @PositiveOrZero BigDecimal openingAmount) {}

    public record CloseSession(@NotNull @PositiveOrZero BigDecimal actualAmount) {}

    /** Apport (IN) ou retrait (OUT) d'especes hors vente : depot en banque, monnaie, etc. */
    public record ManualMovement(@NotNull PaymentDirection direction, @NotNull @Positive BigDecimal amount,
                                 @NotBlank @Size(max = 500) String description) {}

    public record MovementView(UUID id, OffsetDateTime occurredAt, String type, String direction, BigDecimal amount,
                               UUID paymentId, String paymentNumber, String description) {}

    public record SessionView(UUID id, UUID cashRegisterId, String registerName, UUID storeLocationId, String status,
                              UUID openedBy, OffsetDateTime openedAt, BigDecimal openingAmount, BigDecimal cashIn,
                              BigDecimal cashOut, BigDecimal expectedCash, BigDecimal actualClosingAmount,
                              BigDecimal differenceAmount, UUID closedBy, OffsetDateTime closedAt,
                              List<MovementView> movements) {}

    public record SessionSummary(UUID id, UUID cashRegisterId, String registerName, String status,
                                 OffsetDateTime openedAt, OffsetDateTime closedAt, BigDecimal openingAmount,
                                 BigDecimal expectedCash, BigDecimal differenceAmount) {}

    // ------------------------------------------------------------------ caisses

    @Transactional(readOnly = true)
    public List<RegisterView> registers(CurrentUser user) {
        List<UUID> allowed = access.allowedLocations(user);
        return jdbc.sql("""
                SELECT r.id, r.store_location_id, l.name, r.code, r.name, r.active,
                       (SELECT cs.id FROM cash_sessions cs WHERE cs.cash_register_id = r.id AND cs.status = 'OPEN')
                  FROM cash_registers r JOIN store_locations l ON l.id = r.store_location_id
                 WHERE r.store_id = ? ORDER BY l.code, r.code""")
                .param(user.storeId())
                .query((rs, i) -> new RegisterView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getString(4), rs.getString(5), rs.getBoolean(6), rs.getObject(7, UUID.class)))
                .list().stream().filter(r -> allowed.isEmpty() || allowed.contains(r.storeLocationId())).toList();
    }

    @Transactional(timeout = 10)
    public RegisterView createRegister(CurrentUser user, RegisterRequest r) {
        access.require(user, r.storeLocationId());
        CashRegister c = CashRegister.create();
        c.setStoreId(user.storeId());
        c.setStoreLocationId(r.storeLocationId());
        c.setCode(r.code().trim());
        c.setName(r.name().trim());
        c.setActive(r.active() == null || r.active());
        registers.saveAndFlush(c);
        return register(user, c.getId());
    }

    @Transactional(timeout = 10)
    public RegisterView updateRegister(CurrentUser user, UUID registerId, RegisterRequest r) {
        CashRegister c = registers.findByStoreIdAndId(user.storeId(), registerId)
                .orElseThrow(() -> new DocumentNotFoundException("Caisse"));
        access.require(user, c.getStoreLocationId());
        if (!c.getStoreLocationId().equals(r.storeLocationId())) {
            throw new InvalidRequestException("Une caisse ne change pas de boutique : en creer une autre");
        }
        boolean active = r.active() == null || r.active();
        if (!active && register(user, registerId).openSessionId() != null) {
            throw new InvalidRequestException("Cloturer la session ouverte avant de desactiver la caisse");
        }
        c.setCode(r.code().trim());
        c.setName(r.name().trim());
        c.setActive(active);
        registers.saveAndFlush(c);
        return register(user, registerId);
    }

    // ------------------------------------------------------------------ sessions

    @Transactional(timeout = 10)
    public SessionView open(CurrentUser user, OpenSession o) {
        CashRegister c = registers.findByStoreIdAndId(user.storeId(), o.cashRegisterId())
                .orElseThrow(() -> new InvalidRequestException("Caisse inconnue"));
        access.require(user, c.getStoreLocationId());
        UUID id = sql.openCashSession(c.getId(), user.userId(), o.openingAmount());
        return view(user, id);
    }

    @Transactional(timeout = 10)
    public SessionView close(CurrentUser user, UUID sessionId, CloseSession c) {
        access.require(user, sessionLocation(user, sessionId));
        sql.closeCashSession(sessionId, user.userId(), c.actualAmount());
        return view(user, sessionId);
    }

    @Transactional(timeout = 10)
    public SessionView addMovement(CurrentUser user, UUID sessionId, ManualMovement m) {
        sessionLocation(user, sessionId);
        checks.requireOpenSession(user, sessionId);
        CashMovement cm = CashMovement.create();
        cm.setStoreId(user.storeId());
        cm.setCashSessionId(sessionId);
        cm.setMovementType(m.direction() == PaymentDirection.IN ? CashMovementType.DEPOSIT : CashMovementType.WITHDRAWAL);
        cm.setDirection(m.direction());
        cm.setAmount(m.amount());
        cm.setDescription(m.description().trim());
        movements.saveAndFlush(cm);
        return view(user, sessionId);
    }

    @Transactional(readOnly = true)
    public SessionView get(CurrentUser user, UUID sessionId) {
        access.require(user, sessionLocation(user, sessionId));
        return view(user, sessionId);
    }

    @Transactional(readOnly = true)
    public PageResult<SessionSummary> sessions(CurrentUser user, UUID registerId, String status, int page, int size) {
        List<UUID> allowed = access.allowedLocations(user);
        String allowedArr = "{" + allowed.stream().map(UUID::toString).collect(Collectors.joining(",")) + "}";
        String where = "\n" + """
                  FROM cash_sessions cs JOIN cash_registers r ON r.id = cs.cash_register_id
                  JOIN v_cash_session_totals t ON t.cash_session_id = cs.id
                 WHERE cs.store_id = :store
                   AND (CAST(:reg AS uuid) IS NULL OR cs.cash_register_id = :reg)
                   AND (CAST(:status AS text) IS NULL OR cs.status = :status)
                   AND (:all OR r.store_location_id = ANY (CAST(:allowed AS uuid[])))""";
        long total = jdbc.sql("SELECT count(*)" + where)
                .param("store", user.storeId()).param("reg", registerId).param("status", status)
                .param("all", allowed.isEmpty()).param("allowed", allowedArr).query(Long.class).single();
        List<SessionSummary> rows = jdbc.sql("""
                SELECT cs.id, cs.cash_register_id, r.name, cs.status, cs.opened_at, cs.closed_at, cs.opening_amount,
                       COALESCE(cs.expected_closing_amount, t.expected_cash), cs.difference_amount""" + where
                + " ORDER BY cs.opened_at DESC LIMIT :limit OFFSET :offset")
                .param("store", user.storeId()).param("reg", registerId).param("status", status)
                .param("all", allowed.isEmpty()).param("allowed", allowedArr)
                .param("limit", size).param("offset", (long) page * size)
                .query((rs, i) -> new SessionSummary(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getString(4), rs.getObject(5, OffsetDateTime.class),
                        rs.getObject(6, OffsetDateTime.class), rs.getBigDecimal(7), rs.getBigDecimal(8),
                        rs.getBigDecimal(9)))
                .list();
        return PageResult.of(rows, page, size, total);
    }

    // ------------------------------------------------------------------ interne

    private UUID sessionLocation(CurrentUser user, UUID sessionId) {
        return jdbc.sql("""
                SELECT r.store_location_id FROM cash_sessions cs JOIN cash_registers r ON r.id = cs.cash_register_id
                 WHERE cs.id = ? AND cs.store_id = ?""")
                .params(sessionId, user.storeId()).query(UUID.class).optional()
                .orElseThrow(() -> new DocumentNotFoundException("Session de caisse"));
    }

    private RegisterView register(CurrentUser user, UUID registerId) {
        return registers(user).stream().filter(r -> r.id().equals(registerId)).findFirst()
                .orElseThrow(() -> new DocumentNotFoundException("Caisse"));
    }

    private SessionView view(CurrentUser user, UUID sessionId) {
        List<MovementView> mv = jdbc.sql("""
                SELECT m.id, m.occurred_at, m.movement_type, m.direction, m.amount, m.payment_id, p.payment_number,
                       m.description
                  FROM cash_movements m LEFT JOIN payments p ON p.id = m.payment_id
                 WHERE m.cash_session_id = ? AND m.store_id = ? ORDER BY m.occurred_at, m.id""")
                .params(sessionId, user.storeId())
                .query((rs, i) -> new MovementView(rs.getObject(1, UUID.class), rs.getObject(2, OffsetDateTime.class),
                        rs.getString(3), rs.getString(4), rs.getBigDecimal(5), rs.getObject(6, UUID.class),
                        rs.getString(7), rs.getString(8)))
                .list();
        return jdbc.sql("""
                SELECT cs.id, cs.cash_register_id, r.name, r.store_location_id, cs.status, cs.opened_by, cs.opened_at,
                       cs.opening_amount, t.cash_in, t.cash_out, COALESCE(cs.expected_closing_amount, t.expected_cash),
                       cs.actual_closing_amount, cs.difference_amount, cs.closed_by, cs.closed_at
                  FROM cash_sessions cs JOIN cash_registers r ON r.id = cs.cash_register_id
                  JOIN v_cash_session_totals t ON t.cash_session_id = cs.id
                 WHERE cs.id = ? AND cs.store_id = ?""")
                .params(sessionId, user.storeId())
                .query((rs, i) -> new SessionView(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class),
                        rs.getString(3), rs.getObject(4, UUID.class), rs.getString(5), rs.getObject(6, UUID.class),
                        rs.getObject(7, OffsetDateTime.class), rs.getBigDecimal(8), rs.getBigDecimal(9),
                        rs.getBigDecimal(10), rs.getBigDecimal(11), rs.getBigDecimal(12), rs.getBigDecimal(13),
                        rs.getObject(14, UUID.class), rs.getObject(15, OffsetDateTime.class), mv))
                .optional().orElseThrow(() -> new DocumentNotFoundException("Session de caisse"));
    }
}
