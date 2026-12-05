package com.geofiber.geofiber_backend.security;

import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Usuário da requisição atual. Só deve ser chamado depois da autenticação. */
@Component
public class CurrentUserProvider {

    public AuthenticatedUser current() {
        return find().orElseThrow(() -> new AuthenticationCredentialsNotFoundException("Usuário não autenticado."));
    }

    /** Usuário da requisição, se houver: para rotas públicas que mudam de comportamento com um token válido. */
    public Optional<AuthenticatedUser> find() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthenticatedUser user) {
            return Optional.of(user);
        }
        return Optional.empty();
    }
}
