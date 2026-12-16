package bf.fasogestion.admin;

import bf.fasogestion.common.InvalidRequestException;
import bf.fasogestion.domain.org.AppUser;
import bf.fasogestion.domain.org.AppUserRepository;
import bf.fasogestion.domain.org.Role;
import bf.fasogestion.domain.org.RoleRepository;
import bf.fasogestion.sales.DocumentNotFoundException;
import bf.fasogestion.security.AuthService;
import bf.fasogestion.security.CurrentUser;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Administration des utilisateurs et des roles (USER_MANAGE) et changement de son propre mot de passe.
 * <ul>
 *   <li>Mots de passe en BCrypt ; jamais renvoyes.</li>
 *   <li>Creation et reactivation d'un compte : licence active et quota de la formule (FG011, FG009),
 *       controles faits par la base.</li>
 *   <li>Boutiques : aucune = toutes les boutiques (regle C02) ; sinon la liste donnee.</li>
 *   <li>Garde-fou : apres chaque modification, au moins un compte actif doit garder USER_MANAGE, pour
 *       que l'entreprise ne perde pas l'acces a l'administration. On ne peut pas non plus se desactiver.</li>
 *   <li>Les permissions etant relues a chaque requete, un changement de role prend effet aussitot.</li>
 * </ul>
 */
@Service
public class UserAdminService {

    private final AppUserRepository users;
    private final RoleRepository roles;
    private final AuthService auth;
    private final PasswordEncoder encoder;
    private final JdbcClient jdbc;

    public UserAdminService(AppUserRepository users, RoleRepository roles, AuthService auth, PasswordEncoder encoder,
                            JdbcClient jdbc) {
        this.users = users;
        this.roles = roles;
        this.auth = auth;
        this.encoder = encoder;
        this.jdbc = jdbc;
    }

    public record NewUser(@NotBlank @Size(max = 80) @Pattern(regexp = "[A-Za-z0-9._-]+") String username,
                          @NotBlank @Size(min = 8, max = 200) String password, @Size(max = 100) String firstName,
                          @Size(max = 100) String lastName, @Size(max = 30) String phone,
                          @Email @Size(max = 160) String email, @Size(max = 20) List<UUID> roleIds,
                          @Size(max = 50) List<UUID> storeLocationIds) {}

    public record UserUpdate(@Size(max = 100) String firstName, @Size(max = 100) String lastName,
                             @Size(max = 30) String phone, @Email @Size(max = 160) String email,
                             @NotNull Boolean active, @NotNull @Size(max = 20) List<UUID> roleIds,
                             @NotNull @Size(max = 50) List<UUID> storeLocationIds) {}

    public record PasswordReset(@NotBlank @Size(min = 8, max = 200) String newPassword) {}

    public record PasswordChange(@NotBlank @Size(max = 200) String currentPassword,
                                 @NotBlank @Size(min = 8, max = 200) String newPassword) {}

    public record RoleRef(UUID id, String code, String name) {}

    public record UserView(UUID id, String username, String firstName, String lastName, String phone, String email,
                           boolean active, OffsetDateTime lastLoginAt, OffsetDateTime createdAt, List<RoleRef> roles,
                           List<UUID> storeLocationIds) {}

    public record RoleRequest(@NotBlank @Size(max = 40) @Pattern(regexp = "[A-Za-z0-9_-]+") String code,
                              @NotBlank @Size(max = 100) String name, @Size(max = 500) String description,
                              @NotNull @Size(max = 100) List<String> permissions) {}

    public record RoleView(UUID id, String code, String name, String description, boolean systemRole,
                           List<String> permissions, long userCount) {}

    public record PermissionView(String code, String name) {}

    // ------------------------------------------------------------------ utilisateurs

    @Transactional(readOnly = true)
    public List<UserView> list(CurrentUser user) {
        return jdbc.sql("SELECT id FROM users WHERE store_id = ? ORDER BY lower(username)").param(user.storeId())
                .query(UUID.class).list().stream().map(id -> view(user, id)).toList();
    }

    @Transactional(readOnly = true)
    public UserView get(CurrentUser user, UUID userId) {
        return view(user, userId);
    }

    @Transactional(timeout = 10)
    public UserView create(CurrentUser user, NewUser r) {
        AppUser u = AppUser.create();
        u.setStoreId(user.storeId());
        u.setUsername(r.username().trim());
        u.setPasswordHash(auth.hash(r.password()));
        u.setFirstName(trim(r.firstName()));
        u.setLastName(trim(r.lastName()));
        u.setPhone(trim(r.phone()));
        u.setEmail(trim(r.email()));
        users.saveAndFlush(u);
        replaceRoles(user, u.getId(), r.roleIds());
        replaceLocations(user, u.getId(), r.storeLocationIds());
        return view(user, u.getId());
    }

