package com.geofiber.geofiber_backend.dto.splitter;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Liga a saída de um splitter à entrada de outro, na mesma caixa (RN-47).
 *
 * @param inputPortId   entrada do splitter de baixo
 * @param attenuationDb perda da ligação, opcional
 */
public record SplitterFeedRequest(
    @NotNull @Schema(description = "Entrada do splitter alimentado, na mesma caixa") UUID inputPortId,
    @DecimalMin("0.0") @Schema(description = "Perda da ligação em dB, opcional") Double attenuationDb
) {
}
