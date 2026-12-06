package com.geofiber.geofiber_backend.user;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.security.JwtService;
import com.geofiber.geofiber_backend.services.auth.UserService;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserAdminIT extends IntegrationTest {
    private static final String ADMIN_EMAIL = "gestor@teste.com";
    private static final String ADMIN_PASSWORD = "senha-gestor-123";
    private static final String MEMBER_EMAIL = "membro@teste.com";
    private static final String MEMBER_PASSWORD = "senha-membro-123";

    @Autowired
    private UserService userService;

    @Autowired
    private JwtService jwtService;

    @Autowired
    private MockMvc mockMvc;

    private String adminToken;
    private UUID adminId;
    private UUID memberId;

    @BeforeEach
    void seedUsers() {
        adminId = newUser("Gestor", ADMIN_EMAIL, ADMIN_PASSWORD, tenantId, UserRoleEnum.ADMIN);
        memberId = newUser("Membro", MEMBER_EMAIL, MEMBER_PASSWORD, tenantId, UserRoleEnum.MEMBER);
        adminToken = tokenFor(adminId, tenantId, UserRoleEnum.ADMIN);
    }

    @Test
    void memberCannotCreateUsers() throws Exception {
        String memberToken = tokenFor(memberId, tenantId, UserRoleEnum.MEMBER);

        createUser(memberToken, "novo@teste.com", "senha-novo-123", "MEMBER")
            .andExpect(status().isForbidden());
    }

    @Test
    void adminCreatesMemberWhoCanLogIn() throws Exception {
        createUser(adminToken, "novo@teste.com", "senha-novo-123", "MEMBER")
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"novo@teste.com\",\"password\":\"senha-novo-123\"}"))
            .andExpect(status().isOk());
    }

    @Test
    void duplicateEmailIsConflict() throws Exception {
        createUser(adminToken, MEMBER_EMAIL, "senha-outra-123", "MEMBER")
            .andExpect(status().isConflict());
    }

    @Test
    void shortPasswordIsBadRequest() throws Exception {
        createUser(adminToken, "curta@teste.com", "curta", "MEMBER")
            .andExpect(status().isBadRequest());
    }

    @Test
    void adminListsUsersWithoutPasswordHash() throws Exception {
        String body = mockMvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();

        assertTrue(body.contains(ADMIN_EMAIL) && body.contains(MEMBER_EMAIL));
        assertFalse(body.contains("passwordHash") || body.contains("password_hash"));
    }

    @Test
    void memberCannotListUsers() throws Exception {
        String memberToken = tokenFor(memberId, tenantId, UserRoleEnum.MEMBER);
        mockMvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + memberToken))
            .andExpect(status().isForbidden());
    }

    @Test
    void passwordBoundaryIsEightCharacters() throws Exception {
        createUser(adminToken, "sete@teste.com", "1234567", "MEMBER")
            .andExpect(status().isBadRequest());
        createUser(adminToken, "oito@teste.com", "12345678", "MEMBER")
            .andExpect(status().isCreated());
    }

    @Test
    void deactivatedMemberCannotRefreshAndLosesSessionAtOnce() throws Exception {
        Cookie cookie = loginCookie(MEMBER_EMAIL, MEMBER_PASSWORD);

        setActive(adminToken, memberId, false).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
        // Sem outro provedor ativo, o login responde "não está em nenhum provedor ativo".
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + MEMBER_EMAIL + "\",\"password\":\"" + MEMBER_PASSWORD + "\"}"))
            .andExpect(status().isForbidden());
    }

    @Test
    void accessTokenOfDeactivatedMemberStopsWorkingAtOnce() throws Exception {
        String memberToken = tokenFor(memberId, tenantId, UserRoleEnum.MEMBER);

        setActive(adminToken, memberId, false).andExpect(status().isOk());

        // Vários provedores: o filtro confere o vínculo a cada requisição, então o acesso cai na hora.
        mockMvc.perform(get("/api/v1/boxes").header("Authorization", "Bearer " + memberToken))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void adminCannotDeactivateItself() throws Exception {
        setActive(adminToken, adminId, false).andExpect(status().isConflict());
    }

    @Test
    void resetPasswordReplacesPasswordAndRevokesSessions() throws Exception {
        Cookie cookie = loginCookie(MEMBER_EMAIL, MEMBER_PASSWORD);

        mockMvc.perform(put("/api/v1/users/" + memberId + "/password")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"senha-trocada-123\"}"))
            .andExpect(status().isNoContent());

        mockMvc.perform(post("/api/v1/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + MEMBER_EMAIL + "\",\"password\":\"senha-trocada-123\"}"))
            .andExpect(status().isOk());
    }

    @Test
    void unknownUserIsNotFound() throws Exception {
        setActive(adminToken, UUID.randomUUID(), false).andExpect(status().isNotFound());
    }

    @Test
    void listsOnlyMembersOfCurrentTenant() throws Exception {
        newUser("fora@teste.com", newTenant("Outro"), UserRoleEnum.ADMIN);

        mockMvc.perform(get("/api/v1/users").header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[*].email").value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem("fora@teste.com"))))
            .andExpect(jsonPath("$[*].email").value(org.hamcrest.Matchers.hasItem(MEMBER_EMAIL)));
    }

    @Test
    void creatingExistingEmailAddsMembershipKeepingPassword() throws Exception {
        UUID other = newTenant("Outro");
        newUser("Terceira", "terceira@teste.com", "senha-antiga-123", other, UserRoleEnum.MEMBER);

        createUser(adminToken, "terceira@teste.com", "senha-ignorada-123", "MEMBER")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.existingUser").value(true))
            .andExpect(jsonPath("$.user.email").value("terceira@teste.com"))
            .andExpect(jsonPath("$.user.role").value("MEMBER"));

        mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"terceira@teste.com\",\"password\":\"senha-antiga-123\",\"tenantId\":\""
                    + tenantId + "\"}"))
            .andExpect(status().isOk());
    }

    @Test
    void creatingNewUserReportsNotExisting() throws Exception {
        createUser(adminToken, "nova@teste.com", "senha-nova-123", "ADMIN")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.existingUser").value(false))
            .andExpect(jsonPath("$.user.role").value("ADMIN"));
    }

    @Test
    void creatingExistingEmailInSandboxIs409() throws Exception {
        UUID sandbox = UUID.randomUUID();
        jdbc.update("INSERT INTO tenant (id, name, kind, active, expires_at) "
            + "VALUES (?, 'Demonstração', 'SANDBOX', true, now() + interval '1 day')", sandbox);
        UUID visitor = newUser("visitante@teste.com", sandbox, UserRoleEnum.ADMIN);

        createUser(tokenFor(visitor, sandbox, UserRoleEnum.ADMIN), MEMBER_EMAIL, "senha-qualquer-123", "MEMBER")
            .andExpect(status().isConflict());
    }

    @Test
    void deactivateChangesOnlyThisTenantMembership() throws Exception {
        UUID other = newTenant("Outro");
        addMembership(memberId, other, UserRoleEnum.MEMBER);

        setActive(adminToken, memberId, false).andExpect(status().isOk()).andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(get("/api/v1/boxes").header("Authorization", "Bearer " + tokenFor(memberId, other, UserRoleEnum.MEMBER)))
            .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/boxes").header("Authorization", "Bearer " + tokenFor(memberId, tenantId, UserRoleEnum.MEMBER)))
            .andExpect(status().isUnauthorized());
    }

    @Test
    void deactivateRevokesRefreshTokensOfThisTenantOnly() throws Exception {
        UUID other = newTenant("Outro");
        addMembership(memberId, other, UserRoleEnum.MEMBER);
        Cookie inOther = loginCookie(MEMBER_EMAIL, MEMBER_PASSWORD, other);
        Cookie inThis = loginCookie(MEMBER_EMAIL, MEMBER_PASSWORD, tenantId);

        setActive(adminToken, memberId, false).andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/auth/refresh").cookie(inThis)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").cookie(inOther)).andExpect(status().isOk());
    }

    @Test
    void cannotDemoteSelf() throws Exception {
        setRole(adminToken, adminId, "MEMBER").andExpect(status().isConflict());
    }

    @Test
    void setRoleChangesMembershipRole() throws Exception {
        setRole(adminToken, memberId, "ADMIN").andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));

        assertEquals("ADMIN", jdbc.queryForObject("SELECT role FROM tenant_membership WHERE user_id = ? AND tenant_id = ?",
            String.class, memberId, tenantId));
    }

    @Test
    void adminCreatesViewer() throws Exception {
        createUser(adminToken, "vera@teste.com", "senha-vera-123", "VIEWER")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.user.role").value("VIEWER"));
    }

    @Test
    void adminTurnsMemberIntoViewer() throws Exception {
        setRole(adminToken, memberId, "VIEWER").andExpect(status().isOk()).andExpect(jsonPath("$.role").value("VIEWER"));

        assertEquals("VIEWER", jdbc.queryForObject("SELECT role FROM tenant_membership WHERE user_id = ? AND tenant_id = ?",
            String.class, memberId, tenantId));
    }

    @Test
    void memberDemotedToViewerBecomesReadOnlyAfterRefresh() throws Exception {
        var login = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + MEMBER_EMAIL + "\",\"password\":\"" + MEMBER_PASSWORD + "\"}"))
            .andExpect(status().isOk()).andReturn().getResponse();
        String oldToken = JsonPath.read(login.getContentAsString(), "$.accessToken");
        String setCookie = login.getHeader("Set-Cookie");
        Cookie cookie = new Cookie("geofiber_refresh", setCookie.substring("geofiber_refresh=".length(), setCookie.indexOf(';')));

        setRole(adminToken, memberId, "VIEWER").andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/boxes").header("Authorization", "Bearer " + oldToken))
            .andExpect(status().isUnauthorized());
        String refreshed = mockMvc.perform(post("/api/v1/auth/refresh").cookie(cookie))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String newToken = JsonPath.read(refreshed, "$.accessToken");
        mockMvc.perform(get("/api/v1/boxes").header("Authorization", "Bearer " + newToken))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/boxes").header("Authorization", "Bearer " + newToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"CTO-X\",\"type\":\"CTO\",\"location\":{\"longitude\":-46.62,\"latitude\":-23.54}}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value("Seu acesso é só para consultar a rede."));
    }

    @Test
    void resetPasswordOfUserInOtherTenantIs409WithMessage() throws Exception {
        addMembership(memberId, newTenant("Outro"), UserRoleEnum.MEMBER);

        mockMvc.perform(put("/api/v1/users/" + memberId + "/password")
                .header("Authorization", "Bearer " + adminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"senha-trocada-123\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.detail").value(
                "Este usuário também trabalha para outro provedor; só ele pode trocar a própria senha."));
    }

    @Test
    void adminOfOtherTenantGets404ForMember() throws Exception {
        UUID other = newTenant("Outro");
        String otherAdmin = tokenFor(newUser("chefe-outro@teste.com", other, UserRoleEnum.ADMIN), other, UserRoleEnum.ADMIN);

        setActive(otherAdmin, memberId, false).andExpect(status().isNotFound());
        setRole(otherAdmin, memberId, "ADMIN").andExpect(status().isNotFound());
        mockMvc.perform(put("/api/v1/users/" + memberId + "/password")
                .header("Authorization", "Bearer " + otherAdmin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"senha-trocada-123\"}"))
            .andExpect(status().isNotFound());
    }

    private ResultActions setRole(String token, UUID id, String role) throws Exception {
        return mockMvc.perform(patch("/api/v1/users/" + id + "/role")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"role\":\"" + role + "\"}"));
    }

    private Cookie loginCookie(String email, String password, UUID tenant) throws Exception {
        String setCookie = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\",\"tenantId\":\"" + tenant + "\"}"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getHeader("Set-Cookie");
        return new Cookie("geofiber_refresh", setCookie.substring("geofiber_refresh=".length(), setCookie.indexOf(';')));
    }

    private ResultActions createUser(String token, String email, String password, String role) throws Exception {
        return mockMvc.perform(post("/api/v1/users")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Pessoa\",\"email\":\"" + email + "\",\"password\":\"" + password
                + "\",\"role\":\"" + role + "\"}"));
    }

    private ResultActions setActive(String token, UUID id, boolean active) throws Exception {
        return mockMvc.perform(patch("/api/v1/users/" + id + "/active")
            .header("Authorization", "Bearer " + token)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"active\":" + active + "}"));
    }

    private Cookie loginCookie(String email, String password) throws Exception {
        String setCookie = mockMvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
            .andExpect(status().isOk())
            .andReturn().getResponse().getHeader("Set-Cookie");
        assertTrue(setCookie.startsWith("geofiber_refresh="));
        return new Cookie("geofiber_refresh", setCookie.substring("geofiber_refresh=".length(), setCookie.indexOf(';')));
    }

}
