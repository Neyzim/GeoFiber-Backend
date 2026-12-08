package com.geofiber.geofiber_backend.report;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkWiring;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.geofiber.geofiber_backend.support.NetworkWiring.boxJson;
import static com.geofiber.geofiber_backend.support.NetworkWiring.inputPort;
import static com.geofiber.geofiber_backend.support.NetworkWiring.outputPort;
import static com.geofiber.geofiber_backend.support.NetworkWiring.splitterId;
import static org.junit.jupiter.api.Assertions.assertEquals;

class ReportIT extends IntegrationTest {
    private static final String API = "/api/v1";

    @Test
    void occupancyCountsCustomersPerPonPortAndPortsPerCto() {
        NetworkWiring wiring = new NetworkWiring(fx, jdbc);
        UUID ceo = wiring.box("CEO-01", "CEO");
        UUID cto = wiring.box("CTO-A", "CTO");
        UUID dist = wiring.cable("CABO-DIST", 12);
        UUID fiber = wiring.fiberIn(dist, 1);
        wiring.attachChain(dist, boxJson(ceo), boxJson(cto));
        String splitter = wiring.createSplitter(cto, "RATIO_1_4", true);
        wiring.linkSplitterInput(cto, splitterId(splitter), inputPort(splitter), fiber);
        wiring.customer("Cliente 1", wiring.servicePortOf(outputPort(splitter, 2)));
        wiring.customer("Cliente 2", wiring.servicePortOf(outputPort(splitter, 3)));
        UUID olt = fx.olt();
        UUID used = fx.oltPort(olt, 1, 1);
        fx.oltPort(olt, 1, 2);
        wiring.linkOltPort(fiber, "A", used);

        String json = fx.getJson(API + "/reports/occupancy", 200);

        List<Map<String, Object>> ports = JsonPath.read(json, "$.oltPorts");
        assertEquals(2, ports.size());
        assertEquals("OLT-1", ports.get(0).get("oltName"));
        assertEquals(1, ports.get(0).get("portNumber"));
        assertEquals(2, ports.get(0).get("customers"));
        assertEquals(0, ports.get(1).get("customers"));
        assertEquals(List.of(-46.63, -23.55), List.of(
            JsonPath.<Double>read(json, "$.oltPorts[0].location.longitude"),
            JsonPath.<Double>read(json, "$.oltPorts[0].location.latitude")));

        List<Map<String, Object>> ctos = JsonPath.read(json, "$.ctos");
        assertEquals(1, ctos.size());
        assertEquals("CTO-A", ctos.get(0).get("boxName"));
        assertEquals(4, ctos.get(0).get("ports"));
        assertEquals(2, ctos.get(0).get("occupied"));
        assertEquals(2, ctos.get(0).get("free"));
        assertEquals(0, ctos.get(0).get("unavailable"));
    }

    @Test
    void emptyNetworkHasEmptyLists() {
        String json = fx.getJson(API + "/reports/occupancy", 200);
        assertEquals(List.of(), JsonPath.read(json, "$.oltPorts"));
        assertEquals(List.of(), JsonPath.read(json, "$.ctos"));
    }
}
