package com.geofiber.geofiber_backend.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record SwitchTenantRequest(
    @Schema(description = "Provedor de destino; o usuário precisa ter vínculo ativo com ele") @NotNull UUID tenantId
) {
}
