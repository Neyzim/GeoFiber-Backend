package com.geofiber.geofiber_backend.cable;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkFixtures;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Sangria: cortar uma fibra numa caixa de passagem e desfazer o corte (RN-46). */
class FiberCutIT extends IntegrationTest {
    private static final String API = "/api/v1";

    private UUID cable;
    private UUID tube;
    private UUID fiber1;
    private UUID fiber2;
    private UUID boxA;
    private UUID boxX;
    private UUID boxY;
    private UUID boxZ;
    private UUID splitterInput;

    /** Cabo C: CEO-A (início) → CEO-X → CEO-Y (passagens) → CEO-Z (fim); a fibra 1 chega a um splitter em Z. */
    @BeforeEach
    void network() {
        cable = fx.cable(12);
        tube = fx.tube(cable, 1, 12);
        fiber1 = fx.fiber(tube, 1, 1);
        fiber2 = fx.fiber(tube, 2, 2);
        boxA = fx.box("CEO", null, null);
        boxX = fx.box("CEO", null, null);
        boxY = fx.box("CEO", null, null);
        boxZ = fx.box("CEO", null, null);
        fx.putJson(API + "/cables/" + cable + "/attachments", """
            [{"role":"START","boxId":"%s"},{"role":"PASS_THROUGH","boxId":"%s"},
             {"role":"PASS_THROUGH","boxId":"%s"},{"role":"END","boxId":"%s"}]
            """.formatted(boxA, boxX, boxY, boxZ), 200);
        String splitter = fx.postJson(API + "/boxes/" + boxZ + "/splitters",
            "{\"ratio\":\"RATIO_1_8\",\"balanced\":true}", 201);
        splitterInput = UUID.fromString(
            JsonPath.<List<String>>read(splitter, "$.ports[?(@.direction=='INPUT')].id").get(0));
        fx.putJson(API + "/splitters/" + JsonPath.read(splitter, "$.id") + "/ports/" + splitterInput,
            "{\"fiberId\":\"" + fiber1 + "\",\"fiberEnd\":\"B\"}", 200);
    }

    @Test
    void cutSplitsTheFiberAndTheEndOfTheCableFollowsTheSecondPiece() {
        String json = cut(fiber1, boxX, 201);

        UUID before = UUID.fromString(JsonPath.read(json, "$.before.id"));
        UUID after = UUID.fromString(JsonPath.read(json, "$.after.id"));
        assertEquals(fiber1, before);
        assertEquals(boxX.toString(), JsonPath.read(json, "$.before.endBoxId"));
        assertNull(JsonPath.read(json, "$.before.startBoxId"));
        assertEquals(boxX.toString(), JsonPath.read(json, "$.after.startBoxId"));
        assertNull(JsonPath.read(json, "$.after.endBoxId"));
        assertEquals(1, (int) JsonPath.read(json, "$.after.absoluteNumber"));
        assertEquals(after, jdbc.queryForObject(
            "SELECT fiber_id FROM fiber_termination WHERE splitter_port_id = ?", UUID.class, splitterInput));
        assertEquals("AVAILABLE", endStatus(before, "B"));
        assertEquals("AVAILABLE", endStatus(after, "A"));
    }

    @Test
    void endAlreadyLinkedAtTheCutBoxStaysWithTheFirstPiece() {
        UUID other = fx.cable(12);
        UUID otherFiber = fx.fiber(fx.tube(other, 1, 12), 1, 1);
        fx.putJson(API + "/cables/" + other + "/attachments",
            "[{\"role\":\"START\",\"boxId\":\"" + boxX + "\"},{\"role\":\"END\",\"boxId\":\"" + boxY + "\"}]", 200);
        fx.tray(boxX, 1, 12);
        fx.postJson(API + "/boxes/" + boxX + "/splices", """
            {"trayNumber":1,"inputFiberId":"%s","inputFiberEnd":"B","outputFiberId":"%s","outputFiberEnd":"A"}
            """.formatted(fiber2, otherFiber), 201);

        String json = cut(fiber2, boxX, 201);

        UUID after = UUID.fromString(JsonPath.read(json, "$.after.id"));
        assertEquals("CONNECTED", endStatus(fiber2, "B"));
        assertEquals("AVAILABLE", endStatus(after, "A"));
        assertEquals("AVAILABLE", endStatus(after, "B"));
    }

    @Test
    void secondCutSplitsTheSecondPiece() {
        UUID after = UUID.fromString(JsonPath.read(cut(fiber1, boxX, 201), "$.after.id"));
        cut(after, boxY, 201);

        assertEquals(List.of(bounds(null, boxX), bounds(boxX, boxY), bounds(boxY, null)), pieces(1));
    }

