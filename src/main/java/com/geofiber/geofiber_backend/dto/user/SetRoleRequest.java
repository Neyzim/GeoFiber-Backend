package com.geofiber.geofiber_backend.dto.user;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import jakarta.validation.constraints.NotNull;

public record SetRoleRequest(@NotNull UserRoleEnum role) {
}
