package com.geofiber.geofiber_backend.dto.platform;

import com.geofiber.geofiber_backend.entities.tenant.TenantMembershipEntity;
import com.geofiber.geofiber_backend.entities.user.AppUserEntity;
import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;

import java.util.List;
import java.util.UUID;

/** Uma conta, vista pelo dono da plataforma: situação da conta e os provedores dela. Sem senha. */
public record PlatformUserResponse(
    UUID id,
    String name,
    String email,
    boolean active,
    boolean platformAdmin,
    List<Membership> memberships
) {
    /** Vínculo com um provedor: papel e situação nele. */
    public record Membership(UUID tenantId, String tenantName, TenantKindEnum tenantKind, UserRoleEnum role,
                             boolean active) {
    }

    public static PlatformUserResponse from(AppUserEntity user, List<TenantMembershipEntity> memberships) {
        return new PlatformUserResponse(user.getId(), user.getName(), user.getEmail(), user.isActive(),
            user.isPlatformAdmin(), memberships.stream()
                .map(membership -> new Membership(membership.getTenant().getId(), membership.getTenant().getName(),
                    membership.getTenant().getKind(), membership.getRole(), membership.isActive()))
                .toList());
    }
}
