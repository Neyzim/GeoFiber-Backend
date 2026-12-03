package com.geofiber.geofiber_backend.dto.user;

import com.geofiber.geofiber_backend.entities.tenant.TenantMembershipEntity;

import com.geofiber.geofiber_backend.entities.user.AppUserEntity;
import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;

import java.util.UUID;

/** Usuário sem a senha. */
public record UserResponse(UUID id, String name, String email, UserRoleEnum role, boolean active) {

    /** Usuário como membro do provedor: papel e situação são os do vínculo. */
    public static UserResponse from(TenantMembershipEntity membership) {
        AppUserEntity user = membership.getUser();
        return new UserResponse(user.getId(), user.getName(), user.getEmail(), membership.getRole(),
            membership.isActive() && user.isActive());
    }
}
