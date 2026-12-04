package com.geofiber.geofiber_backend.services.demo;

import com.geofiber.geofiber_backend.dto.platform.CreateTenantRequest;
import com.geofiber.geofiber_backend.entities.user.AppUserEntity;
import com.geofiber.geofiber_backend.enums.tenant.TenantKindEnum;
import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.repositories.tenant.TenantMembershipRepository;
import com.geofiber.geofiber_backend.repositories.tenant.TenantRepository;
import com.geofiber.geofiber_backend.repositories.user.AppUserRepository;
import com.geofiber.geofiber_backend.security.AuthenticatedUser;
import com.geofiber.geofiber_backend.security.TenantContext;
import com.geofiber.geofiber_backend.services.auth.AuthService;
import com.geofiber.geofiber_backend.services.auth.AuthTokens;
import com.geofiber.geofiber_backend.services.tenant.TenantService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

/**
 * Abre uma demonstração: provedor SANDBOX de 24 h, visitante administrador, rede de exemplo e sessão.
 *
 * <p>Sem {@code @Transactional} na classe: cada passo roda na sua transação, porque o Row Level
 * Security liga no começo da transação conforme o {@link TenantContext} (o provedor só existe depois
 * do passo de criação). Se a semeadura falha, o provedor e o visitante são apagados e o erro sobe.
 */
@Service
public class DemoService {
    public static final Duration TTL = Duration.ofHours(24);
    public static final int MAX_ACTIVE = 50;
    public static final String TOO_MANY_FROM_ADDRESS =
        "Muitas demonstrações abertas deste endereço. Espere uma hora e tente de novo.";
    public static final String FULL = "A demonstração está cheia agora. Tente de novo mais tarde.";
    public static final String UNAVAILABLE = "A demonstração não está disponível.";
    static final String TENANT_NAME = "Demonstração";
    static final String VISITOR_NAME = "Visitante";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Logger log = LoggerFactory.getLogger(DemoService.class);

    private final DemoSettings settings;
    private final DemoSessionLimiter limiter;
    private final TenantRepository tenants;
    private final AppUserRepository users;
    private final TenantService tenantService;
    private final DemoNetworkSeeder seeder;
    private final DemoCleanup cleanup;
    private final AuthService authService;
    private final TenantMembershipRepository memberships;

    public DemoService(DemoSettings settings, DemoSessionLimiter limiter, TenantRepository tenants,
                       AppUserRepository users, TenantService tenantService, DemoNetworkSeeder seeder,
                       DemoCleanup cleanup, AuthService authService, TenantMembershipRepository memberships) {
        this.memberships = memberships;
        this.settings = settings;
        this.limiter = limiter;
        this.tenants = tenants;
        this.users = users;
        this.tenantService = tenantService;
        this.seeder = seeder;
        this.cleanup = cleanup;
        this.authService = authService;
    }

    /**
     * Abre a demonstração para o endereço de origem e devolve a sessão do visitante (como no login).
     * Se quem pede já está numa demonstração ({@code caller} do token, pode ser nulo), ela é apagada
     * depois que a nova abre ("Começar de novo"). Provedor de verdade nunca é apagado.
     */
    public AuthTokens start(String remoteAddress, AuthenticatedUser caller) {
        if (!settings.enabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, UNAVAILABLE);
        }
        if (!limiter.tryAcquire(remoteAddress)) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, TOO_MANY_FROM_ADDRESS);
        }
        Instant now = Instant.now();
        if (tenants.countByKindAndExpiresAtAfter(TenantKindEnum.SANDBOX, now) >= MAX_ACTIVE) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, FULL);
        }

        String email = visitorEmail();
        UUID tenantId = tenantService.create(TENANT_NAME, TenantKindEnum.SANDBOX, now.plus(TTL),
            new CreateTenantRequest.NewAdmin(VISITOR_NAME, email, randomPassword())).getId();
        try {
            UUID visitorId = users.findByEmailIgnoreCase(email).map(AppUserEntity::getId).orElseThrow();
            seedAs(visitorId, tenantId);
            AuthTokens session = authService.issueFor(visitorId, tenantId);
            discardPrevious(caller);
            return session;
        } catch (RuntimeException | Error failure) {
            try {
                cleanup.remove(tenantId);
            } catch (RuntimeException cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    /** Apaga a demonstração de onde o visitante veio. Uma falha aqui só é registrada: a nova sessão vale. */
    private void discardPrevious(AuthenticatedUser caller) {
        if (caller == null || caller.tenantId() == null) {
            return;
        }
        UUID previous = caller.tenantId();
        try {
            boolean sandbox = tenants.findById(previous).filter(t -> t.getKind() == TenantKindEnum.SANDBOX).isPresent();
            if (sandbox && memberships.findByUserIdAndTenantId(caller.id(), previous).isPresent()) {
                cleanup.remove(previous);
            }
        } catch (RuntimeException failure) {
            log.warn("Não foi possível apagar a demonstração anterior {}", previous, failure);
        }
    }

    /** Semeia como o visitante, para que ele seja o criador (e possa editar) da rede de exemplo. */
    private void seedAs(UUID visitorId, UUID tenantId) {
        SecurityContext previous = SecurityContextHolder.getContext();
        SecurityContext visitor = SecurityContextHolder.createEmptyContext();
        visitor.setAuthentication(new UsernamePasswordAuthenticationToken(
            new AuthenticatedUser(visitorId, tenantId, UserRoleEnum.ADMIN, false), null, List.of()));
        SecurityContextHolder.setContext(visitor);
        try {
            TenantContext.runAs(tenantId, seeder::seed);
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    private static String visitorEmail() {
        byte[] bytes = new byte[4];
        RANDOM.nextBytes(bytes);
        return "visitante-" + HexFormat.of().formatHex(bytes) + "@demo.geofiber";
    }

    /** Senha que ninguém conhece: o visitante só entra pela sessão devolvida aqui. */
    private static String randomPassword() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
