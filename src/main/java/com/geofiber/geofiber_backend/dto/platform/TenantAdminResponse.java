package com.geofiber.geofiber_backend.dto.platform;

import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/** Provedor visto pelo dono da plataforma: só contagens, nunca dados da rede. */
public record TenantAdminResponse(
    UUID id, String name, TenantKindEnum kind, boolean active, Instant createdAt,
    @Schema(description = "Vínculos (ativos e inativos)") long memberCount,
    @Schema(description = "OLTs + caixas + cabos + clientes") long elementCount
) {
}
