package com.geofiber.geofiber_backend.demo;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.security.AuthenticatedUser;
import com.geofiber.geofiber_backend.security.TenantContext;
import com.geofiber.geofiber_backend.services.demo.DemoNetworkSeeder;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.assertj.core.api.Assertions.assertThat;

class DemoNetworkSeederIT extends IntegrationTest {
    private static final String API = "/api/v1";

    @Autowired
    private DemoNetworkSeeder seeder;

    @BeforeEach
    void seed() {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
            new AuthenticatedUser(adminId, tenantId, UserRoleEnum.ADMIN, false), null, List.of()));
        try {
            TenantContext.runAs(tenantId, seeder::seed);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private String json(String path) throws Exception {
        return mvc.perform(get(API + path).header("Authorization", "Bearer " + token))
            .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private String fiberId(String cableName, int absoluteNumber) throws Exception {
        String cables = json("/cables");
        String cableId = JsonPath.<List<String>>read(cables, "$[?(@.name=='" + cableName + "')].id").get(0);
        String tubeId = JsonPath.read(json("/cables/" + cableId + "/tubes"), "$[0].id");
        return JsonPath.<List<String>>read(json("/tubes/" + tubeId + "/fibers"),
            "$[?(@.absoluteNumber==" + absoluteNumber + ")].id").get(0);
    }

    private String trace(String fiberId) throws Exception {
        return json("/trace/FIBER/" + fiberId + "?direction=DOWNSTREAM");
    }

    @Test
    void seedsWholeNetwork() throws Exception {
        mvc.perform(get(API + "/olts").header("Authorization", "Bearer " + token))
            .andExpect(jsonPath("$.length()").value(1));
        String boxes = json("/boxes");
        assertThat(JsonPath.<List<String>>read(boxes, "$[?(@.type=='CEO')].id")).hasSize(1);
        assertThat(JsonPath.<List<String>>read(boxes, "$[?(@.type=='CTO')].id")).hasSize(3);
        assertThat(JsonPath.<List<String>>read(boxes, "$[*].id")).hasSize(4);
        assertThat(JsonPath.<List<String>>read(json("/cables"), "$[*].id")).hasSize(2);
        String customers = json("/customers");
        assertThat(JsonPath.<List<String>>read(customers, "$[*].id")).hasSize(15);
        assertThat(JsonPath.<List<String>>read(customers, "$[?(@.status=='BLOCKED')].id")).hasSize(2);
        assertThat(JsonPath.<List<String>>read(customers, "$[?(@.status=='CANCELLED')].id")).hasSize(2);
    }

    @Test
    void ponTwoTraceShowsBreak() throws Exception {
        assertThat(JsonPath.<String>read(trace(fiberId("Tronco 01", 2)), "$.status")).isEqualTo("BROKEN");
    }

    @Test
    void ponOneReachesCustomers() throws Exception {
        assertThat(JsonPath.<String>read(trace(fiberId("Tronco 01", 1)), "$.status")).isEqualTo("REACHED_CUSTOMERS");
    }

    @Test
    void brokenFiberIsMarked() throws Exception {
        String cables = json("/cables");
        String cableId = JsonPath.<List<String>>read(cables, "$[?(@.name=='Distribuição 01')].id").get(0);
        String tubeId = JsonPath.read(json("/cables/" + cableId + "/tubes"), "$[0].id");
        assertThat(JsonPath.<List<String>>read(json("/tubes/" + tubeId + "/fibers"),
            "$[?(@.absoluteNumber==6)].status")).containsExactly("BROKEN");
    }
}
