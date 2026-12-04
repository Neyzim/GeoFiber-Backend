package com.geofiber.geofiber_backend.dto.platform;

import jakarta.validation.constraints.Size;

/** Campos ausentes ficam como estão. */
public record UpdateTenantRequest(@Size(min = 1, max = 160) String name, Boolean active) {
}
