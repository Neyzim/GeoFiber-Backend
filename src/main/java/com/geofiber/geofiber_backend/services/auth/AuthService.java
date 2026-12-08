package com.geofiber.geofiber_backend.services.auth;

import com.geofiber.geofiber_backend.dto.auth.MeResponse;
import com.geofiber.geofiber_backend.dto.auth.TenantSummary;
import com.geofiber.geofiber_backend.entities.tenant.TenantMembershipEntity;
import com.geofiber.geofiber_backend.entities.user.AppUserEntity;
import com.geofiber.geofiber_backend.entities.user.RefreshTokenEntity;
import com.geofiber.geofiber_backend.repositories.tenant.TenantMembershipRepository;
import com.geofiber.geofiber_backend.repositories.user.AppUserRepository;
import com.geofiber.geofiber_backend.repositories.user.RefreshTokenRepository;
import com.geofiber.geofiber_backend.security.AuthenticatedUser;
import com.geofiber.geofiber_backend.security.JwtService;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.geofiber.geofiber_backend.services.common.ServiceErrors.notFound;
import static com.geofiber.geofiber_backend.services.common.ServiceErrors.unauthorized;

/**
 * Login, troca de provedor, refresh com rotação e logout. Refresh token aleatório, guardado só como
 * SHA-256 e preso ao provedor da sessão.
 *
 * <p>{@code noRollbackFor}: a revogação de todos os tokens, feita quando um token já rotacionado
 * é reapresentado, precisa ser gravada mesmo com a resposta de erro.
 */
@Service
@Transactional(noRollbackFor = ResponseStatusException.class)
public class AuthService {
    public static final Duration REFRESH_TTL = Duration.ofDays(14);
    static final String NO_TENANT = "Seu usuário não está em nenhum provedor ativo.";

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AppUserRepository users;
    private final RefreshTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final TenantMembershipRepository memberships;
    private final String dummyHash;

    public AuthService(AppUserRepository users, RefreshTokenRepository tokens,
                       PasswordEncoder passwordEncoder, JwtService jwtService,
                       TenantMembershipRepository memberships) {
        this.users = users;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.memberships = memberships;
        // Hash de referência: e-mail inexistente também gasta o tempo de uma verificação de senha.
        this.dummyHash = passwordEncoder.encode("senha-inexistente-referencia");
    }

