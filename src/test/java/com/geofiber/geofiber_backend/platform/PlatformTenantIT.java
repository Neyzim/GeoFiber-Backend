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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dono da plataforma cria, renomeia e desativa provedores, sem enxergar a rede deles. */
class PlatformTenantIT extends IntegrationTest {
    private static final String TENANTS = "/api/v1/platform/tenants";

    @Autowired
    private JwtService jwtService;

    private UUID owner;
    private String platformToken;

    @BeforeEach
    void platformOwner() {
        owner = userId("admin-teste@teste.com");
        jdbc.update("UPDATE app_user SET platform_admin = true WHERE id = ?", owner);
        platformToken = jwtService.issue(owner, null, null, true);
    }

    @Test
    void nonPlatformUserGets403() throws Exception {
        mvc.perform(get(TENANTS).header("Authorization", "Bearer " + tokenFor(
                newUser("membro@teste.com", tenantId, UserRoleEnum.ADMIN), tenantId, UserRoleEnum.ADMIN)))
            .andExpect(status().isForbidden());
    }

    @Test
    void revokedPlatformFlagIs401() throws Exception {
        jdbc.update("UPDATE app_user SET platform_admin = false WHERE id = ?", owner);

        mvc.perform(get(TENANTS).header("Authorization", "Bearer " + platformToken))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void createsTenantWithFirstAdmin() throws Exception {
        String body = createTenant("Fibra Norte", "Ana", "ana@norte.com", "senha-da-ana-123")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.name").value("Fibra Norte"))
            .andExpect(jsonPath("$.memberCount").value(1))
            .andReturn().getResponse().getContentAsString();
        UUID created = UUID.fromString(JsonPath.read(body, "$.id"));

        String token = JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"ana@norte.com\",\"password\":\"senha-da-ana-123\"}"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");

        mvc.perform(get("/api/v1/auth/me").header("Authorization", "Bearer " + token))
            .andExpect(jsonPath("$.tenant.id").value(created.toString()))
            .andExpect(jsonPath("$.tenant.role").value("ADMIN"));
        fx.olt();
        mvc.perform(get("/api/v1/olts").header("Authorization", "Bearer " + token))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void existingEmailBecomesMembership() throws Exception {
        newUser("Bia", "bia@teste.com", "senha-da-bia-123", tenantId, UserRoleEnum.MEMBER);

        createTenant("Fibra Sul", "Outro nome", "bia@teste.com", "senha-ignorada-123").andExpect(status().isCreated());

        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM tenant_membership WHERE user_id = ?",
            Integer.class, userId("bia@teste.com")));
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"bia@teste.com\",\"password\":\"senha-da-bia-123\"}"))
            .andExpect(status().isOk());
    }

    @Test
    void deactivatingTenantBlocksItsUsers() throws Exception {
        UUID member = newUser("Caio", "caio@teste.com", "senha-do-caio-123", tenantId, UserRoleEnum.MEMBER);
        String memberToken = tokenFor(member, tenantId, UserRoleEnum.MEMBER);

        mvc.perform(patch(TENANTS + "/" + tenantId).header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/v1/olts").header("Authorization", "Bearer " + memberToken))
            .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"caio@teste.com\",\"password\":\"senha-do-caio-123\"}"))
            .andExpect(status().isForbidden());
    }

    @Test
    void renamesTenant() throws Exception {
        mvc.perform(patch(TENANTS + "/" + tenantId).header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Novo nome\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Novo nome"))
            .andExpect(jsonPath("$.active").value(true));
    }

    @Test
    void listShowsCountsWithoutNetworkData() throws Exception {
        fx.olt();
        fx.box("CTO", 8, null);

        String body = mvc.perform(get(TENANTS).header("Authorization", "Bearer " + platformToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();

        List<Map<String, Object>> tenants = JsonPath.read(body, "$[?(@.id == '" + tenantId + "')]");
        assertEquals(1, tenants.size());
        Map<String, Object> mine = tenants.get(0);
        assertEquals(List.of("id", "name", "kind", "active", "createdAt", "memberCount", "elementCount"),
            List.copyOf(mine.keySet()));
        assertEquals(1, ((Number) mine.get("memberCount")).intValue());
        assertEquals(2, ((Number) mine.get("elementCount")).intValue());
    }

    private ResultActions createTenant(String name, String adminName, String email, String password) throws Exception {
        return mvc.perform(post(TENANTS).header("Authorization", "Bearer " + platformToken)
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"name":"%s","admin":{"name":"%s","email":"%s","password":"%s"}}
                """.formatted(name, adminName, email, password)));
    }

    private UUID userId(String email) {
        return jdbc.queryForObject("SELECT id FROM app_user WHERE email = ?", UUID.class, email);
    }
}
