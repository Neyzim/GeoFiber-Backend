package com.geofiber.geofiber_backend.audit;

import com.geofiber.geofiber_backend.enums.user.UserRoleEnum;
import com.geofiber.geofiber_backend.support.IntegrationTest;
import com.geofiber.geofiber_backend.support.NetworkFixtures;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Leitura do histórico: {@code GET /api/v1/audit} e {@code GET /api/v1/audit/{id}}. */
class AuditApiIT extends IntegrationTest {
    private static final String API = "/api/v1";
    private static final String CABLE_BODY = """
        {"name":"%s","role":"FEEDER","fiberCapacity":12,
         "coordinates":[{"longitude":-46.63,"latitude":-23.55},{"longitude":-46.62,"latitude":-23.54}]}
        """;
    private static final String LOC = "{\"longitude\":-51.57,\"latitude\":-10.65}";

    private String read(String url, String bearer, int expectedStatus) throws Exception {
        return mvc.perform(get(url).header("Authorization", "Bearer " + bearer))
            .andExpect(status().is(expectedStatus))
            .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String list(String query) throws Exception {
        return read(API + "/audit" + query, token, 200);
    }

    private String detail(String id) throws Exception {
        return read(API + "/audit/" + id, token, 200);
    }

    private UUID createCable(String name) {
        return NetworkFixtures.id(fx.postJson(API + "/cables", CABLE_BODY.formatted(name), 201));
    }

    private List<Map<String, Object>> itemsOfKind(String detailJson, String kind) {
        return JsonPath.read(detailJson, "$.items[?(@.kind == '" + kind + "')]");
    }

    @Test
    void onlyAdminReadsHistory() throws Exception {
        UUID member = newUser("membro@teste.com", tenantId, UserRoleEnum.MEMBER);
        UUID viewer = newUser("leitor@teste.com", tenantId, UserRoleEnum.VIEWER);

        read(API + "/audit", tokenFor(member, tenantId, UserRoleEnum.MEMBER), 403);
        read(API + "/audit", tokenFor(viewer, tenantId, UserRoleEnum.VIEWER), 403);
        read(API + "/audit/1", tokenFor(member, tenantId, UserRoleEnum.MEMBER), 403);
        read(API + "/audit", token, 200);
    }

    @Test
    void tenantsNeverSeeEachOther() throws Exception {
        createCable("CABO-DO-PRIMEIRO");
        String firstId = JsonPath.read(list(""), "$.items[0].id");

        UUID other = newTenant("Fibra Norte");
        UUID otherAdmin = newUser("admin@norte.com", other, UserRoleEnum.ADMIN);
        String otherToken = tokenFor(otherAdmin, other, UserRoleEnum.ADMIN);
        UUID otherCable = NetworkFixtures.id(fixturesFor(otherAdmin, other)
            .postJson(API + "/cables", CABLE_BODY.formatted("CABO-DO-SEGUNDO"), 201));

        String otherList = read(API + "/audit", otherToken, 200);
        assertThat(JsonPath.<List<String>>read(otherList, "$.items[*].main.id")).containsExactly(otherCable.toString());
        read(API + "/audit/" + firstId, otherToken, 404);
        assertThat(JsonPath.<List<String>>read(list(""), "$.items[*].main.label")).containsExactly("CABO-DO-PRIMEIRO");
    }

    @Test
    void unknownOrMalformedIdIsNotFound() throws Exception {
        read(API + "/audit/999999999", token, 404);
        read(API + "/audit/abc", token, 404);
    }

    @Test
    void entryNamesTheMainItem() throws Exception {
        UUID cable = fx.cable(12);
        fx.tube(cable, 1, 6);
        fx.tube(cable, 2, 6);

        fx.delete(API + "/cables/" + cable, 204);

        String json = list("");
        assertThat(JsonPath.<String>read(json, "$.items[0].main.kind")).isEqualTo("CABLE");
        assertThat(JsonPath.<String>read(json, "$.items[0].main.id")).isEqualTo(cable.toString());
        assertThat(JsonPath.<String>read(json, "$.items[0].main.label")).isEqualTo("CABO-1");
        assertThat(JsonPath.<String>read(json, "$.items[0].main.action")).isEqualTo("DELETE");
        assertThat(JsonPath.<Integer>read(json, "$.items[0].itemCount")).isEqualTo(1);
        assertThat(JsonPath.<String>read(json, "$.items[0].user.id")).isEqualTo(adminId.toString());
        assertThat(JsonPath.<String>read(json, "$.items[0].user.name")).isEqualTo("Administradora de teste");
        assertThat(JsonPath.<String>read(json, "$.items[0].at")).isNotBlank();
        assertThat(JsonPath.<Integer>read(json, "$.items.length()")).isEqualTo(4);
        assertThat(JsonPath.<Boolean>read(json, "$.hasMore")).isFalse();
    }

    @Test
    void importIsOneEntry() throws Exception {
        fx.postJson(API + "/imports/network", """
            {"usageStatus":"INSTALLED",
             "elements":[
               {"ref":"p-1","action":"CREATE","kind":"BOX","type":"CTO","name":"CTO-001","location":%s},
               {"ref":"p-2","action":"CREATE","kind":"BOX","type":"CTO","name":"CTO-002","location":%s},
               {"ref":"p-3","action":"CREATE","kind":"BOX","type":"CEO","name":"CEO-003","location":%s}]}
            """.formatted(LOC, LOC, LOC), 201);

        String json = list("");
        assertThat(JsonPath.<Integer>read(json, "$.items.length()")).isEqualTo(1);
        assertThat(JsonPath.<String>read(json, "$.items[0].main.kind")).isEqualTo("BOX");
        assertThat(JsonPath.<String>read(json, "$.items[0].main.label")).isEqualTo("CTO-001");
        assertThat(JsonPath.<String>read(json, "$.items[0].main.action")).isEqualTo("CREATE");
        assertThat(JsonPath.<Integer>read(json, "$.items[0].itemCount")).isEqualTo(3);
    }

    @Test
    void detailHasTheWholeDeletedCable() throws Exception {
        UUID cable = fx.cable(12);
        UUID tube = fx.tube(cable, 1, 12);
        UUID fiberOne = fx.fiber(tube, 1, 1);
        fx.fiber(tube, 2, 2);
        fx.delete(API + "/cables/" + cable, 204);
        String id = JsonPath.read(list(""), "$.items[0].id");

        String json = detail(id);

        assertThat(JsonPath.<String>read(json, "$.id")).isEqualTo(id);
        assertThat(JsonPath.<String>read(json, "$.user.name")).isEqualTo("Administradora de teste");
        Map<String, Object> cableItem = itemsOfKind(json, "CABLE").get(0);
        assertThat(cableItem.get("id")).isEqualTo(cable.toString());
        assertThat(cableItem.get("action")).isEqualTo("DELETE");
        assertThat(cableItem.get("label")).isEqualTo("CABO-1");
        assertThat(cableItem.get("parentId")).isNull();
        assertThat(cableItem.get("after")).isNull();
        Map<String, Object> before = asMap(cableItem.get("before"));
        assertThat(before).containsEntry("name", "CABO-1").containsEntry("fiberCapacity", 12)
            .doesNotContainKeys("geom", "tenantId", "createdBy", "tenant_id", "fiber_capacity");
        assertThat(asMap(cableItem.get("geometry"))).containsEntry("type", "LineString");

        List<Map<String, Object>> tubes = itemsOfKind(json, "TUBE");
        assertThat(tubes).singleElement().satisfies(item -> {
            assertThat(item.get("parentId")).isEqualTo(cable.toString());
            assertThat(item.get("label")).isEqualTo("Tubo 1");
            assertThat(item.get("geometry")).isNull();
        });
        List<Map<String, Object>> fibers = itemsOfKind(json, "FIBER");
        assertThat(fibers).hasSize(2).allSatisfy(item -> assertThat(item.get("parentId")).isEqualTo(tube.toString()));
        List<Map<String, Object>> ends = itemsOfKind(json, "FIBER_END");
        assertThat(ends).hasSize(4);
        assertThat(ends).filteredOn(item -> fiberOne.toString().equals(item.get("parentId")))
            .extracting(item -> item.get("label")).containsExactlyInAnyOrder("Ponta A", "Ponta B");
    }

    @Test
    void updateShowsBeforeAndAfter() throws Exception {
        UUID cable = createCable("CABO-1");
        fx.putJson(API + "/cables/" + cable, CABLE_BODY.formatted("CABO-2"), 200);

        String entries = list("");
        assertThat(JsonPath.<String>read(entries, "$.items[0].main.action")).isEqualTo("UPDATE");
        assertThat(JsonPath.<String>read(entries, "$.items[0].main.label")).isEqualTo("CABO-2");
        String json = detail(JsonPath.read(entries, "$.items[0].id"));

        Map<String, Object> item = JsonPath.<List<Map<String, Object>>>read(json, "$.items").get(0);
        assertThat(item.get("action")).isEqualTo("UPDATE");
        assertThat(asMap(item.get("before"))).containsEntry("name", "CABO-1").doesNotContainKeys("tenantId", "createdBy");
        assertThat(asMap(item.get("after"))).containsEntry("name", "CABO-2").doesNotContainKeys("tenantId", "createdBy", "geom");
        assertThat(asMap(item.get("geometry"))).containsEntry("type", "LineString");
        // Só o nome mudou: não há posição de antes.
        assertThat(item.get("geometryBefore")).isNull();
    }

    @Test
    void movedItemCarriesThePositionBeforeTheChange() throws Exception {
        UUID cable = createCable("CABO-1");
        fx.putJson(API + "/cables/" + cable, """
            {"name":"CABO-1","role":"FEEDER","fiberCapacity":12,
             "coordinates":[{"longitude":-46.60,"latitude":-23.50},{"longitude":-46.59,"latitude":-23.49}]}
            """, 200);

        String entries = list("");
        Map<String, Object> item = JsonPath.<List<Map<String, Object>>>read(
            detail(JsonPath.read(entries, "$.items[0].id")), "$.items").get(0);
        assertThat(item.get("action")).isEqualTo("UPDATE");
        assertThat(asMap(item.get("geometry")).get("coordinates").toString()).contains("-46.6", "-46.59");
        Map<String, Object> before = asMap(item.get("geometryBefore"));
        assertThat(before).containsEntry("type", "LineString");
        assertThat(before.get("coordinates").toString()).contains("-46.63", "-46.62");
    }

    @Test
    void creationAndDeletionHaveNoPositionBefore() throws Exception {
        UUID cable = createCable("CABO-1");
        fx.delete(API + "/cables/" + cable, 204);

        String entries = list("");
        for (int index = 0; index < 2; index++) {
            for (Map<String, Object> item : JsonPath.<List<Map<String, Object>>>read(
                detail(JsonPath.read(entries, "$.items[" + index + "].id")), "$.items")) {
                assertThat(item.get("geometryBefore")).isNull();
            }
        }
    }

    @Test
    void filters() throws Exception {
        UUID saoJoao = createCable("Cabo São João");
        UUID other = createCable("CABO-B");
        UUID tube = fx.tube(saoJoao, 1, 12);
        UUID fiber = fx.fiber(tube, 1, 1);
        fx.delete(API + "/cables/" + other, 204);
        fx.putJson(API + "/tubes/" + tube + "/fibers/" + fiber + "/status", "{\"status\":\"BROKEN\"}", 200);
        UUID member = newUser("membro@teste.com", tenantId, UserRoleEnum.MEMBER);
        UUID memberBox = NetworkFixtures.id(new NetworkFixtures(mvc, tokenFor(member, tenantId, UserRoleEnum.MEMBER))
            .postJson(API + "/boxes", """
                {"name":"CTO-DO-MEMBRO","type":"CTO","powerCapacity":8,"location":%s}
                """.formatted(LOC), 201));
        // A criação do cabo São João passa a ter sido em janeiro.
        jdbc.update("UPDATE audit_change SET changed_at = '2026-01-10T12:00:00Z' "
            + "WHERE tx_id = (SELECT tx_id FROM audit_change WHERE row_id = ? AND action = 'INSERT')", saoJoao);

        assertThat(mainIds(list("?action=DELETE"))).containsExactly(other.toString());
        assertThat(mainIds(list("?kind=CABLE"))).containsExactly(other.toString(), other.toString(), saoJoao.toString());
        assertThat(mainIds(list("?q=sao joao"))).containsExactly(saoJoao.toString());
        assertThat(mainIds(list("?q=SÃO"))).containsExactly(saoJoao.toString());
        assertThat(mainIds(list("?userId=" + member))).containsExactly(memberBox.toString());
        assertThat(mainIds(list("?userId=" + adminId))).hasSize(6);
        assertThat(mainIds(list("?from=2026-01-01T00:00:00Z&to=2026-02-01T00:00:00Z")))
            .containsExactly(saoJoao.toString());
        assertThat(mainIds(list("?from=2026-02-01T00:00:00Z"))).hasSize(6).doesNotContain(saoJoao.toString());

        String byCable = list("?itemId=" + saoJoao);
        assertThat(JsonPath.<List<String>>read(byCable, "$.items[*].main.kind"))
            .containsExactly("FIBER", "FIBER", "TUBE", "CABLE");
        assertThat(JsonPath.<String>read(byCable, "$.items[0].main.action")).isEqualTo("UPDATE");
        assertThat(JsonPath.<String>read(byCable, "$.items[0].main.id")).isEqualTo(fiber.toString());

        assertThat(mainIds(list("?action=UPDATE&kind=FIBER"))).containsExactly(fiber.toString());
    }

    @Test
    void invalidFiltersAreRejected() throws Exception {
        read(API + "/audit?size=0", token, 400);
        read(API + "/audit?size=101", token, 400);
        read(API + "/audit?page=-1", token, 400);
        read(API + "/audit?kind=NOPE", token, 400);
    }

    @Test
    void paginates() throws Exception {
        createCable("CABO-1");
        createCable("CABO-2");
        createCable("CABO-3");

        String first = list("?size=2");
        assertThat(JsonPath.<List<String>>read(first, "$.items[*].main.label")).containsExactly("CABO-3", "CABO-2");
        assertThat(JsonPath.<Boolean>read(first, "$.hasMore")).isTrue();
        String second = list("?size=2&page=1");
        assertThat(JsonPath.<List<String>>read(second, "$.items[*].main.label")).containsExactly("CABO-1");
        assertThat(JsonPath.<Boolean>read(second, "$.hasMore")).isFalse();
    }

    @Test
    void labelsWithoutName() throws Exception {
        UUID cable = fx.cable(24);
        UUID tube = fx.tube(cable, 2, 12);
        fx.fiber(tube, 2, 14);
        UUID olt = fx.olt();
        fx.oltPort(olt, 1, 3);
        UUID box = fx.box("CEO", null, 4);
        fx.tray(box, 1, 12);
        mvc.perform(post(API + "/users").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Bia\",\"email\":\"bia@teste.com\",\"password\":\"senha-da-bia-123\",\"role\":\"MEMBER\"}"))
            .andExpect(status().isCreated());

        String json = list("");
        assertThat(JsonPath.<List<String>>read(json, "$.items[*].main.label"))
            .contains("Tubo 2", "Fibra 14", "PON 3", "Bandeja 1", "Bia");
        assertThat(JsonPath.<List<String>>read(json, "$.items[?(@.main.label == 'Bia')].main.kind"))
            .containsExactly("MEMBERSHIP");
    }

