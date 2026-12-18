package com.geofiber.geofiber_backend.trace;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkFixtures;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Rastreio por uma fibra cortada numa caixa de passagem (RT-23). */
class TraceThroughCutIT extends IntegrationTest {
    private static final String API = "/api/v1";
    private static final String V1 = "{\"longitude\":-46.63,\"latitude\":-23.55}";
    private static final String V2 = "{\"longitude\":-46.62,\"latitude\":-23.54}";
    private static final String V3 = "{\"longitude\":-46.61,\"latitude\":-23.53}";

    private UUID cable;
    private UUID boxX;
    private UUID ctoZ;
    private UUID before;
    private UUID after;

    /** Cabo CEO-A (V1) → CEO-X (V2, passagem) → CTO-Z (V3); a fibra 1 cortada em X. */
    @BeforeEach
    void cutNetwork() {
        UUID ceoA = boxAt("CEO-A", "CEO", V1);
        boxX = boxAt("CEO-X", "CEO", V2);
        ctoZ = boxAt("CTO-Z", "CTO", V3);
        cable = NetworkFixtures.id(fx.postJson(API + "/cables", """
            {"name":"CABO-CORTE","role":"DISTRIBUTION","fiberCapacity":12,"coordinates":[%s,%s,%s]}
            """.formatted(V1, V2, V3), 201));
        UUID fiber = fx.fiber(fx.tube(cable, 1, 12), 1, 1);
        fx.putJson(API + "/cables/" + cable + "/attachments", """
            [{"role":"START","boxId":"%s"},{"role":"PASS_THROUGH","boxId":"%s"},{"role":"END","boxId":"%s"}]
            """.formatted(ceoA, boxX, ctoZ), 200);
        String cut = fx.postJson(API + "/fibers/" + fiber + "/cuts", "{\"boxId\":\"" + boxX + "\"}", 201);
        before = UUID.fromString(JsonPath.read(cut, "$.before.id"));
        after = UUID.fromString(JsonPath.read(cut, "$.after.id"));
    }

    @Test
    void firstPieceIsDrawnOnlyUpToTheCut() {
        String json = fx.getJson(API + "/trace/FIBER/" + before + "?direction=DOWNSTREAM", 200);

        assertEquals(List.of(-46.63, -46.62), JsonPath.read(json, "$.steps[0].coordinates[*].longitude"));
    }

    @Test
    void secondPieceIsDrawnFromTheCut() {
        String json = fx.getJson(API + "/trace/FIBER/" + after + "?direction=DOWNSTREAM", 200);

        assertEquals(List.of(-46.62, -46.61), JsonPath.read(json, "$.steps[0].coordinates[*].longitude"));
    }

    @Test
    void signalGoesThroughTheCutToTheCustomerAndCountsInTheCableImpact() {
        String splitter = fx.postJson(API + "/boxes/" + boxX + "/splitters",
            "{\"ratio\":\"RATIO_1_2\",\"balanced\":true}", 201);
        UUID splitterId = UUID.fromString(JsonPath.read(splitter, "$.id"));
        fx.putJson(API + "/splitters/" + splitterId + "/ports/" + port(splitter, 1),
            "{\"fiberId\":\"" + before + "\",\"fiberEnd\":\"B\"}", 200);
        fx.putJson(API + "/splitters/" + splitterId + "/ports/" + port(splitter, 2),
            "{\"fiberId\":\"" + after + "\",\"fiberEnd\":\"A\"}", 200);
        String cto = fx.postJson(API + "/boxes/" + ctoZ + "/splitters",
            "{\"ratio\":\"RATIO_1_2\",\"balanced\":true,\"createServicePorts\":true}", 201);
        fx.putJson(API + "/splitters/" + JsonPath.read(cto, "$.id") + "/ports/" + port(cto, 1),
            "{\"fiberId\":\"" + after + "\",\"fiberEnd\":\"B\"}", 200);
        UUID servicePort = jdbc.queryForObject(
            "SELECT id FROM service_port WHERE splitter_port_id = ?", UUID.class, port(cto, 2));
        fx.postJson(API + "/customers", """
            {"name":"Cliente do corte","contractCode":"C-1","location":%s,"servicePortId":"%s"}
            """.formatted(V3, servicePort), 201);

        String trace = fx.getJson(API + "/trace/FIBER/" + before + "?direction=DOWNSTREAM", 200);
        assertEquals(List.of("Cliente do corte"), JsonPath.read(trace, "$.customers[*].name"));
        List<List<Double>> cables = JsonPath.read(trace, "$.steps[?(@.kind=='CABLE')].coordinates[*].longitude");
        assertEquals(List.of(-46.63, -46.62, -46.62, -46.61), cables);

        String impact = fx.getJson(API + "/impact/cables/" + cable, 200);
        assertEquals(1, JsonPath.<Integer>read(impact, "$.totals.customers"));
    }

    private UUID boxAt(String name, String type, String location) {
        return NetworkFixtures.id(fx.postJson(API + "/boxes", """
            {"name":"%s","type":"%s","location":%s}
            """.formatted(name, type, location), 201));
    }

    private static UUID port(String splitterJson, int portNumber) {
        return UUID.fromString(JsonPath.<List<String>>read(splitterJson,
            "$.ports[?(@.portNumber==" + portNumber + ")].id").get(0));
    }
}
