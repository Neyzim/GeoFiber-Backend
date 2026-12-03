package com.geofiber.geofiber_backend.controllers.platform;

import com.geofiber.geofiber_backend.dto.platform.PlatformUserResponse;
import com.geofiber.geofiber_backend.dto.user.ResetPasswordRequest;
import com.geofiber.geofiber_backend.dto.user.SetActiveRequest;
import com.geofiber.geofiber_backend.security.CurrentUserProvider;
import com.geofiber.geofiber_backend.services.auth.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Todas as contas, para o dono da plataforma ({@code ROLE_PLATFORM}): bloquear a conta e trocar a senha. */
@RestController
@RequestMapping("/api/v1/platform/users")
@Tag(name = "Plataforma", description = "Pessoas: todas as contas com os provedores de cada uma.")
public class PlatformUserController {
    private final UserService users;
    private final CurrentUserProvider currentUser;

    public PlatformUserController(UserService users, CurrentUserProvider currentUser) {
        this.users = users;
        this.currentUser = currentUser;
    }

    @GetMapping
    @Operation(summary = "Lista as contas", description = "Por nome, com os vínculos (provedor, papel, situação). Sem senha.")
    public List<PlatformUserResponse> list() {
        return users.listAccounts();
    }

    @PatchMapping("/{id}")
    @Operation(summary = "Bloqueia ou desbloqueia a conta",
        description = "Bloqueada, não entra em nenhum provedor e as sessões caem na hora. Própria conta: 409.")
    public PlatformUserResponse setActive(@PathVariable UUID id, @Valid @RequestBody SetActiveRequest request) {
        return users.setAccountActive(currentUser.current().id(), id, request.active());
    }

    @PutMapping("/{id}/password")
    @Operation(summary = "Redefine a senha de qualquer conta", description = "Encerra as sessões abertas com a antiga.")
    public ResponseEntity<Void> resetPassword(@PathVariable UUID id, @Valid @RequestBody ResetPasswordRequest request) {
        users.resetAccountPassword(id, request.password());
        return ResponseEntity.noContent().build();
    }
}
