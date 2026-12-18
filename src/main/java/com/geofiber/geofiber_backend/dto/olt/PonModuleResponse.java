package com.geofiber.geofiber_backend.dto.olt;

import com.geofiber.geofiber_backend.enums.olt.PonBudgetClassEnum;
import com.geofiber.geofiber_backend.enums.olt.PonTechnologyEnum;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.UUID;

public record PonModuleResponse(
    UUID id, String name, PonTechnologyEnum technology, PonBudgetClassEnum budgetClass,
    Double txPowerDbm, Double onuSensitivityDbm,
    @Schema(description = "Portas PON que usam o módulo; com alguma, ele não pode ser excluído") Integer portCount
) {
}