    @Test
    void beforeAndAfterUseTheApiFieldNames() throws Exception {
        createCable("CABO-1");
        fx.box("CTO", 8, null);

        String entries = list("?kind=BOX");
        Map<String, Object> box = JsonPath.<List<Map<String, Object>>>read(
            detail(JsonPath.read(entries, "$.items[0].id")), "$.items").get(0);
        assertThat(asMap(box.get("after"))).containsEntry("type", "CTO").doesNotContainKey("boxType");

        String cables = list("?kind=CABLE");
        Map<String, Object> cable = JsonPath.<List<Map<String, Object>>>read(
            detail(JsonPath.read(cables, "$.items[0].id")), "$.items").get(0);
        assertThat(asMap(cable.get("after"))).containsEntry("role", "FEEDER").doesNotContainKey("cableRole");
    }

    @Test
    void fiberCutShowsThePieceLimitsWithApiNames() throws Exception {
        UUID cable = fx.cable(12);
        UUID fiber = fx.fiber(fx.tube(cable, 1, 12), 1, 1);
        UUID start = fx.box("CEO", null, null);
        UUID cut = fx.box("CEO", null, null);
        UUID end = fx.box("CEO", null, null);
        fx.putJson(API + "/cables/" + cable + "/attachments", """
            [{"role":"START","boxId":"%s"},{"role":"PASS_THROUGH","boxId":"%s"},{"role":"END","boxId":"%s"}]
            """.formatted(start, cut, end), 200);
        fx.postJson(API + "/fibers/" + fiber + "/cuts", "{\"boxId\":\"" + cut + "\"}", 201);

        List<Map<String, Object>> fibers = itemsOfKind(detail(JsonPath.read(list(""), "$.items[0].id")), "FIBER");
        assertThat(fibers).anySatisfy(item ->
            assertThat(asMap(item.get("after"))).containsEntry("endBoxId", cut.toString()).doesNotContainKey("end_box_id"));
        assertThat(fibers).anySatisfy(item ->
            assertThat(asMap(item.get("after"))).containsEntry("startBoxId", cut.toString()).doesNotContainKey("start_box_id"));
    }

