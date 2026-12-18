package com.geofiber.geofiber_backend.auth;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Trocar a própria senha (`PUT /auth/password`, RN-45). */
class ChangePasswordIT extends IntegrationTest {
    private static final String EMAIL = "visual@teste.com";
    private static final String PASSWORD = "senha-antiga-123";
    private static final String NEW_PASSWORD = "senha-nova-456";
    private static final String COOKIE = "geofiber_refresh";

    @Autowired
    private MockMvc mockMvc;

    @BeforeEach
    void createViewer() {
        newUser("Visualizador", EMAIL, PASSWORD, tenantId, UserRoleEnum.VIEWER);
    }

    @Test
    void viewerChangesOwnPasswordAndKeepsThisSessionOnly() throws Exception {
        MvcResult first = login(PASSWORD).andExpect(status().isOk()).andReturn();
        MvcResult other = login(PASSWORD).andExpect(status().isOk()).andReturn();
        String token = JsonPath.read(first.getResponse().getContentAsString(), "$.accessToken");

        MvcResult changed = change(token, PASSWORD, NEW_PASSWORD).andExpect(status().isOk()).andReturn();

        assertNotNull(JsonPath.read(changed.getResponse().getContentAsString(), "$.accessToken"));
        String newCookie = refreshCookie(changed);
        assertTrue(changed.getResponse().getHeader("Set-Cookie").contains("HttpOnly"));
        login(PASSWORD).andExpect(status().isUnauthorized());
        login(NEW_PASSWORD).andExpect(status().isOk());
        refresh(newCookie).andExpect(status().isOk());
        // Por último: reapresentar um token revogado encerra todas as sessões (proteção contra roubo).
        refresh(refreshCookie(other)).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongCurrentPasswordIsRejectedAndNothingChanges() throws Exception {
        String token = token();

        change(token, "errada-errada", NEW_PASSWORD)
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value("A senha atual não confere."));
        login(PASSWORD).andExpect(status().isOk());
    }

    @Test
    void shortNewPasswordIsRejected() throws Exception {
        change(token(), PASSWORD, "curta")
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.detail").value("A senha precisa ter pelo menos 8 caracteres."));
    }

    @Test
    void withoutSessionIsUnauthorized() throws Exception {
        mockMvc.perform(put("/api/v1/auth/password").contentType(MediaType.APPLICATION_JSON)
                .content(body(PASSWORD, NEW_PASSWORD)))
            .andExpect(status().isUnauthorized());
    }

    private String token() throws Exception {
        return JsonPath.read(login(PASSWORD).andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private ResultActions change(String token, String current, String next) throws Exception {
        return mockMvc.perform(put("/api/v1/auth/password").header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON).content(body(current, next)));
    }

    private static String body(String current, String next) {
        return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}";
    }

    private ResultActions login(String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"" + EMAIL + "\",\"password\":\"" + password + "\"}"));
    }

    private ResultActions refresh(String raw) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh").cookie(new Cookie(COOKIE, raw)));
    }

    private static String refreshCookie(MvcResult result) {
        String setCookie = result.getResponse().getHeader("Set-Cookie");
        return setCookie.substring((COOKIE + "=").length(), setCookie.indexOf(';'));
    }
}
