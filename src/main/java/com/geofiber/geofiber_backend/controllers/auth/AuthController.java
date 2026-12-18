package com.geofiber.geofiber_backend.controllers.auth;

import com.geofiber.geofiber_backend.dto.auth.ChangePasswordRequest;
import com.geofiber.geofiber_backend.dto.auth.MeResponse;
import com.geofiber.geofiber_backend.dto.auth.SwitchTenantRequest;
import com.geofiber.geofiber_backend.security.CurrentUserProvider;
import org.springframework.web.bind.annotation.GetMapping;

import com.geofiber.geofiber_backend.dto.auth.LoginRequest;
import com.geofiber.geofiber_backend.dto.auth.TokenResponse;
import com.geofiber.geofiber_backend.security.LoginAttemptLimiter;
import com.geofiber.geofiber_backend.services.auth.AuthService;
import com.geofiber.geofiber_backend.services.auth.AuthTokens;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.util.Optional;

@RestController
@RequestMapping("/api/v1/auth")
@Tag(name = "Autenticação", description = "Login, renovação de sessão e logout. O refresh token vai em cookie httpOnly.")
public class AuthController {
    static final String COOKIE = AuthCookies.COOKIE;

    private final AuthService authService;
    private final LoginAttemptLimiter limiter;
    private final CurrentUserProvider currentUser;

    public AuthController(AuthService authService, LoginAttemptLimiter limiter, CurrentUserProvider currentUser) {
        this.authService = authService;
        this.limiter = limiter;
        this.currentUser = currentUser;
    }

    @PostMapping("/switch-tenant")
    @Operation(summary = "Troca de provedor sem sair",
        description = "Exige vínculo ativo com o provedor de destino (senão 404). Revoga o refresh token do cookie "
            + "e devolve um par novo no outro provedor.")
    public ResponseEntity<TokenResponse> switchTenant(@Valid @RequestBody SwitchTenantRequest request,
            @CookieValue(name = COOKIE, required = false) String refreshToken) {
        return AuthCookies.withCookie(authService.switchTenant(currentUser.current().id(), refreshToken, request.tenantId()));
    }

    @GetMapping("/me")
    @Operation(summary = "Sessão atual",
        description = "Usuário, se é dono da plataforma, provedor da sessão (com o papel nele) e provedores a que tem acesso.")
    public MeResponse me() {
        return authService.me(currentUser.current());
    }

    @PutMapping("/password")
    @Operation(summary = "Troca a própria senha",
        description = "Confere a senha atual (400 \"A senha atual não confere.\"), grava a nova (mínimo de 8 caracteres), "
            + "encerra todas as sessões da pessoa e devolve um par novo para esta (cookie novo).")
    public ResponseEntity<TokenResponse> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        return AuthCookies.withCookie(
            authService.changePassword(currentUser.current(), request.currentPassword(), request.newPassword()));
    }

    @PostMapping("/login")
    @Operation(summary = "Entra com e-mail e senha",
        description = "Devolve o access token (15 min) e grava o refresh token (14 dias) em cookie httpOnly. "
            + "5 senhas erradas em 15 min para o mesmo e-mail e origem bloqueiam por 15 min (429, Retry-After).")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        String key = LoginAttemptLimiter.key(request.email(), http.getRemoteAddr());
        Optional<Duration> wait = limiter.blockedFor(key);
        if (wait.isPresent()) {
            throw new TooManyLoginAttemptsException(wait.get());
        }
        AuthTokens tokens;
        try {
            tokens = authService.login(request.email(), request.password(), request.tenantId());
        } catch (ResponseStatusException exception) {
            if (exception.getStatusCode() == HttpStatus.UNAUTHORIZED) {
                limiter.recordFailure(key);
            }
            throw exception;
        }
        limiter.reset(key);
        return AuthCookies.withCookie(tokens);
    }

    @PostMapping("/refresh")
    @Operation(summary = "Renova o access token",
        description = "Lê o refresh token do cookie e gira um novo par. Reuso de token antigo encerra todas as sessões do usuário.")
    public ResponseEntity<TokenResponse> refresh(@CookieValue(name = COOKIE, required = false) String refreshToken) {
        return AuthCookies.withCookie(authService.refresh(refreshToken));
    }

    @PostMapping("/logout")
    @Operation(summary = "Sai da sessão atual", description = "Revoga o refresh token do cookie e apaga o cookie.")
    public ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String refreshToken) {
        authService.logout(refreshToken);
        return ResponseEntity.noContent()
            .header(HttpHeaders.SET_COOKIE, AuthCookies.cookie("", Duration.ZERO).toString())
            .build();
    }
}
