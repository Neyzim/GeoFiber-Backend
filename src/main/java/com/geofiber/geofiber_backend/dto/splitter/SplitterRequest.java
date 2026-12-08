package com.geofiber.geofiber_backend.dto.splitter;

import io.swagger.v3.oas.annotations.media.Schema;
import com.geofiber.geofiber_backend.enums.SplitterRatioEnum;
import jakarta.validation.constraints.NotNull;

public record SplitterRequest(
    @NotNull SplitterRatioEnum ratio,
    boolean balanced,
    @Schema(description = "Ignorado quando `connectorized` vier. Gera uma porta de atendimento por saída. "
        + "Padrão: true em CTO, false nas demais") Boolean createServicePorts,
    @Schema(description = "Conectorizado: cada saída vira uma porta de atendimento e não recebe fibra (só em CTO). "
        + "Padrão: true em CTO, false nas demais. No PUT, ausente mantém o tipo; trocar exige saídas sem fibra e sem cliente") Boolean connectorized
) {
}
