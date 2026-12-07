package com.geofiber.geofiber_backend.audit;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.security.JwtService;
import com.geofiber.geofiber_backend.security.TenantContext;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Captura do histórico pelos gatilhos da V16. O teste lê {@code audit_change} como superusuário (sem RLS).
 */
class AuditCaptureIT extends IntegrationTest {
    private static final String API = "/api/v1";
    private static final String CABLE_BODY = """
        {"name":"%s","role":"FEEDER","fiberCapacity":12,
         "coordinates":[{"longitude":-46.63,"latitude":-23.55},{"longitude":-46.62,"latitude":-23.54}]}
        """;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private JwtService jwtService;

    private TransactionTemplate tx;

    @BeforeEach
    void setUp() {
        tx = new TransactionTemplate(transactionManager);
    }

    private UUID createCable(String name) {
        return UUID.fromString(JsonPath.read(fx.postJson(API + "/cables", CABLE_BODY.formatted(name), 201), "$.id"));
    }

    private List<Map<String, Object>> rows(String table, UUID rowId) {
        return jdbc.queryForList("SELECT action, tenant_id, user_id, tx_id, old_row::text AS old_row, "
            + "new_row::text AS new_row FROM audit_change WHERE table_name = ? AND row_id = ? ORDER BY id", table, rowId);
    }

    private int count(String sql, Object... args) {
        return jdbc.queryForObject(sql, Integer.class, args);
    }

