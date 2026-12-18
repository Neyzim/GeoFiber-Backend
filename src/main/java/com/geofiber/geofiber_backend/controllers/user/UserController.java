package com.geofiber.geofiber_backend.controllers.user;

import com.geofiber.geofiber_backend.dto.user.CreateUserRequest;
import com.geofiber.geofiber_backend.dto.user.CreateUserResponse;
import com.geofiber.geofiber_backend.dto.user.ResetPasswordRequest;
import com.geofiber.geofiber_backend.dto.user.SetActiveRequest;
import com.geofiber.geofiber_backend.dto.user.SetRoleRequest;
import com.geofiber.geofiber_backend.dto.user.UserResponse;
import com.geofiber.geofiber_backend.security.AuthenticatedUser;
import com.geofiber.geofiber_backend.security.CurrentUserProvider;
import com.geofiber.geofiber_backend.services.auth.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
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

/** Membros do provedor da sessão. Só administradores do provedor; usuário de outro provedor responde 404. */
@RestController
@RequestMapping("/api/v1/users")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Usuários", description = "Membros do provedor atual: cadastro, situação, papel e senha. Só administradores.")
public class UserController {
    private final UserService userService;
    private final CurrentUserProvider currentUser;

    public UserController(UserService userService, CurrentUserProvider currentUser) {
        this.userService = userService;
        this.currentUser = currentUser;
    }

    @GetMapping
    @Operation(summary = "Lista os membros", description = "Membros do provedor atual, ativos e inativos, por nome. Sem senha.")
    public List<UserResponse> list() {
        return userService.listMembers(currentUser.current().tenantId()).stream().map(UserResponse::from).toList();
    }

    @PostMapping
    @Operation(summary = "Cadastra um membro",
        description = "E-mail novo cria a conta. E-mail que já existe (de outro provedor) só ganha o vínculo, sem mudar "
            + "nome nem senha (existingUser = true). Já membro deste provedor: 409.")
    public ResponseEntity<CreateUserResponse> create(@Valid @RequestBody CreateUserRequest request) {
        CreateUserResponse body = userService.addMember(currentUser.current().tenantId(), request.name(),
            request.email(), request.password(), request.role());
        return ResponseEntity.status(HttpStatus.CREATED).body(body);
    }

    @PatchMapping("/{id}/active")
    @Operation(summary = "Ativa ou desativa um membro",
        description = "Muda só o vínculo com este provedor e encerra as sessões dele aqui. Não vale para a própria conta.")
    public UserResponse setActive(@PathVariable UUID id, @Valid @RequestBody SetActiveRequest request) {
        AuthenticatedUser actor = currentUser.current();
        return UserResponse.from(userService.setMemberActive(actor.id(), actor.tenantId(), id, request.active()));
    }

    @PatchMapping("/{id}/role")
    @Operation(summary = "Muda o papel de um membro", description = "ADMIN, MEMBER ou VIEWER neste provedor. Não vale para a própria conta.")
    public UserResponse setRole(@PathVariable UUID id, @Valid @RequestBody SetRoleRequest request) {
        AuthenticatedUser actor = currentUser.current();
        return UserResponse.from(userService.setMemberRole(actor.id(), actor.tenantId(), id, request.role()));
    }

    @PutMapping("/{id}/password")
    @Operation(summary = "Redefine a senha",
        description = "Troca a senha e encerra as sessões. Usuário que também está em outro provedor: 409 (só ele troca).")
    public ResponseEntity<Void> resetPassword(@PathVariable UUID id, @Valid @RequestBody ResetPasswordRequest request) {
        userService.resetPassword(currentUser.current().tenantId(), id, request.password());
        return ResponseEntity.noContent().build();
    }
}
