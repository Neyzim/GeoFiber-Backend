package com.geofiber.geofiber_backend.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.io.IOException;

/** Escreve os erros de autenticação e autorização no mesmo formato ProblemDetail da API. */
@Component
public class JsonAuthErrors {
    static final String VIEWER_ONLY = "Seu acesso é só para consultar a rede.";


    public void unauthorized(HttpServletRequest request, HttpServletResponse response,
                             AuthenticationException exception) throws IOException {
        write(response, 401, "Unauthorized", "Autenticação necessária.");
    }

    public void forbidden(HttpServletRequest request, HttpServletResponse response,
                          AccessDeniedException exception) throws IOException {
        write(response, 403, "Forbidden", isViewerOnNetwork(request) ? VIEWER_ONLY : "Acesso negado.");
    }

    /** Visualizador tentando alterar a rede: diz por quê. Usuários, histórico e plataforma seguem com "Acesso negado.". */
    private static boolean isViewerOnNetwork(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean viewer = authentication != null && authentication.getAuthorities().stream()
            .anyMatch(authority -> "ROLE_VIEWER".equals(authority.getAuthority()));
        String path = request.getRequestURI();
        return viewer && !path.startsWith("/api/v1/users") && !path.startsWith("/api/v1/platform")
            && !path.startsWith("/api/v1/audit");
    }

    private static void write(HttpServletResponse response, int status, String title, String detail)
            throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.getWriter().write(
            "{\"type\":\"about:blank\",\"title\":\"" + title + "\",\"status\":" + status
                + ",\"detail\":\"" + detail + "\"}");
    }
}