    /**
     * Entra no provedor pedido ({@code tenantId}) ou, sem ele, no usado por último e, depois, no
     * primeiro por nome. Dono da plataforma sem vínculo recebe uma sessão só de plataforma.
     */
    public AuthTokens login(String email, String password, UUID tenantId) {
        Optional<AppUserEntity> found = users.findByEmailIgnoreCase(email);
        String hash = found.map(AppUserEntity::getPasswordHash).orElse(dummyHash);
        boolean passwordMatches = passwordEncoder.matches(password, hash);
        if (found.isEmpty() || !passwordMatches || !found.get().isActive()) {
            throw invalidCredentials();
        }
        AppUserEntity user = found.get();
        TenantMembershipEntity membership = tenantId != null
            ? memberships.findActive(user.getId(), tenantId).orElseThrow(AuthService::invalidCredentials)
            : defaultMembership(user);
        if (membership == null && !user.isPlatformAdmin()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, NO_TENANT);
        }
        return issue(user, membership);
    }

    /** Troca o provedor da sessão: revoga o refresh atual e emite um par novo no outro provedor. */
    public AuthTokens switchTenant(UUID userId, String rawRefreshToken, UUID tenantId) {
        TenantMembershipEntity membership = memberships.findActive(userId, tenantId)
            .orElseThrow(notFound("Tenant"));
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            tokens.findByTokenHash(sha256(rawRefreshToken))
                .filter(token -> token.getUser().getId().equals(userId) && token.getRevokedAt() == null)
                .ifPresent(token -> token.setRevokedAt(Instant.now()));
        }
        return issue(membership.getUser(), membership);
    }

    /**
     * Troca a própria senha (RN-45): confere a atual, grava a nova, encerra todas as sessões da pessoa
     * e devolve um par novo para esta, no mesmo provedor (ou só de plataforma).
     */
    public AuthTokens changePassword(AuthenticatedUser actor, String currentPassword, String newPassword) {
        AppUserEntity user = users.findById(actor.id()).orElseThrow(AuthService::invalidCredentials);
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A senha atual não confere.");
        }
        UserService.validatePassword(newPassword);
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        tokens.revokeAllByUserId(user.getId(), Instant.now());
        TenantMembershipEntity membership = actor.tenantId() == null
            ? null
            : memberships.findActive(user.getId(), actor.tenantId()).orElseThrow(AuthService::invalidCredentials);
        return issue(user, membership);
    }

    /** Abre sessão sem senha para um vínculo ativo (usado pela demonstração). Sem vínculo → 401. */
    public AuthTokens issueFor(UUID userId, UUID tenantId) {
        TenantMembershipEntity membership = memberships.findActive(userId, tenantId)
            .orElseThrow(AuthService::invalidCredentials);
        return issue(membership.getUser(), membership);
    }

    public AuthTokens refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw invalidCredentials();
        }
        Instant now = Instant.now();
        RefreshTokenEntity current = tokens.findByTokenHash(sha256(rawRefreshToken))
            .orElseThrow(AuthService::invalidCredentials);

        if (current.getRevokedAt() != null) {
            // Token já rotacionado foi reapresentado: sinal de roubo. Encerra todas as sessões do usuário.
            tokens.revokeAllByUserId(current.getUser().getId(), now);
            throw invalidCredentials();
        }
        AppUserEntity user = current.getUser();
        if (!current.getExpiresAt().isAfter(now) || !user.isActive()) {
            throw invalidCredentials();
        }
        TenantMembershipEntity membership = null;
        if (current.getTenantId() != null) {
            membership = memberships.findActive(user.getId(), current.getTenantId())
                .orElseThrow(AuthService::invalidCredentials);
        } else if (!user.isPlatformAdmin()) {
            throw invalidCredentials();
        }
        current.setRevokedAt(now);
        return issue(user, membership);
    }

    public void logout(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        tokens.findByTokenHash(sha256(rawRefreshToken)).ifPresent(token -> {
            if (token.getRevokedAt() == null) {
                token.setRevokedAt(Instant.now());
            }
        });
    }

    /** Quem está na sessão, o provedor atual e os provedores a que tem acesso. */
    @Transactional(readOnly = true)
    public MeResponse me(AuthenticatedUser authenticated) {
        AppUserEntity user = users.findById(authenticated.id()).orElseThrow(AuthService::invalidCredentials);
        List<TenantSummary> tenants = memberships.findUsableByUser(user.getId()).stream()
            .map(TenantSummary::from)
            .toList();
        TenantSummary current = tenants.stream()
            .filter(tenant -> tenant.id().equals(authenticated.tenantId()))
            .findFirst()
            .orElse(null);
        return new MeResponse(user.getId(), user.getName(), user.getEmail(), user.isPlatformAdmin(), current, tenants);
    }

    private TenantMembershipEntity defaultMembership(AppUserEntity user) {
        if (user.getLastTenantId() != null) {
            Optional<TenantMembershipEntity> last = memberships.findActive(user.getId(), user.getLastTenantId());
            if (last.isPresent()) {
                return last.get();
            }
        }
        return memberships.findUsableByUser(user.getId()).stream().findFirst().orElse(null);
    }

    /** Sessão no provedor do vínculo; {@code membership} nulo = sessão só de plataforma. */
    private AuthTokens issue(AppUserEntity user, TenantMembershipEntity membership) {
        UUID tenantId = membership == null ? null : membership.getTenant().getId();
        if (tenantId != null) {
            user.setLastTenantId(tenantId);
        }
        String raw = newRawToken();
        RefreshTokenEntity entity = new RefreshTokenEntity();
        entity.setUser(user);
        entity.setTenantId(tenantId);
        entity.setTokenHash(sha256(raw));
        entity.setExpiresAt(Instant.now().plus(REFRESH_TTL));
        tokens.save(entity);
        return new AuthTokens(
            jwtService.issue(user.getId(), tenantId, membership == null ? null : membership.getRole(),
                user.isPlatformAdmin()),
            raw,
            JwtService.ACCESS_TTL.toSeconds());
    }

    private static ResponseStatusException invalidCredentials() {
        return unauthorized("Credenciais inválidas ou sessão expirada.");
    }

    private static String newRawToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 indisponível na JVM.", exception);
        }
    }
}