    @Test
    void splitterFeedShowsUpInHistory() throws Exception {
        UUID box = fx.box("CEO", null, null);
        String upper = fx.postJson(API + "/boxes/" + box + "/splitters", "{\"ratio\":\"RATIO_1_2\",\"balanced\":true}", 201);
        String lower = fx.postJson(API + "/boxes/" + box + "/splitters", "{\"ratio\":\"RATIO_1_8\",\"balanced\":true}", 201);
        String output = JsonPath.<List<String>>read(upper, "$.ports[?(@.portNumber==2)].id").get(0);
        String input = JsonPath.<List<String>>read(lower, "$.ports[?(@.portNumber==1)].id").get(0);
        fx.putJson(API + "/splitters/" + JsonPath.read(upper, "$.id") + "/ports/" + output + "/feed",
            "{\"inputPortId\":\"" + input + "\",\"attenuationDb\":0.3}", 200);

        List<Map<String, Object>> ports = itemsOfKind(detail(JsonPath.read(list(""), "$.items[0].id")), "SPLITTER_PORT");
        assertThat(ports).anySatisfy(item -> assertThat(asMap(item.get("after")))
            .containsEntry("linkedPortId", output)
            .containsEntry("linkAttenuationDb", 0.3)
            .doesNotContainKey("fedByPortId"));
    }