    @Test
    void cutRefusedOutsideThePieceOrAtStartEnd() {
        cut(fiber1, boxA, 409);
        cut(fiber1, boxZ, 409);
        cut(fiber1, boxX, 201);
        cut(fiber1, boxY, 409);
        cut(fiber1, boxX, 409);
    }

    @Test
    void cutRefusedForBrokenFiber() {
        fx.putJson(API + "/tubes/" + tube + "/fibers/" + fiber2 + "/status", "{\"status\":\"BROKEN\"}", 200);

        cut(fiber2, boxX, 409);
    }

    @Test
    void uncutJoinsThePiecesBack() {
        cut(fiber1, boxX, 201);

        fx.delete(API + "/fibers/" + fiber1 + "/cuts/" + boxX, 204);

        assertEquals(List.of(bounds(null, null)), pieces(1));
        assertEquals(fiber1, jdbc.queryForObject(
            "SELECT fiber_id FROM fiber_termination WHERE splitter_port_id = ?", UUID.class, splitterInput));
        assertEquals(2, (int) jdbc.queryForObject(
            "SELECT COUNT(*) FROM fiber_termination WHERE fiber_id = ?", Integer.class, fiber1));
    }

    @Test
    void uncutTheMiddleCutJoinsTheRightPieces() {
        UUID after = UUID.fromString(JsonPath.read(cut(fiber1, boxX, 201), "$.after.id"));
        cut(after, boxY, 201);

        fx.delete(API + "/fibers/" + after + "/cuts/" + boxY, 204);

        assertEquals(List.of(bounds(null, boxX), bounds(boxX, null)), pieces(1));
    }

    @Test
    void uncutRefusedWhenACutEndIsInUse() {
        UUID after = UUID.fromString(JsonPath.read(cut(fiber1, boxX, 201), "$.after.id"));
        String splitter = fx.postJson(API + "/boxes/" + boxX + "/splitters",
            "{\"ratio\":\"RATIO_1_2\",\"balanced\":true}", 201);
        UUID output = UUID.fromString(
            JsonPath.<List<String>>read(splitter, "$.ports[?(@.direction=='OUTPUT')].id").get(0));
        fx.putJson(API + "/splitters/" + JsonPath.read(splitter, "$.id") + "/ports/" + output,
            "{\"fiberId\":\"" + after + "\",\"fiberEnd\":\"A\"}", 200);

        fx.delete(API + "/fibers/" + fiber1 + "/cuts/" + boxX, 409);
    }

    @Test
    void uncutWhereThereIsNoCutIsNotFound() {
        fx.delete(API + "/fibers/" + fiber1 + "/cuts/" + boxX, 404);
    }

    @Test
    void viewerCannotCut() {
        UUID viewer = newUser("Vera", "vera@teste.com", "senha-vera-123", tenantId, UserRoleEnum.VIEWER);
        NetworkFixtures asViewer = new NetworkFixtures(mvc, tokenFor(viewer, tenantId, UserRoleEnum.VIEWER));

        asViewer.postJson(API + "/fibers/" + fiber1 + "/cuts", "{\"boxId\":\"" + boxX + "\"}", 403);
    }

    private String cut(UUID fiber, UUID box, int status) {
        return fx.postJson(API + "/fibers/" + fiber + "/cuts", "{\"boxId\":\"" + box + "\"}", status);
    }

    private String endStatus(UUID fiber, String end) {
        return jdbc.queryForObject("SELECT status FROM fiber_termination WHERE fiber_id = ? AND end_code = ?",
            String.class, fiber, end);
    }

    /** Limites dos pedaços da fibra de número {@code number}, do início para o fim do cabo. */
    private List<List<UUID>> pieces(int number) {
        List<Map<String, Object>> rows = jdbc.queryForList(
            "SELECT start_box_id, end_box_id FROM fiber WHERE cable_id = ? AND absolute_number = ?", cable, number);
        List<UUID> order = List.of(boxA, boxX, boxY, boxZ);
        return rows.stream()
            .map(row -> bounds((UUID) row.get("start_box_id"), (UUID) row.get("end_box_id")))
            .sorted(java.util.Comparator.comparingInt(item -> item.get(0) == null ? -1 : order.indexOf(item.get(0))))
            .toList();
    }

    private static List<UUID> bounds(UUID start, UUID end) {
        return java.util.Arrays.asList(start, end);
    }
}