    @Transactional(timeout = 10)
    public UserView update(CurrentUser user, UUID userId, UserUpdate r) {
        AppUser u = find(user, userId);
        if (userId.equals(user.userId()) && !r.active()) {
            throw new InvalidRequestException("Vous ne pouvez pas desactiver votre propre compte");
        }
        u.setFirstName(trim(r.firstName()));
        u.setLastName(trim(r.lastName()));
        u.setPhone(trim(r.phone()));
        u.setEmail(trim(r.email()));
        u.setActive(r.active());
        u.setUpdatedAt(OffsetDateTime.now());
        users.saveAndFlush(u);
        replaceRoles(user, userId, r.roleIds());
        replaceLocations(user, userId, r.storeLocationIds());
        requireAnAdministrator(user);
        return view(user, userId);
    }

    @Transactional(timeout = 10)
    public void resetPassword(CurrentUser user, UUID userId, PasswordReset r) {
        AppUser u = find(user, userId);
        u.setPasswordHash(auth.hash(r.newPassword()));
        u.setUpdatedAt(OffsetDateTime.now());
        users.saveAndFlush(u);
    }

    /** Changement de son propre mot de passe : l'ancien est exige (422 sinon, la session reste ouverte). */
    @Transactional(timeout = 10)
    public void changeOwnPassword(CurrentUser user, PasswordChange r) {
        AppUser u = find(user, user.userId());
        if (!encoder.matches(r.currentPassword(), u.getPasswordHash())) {
            throw new InvalidRequestException("Mot de passe actuel incorrect");
        }
        u.setPasswordHash(auth.hash(r.newPassword()));
        u.setUpdatedAt(OffsetDateTime.now());
        users.saveAndFlush(u);
    }

    // ------------------------------------------------------------------ roles

    @Transactional(readOnly = true)
    public List<PermissionView> permissions() {
        return jdbc.sql("SELECT code, name FROM permissions ORDER BY code")
                .query((rs, i) -> new PermissionView(rs.getString(1), rs.getString(2))).list();
    }

    @Transactional(readOnly = true)
    public List<RoleView> roles(CurrentUser user) {
        return jdbc.sql("SELECT id FROM roles WHERE store_id = ? ORDER BY code").param(user.storeId())
                .query(UUID.class).list().stream().map(id -> roleView(user, id)).toList();
    }

    @Transactional(timeout = 10)
    public RoleView createRole(CurrentUser user, RoleRequest r) {
        Role role = Role.create();
        role.setStoreId(user.storeId());
        role.setCode(r.code().trim().toUpperCase());
        role.setName(r.name().trim());
        role.setDescription(trim(r.description()));
        roles.saveAndFlush(role);
        replacePermissions(role.getId(), r.permissions());
        return roleView(user, role.getId());
    }

    /** Le code d'un role systeme (ADMIN, VENDEUR) ne change pas ; ses permissions si, sous le garde-fou. */
    @Transactional(timeout = 10)
    public RoleView updateRole(CurrentUser user, UUID roleId, RoleRequest r) {
        Role role = roles.findByStoreIdAndId(user.storeId(), roleId).orElseThrow(() -> new DocumentNotFoundException("Role"));
        String code = r.code().trim().toUpperCase();
        if (Boolean.TRUE.equals(role.getSystemRole()) && !role.getCode().equals(code)) {
            throw new InvalidRequestException("Le code d'un role systeme ne peut pas changer");
        }
        role.setCode(code);
        role.setName(r.name().trim());
        role.setDescription(trim(r.description()));
        roles.saveAndFlush(role);
        replacePermissions(roleId, r.permissions());
        requireAnAdministrator(user);
        return roleView(user, roleId);
    }

    // ------------------------------------------------------------------ interne

    private void replaceRoles(CurrentUser user, UUID userId, List<UUID> roleIds) {
        Set<UUID> wanted = roleIds == null ? Set.of() : new LinkedHashSet<>(roleIds);
        for (UUID id : wanted) {
            if (!roles.existsByStoreIdAndId(user.storeId(), id)) throw new InvalidRequestException("Role inconnu : " + id);
        }
        jdbc.sql("DELETE FROM user_roles WHERE user_id = ? AND store_id = ?").params(userId, user.storeId()).update();
        for (UUID id : wanted) {
            jdbc.sql("INSERT INTO user_roles(store_id, user_id, role_id) VALUES (?, ?, ?)")
                    .params(user.storeId(), userId, id).update();
        }
    }

