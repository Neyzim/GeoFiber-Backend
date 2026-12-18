package com.geofiber.geofiber_backend.dto.cable;

import io.swagger.v3.oas.annotations.media.Schema;

/** Os dois pedaços depois do corte: o que chega à caixa e o que segue dela. */
public record FiberCutResponse(
    @Schema(description = "Pedaço que chega à caixa do corte (a fibra cortada, com endBoxId = a caixa)") FiberResponse before,
    @Schema(description = "Pedaço novo que segue da caixa do corte (startBoxId = a caixa)") FiberResponse after
) {
}
