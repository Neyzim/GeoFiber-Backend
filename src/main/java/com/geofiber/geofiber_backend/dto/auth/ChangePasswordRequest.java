package com.geofiber.geofiber_backend.dto.auth;

import jakarta.validation.constraints.NotBlank;

/** Troca da própria senha: a atual confere quem é; a nova segue o mínimo de caracteres. */
public record ChangePasswordRequest(@NotBlank String currentPassword, @NotBlank String newPassword) {
}
