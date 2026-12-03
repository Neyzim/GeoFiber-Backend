package com.geofiber.geofiber_backend.platform;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.security.JwtService;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dono da plataforma vê todas as contas, bloqueia a conta inteira e troca a senha de qualquer uma. */
class PlatformUserIT extends IntegrationTest {
    private static final String USERS = "/api/v1/platform/users";

    @Autowired
    private JwtService jwtService;

    private UUID owner;
    private String platformToken;
    private UUID other;
    private UUID eva;

    @BeforeEach
    void platformOwnerAndTwoTenantUser() {
        owner = jdbc.queryForObject("SELECT id FROM app_user WHERE email = 'admin-teste@teste.com'", UUID.class);
        jdbc.update("UPDATE app_user SET platform_admin = true WHERE id = ?", owner);
        platformToken = jwtService.issue(owner, null, null, true);
        other = newTenant("Fibra Norte");
        eva = newUser("Eva", "eva@teste.com", "senha-da-eva-123", tenantId, UserRoleEnum.MEMBER);
        addMembership(eva, other, UserRoleEnum.ADMIN);
    }

    @Test
    void listsAccountsWithTheirTenants() throws Exception {
        String body = mvc.perform(get(USERS).header("Authorization", "Bearer " + platformToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();

        List<Map<String, Object>> found = JsonPath.read(body, "$[?(@.email == 'eva@teste.com')]");
        assertEquals(1, found.size());
        Map<String, Object> person = found.get(0);
        assertEquals(true, person.get("active"));
        assertEquals(false, person.get("platformAdmin"));
        List<String> tenants = JsonPath.read(body, "$[?(@.email == 'eva@teste.com')].memberships[*].tenantName");
        assertEquals(List.of("Fibra Norte", "Provedor de teste"), tenants);
        List<String> roles = JsonPath.read(body, "$[?(@.email == 'eva@teste.com')].memberships[*].role");
        assertEquals(List.of("ADMIN", "MEMBER"), roles);
    }

    @Test
    void blockingAccountBlocksEveryTenantAndUnblockingRestores() throws Exception {
        String evaToken = tokenFor(eva, other, UserRoleEnum.ADMIN);

        setActive(eva, false).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/v1/olts").header("Authorization", "Bearer " + evaToken))
            .andExpect(status().isUnauthorized());
        login("eva@teste.com", "senha-da-eva-123").andExpect(status().isUnauthorized());

        setActive(eva, true).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(true));
        login("eva@teste.com", "senha-da-eva-123").andExpect(status().isOk());
    }

    @Test
    void cannotBlockOwnAccount() throws Exception {
        setActive(owner, false).andExpect(status().isConflict());
    }

    @Test
    void unknownAccountIs404() throws Exception {
        setActive(UUID.randomUUID(), false).andExpect(status().isNotFound());
    }

    @Test
    void resetsPasswordOfMultiTenantAccount() throws Exception {
        mvc.perform(put(USERS + "/" + eva + "/password").header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"senha-nova-da-eva\"}"))
            .andExpect(status().isNoContent());

        login("eva@teste.com", "senha-da-eva-123").andExpect(status().isUnauthorized());
        login("eva@teste.com", "senha-nova-da-eva").andExpect(status().isOk());
    }

    @Test
    void tenantAdminCannotListAccounts() throws Exception {
        mvc.perform(get(USERS).header("Authorization", "Bearer " + token)).andExpect(status().isForbidden());
    }

    private ResultActions setActive(UUID id, boolean active) throws Exception {
        return mvc.perform(patch(USERS + "/" + id).header("Authorization", "Bearer " + platformToken)
            .contentType(MediaType.APPLICATION_JSON).content("{\"active\":" + active + "}"));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
            .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"));
    }
}
