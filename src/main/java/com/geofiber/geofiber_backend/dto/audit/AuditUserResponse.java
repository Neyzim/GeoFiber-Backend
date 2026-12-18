package com.geofiber.geofiber_backend.dto.audit;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/** Quem fez a alteração. */
public record AuditUserResponse(
    UUID id,
    @Schema(description = "Nome atual do usuário; nulo se a conta não existe mais") String name
) {
}
