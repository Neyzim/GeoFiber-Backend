package com.geofiber.geofiber_backend.security;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkFixtures;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Visualizador lê a rede do provedor, mas não altera nada (RN-43, RT-15). */
class ViewerAccessIT extends IntegrationTest {
    private static final String VIEWER_ONLY = "Seu acesso é só para consultar a rede.";
    private static final String BOX_BODY =
        "{\"name\":\"CTO-NOVA\",\"type\":\"CTO\",\"location\":{\"longitude\":-46.62,\"latitude\":-23.54}}";

    @Autowired
    private MockMvc mockMvc;

    private UUID viewerId;
    private String viewerToken;
    private UUID box;
    private UUID cable;

    @BeforeEach
    void networkAndViewer() {
        NetworkFixtures fx = fixturesFor(adminId, tenantId);
        box = fx.box("CTO", 8, null);
        cable = fx.cable(12);
        viewerId = newUser("Vera", "vera@teste.com", "senha-vera-123", tenantId, UserRoleEnum.VIEWER);
        viewerToken = tokenFor(viewerId, tenantId, UserRoleEnum.VIEWER);
    }

    @Test
    void viewerReadsNetwork() throws Exception {
        send(HttpMethod.GET, "/api/v1/boxes/" + box, viewerToken, null).andExpect(status().isOk());
        send(HttpMethod.GET, "/api/v1/cables/" + cable, viewerToken, null).andExpect(status().isOk());
        send(HttpMethod.GET, "/api/v1/impact/boxes/" + box, viewerToken, null).andExpect(status().isOk());
    }

    @Test
    void viewerCannotCreate() throws Exception {
        send(HttpMethod.POST, "/api/v1/boxes", viewerToken, BOX_BODY)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value(VIEWER_ONLY));
    }

    @Test
    void viewerMessageIsUtf8() throws Exception {
        byte[] raw = send(HttpMethod.POST, "/api/v1/boxes", viewerToken, BOX_BODY)
            .andReturn().getResponse().getContentAsByteArray();

        assertTrue(new String(raw, StandardCharsets.UTF_8).contains(VIEWER_ONLY));
    }

    @Test
    void viewerCannotUpdateOrDelete() throws Exception {
        send(HttpMethod.PUT, "/api/v1/boxes/" + box, viewerToken, BOX_BODY)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value(VIEWER_ONLY));
        send(HttpMethod.DELETE, "/api/v1/cables/" + cable, viewerToken, null)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value(VIEWER_ONLY));
    }

    @Test
    void viewerCannotImport() throws Exception {
        send(HttpMethod.POST, "/api/v1/imports/network", viewerToken, "{}")
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value(VIEWER_ONLY));
    }

    @Test
    void viewerCannotManageUsers() throws Exception {
        send(HttpMethod.GET, "/api/v1/users", viewerToken, null)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value("Acesso negado."));
        send(HttpMethod.POST, "/api/v1/users", viewerToken,
                "{\"name\":\"X\",\"email\":\"x@teste.com\",\"password\":\"senha-xx-1234\",\"role\":\"MEMBER\"}")
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value("Acesso negado."));
    }

    @Test
    void viewerOnPlatformRouteGetsAccessDenied() throws Exception {
        send(HttpMethod.GET, "/api/v1/platform/tenants", viewerToken, null)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.detail").value("Acesso negado."));
    }

    @Test
    void viewerSwitchesTenant() throws Exception {
        UUID other = newTenant("Outro");
        addMembership(viewerId, other, UserRoleEnum.VIEWER);

        send(HttpMethod.POST, "/api/v1/auth/switch-tenant", viewerToken, "{\"tenantId\":\"" + other + "\"}")
            .andExpect(status().isOk());
    }

    @Test
    void memberStillWrites() throws Exception {
        UUID member = newUser("Tec", "tec@teste.com", "senha-tec-1234", tenantId, UserRoleEnum.MEMBER);

        send(HttpMethod.POST, "/api/v1/boxes", tokenFor(member, tenantId, UserRoleEnum.MEMBER), BOX_BODY)
            .andExpect(status().isCreated());
    }

    private ResultActions send(HttpMethod method, String url, String token, String body) throws Exception {
        var builder = request(method, url).header("Authorization", "Bearer " + token);
        if (body != null) {
            builder = builder.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        return mockMvc.perform(builder);
    }
}
