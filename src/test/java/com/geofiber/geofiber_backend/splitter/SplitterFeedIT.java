package com.geofiber.geofiber_backend.splitter;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Saída de um splitter ligada direto na entrada de outro, na mesma caixa (RN-47). */
class SplitterFeedIT extends IntegrationTest {
    private static final String API = "/api/v1";

    private UUID ceo;
    private UUID fiber;
    private String s12;
    private String s18;
    private String s14Elsewhere;
    private String ctoS18;

    /** CEO com um 1:2 e um 1:8 (para fusões); outra CEO com um 1:4; CTO com um 1:8 para clientes. */
    @BeforeEach
    void network() {
        ceo = fx.box("CEO", null, null);
        UUID otherCeo = fx.box("CEO", null, null);
        UUID cto = fx.box("CTO", null, null);
        s12 = splitter(ceo, "RATIO_1_2", false);
        s18 = splitter(ceo, "RATIO_1_8", false);
        s14Elsewhere = splitter(otherCeo, "RATIO_1_4", false);
        ctoS18 = splitter(cto, "RATIO_1_8", true);
        UUID cable = fx.cable(12);
        fiber = fx.fiber(fx.tube(cable, 1, 12), 1, 1);
        fx.attachToBox(cable, ceo);
    }

    @Test
    void outputFeedsInputInTheSameBox() {
        String json = feed(s12, port(s12, 2), port(s18, 1), "{\"inputPortId\":\"%s\",\"attenuationDb\":0.5}", 200);

        assertEquals(port(s18, 1).toString(), JsonPath.read(json, "$.linkedPortId"));
        assertEquals(0.5, JsonPath.<Double>read(json, "$.linkAttenuationDb"));
        assertEquals("OCCUPIED", JsonPath.read(json, "$.status"));
        assertEquals(port(s12, 2).toString(), portJson(s18, 1, "linkedPortId"));
        assertEquals("OCCUPIED", portJson(s18, 1, "status"));
        assertEquals(port(s18, 1).toString(), portJson(s12, 2, "linkedPortId"));
    }

    @Test
    void refusals() {
        refused(s12, port(s12, 1), port(s18, 1), "Only an output can feed another splitter");
        refused(ctoS18, port(ctoS18, 2), port(s18, 1), "Connectorized splitter outputs do not take fibers");
        refused(s12, port(s12, 2), port(s18, 2), "Only an input can be fed");
        refused(s12, port(s12, 2), port(s12, 1), "A splitter cannot feed itself");
        refused(s12, port(s12, 2), port(s14Elsewhere, 1), "Splitters must be in the same box");

        linkFiber(s12, port(s12, 3), "A", 200);
        refused(s12, port(s12, 3), port(s18, 1), "Splitter port is not free");

        feed(s12, port(s12, 2), port(s18, 1), "{\"inputPortId\":\"%s\"}", 200);
        refused(s12, port(s12, 2), port(s18, 1), "Splitter port is not free");
        String s14 = splitter(ceo, "RATIO_1_4", false);
        refused(s12, port(s12, 2), port(s14, 1), "Splitter port is not free");
        refused(s14, port(s14, 2), port(s18, 1), "Splitter port is not free");

        linkFiber(s14, port(s14, 1), "B", 200);
        refused(s18, port(s18, 2), port(s14, 1), "Splitter port is not free");
    }

    @Test
    void wrongSplitterOrUnknownPortIsNotFound() {
        feed(s18, port(s12, 2), port(s18, 1), "{\"inputPortId\":\"%s\"}", 404);
        feed(s12, port(s12, 2), UUID.randomUUID(), "{\"inputPortId\":\"%s\"}", 404);
    }

    @Test
    void loopIsRefused() {
        feed(s12, port(s12, 2), port(s18, 1), "{\"inputPortId\":\"%s\"}", 200);

        refused(s18, port(s18, 2), port(s12, 1), "This link would make a loop");
    }

