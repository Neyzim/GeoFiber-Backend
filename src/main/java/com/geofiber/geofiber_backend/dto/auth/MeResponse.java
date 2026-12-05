package com.geofiber.geofiber_backend.dto.auth;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;
import java.util.UUID;

/** Sessão atual: usuário, provedor da sessão e provedores a que ele tem acesso (por nome). */
public record MeResponse(
    UUID id, String name, String email, boolean platformAdmin,
    @Schema(description = "Provedor da sessão; nulo na sessão só de plataforma") TenantSummary tenant,
    List<TenantSummary> tenants
) {
}
