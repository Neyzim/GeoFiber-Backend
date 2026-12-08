package com.geofiber.geofiber_backend.dto.cable;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Caixa de passagem onde a fibra é cortada (sangria). */
public record FiberCutRequest(
    @Schema(description = "Caixa por onde o cabo passa (PASS_THROUGH), dentro do pedaço da fibra") @NotNull UUID boxId
) {
}
