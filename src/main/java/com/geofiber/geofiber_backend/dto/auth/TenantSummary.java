package com.geofiber.geofiber_backend.dto.auth;

import com.geofiber.geofiber_backend.entities.tenant.TenantMembershipEntity;
import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.UUID;

/** Provedor visto por um usuário: nome, tipo, papel dele ali e, se demonstração, quando vence. */
public record TenantSummary(
    UUID id, String name, TenantKindEnum kind, UserRoleEnum role,
    @Schema(description = "Só em demonstração") Instant expiresAt
) {
    public static TenantSummary from(TenantMembershipEntity membership) {
        return new TenantSummary(membership.getTenant().getId(), membership.getTenant().getName(),
            membership.getTenant().getKind(), membership.getRole(), membership.getTenant().getExpiresAt());
    }
}
