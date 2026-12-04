package com.geofiber.geofiber_backend.dto.platform;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Provedor novo e o primeiro administrador dele (e-mail existente vira só vínculo). */
public record CreateTenantRequest(
    @Schema(example = "Fibra Norte") @NotBlank @Size(max = 160) String name,
    @Valid @NotNull NewAdmin admin
) {
    public record NewAdmin(
        @Schema(example = "Ana Souza") @NotBlank String name,
        @Schema(example = "ana@fibranorte.com") @NotBlank @Email String email,
        @Schema(example = "senha-com-dez-chars") @NotBlank String password
    ) {
    }
}
