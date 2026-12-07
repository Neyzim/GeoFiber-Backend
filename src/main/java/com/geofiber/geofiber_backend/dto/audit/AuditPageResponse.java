package com.geofiber.geofiber_backend.dto.audit;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/** Uma página do histórico, das entradas mais recentes para as mais antigas. */
public record AuditPageResponse(
    List<AuditEntryResponse> items,
    @Schema(description = "Há entradas na próxima página") boolean hasMore
) {
}
