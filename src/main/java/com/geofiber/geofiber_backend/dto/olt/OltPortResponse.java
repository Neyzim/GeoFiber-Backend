package com.geofiber.geofiber_backend.dto.olt;

import io.swagger.v3.oas.annotations.media.Schema;
import com.geofiber.geofiber_backend.enums.FiberEndEnum;
import com.geofiber.geofiber_backend.enums.PortStatusEnum;

import java.util.UUID;

public record OltPortResponse(
    UUID id, UUID oltId, Integer slotNumber, Integer portNumber,
    PortStatusEnum status, UUID fiberId, FiberEndEnum fiberEnd,
    @Schema(description = "Módulo (SFP) da porta, do catálogo do provedor (RN-49); nulo sem módulo") UUID ponModuleId,
    @Schema(description = "Nome do módulo, para mostrar sem buscar o catálogo") String ponModuleName
) {
}
