package com.geofiber.geofiber_backend.dto.cable;

import com.geofiber.geofiber_backend.enums.FiberStatusEnum;
import com.geofiber.geofiber_backend.enums.OpticalColorEnum;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

public record FiberResponse(
    UUID id, UUID cableId, UUID tubeId, Integer numberInTube, Integer absoluteNumber,
    OpticalColorEnum color, FiberStatusEnum status,
    @Schema(description = "Caixa onde este pedaço da fibra começa (fibra cortada); nulo = início do cabo") UUID startBoxId,
    @Schema(description = "Caixa onde este pedaço da fibra termina (fibra cortada); nulo = fim do cabo") UUID endBoxId
) {
}
