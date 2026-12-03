package com.geofiber.geofiber_backend.dto.user;

import io.swagger.v3.oas.annotations.media.Schema;

/** Membro cadastrado no provedor. {@code existingUser}: o e-mail já existia e só ganhou o vínculo. */
public record CreateUserResponse(
    UserResponse user,
    @Schema(description = "O e-mail já tinha conta (de outro provedor): nome e senha não mudaram") boolean existingUser
) {
}
