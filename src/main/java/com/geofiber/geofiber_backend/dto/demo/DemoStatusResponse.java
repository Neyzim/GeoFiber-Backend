package com.geofiber.geofiber_backend.dto.demo;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Informa se a demonstração está ligada neste servidor.")
public record DemoStatusResponse(
    @Schema(description = "true quando é possível abrir uma demonstração") boolean enabled) {
}
