package com.geofiber.geofiber_backend.demo;

import com.geofiber.geofiber_backend.services.auth.AuthService;
import com.geofiber.geofiber_backend.services.demo.DemoNetworkSeeder;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DemoSessionIT extends IntegrationTest {
    private static final String API = "/api/v1";
    private static final String SESSIONS = API + "/demo/sessions";

    @MockitoSpyBean
    private DemoNetworkSeeder seeder;

    @MockitoSpyBean
    private AuthService authService;

    private ResultActions startSession() throws Exception {
        return mvc.perform(post(SESSIONS));
    }

    private String visitorToken() throws Exception {
        String body = startSession().andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private String json(String visitorToken, String path) throws Exception {
        return mvc.perform(get(API + path).header("Authorization", "Bearer " + visitorToken))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String boxId(String visitorToken, String name) throws Exception {
        return JsonPath.<List<String>>read(json(visitorToken, "/boxes"), "$[?(@.name=='" + name + "')].id").get(0);
    }

    @Test
    void startsSandboxWithNetwork() throws Exception {
        MvcResult result = startSession().andExpect(status().isOk()).andReturn();
        String accessToken = JsonPath.read(result.getResponse().getContentAsString(), "$.accessToken");
        assertThat(accessToken).isNotBlank();
        assertThat(result.getResponse().getHeader("Set-Cookie")).contains("geofiber_refresh=");

        String me = json(accessToken, "/auth/me");
        assertThat(JsonPath.<String>read(me, "$.tenant.kind")).isEqualTo("SANDBOX");
        assertThat(JsonPath.<String>read(me, "$.tenant.name")).isEqualTo("Demonstração");
        assertThat(JsonPath.<String>read(me, "$.tenant.role")).isEqualTo("ADMIN");
        Instant expiresAt = Instant.parse(JsonPath.read(me, "$.tenant.expiresAt"));
        Instant now = Instant.now();
        assertThat(expiresAt).isBetween(now.plus(Duration.ofHours(24)).minus(Duration.ofMinutes(1)),
            now.plus(Duration.ofHours(24)).plus(Duration.ofMinutes(1)));
        assertThat(JsonPath.<List<String>>read(json(accessToken, "/customers"), "$[*].id")).hasSize(15);
    }

    @Test
    void visitorCanEditSeededNetwork() throws Exception {
        String visitor = visitorToken();
        String id = boxId(visitor, "CTO-01");
        String body = JsonPath.parse(json(visitor, "/boxes/" + id))
            .delete("$.id")
            .set("$.name", "CTO-01 editada")
            .jsonString();

        mvc.perform(put(API + "/boxes/" + id).header("Authorization", "Bearer " + visitor)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("CTO-01 editada"));
    }

    @Test
    void sandboxesAreIsolated() throws Exception {
        String first = visitorToken();
        String second = visitorToken();
        String firstBox = boxId(first, "CTO-01");

        mvc.perform(get(API + "/boxes/" + firstBox).header("Authorization", "Bearer " + second))
            .andExpect(status().isNotFound());
        List<String> secondCustomers = JsonPath.read(json(second, "/customers"), "$[*].id");
        List<String> firstCustomers = JsonPath.read(json(first, "/customers"), "$[*].id");
        assertThat(secondCustomers).hasSize(15).doesNotContainAnyElementsOf(firstCustomers);
    }

    private UUID tenantOf(String accessToken) throws Exception {
        return UUID.fromString(JsonPath.read(json(accessToken, "/auth/me"), "$.tenant.id"));
    }

    @Test
    void restartDiscardsPreviousSandbox() throws Exception {
        String first = visitorToken();
        UUID firstTenant = tenantOf(first);

        String body = mvc.perform(post(SESSIONS).header("Authorization", "Bearer " + first))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        UUID secondTenant = tenantOf(JsonPath.read(body, "$.accessToken"));

        assertThat(secondTenant).isNotEqualTo(firstTenant);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant WHERE id = ?", Integer.class, firstTenant)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant WHERE kind = 'SANDBOX'", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE email LIKE 'visitante-%'", Integer.class))
            .isOne();
    }

    @Test
    void sessionWithStandardTokenLeavesThatTenantAlone() throws Exception {
        mvc.perform(post(SESSIONS).header("Authorization", "Bearer " + token)).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant WHERE id = ?", Integer.class, tenantId)).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant_membership WHERE user_id = ?", Integer.class,
            adminId)).isOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant WHERE kind = 'SANDBOX'", Integer.class)).isOne();
    }

    @Test
    void sixthSessionFromSameAddressIs429() throws Exception {
        for (int i = 0; i < 5; i++) {
            startSession().andExpect(status().isOk());
        }
        startSession().andExpect(status().isTooManyRequests())
            .andExpect(jsonPath("$.detail")
                .value("Muitas demonstrações abertas deste endereço. Espere uma hora e tente de novo."));
    }

    @Test
    void fullIs503() throws Exception {
        for (int i = 0; i < 50; i++) {
            jdbc.update("INSERT INTO tenant (id, name, kind, active, expires_at) "
                + "VALUES (?, 'Demonstração', 'SANDBOX', true, now() + interval '1 hour')", UUID.randomUUID());
        }
        startSession().andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.detail").value("A demonstração está cheia agora. Tente de novo mais tarde."));
    }

    @Test
    void seederFailureLeavesNothing() throws Exception {
        // Semeia de verdade e só depois falha: a limpeza precisa levar também a rede já gravada.
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new IllegalStateException("falha simulada no seeder");
        }).when(seeder).seed();

        startSession().andExpect(status().isInternalServerError());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant WHERE kind = 'SANDBOX'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE email LIKE 'visitante-%'", Integer.class))
            .isZero();
    }

    @Test
    void tokenFailureLeavesNothing() throws Exception {
        doThrow(new IllegalStateException("falha simulada ao emitir o token"))
            .when(authService).issueFor(any(), any());

        startSession().andExpect(status().isInternalServerError());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant WHERE kind = 'SANDBOX'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM network_box", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM app_user WHERE email LIKE 'visitante-%'", Integer.class))
            .isZero();
    }
}
