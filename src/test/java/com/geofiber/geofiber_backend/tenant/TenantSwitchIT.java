package com.geofiber.geofiber_backend.tenant;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Troca de provedor sem sair e o resumo da sessão em {@code /auth/me}. */
class TenantSwitchIT extends IntegrationTest {
    private static final String COOKIE = "geofiber_refresh";
    private static final String EMAIL = "terceirizada@teste.com";
    private static final String PASSWORD = "senha-terceira-123";

    private UUID user;
    private UUID alfa;
    private UUID beta;

    @BeforeEach
    void userInTwoTenants() {
        alfa = newTenant("Alfa");
        beta = newTenant("Beta");
        user = newUser("Terceirizada", EMAIL, PASSWORD, alfa, UserRoleEnum.ADMIN);
        addMembership(user, beta, UserRoleEnum.MEMBER);
    }

    @Test
    void switchIssuesTokenForOtherTenantAndRevokesOldRefresh() throws Exception {
        MvcResult login = login();
        String oldRefresh = refreshCookie(login);

        MvcResult switched = mvc.perform(post("/api/v1/auth/switch-tenant")
                .header("Authorization", "Bearer " + accessToken(login))
                .cookie(new Cookie(COOKIE, oldRefresh))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tenantId\":\"" + beta + "\"}"))
            .andExpect(status().isOk())
            .andReturn();

        assertEquals(beta.toString(), claim(accessToken(switched), "tid"));
        assertEquals("MEMBER", claim(accessToken(switched), "role"));
        mvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(COOKIE, oldRefresh)))
            .andExpect(status().isUnauthorized());
        assertEquals(beta, jdbc.queryForObject("SELECT last_tenant_id FROM app_user WHERE id = ?", UUID.class, user));
    }

    @Test
    void switchToTenantWithoutMembershipIs404() throws Exception {
        UUID gama = newTenant("Gama");
        MvcResult login = login();

        mvc.perform(post("/api/v1/auth/switch-tenant")
                .header("Authorization", "Bearer " + accessToken(login))
                .cookie(new Cookie(COOKIE, refreshCookie(login)))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"tenantId\":\"" + gama + "\"}"))
            .andExpect(status().isNotFound());
    }

    @Test
    void meListsActiveTenantsWithRoles() throws Exception {
        UUID gama = newTenant("Gama");
        addMembership(user, gama, UserRoleEnum.MEMBER);
        jdbc.update("UPDATE tenant SET active = false WHERE id = ?", gama);

        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + tokenFor(user, alfa, UserRoleEnum.ADMIN)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(user.toString()))
            .andExpect(jsonPath("$.name").value("Terceirizada"))
            .andExpect(jsonPath("$.email").value(EMAIL))
            .andExpect(jsonPath("$.platformAdmin").value(false))
            .andExpect(jsonPath("$.tenant.id").value(alfa.toString()))
            .andExpect(jsonPath("$.tenant.role").value("ADMIN"))
            .andExpect(jsonPath("$.tenants[*].name").value(org.hamcrest.Matchers.contains("Alfa", "Beta")))
            .andExpect(jsonPath("$.tenants[*].role").value(org.hamcrest.Matchers.contains("ADMIN", "MEMBER")));
    }

    private MvcResult login() throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\"}"))
            .andExpect(status().isOk())
            .andReturn();
    }

    private static String accessToken(MvcResult result) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
    }

    private static String claim(String token, String name) {
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        return JsonPath.read(payload, "$." + name);
    }

    private static String refreshCookie(MvcResult result) {
        List<String> headers = result.getResponse().getHeaders("Set-Cookie");
        String setCookie = headers.get(headers.size() - 1);
        return setCookie.substring((COOKIE + "=").length(), setCookie.indexOf(';'));
    }
}