    @Test
    void fiberOnALinkedPortIsRefused() {
        feed(s12, port(s12, 2), port(s18, 1), "{\"inputPortId\":\"%s\"}", 200);

        assertEquals("Splitter port is linked to another splitter", detail(linkFiber(s12, port(s12, 2), "A", 409)));
        assertEquals("Splitter port is linked to another splitter", detail(linkFiber(s18, port(s18, 1), "B", 409)));
    }

    @Test
    void unfeedFreesBothPorts() {
        feed(s12, port(s12, 2), port(s18, 1), "{\"inputPortId\":\"%s\"}", 200);

        fx.delete(feedUrl(s12, port(s12, 2)), 204);

        assertEquals("FREE", portJson(s12, 2, "status"));
        assertNull(portJson(s12, 2, "linkedPortId"));
        assertEquals("FREE", portJson(s18, 1, "status"));
        assertNull(portJson(s18, 1, "linkedPortId"));
    }

    @Test
    void deletingASplitterClearsItsLinks() {
        feed(s12, port(s12, 2), port(s18, 1), "{\"inputPortId\":\"%s\"}", 200);

        fx.delete(API + "/boxes/" + ceo + "/splitters/" + JsonPath.read(s18, "$.id"), 204);

        assertEquals("FREE", portJson(s12, 2, "status"));
        assertNull(portJson(s12, 2, "linkedPortId"));
    }

    @Test
    void deletingTheFeederFreesTheFedInput() {
        feed(s12, port(s12, 2), port(s18, 1), "{\"inputPortId\":\"%s\"}", 200);

        fx.delete(API + "/boxes/" + ceo + "/splitters/" + JsonPath.read(s12, "$.id"), 204);

        assertEquals("FREE", portJson(s18, 1, "status"));
        assertNull(portJson(s18, 1, "linkedPortId"));
    }

    private String splitter(UUID box, String ratio, boolean connectorized) {
        return fx.postJson(API + "/boxes/" + box + "/splitters",
            "{\"ratio\":\"%s\",\"balanced\":true,\"connectorized\":%s}".formatted(ratio, connectorized), 201);
    }

    private String feedUrl(String splitterJson, UUID outputPort) {
        return API + "/splitters/" + JsonPath.read(splitterJson, "$.id") + "/ports/" + outputPort + "/feed";
    }

    private String feed(String splitterJson, UUID outputPort, UUID inputPort, String bodyFormat, int status) {
        return fx.putJson(feedUrl(splitterJson, outputPort), bodyFormat.formatted(inputPort), status);
    }

    private void refused(String splitterJson, UUID outputPort, UUID inputPort, String message) {
        assertEquals(message, detail(feed(splitterJson, outputPort, inputPort, "{\"inputPortId\":\"%s\"}", 409)));
    }

    private String linkFiber(String splitterJson, UUID portId, String end, int status) {
        return fx.putJson(API + "/splitters/" + JsonPath.read(splitterJson, "$.id") + "/ports/" + portId,
            "{\"fiberId\":\"%s\",\"fiberEnd\":\"%s\"}".formatted(fiber, end), status);
    }

    /** Campo de uma porta, relido da lista de splitters da caixa. */
    private <T> T portJson(String splitterJson, int portNumber, String field) {
        UUID splitterId = UUID.fromString(JsonPath.read(splitterJson, "$.id"));
        UUID box = UUID.fromString(JsonPath.read(splitterJson, "$.boxId"));
        String list = fx.getJson(API + "/boxes/" + box + "/splitters", 200);
        List<T> values = JsonPath.read(list,
            "$[?(@.id=='" + splitterId + "')].ports[?(@.portNumber==" + portNumber + ")]." + field);
        return values.get(0);
    }

    private static String detail(String problem) {
        return JsonPath.read(problem, "$.detail");
    }

    private static UUID port(String splitterJson, int portNumber) {
        return UUID.fromString(JsonPath.<List<String>>read(splitterJson,
            "$.ports[?(@.portNumber==" + portNumber + ")].id").get(0));
    }
}
