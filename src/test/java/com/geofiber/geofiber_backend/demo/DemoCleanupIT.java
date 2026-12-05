package com.geofiber.geofiber_backend.demo;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.services.demo.DemoCleanup;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.Base64;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DemoCleanupIT extends IntegrationTest {
    @Autowired
    private DemoCleanup cleanup;

    private String startSession() throws Exception {
        String body = mvc.perform(post("/api/v1/demo/sessions")).andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.accessToken");
    }

    private UUID sandboxOf(String accessToken) {
        String payload = new String(Base64.getUrlDecoder().decode(accessToken.split("[.]")[1]));
        return UUID.fromString(JsonPath.read(payload, "$.tid"));
    }

    private void expire(UUID tenant) {
        jdbc.update("UPDATE tenant SET expires_at = now() - interval '1 minute' WHERE id = ?", tenant);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void purgesOnlyExpiredSandboxes() throws Exception {
        UUID expired = sandboxOf(startSession());
        UUID valid = sandboxOf(startSession());
        expire(expired);
        UUID visitor = jdbc.queryForObject(
            "SELECT user_id FROM tenant_membership WHERE tenant_id = ?", UUID.class, expired);

        assertThat(cleanup.purgeExpired()).isEqualTo(1);

        assertThat(count("SELECT count(*) FROM tenant WHERE id = ?", expired)).isZero();
        assertThat(count("SELECT count(*) FROM tenant WHERE id = ?", valid)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM tenant WHERE id = ?", tenantId)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM network_box WHERE tenant_id = ?", expired)).isZero();
        assertThat(count("SELECT count(*) FROM customer WHERE tenant_id = ?", expired)).isZero();
        assertThat(count("SELECT count(*) FROM network_box WHERE tenant_id = ?", valid)).isPositive();
        assertThat(count("SELECT count(*) FROM app_user WHERE id = ?", visitor)).isZero();
    }

    @Test
    void keepsUserWithOtherMembership() throws Exception {
        UUID expired = sandboxOf(startSession());
        UUID visitor = jdbc.queryForObject(
            "SELECT user_id FROM tenant_membership WHERE tenant_id = ?", UUID.class, expired);
        addMembership(visitor, tenantId, UserRoleEnum.MEMBER);
        expire(expired);

        assertThat(cleanup.purgeExpired()).isEqualTo(1);

        assertThat(count("SELECT count(*) FROM tenant WHERE id = ?", expired)).isZero();
        assertThat(count("SELECT count(*) FROM app_user WHERE id = ?", visitor)).isEqualTo(1);
    }

    @Test
    void refusesStandardTenant() {
        assertThatThrownBy(() -> cleanup.remove(tenantId)).isInstanceOf(IllegalStateException.class);
        assertThat(count("SELECT count(*) FROM tenant WHERE id = ?", tenantId)).isEqualTo(1);
    }

    @Test
    void expiredSessionIs401() throws Exception {
        String visitor = startSession();
        expire(sandboxOf(visitor));

        mvc.perform(get("/api/v1/boxes").header("Authorization", "Bearer " + visitor))
            .andExpect(status().isUnauthorized());
    }
}
