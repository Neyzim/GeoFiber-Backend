package com.geofiber.geofiber_backend.demo;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.security.JwtService;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Conta plantada pela demonstração: o visitante cadastra no sandbox um e-mail alheio com a senha que
 * escolheu. Um provedor de verdade não pode depois só vincular essa conta (a senha seria do atacante).
 */
class DemoAccountPlantingIT extends IntegrationTest {
    private static final String PLANTED = "vitima@empresa.com";
    private static final String DEMO_ACCOUNT = "Este e-mail é de uma conta de demonstração. Use outro e-mail.";

    @Autowired
    private JwtService jwtService;

    private String visitorToken() throws Exception {
        String body = mvc.perform(post("/api/v1/demo/sessions"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private ResultActions createUser(String bearer, String email) throws Exception {
        return mvc.perform(post("/api/v1/users").header("Authorization", "Bearer " + bearer)
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"name\":\"Pessoa\",\"email\":\"" + email
                + "\",\"password\":\"senha-do-atacante-123\",\"role\":\"MEMBER\"}"));
    }

    private void plantThroughSandbox() throws Exception {
        createUser(visitorToken(), PLANTED).andExpect(status().isCreated());
    }

    @Test
    void standardAdminCannotLinkAccountCreatedInSandbox() throws Exception {
        plantThroughSandbox();

        createUser(token, PLANTED)
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.detail").value(DEMO_ACCOUNT));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant_membership m JOIN app_user u ON u.id = m.user_id "
            + "WHERE u.email = ? AND m.tenant_id = ?", Integer.class, PLANTED, tenantId)).isZero();
    }

    @Test
    void platformOwnerCannotCreateTenantWithAccountCreatedInSandbox() throws Exception {
        plantThroughSandbox();
        jdbc.update("UPDATE app_user SET platform_admin = true WHERE id = ?", adminId);
        String platformToken = jwtService.issue(adminId, null, null, true);

        mvc.perform(post("/api/v1/platform/tenants").header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Fibra Sul","admin":{"name":"Vítima","email":"%s","password":"senha-qualquer-123"}}
                    """.formatted(PLANTED)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.detail").value(DEMO_ACCOUNT));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM tenant WHERE name = 'Fibra Sul'", Integer.class)).isZero();
    }

    @Test
    void accountFromAnotherStandardTenantIsStillLinked() throws Exception {
        UUID other = newTenant("Outro provedor");
        newUser("tecnica@outro.com", other, UserRoleEnum.MEMBER);

        createUser(token, "tecnica@outro.com")
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.existingUser").value(true));
    }
}
