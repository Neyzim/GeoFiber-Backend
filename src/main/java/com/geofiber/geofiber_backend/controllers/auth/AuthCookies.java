package com.geofiber.geofiber_backend.controllers.auth;

import com.geofiber.geofiber_backend.dto.auth.TokenResponse;
import com.geofiber.geofiber_backend.services.auth.AuthService;
import com.geofiber.geofiber_backend.services.auth.AuthTokens;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;

import java.time.Duration;

/** Resposta de sessão: access token no corpo e refresh token em cookie httpOnly. Usado pelo login e pela demonstração. */
public final class AuthCookies {
    public static final String COOKIE = "geofiber_refresh";
    private static final String COOKIE_PATH = "/api/v1/auth";

    private AuthCookies() {
    }

    public static ResponseEntity<TokenResponse> withCookie(AuthTokens tokens) {
        return ResponseEntity.ok()
            .header(HttpHeaders.SET_COOKIE, cookie(tokens.refreshToken(), AuthService.REFRESH_TTL).toString())
            .body(new TokenResponse(tokens.accessToken(), tokens.expiresIn()));
    }

    public static ResponseCookie cookie(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE, value)
            .httpOnly(true)
            .secure(true)
            .sameSite("Strict")
            .path(COOKIE_PATH)
            .maxAge(maxAge)
            .build();
    }
}
