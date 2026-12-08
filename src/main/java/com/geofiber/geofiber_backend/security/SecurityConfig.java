package com.geofiber.geofiber_backend.security;

import com.geofiber.geofiber_backend.repositories.tenant.TenantMembershipRepository;
import com.geofiber.geofiber_backend.repositories.user.AppUserRepository;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * API stateless. Só o login, o refresh e a documentação são públicos; o resto exige autenticação.
 * A proteção contra CSRF do refresh vem do cookie {@code SameSite=Strict}, por isso CSRF fica desligado.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, JsonAuthErrors errors, JwtService jwtService,
                                            TenantMembershipRepository memberships, AppUserRepository users)
            throws Exception {
        return http
            .cors(Customizer.withDefaults())
            .csrf(csrf -> csrf.disable())
            .httpBasic(basic -> basic.disable())
            .formLogin(form -> form.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(new JwtAuthenticationFilter(jwtService, memberships, users), UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/api/v1/auth/login", "/api/v1/auth/refresh", "/api/v1/auth/logout").permitAll()
                .requestMatchers("/api/v1/demo", "/api/v1/demo/sessions").permitAll()
                .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html", "/error").permitAll()
                // Dono da plataforma: gestão de provedores. O token só de plataforma não alcança a rede.
                .requestMatchers("/api/v1/platform/**").hasRole("PLATFORM")
                .requestMatchers("/api/v1/auth/me").authenticated()
                // Trocar a própria senha: qualquer sessão, inclusive Visualizador e dono da plataforma (RN-45).
                .requestMatchers(HttpMethod.PUT, "/api/v1/auth/password").authenticated()
                // Leitura para qualquer papel; escrita só para quem edita (RT-15, RN-43).
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/switch-tenant").hasAnyRole("ADMIN", "MEMBER", "VIEWER")
                .requestMatchers(HttpMethod.GET, "/**").hasAnyRole("ADMIN", "MEMBER", "VIEWER")
                .anyRequest().hasAnyRole("ADMIN", "MEMBER"))
            .exceptionHandling(handling -> handling
                .authenticationEntryPoint(errors::unauthorized)
                .accessDeniedHandler(errors::forbidden))
            .build();
    }
}
