package com.geofiber.geofiber_backend.dto.audit;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

/** Uma entrada do histórico: tudo o que uma ação (uma transação) alterou. */
public record AuditEntryResponse(
    @Schema(description = "Identificador da entrada, para abrir o detalhe") String id,
    Instant at,
    @Schema(description = "Quem fez; nulo = sistema") AuditUserResponse user,
    AuditMainItemResponse main,
    @Schema(description = "Quantos itens do mesmo tipo do principal a ação alterou (importação: vários)") int itemCount
) {
}
