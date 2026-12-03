package com.geofiber.geofiber_backend.auth;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.services.auth.UserService;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthIT extends IntegrationTest {
    private static final String EMAIL = "membro@teste.com";
    private static final String PASSWORD = "senha-membro-123";
    private static final String COOKIE = "geofiber_refresh";
    private static final String LOGIN = "/api/v1/auth/login";
    private static final String REFRESH = "/api/v1/auth/refresh";
    private static final String LOGOUT = "/api/v1/auth/logout";

    @Autowired
    private UserService userService;

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void createMember() {
        newUser("Membro", EMAIL, PASSWORD, tenantId, UserRoleEnum.MEMBER);
    }

    @Test
    void loginReturnsAccessTokenAndHttpOnlyRefreshCookieStoredAsHash() throws Exception {
        MvcResult result = login(EMAIL, PASSWORD).andExpect(status().isOk()).andReturn();

        assertNotNull(JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken"));
        assertEquals(900, (int) JsonPath.read(result.getResponse().getContentAsString(), "$.expiresIn"));
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        assertTrue(setCookie.contains(COOKIE + "="));
        assertTrue(setCookie.contains("HttpOnly"));
        assertTrue(setCookie.contains("Secure"));
        assertTrue(setCookie.contains("SameSite=Strict"));
        assertTrue(setCookie.contains("Path=/api/v1/auth"));
        String raw = refreshCookie(result);
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM refresh_token WHERE token_hash = ?",
            Integer.class, raw));
    }

    @Test
    void wrongPasswordAndUnknownEmailReturnTheSameProblem() throws Exception {
        String wrongPassword = login(EMAIL, "senha-errada-123").andExpect(status().isUnauthorized())
            .andReturn().getResponse().getContentAsString();
        String unknownEmail = login("ninguem@teste.com", PASSWORD).andExpect(status().isUnauthorized())
            .andReturn().getResponse().getContentAsString();

        assertEquals(JsonPath.<String>read(wrongPassword, "$.detail"),
            JsonPath.<String>read(unknownEmail, "$.detail"));
    }

    @Test
    void fiveWrongPasswordsBlockTheLoginForFifteenMinutes() throws Exception {
        for (int i = 0; i < 5; i++) {
            login(EMAIL, "senha-errada-123").andExpect(status().isUnauthorized());
        }

        MvcResult blocked = login(EMAIL, PASSWORD).andExpect(status().isTooManyRequests()).andReturn();

        assertEquals("900", blocked.getResponse().getHeader("Retry-After"));
        assertEquals("Muitas tentativas de entrar. Espere 15 minutos e tente de novo.",
            JsonPath.read(blocked.getResponse().getContentAsString(), "$.detail"));
        newUser("Outra", "outra@teste.com", PASSWORD, tenantId, UserRoleEnum.MEMBER);
        login("outra@teste.com", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void refreshRotatesTheRefreshToken() throws Exception {
        String first = refreshCookie(login(EMAIL, PASSWORD).andReturn());

        String second = refreshCookie(refresh(first).andExpect(status().isOk()).andReturn());

        assertNotEquals(first, second);
    }

    @Test
    void reuseOfRotatedTokenRevokesEveryTokenOfTheUser() throws Exception {
        String first = refreshCookie(login(EMAIL, PASSWORD).andReturn());
        String second = refreshCookie(refresh(first).andExpect(status().isOk()).andReturn());

        refresh(first).andExpect(status().isUnauthorized());

        refresh(second).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesTheCurrentRefreshToken() throws Exception {
        String raw = refreshCookie(login(EMAIL, PASSWORD).andReturn());

        mockMvc.perform(post(LOGOUT).cookie(new Cookie(COOKIE, raw))).andExpect(status().isNoContent());

        refresh(raw).andExpect(status().isUnauthorized());
    }

    @Test
    void refreshWithoutCookieIsUnauthorized() throws Exception {
        mockMvc.perform(post(REFRESH)).andExpect(status().isUnauthorized());
    }

    @Test
    void expiredRefreshTokenIsUnauthorized() throws Exception {
        String raw = refreshCookie(login(EMAIL, PASSWORD).andReturn());
        jdbc.update("UPDATE refresh_token SET expires_at = now() - interval '1 day'");

        refresh(raw).andExpect(status().isUnauthorized());
    }

    @Test
    void protectedEndpointAcceptsTheIssuedAccessToken() throws Exception {
        String token = JsonPath.read(login(EMAIL, PASSWORD).andReturn().getResponse().getContentAsString(),
            "$.accessToken");

        mockMvc.perform(get("/api/v1/boxes").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk());
    }

    @Test
    void loginWithoutTenantUsesLastUsedTenant() throws Exception {
        UUID member = memberId();
        UUID zeta = newTenant("Zeta");
        addMembership(member, zeta, UserRoleEnum.ADMIN);
        jdbc.update("UPDATE app_user SET last_tenant_id = ? WHERE id = ?", zeta, member);

        assertEquals(zeta.toString(), claim(login(EMAIL, PASSWORD).andExpect(status().isOk()), "tid"));
    }

    @Test
    void loginWithoutLastTenantPicksFirstByName() throws Exception {
        UUID member = memberId();
        UUID alfa = newTenant("Alfa");
        addMembership(member, alfa, UserRoleEnum.MEMBER);

        // "Alfa" vem antes de "Provedor de teste".
        assertEquals(alfa.toString(), claim(login(EMAIL, PASSWORD).andExpect(status().isOk()), "tid"));
    }

    @Test
    void loginWithExplicitTenantWithoutMembershipIs401() throws Exception {
        UUID other = newTenant("Sem vínculo");

        mockMvc.perform(json(post(LOGIN), "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD
                + "\",\"tenantId\":\"" + other + "\"}"))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void loginWithExplicitTenantChoosesIt() throws Exception {
        UUID beta = newTenant("Beta");
        addMembership(memberId(), beta, UserRoleEnum.MEMBER);

        String body = "{\"email\":\"" + EMAIL + "\",\"password\":\"" + PASSWORD + "\",\"tenantId\":\"" + beta + "\"}";
        assertEquals(beta.toString(), claim(mockMvc.perform(json(post(LOGIN), body)).andExpect(status().isOk()), "tid"));
        assertEquals(beta, jdbc.queryForObject("SELECT last_tenant_id FROM app_user WHERE email = ?", UUID.class, EMAIL));
    }

    @Test
    void loginWithoutAnyActiveMembershipIs403WithMessage() throws Exception {
        jdbc.update("UPDATE tenant_membership SET active = false WHERE user_id = ?", memberId());

        String body = login(EMAIL, PASSWORD).andExpect(status().isForbidden())
            .andReturn().getResponse().getContentAsString();

        assertEquals("Seu usuário não está em nenhum provedor ativo.", JsonPath.read(body, "$.detail"));
    }

    @Test
    void platformAdminWithoutMembershipGetsPlatformToken() throws Exception {
        UUID member = memberId();
        jdbc.update("UPDATE tenant_membership SET active = false WHERE user_id = ?", member);
        jdbc.update("UPDATE app_user SET platform_admin = true WHERE id = ?", member);

        String token = JsonPath.read(login(EMAIL, PASSWORD).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString(), "$.accessToken");

        mockMvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.platformAdmin").value(true))
            .andExpect(jsonPath("$.tenant").doesNotExist());
    }

    @Test
    void refreshKeepsTenantAndRechecksMembership() throws Exception {
        String raw = refreshCookie(login(EMAIL, PASSWORD).andReturn());
        MvcResult renewed = refresh(raw).andExpect(status().isOk()).andReturn();
        assertEquals(tenantId.toString(), claim(renewed, "tid"));

        jdbc.update("UPDATE tenant_membership SET active = false WHERE user_id = ?", memberId());

        refresh(refreshCookie(renewed)).andExpect(status().isUnauthorized());
    }

    private UUID memberId() {
        return jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, EMAIL);
    }

    private String claim(org.springframework.test.web.servlet.ResultActions result, String name) throws Exception {
        return claim(result.andReturn(), name);
    }

    /** Lê uma claim do access token sem validar a assinatura (o teste só confere o conteúdo). */
    private static String claim(MvcResult result, String name) throws Exception {
        String token = JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
        String payload = new String(java.util.Base64.getUrlDecoder().decode(token.split("\\.")[1]),
            java.nio.charset.StandardCharsets.UTF_8);
        return JsonPath.read(payload, "$." + name);
    }

    private org.springframework.test.web.servlet.ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(json(post(LOGIN), "{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }

    private org.springframework.test.web.servlet.ResultActions refresh(String raw) throws Exception {
        return mockMvc.perform(post(REFRESH).cookie(new Cookie(COOKIE, raw)));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder builder, String body) {
        return builder.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    /** Lê o valor do refresh token direto do header Set-Cookie, como o navegador o recebe. */
    private static String refreshCookie(MvcResult result) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        return setCookie.substring((COOKIE + "=").length(), setCookie.indexOf(';'));
    }
}
