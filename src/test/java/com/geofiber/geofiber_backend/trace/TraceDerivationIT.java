package com.geofiber.geofiber_backend.trace;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkFixtures;
import com.geofiber.geofiber_backend.support.NetworkWiring;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static com.geofiber.geofiber_backend.support.NetworkWiring.inputPort;
import static com.geofiber.geofiber_backend.support.NetworkWiring.outputPort;
import static com.geofiber.geofiber_backend.support.NetworkWiring.splitterId;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Derivação com splitter ligado em splitter (RT-24): na CEO-X a fibra é cortada; o 1:2 recebe o
 * pedaço que chega, a saída 1 alimenta um 1:8 na mesma caixa e a saída 2 volta para o pedaço que segue.
 */
class TraceDerivationIT extends IntegrationTest {
    private static final String API = "/api/v1";
    private static final String V2 = "{\"longitude\":-46.62,\"latitude\":-23.54}";
    private static final String V3 = "{\"longitude\":-46.61,\"latitude\":-23.53}";
    private static final String V4 = "{\"longitude\":-46.60,\"latitude\":-23.52}";
    private static final String V1 = "{\"longitude\":-46.63,\"latitude\":-23.55}";

    private NetworkWiring wiring;
    private UUID oltPort;
    private UUID ponEnd;
    private String s12;
    private String s18;
    private String ctoZ18;
    private String ctoW18;

    @BeforeEach
    void derivation() {
        wiring = new NetworkWiring(fx, jdbc);
        UUID olt = fx.olt();
        oltPort = fx.oltPort(olt, 1, 1);
        UUID boxX = boxAt("CEO-X", "CEO", V2);
        UUID boxZ = boxAt("CTO-Z", "CTO", V3);
        UUID boxW = boxAt("CTO-W", "CTO", V4);

        UUID trunk = cable("CABO-TRONCO", V1, V2, V3);
        UUID fiber = fx.fiber(fx.tube(trunk, 1, 12), 1, 1);
        wiring.attachChain(trunk, NetworkWiring.oltJson(olt), NetworkWiring.boxJson(boxX), NetworkWiring.boxJson(boxZ));
        wiring.linkOltPort(fiber, "A", oltPort);
        ponEnd = wiring.end(fiber, "A");
        String cut = fx.postJson(API + "/fibers/" + fiber + "/cuts", "{\"boxId\":\"" + boxX + "\"}", 201);
        UUID before = UUID.fromString(JsonPath.read(cut, "$.before.id"));
        UUID after = UUID.fromString(JsonPath.read(cut, "$.after.id"));

        s12 = wiring.createSplitter(boxX, "RATIO_1_2", false);
        s18 = wiring.createSplitter(boxX, "RATIO_1_8", false);
        link(s12, inputPort(s12), before, "B");
        fx.putJson(API + "/splitters/" + splitterId(s12) + "/ports/" + outputPort(s12, 2) + "/feed",
            "{\"inputPortId\":\"" + inputPort(s18) + "\"}", 200);
        link(s12, outputPort(s12, 3), after, "A");

        ctoZ18 = wiring.createSplitter(boxZ, "RATIO_1_8", true);
        link(ctoZ18, inputPort(ctoZ18), after, "B");
        wiring.customer("Cliente Z", wiring.servicePortOf(outputPort(ctoZ18, 2)));

        UUID drop = cable("CABO-W", V2, V4);
        UUID dropFiber = fx.fiber(fx.tube(drop, 1, 12), 1, 1);
        wiring.attachChain(drop, NetworkWiring.boxJson(boxX), NetworkWiring.boxJson(boxW));
        link(s18, outputPort(s18, 2), dropFiber, "A");
        ctoW18 = wiring.createSplitter(boxW, "RATIO_1_8", true);
        link(ctoW18, inputPort(ctoW18), dropFiber, "B");
        wiring.customer("Cliente W", wiring.servicePortOf(outputPort(ctoW18, 2)));
    }

