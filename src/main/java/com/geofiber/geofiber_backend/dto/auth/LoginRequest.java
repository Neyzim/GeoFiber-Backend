package com.geofiber.geofiber_backend.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

import java.util.UUID;

public record LoginRequest(
    @Schema(example = "admin@equipe.com") @NotBlank @Email String email,
    @Schema(example = "senha-do-admin") @NotBlank String password,
    @Schema(description = "Provedor em que entrar. Sem ele: o usado por último, senão o primeiro por nome")
    UUID tenantId
) {
}
