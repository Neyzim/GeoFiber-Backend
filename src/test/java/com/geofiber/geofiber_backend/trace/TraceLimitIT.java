package com.geofiber.geofiber_backend.trace;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkFixtures;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Limite de passos do rastreio, reduzido para 50 só neste teste (padrão: 2.000). */
@TestPropertySource(properties = "geofiber.trace.max-steps=50")
class TraceLimitIT extends IntegrationTest {
    private static final String API = "/api/v1";
    private static final String LINE = "[{\"longitude\":-46.63,\"latitude\":-23.55},{\"longitude\":-46.62,\"latitude\":-23.54}]";
    private static final String LOC = "{\"longitude\":-46.62,\"latitude\":-23.54}";

    @Test
    void chainLongerThanTheLimitStopsAtDepthLimitOnce() {
        UUID first = null;
        UUID previous = null;
        for (int i = 0; i < 27; i++) {
            UUID fiber = fiberIn(cable("CABO-LONGO-" + i));
            if (previous != null) {
                UUID box = box("CAIXA-LONGA-" + i);
                jdbc.update("INSERT INTO optical_connection (id, connection_type, box_id, termination_a_id, termination_b_id, tenant_id)"
                        + " SELECT gen_random_uuid(), 'CONNECTOR', b.id, LEAST(?::uuid, ?::uuid), GREATEST(?::uuid, ?::uuid), b.tenant_id"
                        + " FROM network_box b WHERE b.id = ?",
                    endOf(previous, "B"), endOf(fiber, "A"), endOf(previous, "B"), endOf(fiber, "A"), box);
            }
            if (first == null) {
                first = fiber;
            }
            previous = fiber;
        }

        String json = fx.getJson(API + "/trace/FIBER_END/" + endOf(first, "B") + "?direction=DOWNSTREAM", 200);

        assertEquals("BROKEN", JsonPath.read(json, "$.status"));
        assertEquals(50, JsonPath.<List<?>>read(json, "$.steps").size());
        assertEquals(List.of("DEPTH_LIMIT"), JsonPath.read(json, "$.breaks[*].reason"));
    }

    @Test
    void outputsCutByTheLimitAreTruncatedNotFree() {
        UUID cto = NetworkFixtures.id(fx.postJson(API + "/boxes", """
            {"name":"CTO-GRANDE","type":"CTO","location":%s,"powerCapacity":64}
            """.formatted(LOC), 201));
        String splitter = fx.postJson(API + "/boxes/" + cto + "/splitters",
            "{\"ratio\":\"RATIO_1_64\",\"balanced\":true,\"createServicePorts\":true}", 201);
        UUID feedCable = cable("CABO-GRANDE");
        UUID feed = fiberIn(feedCable);
        fx.putJson(API + "/cables/" + feedCable + "/attachments",
            "[{\"role\":\"START\",\"boxId\":\"" + box("CEO-GRANDE") + "\"},{\"role\":\"END\",\"boxId\":\"" + cto + "\"}]", 200);
        UUID input = UUID.fromString(JsonPath.<List<String>>read(splitter, "$.ports[?(@.direction=='INPUT')].id").get(0));
        fx.putJson(API + "/splitters/" + JsonPath.read(splitter, "$.id") + "/ports/" + input,
            "{\"fiberId\":\"" + feed + "\",\"fiberEnd\":\"B\"}", 200);

        String json = fx.getJson(API + "/trace/SPLITTER/" + JsonPath.read(splitter, "$.id") + "?direction=DOWNSTREAM", 200);

        List<String> statuses = JsonPath.read(json, "$.branches[*].status");
        assertEquals(64, statuses.size());
        assertEquals("FREE", statuses.get(49));
        assertEquals("TRUNCATED", statuses.get(50));
        assertEquals("TRUNCATED", statuses.get(63));
        assertEquals(1, JsonPath.<List<?>>read(json, "$.breaks[?(@.reason=='DEPTH_LIMIT')]").size());
    }

    private UUID cable(String name) {
        return NetworkFixtures.id(fx.postJson(API + "/cables", """
            {"name":"%s","role":"FEEDER","fiberCapacity":12,"coordinates":%s}
            """.formatted(name, LINE), 201));
    }

    private UUID box(String name) {
        return NetworkFixtures.id(fx.postJson(API + "/boxes", """
            {"name":"%s","type":"CEO","location":%s}
            """.formatted(name, LOC), 201));
    }

    private UUID fiberIn(UUID cable) {
        UUID tube = fx.tube(cable, 1, 1);
        return fx.fiber(tube, 1, 1);
    }

    private UUID endOf(UUID fiber, String end) {
        return jdbc.queryForObject(
            "SELECT id FROM fiber_termination WHERE fiber_id = ? AND end_code = ?", UUID.class, fiber, end);
    }
}