    @Test
    void downFromPonReachesBothBranches() {
        String json = fx.getJson(API + "/trace/FIBER_END/" + ponEnd + "?direction=DOWNSTREAM", 200);

        assertEquals("REACHED_CUSTOMERS", JsonPath.read(json, "$.status"));
        List<String> customers = JsonPath.read(json, "$.customers[*].name");
        assertEquals(List.of("Cliente W", "Cliente Z"), customers.stream().sorted().toList());
        List<String> reasons = JsonPath.read(json, "$.breaks[*].reason");
        assertFalse(reasons.contains("LOOP"));
        assertFalse(reasons.contains("NO_SIGNAL"));
    }

    @Test
    void upFromEachCustomerReachesTheOlt() {
        String fromZ = up("SPLITTER_PORT", outputPort(ctoZ18, 2));
        assertEquals("REACHED_OLT", JsonPath.read(fromZ, "$.status"));

        String fromW = up("SPLITTER_PORT", outputPort(ctoW18, 2));
        assertEquals("REACHED_OLT", JsonPath.read(fromW, "$.status"));
        List<String> splittersInX = JsonPath.read(fromW, "$.steps[?(@.kind=='SPLITTER')].label");
        assertTrue(splittersInX.containsAll(List.of("CEO-X · splitter 1:8", "CEO-X · splitter 1:2")), splittersInX.toString());
    }

    @Test
    void ponImpactListsBothCustomers() {
        String json = fx.getJson(API + "/impact/olt-ports/" + oltPort, 200);

        assertEquals(2, JsonPath.<Integer>read(json, "$.totals.customers"));
        List<String> names = JsonPath.read(json, "$.boxes[*].customers[*].name");
        assertEquals(List.of("Cliente W", "Cliente Z"), names.stream().distinct().sorted().toList());
    }

    @Test
    void startingAtTheFedSplitterGoesUpThroughTheFeeder() {
        assertEquals("REACHED_OLT", JsonPath.read(up("SPLITTER", splitterId(s18)), "$.status"));
        assertEquals("REACHED_OLT", JsonPath.read(up("SPLITTER_PORT", inputPort(s18)), "$.status"));
    }

    @Test
    void startingDownAtTheFedSplitterHasSignal() {
        String json = fx.getJson(API + "/trace/SPLITTER/" + splitterId(s18) + "?direction=DOWNSTREAM", 200);

        assertEquals(List.of("Cliente W"), JsonPath.read(json, "$.customers[*].name"));
        assertFalse(JsonPath.<List<String>>read(json, "$.breaks[*].reason").contains("NO_SIGNAL"));
    }

    @Test
    void loopFromBadDataEndsWithALoopBreak() {
        jdbc.update("UPDATE splitter_port SET fed_by_port_id = ? WHERE id = ?", outputPort(s18, 3), inputPort(s12));

        String down = fx.getJson(API + "/trace/FIBER_END/" + ponEnd + "?direction=DOWNSTREAM", 200);
        assertTrue(JsonPath.<List<String>>read(down, "$.breaks[*].reason").contains("LOOP"));

        String up = up("SPLITTER", splitterId(s18));
        assertTrue(JsonPath.<List<String>>read(up, "$.breaks[*].reason").contains("LOOP"));
    }

    private String up(String kind, UUID id) {
        return fx.getJson(API + "/trace/" + kind + "/" + id + "?direction=UPSTREAM", 200);
    }

    private void link(String splitterJson, UUID port, UUID fiber, String end) {
        fx.putJson(API + "/splitters/" + splitterId(splitterJson) + "/ports/" + port,
            "{\"fiberId\":\"" + fiber + "\",\"fiberEnd\":\"" + end + "\"}", 200);
    }

    private UUID cable(String name, String... points) {
        return NetworkFixtures.id(fx.postJson(API + "/cables", """
            {"name":"%s","role":"DISTRIBUTION","fiberCapacity":12,"coordinates":[%s]}
            """.formatted(name, String.join(",", points)), 201));
    }

    private UUID boxAt(String name, String type, String location) {
        return NetworkFixtures.id(fx.postJson(API + "/boxes", """
            {"name":"%s","type":"%s","location":%s}
            """.formatted(name, type, location), 201));
    }
}
