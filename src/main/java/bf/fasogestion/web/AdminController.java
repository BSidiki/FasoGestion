package bf.fasogestion.web;

import bf.fasogestion.admin.UserAdminService;
import bf.fasogestion.admin.UserAdminService.NewUser;
import bf.fasogestion.admin.UserAdminService.PasswordChange;
import bf.fasogestion.admin.UserAdminService.PasswordReset;
import bf.fasogestion.admin.UserAdminService.PermissionView;
import bf.fasogestion.admin.UserAdminService.RoleRequest;
import bf.fasogestion.admin.UserAdminService.RoleView;
import bf.fasogestion.admin.UserAdminService.UserUpdate;
import bf.fasogestion.admin.UserAdminService.UserView;
import bf.fasogestion.security.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Utilisateurs, roles et permissions (USER_MANAGE) ; changement de son propre mot de passe (connecte). */
@RestController
@RequestMapping("/api")
public class AdminController {

    private final UserAdminService service;

    public AdminController(UserAdminService service) {
        this.service = service;
    }

    @GetMapping("/users")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public List<UserView> users(CurrentUser user) {
        return service.list(user);
    }

    @GetMapping("/users/{id}")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserView user(CurrentUser user, @PathVariable UUID id) {
        return service.get(user, id);
    }

    @PostMapping("/users")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserView create(CurrentUser user, @Valid @RequestBody NewUser body) {
        return service.create(user, body);
    }

    @PutMapping("/users/{id}")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public UserView update(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody UserUpdate body) {
        return service.update(user, id, body);
    }

    @PostMapping("/users/{id}/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public void resetPassword(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody PasswordReset body) {
        service.resetPassword(user, id, body);
    }

    @PostMapping("/auth/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changeOwnPassword(CurrentUser user, @Valid @RequestBody PasswordChange body) {
        service.changeOwnPassword(user, body);
    }

    @GetMapping("/roles")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public List<RoleView> roles(CurrentUser user) {
        return service.roles(user);
    }

    @PostMapping("/roles")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public RoleView createRole(CurrentUser user, @Valid @RequestBody RoleRequest body) {
        return service.createRole(user, body);
    }

    @PutMapping("/roles/{id}")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public RoleView updateRole(CurrentUser user, @PathVariable UUID id, @Valid @RequestBody RoleRequest body) {
        return service.updateRole(user, id, body);
    }

    @GetMapping("/permissions")
    @PreAuthorize("hasAuthority('USER_MANAGE')")
    public List<PermissionView> permissions() {
        return service.permissions();
    }
}
