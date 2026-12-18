package com.geofiber.geofiber_backend.cable;

import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Fibra cortada (RN-46): lista por caixa e o que deixa de ser permitido no cabo e na fibra. */
class FiberCutGuardsIT extends IntegrationTest {
    private static final String API = "/api/v1";

    private UUID cable;
    private UUID tube;
    private UUID fiber1;
    private UUID after;
    private UUID boxA;
    private UUID boxX;
    private UUID boxY;
    private UUID boxZ;

    /** Cabo A → X → Y → Z com 3 fibras; a fibra 1 cortada em X. */
    @BeforeEach
    void network() {
        cable = fx.cable(12);
        tube = fx.tube(cable, 1, 12);
        fiber1 = fx.fiber(tube, 1, 1);
        fx.fiber(tube, 2, 2);
        fx.fiber(tube, 3, 3);
        boxA = fx.box("CEO", null, null);
        boxX = fx.box("CEO", null, null);
        boxY = fx.box("CEO", null, null);
        boxZ = fx.box("CEO", null, null);
        route(boxA, boxX, boxY, boxZ, 200);
        after = UUID.fromString(JsonPath.read(
            fx.postJson(API + "/fibers/" + fiber1 + "/cuts", "{\"boxId\":\"" + boxX + "\"}", 201), "$.after.id"));
    }

    @Test
    void fibersAtABoxListOnlyThePieceThere() {
        assertEquals(List.of(after.toString()), firstFiberIds("?boxId=" + boxY));
        assertEquals(List.of(fiber1.toString(), after.toString()), firstFiberIds("?boxId=" + boxX));
        assertEquals(List.of(fiber1.toString()), firstFiberIds("?boxId=" + boxA));
        assertEquals(2, firstFiberIds("").size());

        String atY = fx.getJson(API + "/cables/" + cable + "/fibers?boxId=" + boxY, 200);
        assertEquals(3, JsonPath.<List<?>>read(atY, "$").size());
        assertEquals(boxX.toString(), JsonPath.read(atY, "$[0].startBoxId"));
    }

    @Test
    void routeChangeThatDropsOrMovesACutBoxIsRefused() {
        fx.postJson(API + "/fibers/" + after + "/cuts", "{\"boxId\":\"" + boxY + "\"}", 201);
        fx.putJson(API + "/cables/" + cable + "/attachments", """
            [{"role":"START","boxId":"%s"},{"role":"PASS_THROUGH","boxId":"%s"},{"role":"END","boxId":"%s"}]
            """.formatted(boxA, boxY, boxZ), 409);
        route(boxA, boxY, boxX, boxZ, 409);
    }

    @Test
    void routeChangeThatKeepsCutBoxesIsAllowed() {
        fx.putJson(API + "/cables/" + cable + "/attachments", """
            [{"role":"START","boxId":"%s"},{"role":"PASS_THROUGH","boxId":"%s"},{"role":"END","boxId":"%s"}]
            """.formatted(boxA, boxX, boxZ), 200);
    }

    @Test
    void editingOrDeletingACutFiberIsRefused() {
        fx.putJson(API + "/tubes/" + tube + "/fibers/" + after,
            "{\"numberInTube\":1,\"absoluteNumber\":1,\"color\":\"GREEN\"}", 409);
        fx.delete(API + "/tubes/" + tube + "/fibers/" + after, 409);
        fx.delete(API + "/tubes/" + tube + "/fibers/" + fiber1, 409);
    }

    private void route(UUID start, UUID pass1, UUID pass2, UUID end, int status) {
        fx.putJson(API + "/cables/" + cable + "/attachments", """
            [{"role":"START","boxId":"%s"},{"role":"PASS_THROUGH","boxId":"%s"},
             {"role":"PASS_THROUGH","boxId":"%s"},{"role":"END","boxId":"%s"}]
            """.formatted(start, pass1, pass2, end), status);
    }

    /** Ids dos pedaços da fibra 1 na lista, na ordem da resposta. */
    private List<String> firstFiberIds(String query) {
        String json = fx.getJson(API + "/cables/" + cable + "/fibers" + query, 200);
        return JsonPath.read(json, "$[?(@.absoluteNumber == 1)].id");
    }
}
