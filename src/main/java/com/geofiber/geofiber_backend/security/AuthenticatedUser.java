package com.geofiber.geofiber_backend.security;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;

import java.util.UUID;

/**
 * Usuário autenticado pela requisição atual, extraído do access token. {@code tenantId} e
 * {@code role} (papel no provedor) são nulos no token só de plataforma.
 */
public record AuthenticatedUser(UUID id, UUID tenantId, UserRoleEnum role, boolean platformAdmin) {
}
