package com.geofiber.geofiber_backend.splitter;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Porcentagem de cada saída do splitter desbalanceado e perda padrão por saída (RN-48). */
class SplitterSharesIT extends IntegrationTest {
    private static final String API = "/api/v1";

    private UUID ceo;

    @BeforeEach
    void box() {
        ceo = fx.box("CEO", null, null);
    }

    @Test
    void unbalancedKeepsTheSharesAndComputesTheDefaultLoss() {
        String json = create("{\"ratio\":\"RATIO_1_2\",\"balanced\":false,\"outputShares\":[10,90]}", 201);

        assertNull(port(json, 1, "sharePercent"));
        assertNull(port(json, 1, "defaultAttenuationDb"));
        assertEquals(10.0, ((Number) port(json, 2, "sharePercent")).doubleValue());
        assertEquals(10.5, ((Number) port(json, 2, "defaultAttenuationDb")).doubleValue());
        assertEquals(90.0, ((Number) port(json, 3, "sharePercent")).doubleValue());
        assertEquals(0.96, ((Number) port(json, 3, "defaultAttenuationDb")).doubleValue());
        assertEquals(10.0, ((Number) listedPort(json, 2, "sharePercent")).doubleValue());
    }

    @Test
    void balancedUsesTheTableAndHasNoShares() {
        String json = create("{\"ratio\":\"RATIO_1_8\",\"balanced\":true}", 201);

        assertNull(port(json, 2, "sharePercent"));
        assertEquals(10.5, ((Number) port(json, 2, "defaultAttenuationDb")).doubleValue());
        assertEquals(10.5, ((Number) port(json, 9, "defaultAttenuationDb")).doubleValue());
        assertEquals(3.7, defaultLoss("RATIO_1_2"));
        assertEquals(7.3, defaultLoss("RATIO_1_4"));
        assertEquals(13.7, defaultLoss("RATIO_1_16"));
        assertEquals(17.1, defaultLoss("RATIO_1_32"));
        assertEquals(20.5, defaultLoss("RATIO_1_64"));
    }

    @Test
    void sharesAreValidatedOnCreate() {
        assertEquals("Unbalanced splitters need the share of each output",
            detail(create("{\"ratio\":\"RATIO_1_2\",\"balanced\":false}", 400)));
        assertEquals("Output shares must have 2 values",
            detail(create("{\"ratio\":\"RATIO_1_2\",\"balanced\":false,\"outputShares\":[10,40,50]}", 400)));
        assertEquals("Output shares must add up to 100",
            detail(create("{\"ratio\":\"RATIO_1_2\",\"balanced\":false,\"outputShares\":[10,80]}", 400)));
        assertEquals("Each output share must be between 0 and 100",
            detail(create("{\"ratio\":\"RATIO_1_2\",\"balanced\":false,\"outputShares\":[0,100]}", 400)));
        assertEquals("Balanced splitters take no output shares",
            detail(create("{\"ratio\":\"RATIO_1_2\",\"balanced\":true,\"outputShares\":[50,50]}", 400)));
        create("{\"ratio\":\"RATIO_1_4\",\"balanced\":false,\"outputShares\":[5,15.3,30,49.5]}", 201);
    }

    @Test
    void updateSetsClearsOrKeepsTheShares() {
        String balanced = create("{\"ratio\":\"RATIO_1_2\",\"balanced\":true}", 201);
        String url = API + "/boxes/" + ceo + "/splitters/" + JsonPath.read(balanced, "$.id");

        assertEquals("Unbalanced splitters need the share of each output",
            detail(fx.putJson(url, "{\"ratio\":\"RATIO_1_2\",\"balanced\":false}", 400)));
        String unbalanced = fx.putJson(url, "{\"ratio\":\"RATIO_1_2\",\"balanced\":false,\"outputShares\":[20,80]}", 200);
        assertEquals(20.0, ((Number) port(unbalanced, 2, "sharePercent")).doubleValue());
        assertEquals(7.49, ((Number) port(unbalanced, 2, "defaultAttenuationDb")).doubleValue());

        String kept = fx.putJson(url, "{\"ratio\":\"RATIO_1_2\",\"balanced\":false}", 200);
        assertEquals(20.0, ((Number) port(kept, 2, "sharePercent")).doubleValue());

        String back = fx.putJson(url, "{\"ratio\":\"RATIO_1_2\",\"balanced\":true}", 200);
        assertNull(port(back, 2, "sharePercent"));
        assertEquals(3.7, ((Number) port(back, 2, "defaultAttenuationDb")).doubleValue());
    }

    @Test
    void oldUnbalancedWithoutSharesHasNoDefaultLoss() {
        String json = create("{\"ratio\":\"RATIO_1_2\",\"balanced\":false,\"outputShares\":[30,70]}", 201);
        jdbc.update("UPDATE splitter_port SET share_percent = NULL WHERE splitter_id = ?::uuid",
            JsonPath.<String>read(json, "$.id"));

        assertNull(listedPort(json, 2, "sharePercent"));
        assertNull(listedPort(json, 2, "defaultAttenuationDb"));
    }

    private double defaultLoss(String ratio) {
        String json = create("{\"ratio\":\"%s\",\"balanced\":true}".formatted(ratio), 201);
        return ((Number) port(json, 2, "defaultAttenuationDb")).doubleValue();
    }

    private String create(String body, int status) {
        return fx.postJson(API + "/boxes/" + ceo + "/splitters", body, status);
    }

    private static <T> T port(String splitterJson, int portNumber, String field) {
        List<T> values = JsonPath.read(splitterJson, "$.ports[?(@.portNumber==" + portNumber + ")]." + field);
        return values.get(0);
    }

    /** Campo de uma porta, relido da lista de splitters da caixa. */
    private <T> T listedPort(String splitterJson, int portNumber, String field) {
        String list = fx.getJson(API + "/boxes/" + ceo + "/splitters", 200);
        List<T> values = JsonPath.read(list, "$[?(@.id=='" + JsonPath.read(splitterJson, "$.id")
            + "')].ports[?(@.portNumber==" + portNumber + ")]." + field);
        return values.get(0);
    }

    private static String detail(String problem) {
        return JsonPath.read(problem, "$.detail");
    }
}