    @Test
    void rowCreatedAndDeletedInTheSameActionHasLabelAndParent() throws Exception {
        UUID cable = UUID.randomUUID();
        UUID tube = UUID.randomUUID();
        String tubeRow = "{\"id\":\"%s\",\"cable_id\":\"%s\",\"tube_number\":5,\"capacity\":12,\"color\":\"GREEN\"}"
            .formatted(tube, cable);
        String insert = "INSERT INTO audit_change (tenant_id, tx_id, user_id, table_name, row_id, scope_ids, action, "
            + "old_row, new_row) VALUES (?, 424242, ?, 'loose_tube', ?, ARRAY[?, ?]::uuid[], ?, ?::jsonb, ?::jsonb)";
        jdbc.update(insert, tenantId, adminId, tube, tube, cable, "INSERT", null, tubeRow);
        jdbc.update(insert, tenantId, adminId, tube, tube, cable, "DELETE", tubeRow, null);

        Map<String, Object> item = JsonPath.<List<Map<String, Object>>>read(detail("424242"), "$.items").get(0);
        assertThat(item.get("label")).isEqualTo("Tubo 5");
        assertThat(item.get("parentId")).isEqualTo(cable.toString());
        assertThat(item.get("before")).isNull();
        assertThat(item.get("after")).isNull();
        assertThat(JsonPath.<String>read(list(""), "$.items[0].main.label")).isEqualTo("Tubo 5");
    }

