package com.geofiber.geofiber_backend.dto.splitter;

import com.geofiber.geofiber_backend.enums.FiberEndEnum;
import com.geofiber.geofiber_backend.enums.PortDirectionEnum;
import com.geofiber.geofiber_backend.enums.PortStatusEnum;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

public record SplitterPortResponse(
    UUID id, UUID splitterId, Integer portNumber, Double attenuationDb,
    PortStatusEnum status, PortDirectionEnum direction,
    UUID fiberId, FiberEndEnum fiberEnd, UUID servicePortId,
    @Schema(description = "Ligação entre splitters (RN-47): na saída, a entrada que ela alimenta; na entrada, a saída que a alimenta")
    UUID linkedPortId,
    @Schema(description = "Perda da ligação entre splitters, em dB")
    Double linkAttenuationDb
) {
}
