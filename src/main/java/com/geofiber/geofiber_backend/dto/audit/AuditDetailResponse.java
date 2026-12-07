package com.geofiber.geofiber_backend.dto.audit;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;

/** Detalhe de uma entrada do histórico: todos os itens que a ação alterou, na ordem em que mudaram. */
public record AuditDetailResponse(
    String id,
    Instant at,
    @Schema(description = "Quem fez; nulo = sistema") AuditUserResponse user,
    List<AuditItemResponse> items
) {
}