    @Test
    void itemIdKeepsTheTopLevelItemOfTheTransaction() throws Exception {
        UUID cable = fx.cable(12);
        UUID tube = fx.tube(cable, 1, 6);
        fx.delete(API + "/cables/" + cable, 204);

        String json = list("?itemId=" + tube);

        assertThat(JsonPath.<List<String>>read(json, "$.items[*].main.kind")).containsExactly("CABLE", "TUBE");
        assertThat(JsonPath.<String>read(json, "$.items[0].main.id")).isEqualTo(cable.toString());
        assertThat(JsonPath.<String>read(json, "$.items[0].main.action")).isEqualTo("DELETE");
    }

    @Test
    void connectionItemHasTheBoxAsParent() throws Exception {
        UUID box = UUID.randomUUID();
        UUID connection = UUID.randomUUID();
        String row = "{\"id\":\"%s\",\"box_id\":\"%s\",\"connection_type\":\"FUSION\"}".formatted(connection, box);
        jdbc.update("INSERT INTO audit_change (tenant_id, tx_id, user_id, table_name, row_id, scope_ids, action, "
            + "old_row, new_row) VALUES (?, 515151, ?, 'optical_connection', ?, ARRAY[?, ?]::uuid[], 'INSERT', "
            + "NULL, ?::jsonb)", tenantId, adminId, connection, connection, box, row);

        Map<String, Object> item = JsonPath.<List<Map<String, Object>>>read(detail("515151"), "$.items").get(0);
        assertThat(item.get("kind")).isEqualTo("CONNECTION");
        assertThat(item.get("parentId")).isEqualTo(box.toString());
    }

    @Test
    void viewerGetsTheGenericForbiddenMessage() throws Exception {
        UUID viewer = newUser("leitor2@teste.com", tenantId, UserRoleEnum.VIEWER);
        mvc.perform(get(API + "/audit").header("Authorization", "Bearer " + tokenFor(viewer, tenantId, UserRoleEnum.VIEWER)))
            .andExpect(status().isForbidden())
            .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.detail")
                .value("Acesso negado."));
    }

    private static List<String> mainIds(String json) {
        return JsonPath.read(json, "$.items[*].main.id");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }
}