    @Test
    void recordsCreateUpdateDeleteWithUserAndTransaction() {
        UUID cable = createCable("CABO-1");
        fx.putJson(API + "/cables/" + cable, CABLE_BODY.formatted("CABO-2"), 200);
        fx.delete(API + "/cables/" + cable, 204);

        List<Map<String, Object>> rows = rows("network_cable", cable);
        assertThat(rows).extracting(row -> row.get("action")).containsExactly("INSERT", "UPDATE", "DELETE");
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.get("user_id")).isEqualTo(adminId);
            assertThat(row.get("tenant_id")).isEqualTo(tenantId);
        });
        assertThat(rows).extracting(row -> row.get("tx_id")).doesNotHaveDuplicates();

        assertThat(rows.get(0).get("old_row")).isNull();
        assertThat(JsonPath.<String>read((String) rows.get(0).get("new_row"), "$.name")).isEqualTo("CABO-1");
        assertThat(JsonPath.<String>read((String) rows.get(1).get("old_row"), "$.name")).isEqualTo("CABO-1");
        assertThat(JsonPath.<String>read((String) rows.get(1).get("new_row"), "$.name")).isEqualTo("CABO-2");
        assertThat(JsonPath.<String>read((String) rows.get(2).get("old_row"), "$.name")).isEqualTo("CABO-2");
        assertThat(rows.get(2).get("new_row")).isNull();
    }

    @Test
    void oneActionIsOneTransaction() {
        UUID cable = fx.cable(12);
        UUID box = fx.box("CTO", 8, null);
        fx.attachToBox(cable, box);
        UUID tube = fx.tube(cable, 1, 12);
        fx.fiber(tube, 1, 1);
        fx.fiber(tube, 2, 2);

        fx.delete(API + "/cables/" + cable, 204);

        Long deleteTx = jdbc.queryForObject(
            "SELECT tx_id FROM audit_change WHERE table_name = 'network_cable' AND action = 'DELETE'", Long.class);
        List<Map<String, Object>> deleted = jdbc.queryForList(
            "SELECT table_name, scope_ids::text AS scope FROM audit_change WHERE tx_id = ?", deleteTx);
        assertThat(deleted).extracting(row -> row.get("table_name")).contains(
            "network_cable", "loose_tube", "fiber", "fiber_termination", "cable_attachment");
        assertThat(count("SELECT count(*) FROM audit_change WHERE action = 'DELETE' AND tx_id <> ?", deleteTx)).isZero();
        assertThat(count("SELECT count(*) FROM audit_change WHERE tx_id = ? AND table_name = 'fiber_termination'",
            deleteTx)).isEqualTo(4);
        assertThat(deleted).allSatisfy(row -> assertThat((String) row.get("scope")).contains(cable.toString()));
    }

    @Test
    void noChangeUpdateIsNotRecorded() {
        UUID cable = createCable("CABO-1");

        fx.putJson(API + "/cables/" + cable, CABLE_BODY.formatted("CABO-1"), 200);

        assertThat(count("SELECT count(*) FROM audit_change WHERE action = 'UPDATE'")).isZero();
    }

    @Test
    void geometryIsGeoJson() {
        UUID cable = createCable("CABO-1");

        String type = jdbc.queryForObject("SELECT new_row->'geom'->>'type' FROM audit_change "
            + "WHERE table_name = 'network_cable' AND row_id = ?", String.class, cable);
        assertThat(type).isEqualTo("LineString");
    }

    @Test
    void scopeIdsReachTheCable() {
        UUID cable = fx.cable(12);
        UUID tube = fx.tube(cable, 1, 12);
        UUID fiber = fx.fiber(tube, 1, 1);

        fx.putJson(API + "/tubes/" + tube + "/fibers/" + fiber + "/status", "{\"status\":\"BROKEN\"}", 200);

        assertThat(count("SELECT count(*) FROM audit_change WHERE table_name = 'fiber' AND row_id = ? "
            + "AND action = 'UPDATE' AND scope_ids @> ARRAY[?, ?, ?]::uuid[]", fiber, fiber, cable, tube)).isOne();
        assertThat(count("SELECT count(*) FROM audit_change WHERE table_name = 'fiber_termination'")).isEqualTo(2);
        assertThat(count("SELECT count(*) FROM audit_change WHERE table_name = 'fiber_termination' "
            + "AND scope_ids @> ARRAY[row_id, ?, ?]::uuid[]", fiber, cable)).isEqualTo(2);
    }

    @Test
    void terminationScopeFallsBackToFiberDeletedInSameTransaction() {
        UUID cable = fx.cable(12);
        UUID tube = fx.tube(cable, 1, 12);
        UUID fiber = fx.fiber(tube, 1, 1);

        // A ponta sai pela cascata do banco, depois da fibra: o cabo vem do old_row da fibra.
        TenantContext.runAs(tenantId, () -> tx.executeWithoutResult(status ->
            jdbc.update("DELETE FROM fiber WHERE id = ?", fiber)));

        assertThat(count("SELECT count(*) FROM audit_change WHERE table_name = 'fiber_termination' "
            + "AND action = 'DELETE' AND scope_ids @> ARRAY[?, ?]::uuid[]", fiber, cable)).isEqualTo(2);
    }

    @Test
    void secretsAreNeverRecorded() throws Exception {
        mvc.perform(post(API + "/users").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Bia\",\"email\":\"bia@teste.com\",\"password\":\"senha-da-bia-123\",\"role\":\"MEMBER\"}"))
            .andExpect(status().isCreated());

        assertThat(count("SELECT count(*) FROM audit_change WHERE table_name = 'tenant_membership'")).isOne();
        assertThat(count("SELECT count(*) FROM audit_change "
            + "WHERE table_name IN ('app_user', 'refresh_token', 'tenant')")).isZero();
        assertThat(count("SELECT count(*) FROM audit_change "
            + "WHERE old_row->'password_hash' IS NOT NULL OR new_row->'password_hash' IS NOT NULL")).isZero();
    }

    @Test
    void demoStartAndRestartWorkAndRecordNothing() throws Exception {
        String first = JsonPath.read(mvc.perform(post(API + "/demo/sessions"))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
        UUID firstTenant = jdbc.queryForObject("SELECT id FROM tenant WHERE kind = 'SANDBOX'", UUID.class);

        mvc.perform(post(API + "/demo/sessions").header("Authorization", "Bearer " + first))
            .andExpect(status().isOk());

        assertThat(count("SELECT count(*) FROM tenant WHERE id = ?", firstTenant)).isZero();
        assertThat(count("SELECT count(*) FROM tenant WHERE kind = 'SANDBOX'")).isOne();
        assertThat(count("SELECT count(*) FROM audit_change")).isZero();
    }

    @Test
    void platformAdminChangingAnotherTenantMemberWorks() throws Exception {
        jdbc.update("UPDATE app_user SET platform_admin = true WHERE id = ?", adminId);
        // Token com o próprio provedor: app.tenant_id fica com ele, diferente do provedor do membro.
        String platformToken = jwtService.issue(adminId, tenantId, UserRoleEnum.ADMIN, true);
        UUID other = newTenant("Fibra Norte");
        UUID caio = newUser("caio@norte.com", other, UserRoleEnum.MEMBER);

        mvc.perform(patch(API + "/platform/tenants/" + other + "/members/" + caio + "/role")
                .header("Authorization", "Bearer " + platformToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}"))
            .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT role FROM tenant_membership WHERE user_id = ? AND tenant_id = ?",
            String.class, caio, other)).isEqualTo("ADMIN");
        assertThat(count("SELECT count(*) FROM audit_change")).isZero();
    }

    @Test
    void geofiberTenantCannotChangeHistory() {
        createCable("CABO-1");
        assertThat(count("SELECT count(*) FROM audit_change")).isOne();

        assertThrows(DataAccessException.class, () -> TenantContext.runAs(tenantId, () -> tx.executeWithoutResult(
            status -> jdbc.update("UPDATE audit_change SET table_name = 'x'"))));
        assertThrows(DataAccessException.class, () -> TenantContext.runAs(tenantId, () -> tx.executeWithoutResult(
            status -> jdbc.update("DELETE FROM audit_change"))));

        assertThat(count("SELECT count(*) FROM audit_change WHERE table_name = 'network_cable'")).isOne();
    }
}
