package com.geofiber.geofiber_backend.controllers.platform;

import com.geofiber.geofiber_backend.dto.user.CreateUserRequest;
import com.geofiber.geofiber_backend.dto.user.CreateUserResponse;
import com.geofiber.geofiber_backend.dto.user.ResetPasswordRequest;
import com.geofiber.geofiber_backend.dto.user.SetActiveRequest;
import com.geofiber.geofiber_backend.dto.user.SetRoleRequest;
import com.geofiber.geofiber_backend.dto.user.UserResponse;
import com.geofiber.geofiber_backend.security.CurrentUserProvider;
import com.geofiber.geofiber_backend.services.auth.UserService;
import com.geofiber.geofiber_backend.services.tenant.TenantService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Equipe de um provedor, cuidada pelo dono da plataforma ({@code ROLE_PLATFORM}). Mesmas regras de
 * {@code /users}; não dá acesso à rede do provedor.
 */
@RestController
@RequestMapping("/api/v1/platform/tenants/{tenantId}/members")
@Tag(name = "Plataforma", description = "Equipe de um provedor: cadastrar, papel, situação e senha.")
public class PlatformMemberController {
    private final TenantService tenants;
    private final UserService users;
    private final CurrentUserProvider currentUser;

    public PlatformMemberController(TenantService tenants, UserService users, CurrentUserProvider currentUser) {
        this.tenants = tenants;
        this.users = users;
        this.currentUser = currentUser;
    }

    @GetMapping
    @Operation(summary = "Equipe do provedor", description = "Membros ativos e inativos, por nome. Provedor inexistente: 404.")
    public List<UserResponse> list(@PathVariable UUID tenantId) {
        tenants.get(tenantId);
        return users.listMembers(tenantId).stream().map(UserResponse::from).toList();
    }

    @PostMapping
    @Operation(summary = "Cadastra um membro",
        description = "Como em /users: e-mail que já tem conta só ganha o vínculo (existingUser = true); já membro: 409.")
    public ResponseEntity<CreateUserResponse> create(@PathVariable UUID tenantId,
                                                     @Valid @RequestBody CreateUserRequest request) {
        tenants.get(tenantId);
        CreateUserResponse body = users.addMember(tenantId, request.name(), request.email(), request.password(),
            request.role());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @PatchMapping("/{userId}/active")
    @Operation(summary = "Ativa ou desativa (remove) um membro", description = "Só o vínculo com este provedor.")
    public UserResponse setActive(@PathVariable UUID tenantId, @PathVariable UUID userId,
                                  @Valid @RequestBody SetActiveRequest request) {
        return UserResponse.from(users.setMemberActive(currentUser.current().id(), tenantId, userId, request.active()));
    }

    @PatchMapping("/{userId}/role")
    @Operation(summary = "Muda o papel de um membro", description = "ADMIN, MEMBER ou VIEWER neste provedor.")
    public UserResponse setRole(@PathVariable UUID tenantId, @PathVariable UUID userId,
                                @Valid @RequestBody SetRoleRequest request) {
        return UserResponse.from(users.setMemberRole(currentUser.current().id(), tenantId, userId, request.role()));
    }

    @PutMapping("/{userId}/password")
    @Operation(summary = "Redefine a senha",
        description = "Só de quem trabalha apenas para este provedor (409 caso contrário; use /platform/users).")
    public ResponseEntity<Void> resetPassword(@PathVariable UUID tenantId, @PathVariable UUID userId,
                                              @Valid @RequestBody ResetPasswordRequest request) {
        users.resetPassword(tenantId, userId, request.password());
        return ResponseEntity.noContent().build();
    }
}
