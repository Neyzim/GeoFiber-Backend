package com.geofiber.geofiber_backend.dto.audit;

import com.geofiber.geofiber_backend.enums.audit.AuditActionEnum;
import com.geofiber.geofiber_backend.enums.audit.AuditKindEnum;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

/** Item principal de uma entrada: o de maior nível alterado na ação. */
public record AuditMainItemResponse(
    AuditKindEnum kind,
    UUID id,
    @Schema(description = "Nome do item; sem nome, um rótulo pelo número (\"Tubo 2\", \"PON 3\"); membro: nome do usuário")
    String label,
    AuditActionEnum action
) {
}
