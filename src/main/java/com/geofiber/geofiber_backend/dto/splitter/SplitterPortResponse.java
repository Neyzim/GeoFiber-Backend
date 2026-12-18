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
    Double linkAttenuationDb,
    @Schema(description = "Saída do desbalanceado: porcentagem do sinal que sai por ela (RN-48); nula na entrada, no balanceado e no desbalanceado antigo sem porcentagens")
    Double sharePercent,
    @Schema(description = "Saída: perda padrão em dB, pela tabela (balanceado) ou pela porcentagem (desbalanceado); nula na entrada e sem porcentagem. A perda gravada (attenuationDb) vence")
    Double defaultAttenuationDb
) {
}
