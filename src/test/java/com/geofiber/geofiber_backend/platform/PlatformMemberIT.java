package com.geofiber.geofiber_backend.platform;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.security.JwtService;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Dono da plataforma cuida da equipe de qualquer provedor, com as mesmas regras de /users. */
class PlatformMemberIT extends IntegrationTest {
    @Autowired
    private JwtService jwtService;

    private UUID owner;
    private String platformToken;
    private UUID other;

    @BeforeEach
    void platformOwnerAndOtherTenant() {
        owner = jdbc.queryForObject("SELECT id FROM app_user WHERE email = 'admin-teste@teste.com'", UUID.class);
        jdbc.update("UPDATE app_user SET platform_admin = true WHERE id = ?", owner);
        platformToken = jwtService.issue(owner, null, null, true);
        other = newTenant("Fibra Norte");
    }

    private String members(UUID tenant) {
        return "/api/v1/platform/tenants/" + tenant + "/members";
    }

    @Test
    void getsTenantSummary() throws Exception {
        mvc.perform(get("/api/v1/platform/tenants/" + other).header("Authorization", "Bearer " + platformToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Fibra Norte"));
        mvc.perform(get("/api/v1/platform/tenants/" + UUID.randomUUID()).header("Authorization", "Bearer " + platformToken))
            .andExpect(status().isNotFound());
    }

    @Test
    void listsOnlyMembersOfRequestedTenant() throws Exception {
        newUser("ana@norte.com", other, UserRoleEnum.ADMIN);

        mvc.perform(get(members(other)).header("Authorization", "Bearer " + platformToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].email").value("ana@norte.com"))
            .andExpect(jsonPath("$[*].email", not(hasItem("admin-teste@teste.com"))));
    }

    @Test
    void unknownTenantIs404() throws Exception {
        mvc.perform(get(members(UUID.randomUUID())).header("Authorization", "Bearer " + platformToken))
            .andExpect(status().isNotFound());
    }

    @Test
    void addsMemberAndExistingEmailBecomesMembership() throws Exception {
        mvc.perform(post(members(other)).header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Bia\",\"email\":\"bia@norte.com\",\"password\":\"senha-da-bia-123\",\"role\":\"ADMIN\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.existingUser").value(false))
            .andExpect(jsonPath("$.user.role").value("ADMIN"));

        mvc.perform(post(members(other)).header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"X\",\"email\":\"admin-teste@teste.com\",\"password\":\"senha-ignorada-123\",\"role\":\"MEMBER\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.existingUser").value(true));
    }

    @Test
    void deactivatedMemberLosesAccessAndRoleChanges() throws Exception {
        UUID caio = newUser("caio@norte.com", other, UserRoleEnum.MEMBER);
        String caioToken = tokenFor(caio, other, UserRoleEnum.MEMBER);

        mvc.perform(patch(members(other) + "/" + caio + "/role").header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.role").value("ADMIN"));
        mvc.perform(patch(members(other) + "/" + caio + "/active").header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/v1/olts").header("Authorization", "Bearer " + caioToken))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void memberOfAnotherTenantNotFoundHere() throws Exception {
        UUID stranger = newUser("estranho@teste.com", tenantId, UserRoleEnum.MEMBER);

        mvc.perform(patch(members(other) + "/" + stranger + "/active").header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"))
            .andExpect(status().isNotFound());
    }

    @Test
    void passwordResetFollowsSameRule() throws Exception {
        UUID dani = newUser("dani@norte.com", other, UserRoleEnum.MEMBER);
        mvc.perform(put(members(other) + "/" + dani + "/password").header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"senha-nova-da-dani\"}"))
            .andExpect(status().isNoContent());

        addMembership(dani, tenantId, UserRoleEnum.MEMBER);
        mvc.perform(put(members(other) + "/" + dani + "/password").header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"outra-senha-da-dani\"}"))
            .andExpect(status().isConflict());
        assertEquals(Map.of("active", true), jdbc.queryForMap(
            "SELECT active FROM tenant_membership WHERE user_id = ? AND tenant_id = ?", dani, other));
    }

    @Test
    void tenantAdminCannotUsePlatformMembers() throws Exception {
        mvc.perform(get(members(tenantId)).header("Authorization", "Bearer " + token))
            .andExpect(status().isForbidden());
    }
}
