package com.geofiber.geofiber_backend.dto.olt;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;

import java.util.UUID;

/**
 * Módulo da porta PON (RN-49). Numa porta: {@code ponModuleId} (nulo tira). Em lote, nas portas da OLT ou
 * só nas da placa {@code slotNumber}.
 */
public record OltPortModuleRequest(
    @Schema(description = "Módulo do catálogo do provedor; nulo deixa a porta sem módulo") UUID ponModuleId,
    @Schema(description = "Só no lote: a placa; ausente, todas as portas da OLT") @Positive Integer slotNumber
) {
}
