package com.geofiber.geofiber_backend.security;

import com.geofiber.geofiber_backend.repositories.tenant.TenantMembershipRepository;
import com.geofiber.geofiber_backend.repositories.user.AppUserRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Lê {@code Authorization: Bearer <token>}. Token inválido não autentica: a requisição segue sem
 * usuário e a cadeia responde {@code 401}. Com provedor no token, o vínculo é conferido a cada
 * requisição (desativar alguém corta o acesso na hora) e o provedor vai para o {@link TenantContext}.
 * Não é um bean, para não ser registrado duas vezes no servlet.
 */
final class JwtAuthenticationFilter extends OncePerRequestFilter {
    private static final String PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final TenantMembershipRepository memberships;
    private final AppUserRepository users;

    JwtAuthenticationFilter(JwtService jwtService, TenantMembershipRepository memberships, AppUserRepository users) {
        this.jwtService = jwtService;
        this.memberships = memberships;
        this.users = users;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        try {
            authenticate(request.getHeader(HttpHeaders.AUTHORIZATION)).ifPresent(user -> {
                if (user.tenantId() != null) {
                    TenantContext.set(user.tenantId());
                }
                SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(user, null, authorities(user)));
            });
            chain.doFilter(request, response);
        } finally {
            TenantContext.clear();
        }
    }

    private Optional<AuthenticatedUser> authenticate(String header) {
        if (header == null || !header.startsWith(PREFIX)) {
            return Optional.empty();
        }
        return jwtService.verify(header.substring(PREFIX.length())).filter(this::stillAllowed);
    }

    private boolean stillAllowed(AuthenticatedUser user) {
        if (user.platformAdmin() && !users.findById(user.id())
                .filter(found -> found.isActive() && found.isPlatformAdmin()).isPresent()) {
            return false;
        }
        if (user.tenantId() == null) {
            return user.platformAdmin();
        }
        return memberships.findActive(user.id(), user.tenantId())
            .filter(membership -> membership.getRole() == user.role())
            .isPresent();
    }

    private static List<GrantedAuthority> authorities(AuthenticatedUser user) {
        List<GrantedAuthority> authorities = new ArrayList<>();
        if (user.role() != null) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + user.role().name()));
        }
        if (user.platformAdmin()) {
            authorities.add(new SimpleGrantedAuthority("ROLE_PLATFORM"));
        }
        return authorities;
    }
}