    private void replaceLocations(CurrentUser user, UUID userId, List<UUID> locationIds) {
        Set<UUID> wanted = locationIds == null ? Set.of() : new LinkedHashSet<>(locationIds);
        for (UUID id : wanted) {
            Boolean ok = jdbc.sql("SELECT EXISTS (SELECT 1 FROM store_locations WHERE id = ? AND store_id = ?)")
                    .params(id, user.storeId()).query(Boolean.class).single();
            if (!ok) throw new InvalidRequestException("Boutique inconnue : " + id);
        }
        jdbc.sql("DELETE FROM user_store_locations WHERE user_id = ? AND store_id = ?").params(userId, user.storeId()).update();
        for (UUID id : wanted) {
            jdbc.sql("INSERT INTO user_store_locations(store_id, user_id, store_location_id) VALUES (?, ?, ?)")
                    .params(user.storeId(), userId, id).update();
        }
    }

    private void replacePermissions(UUID roleId, List<String> codes) {
        Set<String> wanted = codes.stream().map(String::trim).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, UUID> known = jdbc.sql("SELECT code, id FROM permissions")
                .query((rs, i) -> Map.entry(rs.getString(1), rs.getObject(2, UUID.class))).list().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
        for (String c : wanted) if (!known.containsKey(c)) throw new InvalidRequestException("Permission inconnue : " + c);
        jdbc.sql("DELETE FROM role_permissions WHERE role_id = ?").param(roleId).update();
        for (String c : wanted) {
            jdbc.sql("INSERT INTO role_permissions(role_id, permission_id) VALUES (?, ?)").params(roleId, known.get(c)).update();
        }
    }

    private void requireAnAdministrator(CurrentUser user) {
        Boolean ok = jdbc.sql("""
                SELECT EXISTS (SELECT 1 FROM users u
                                 JOIN user_roles ur ON ur.user_id = u.id
                                 JOIN role_permissions rp ON rp.role_id = ur.role_id
                                 JOIN permissions p ON p.id = rp.permission_id AND p.code = 'USER_MANAGE'
                                WHERE u.store_id = ? AND u.active)""")
                .param(user.storeId()).query(Boolean.class).single();
        if (!ok) {
            throw new InvalidRequestException(
                    "Au moins un compte actif doit garder la gestion des utilisateurs (USER_MANAGE)");
        }
    }

    private AppUser find(CurrentUser user, UUID userId) {
        return users.findByStoreIdAndId(user.storeId(), userId).orElseThrow(() -> new DocumentNotFoundException("Utilisateur"));
    }

    private UserView view(CurrentUser user, UUID userId) {
        List<RoleRef> rs = jdbc.sql("""
                SELECT r.id, r.code, r.name FROM user_roles ur JOIN roles r ON r.id = ur.role_id
                 WHERE ur.user_id = ? AND ur.store_id = ? ORDER BY r.code""")
                .params(userId, user.storeId())
                .query((r, i) -> new RoleRef(r.getObject(1, UUID.class), r.getString(2), r.getString(3))).list();
        List<UUID> locs = jdbc.sql("SELECT store_location_id FROM user_store_locations WHERE user_id = ? AND store_id = ?")
                .params(userId, user.storeId()).query(UUID.class).list();
        return jdbc.sql("""
                SELECT id, username, first_name, last_name, phone, email, active, last_login_at, created_at
                  FROM users WHERE id = ? AND store_id = ?""")
                .params(userId, user.storeId())
                .query((r, i) -> new UserView(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4),
                        r.getString(5), r.getString(6), r.getBoolean(7), r.getObject(8, OffsetDateTime.class),
                        r.getObject(9, OffsetDateTime.class), rs, locs))
                .optional().orElseThrow(() -> new DocumentNotFoundException("Utilisateur"));
    }

    private RoleView roleView(CurrentUser user, UUID roleId) {
        List<String> perms = jdbc.sql("""
                SELECT p.code FROM role_permissions rp JOIN permissions p ON p.id = rp.permission_id
                 WHERE rp.role_id = ? ORDER BY p.code""").param(roleId).query(String.class).list();
        return jdbc.sql("""
                SELECT r.id, r.code, r.name, r.description, r.system_role,
                       (SELECT count(*) FROM user_roles ur WHERE ur.role_id = r.id)
                  FROM roles r WHERE r.id = ? AND r.store_id = ?""")
                .params(roleId, user.storeId())
                .query((r, i) -> new RoleView(r.getObject(1, UUID.class), r.getString(2), r.getString(3), r.getString(4),
                        r.getBoolean(5), perms, r.getLong(6)))
                .optional().orElseThrow(() -> new DocumentNotFoundException("Role"));
    }

    private static String trim(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
